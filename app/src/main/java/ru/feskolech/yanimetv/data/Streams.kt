package ru.feskolech.yanimetv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLDecoder

/** Ссылки по качествам (высота кадра → адрес). */
data class Stream(val urls: Map<Int, String>, val hls: Boolean) {
    /** Лучшее качество не выше желаемого; если такого нет, самое низкое из доступных. */
    fun pick(want: Int): Int = urls.keys.filter { it <= want }.maxOrNull() ?: urls.keys.min()
}

const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36"

/** Плееры, из которых приложение умеет брать поток, в порядке предпочтения. */
val PLAYERS = listOf("Kodik", "CVH")
fun Video.supported() = PLAYERS.any { player.contains(it, true) }

class Streams(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var kodikPath: Pair<String, String>? = null

    suspend fun resolve(v: Video): Stream = withContext(Dispatchers.IO) { if (v.player.contains("CVH", true)) cvh(v) else kodik(v) }

    private fun call(b: Request.Builder): Pair<String, List<String>> = http.newCall(b.header("User-Agent", BROWSER_UA).build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("Источник ответил ${r.code}")
        r.body!!.string() to r.headers("Set-Cookie").map { it.substringBefore(';') }
    }

    private fun kodik(v: Video): Stream {
        val page = v.iframe.toHttpUrl(); val origin = "https://${page.host}"
        val (html, cookies) = call(Request.Builder().url(page).header("Referer", "https://yani.tv/"))
        val q = parseKodikPage(html) ?: throw IOException("Kodik изменил страницу плеера")
        val path = kodikPath?.takeIf { it.first == q.script }?.second ?: runCatching { kodikEndpoint(call(Request.Builder().url(origin + q.script)).first) }.getOrNull()?.also { kodikPath = q.script to it } ?: "/ftor"
        val form = FormBody.Builder().apply { q.form.forEach { (k, x) -> add(k, x) } }.build()
        val (body, _) = call(Request.Builder().url(origin + path).post(form).header("Referer", v.iframe).header("Origin", origin).header("X-Requested-With", "XMLHttpRequest").header("Cookie", cookies.joinToString("; ")))
        val links = json.parseToJsonElement(body).jsonObject["links"].obj.orEmpty()
        val urls = links.mapNotNull { (h, l) -> decodeKodik(l.arr.firstOrNull().obj?.get("src").str)?.let { h.toIntOrNull()?.to(fullUrl(it)) } }.toMap()
        if (urls.isEmpty()) { kodikPath = null; throw IOException("Kodik не отдал ссылку") }
        return Stream(urls, hls = true)
    }

    private fun cvh(v: Video): Stream {
        val u = v.iframe.toHttpUrl(); val id = u.queryParameter("anime_id") ?: throw IOException("CVH: нет номера тайтла")
        val api = "https://plapi.cdnvideohub.com/api/v1/player/sv"
        fun get(p: String) = json.parseToJsonElement(call(Request.Builder().url(api + p).header("Referer", "https://ru.yummyani.me/").header("Origin", "https://ru.yummyani.me")).first).jsonObject
        val list = get("/playlist?pub=745&id=$id&aggr=mali")["items"].arr.mapNotNull { it.obj }
        val studio = u.queryParameter("dubbing_code").orEmpty(); val ep = u.queryParameter("episode")?.toIntOrNull() ?: 1
        val item = list.firstOrNull { it["episode"].int == ep && it["voiceStudio"].str.equals(studio, true) } ?: throw IOException("CVH: серии нет")
        val s = get("/video/${item["vkId"].str}")["sources"].obj.orEmpty()
        val urls = CVH_KEYS.mapNotNull { (k, h) -> s[k].str.takeIf { it.startsWith("http") }?.let { h to it } }.toMap()
        if (urls.isEmpty()) throw IOException("CVH не отдал ссылку")
        return Stream(urls, hls = false)
    }
}

private val CVH_KEYS = listOf("mpegQhdUrl" to 1440, "mpegFullHdUrl" to 1080, "mpegHighUrl" to 720, "mpegMediumUrl" to 480, "mpegLowUrl" to 360, "mpegLowestUrl" to 240)

internal class KodikPage(val script: String, val form: Map<String, String>)

internal fun parseKodikPage(html: String): KodikPage? {
    val p = Regex("""urlParams\s*=\s*'([^']+)'""").find(html)?.groupValues?.get(1)?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: return null
    fun info(k: String) = Regex("""(?:videoInfo|vInfo)\.$k\s*=\s*'([^']+)'""").find(html)?.groupValues?.get(1)
    val script = Regex("""src="(/assets/js/app\.player_single[^"]+)"""").find(html)?.groupValues?.get(1) ?: return null
    val form = linkedMapOf("type" to (info("type") ?: return null), "hash" to (info("hash") ?: return null), "id" to (info("id") ?: return null), "bad_user" to "false", "cdn_is_working" to "true", "info" to "{}")
    listOf("d", "d_sign", "pd", "pd_sign", "ref", "ref_sign").forEach { k -> p[k]?.str?.let { form[k] = if (k == "ref") URLDecoder.decode(it, "UTF-8") else it } }
    return KodikPage(script, form)
}

internal fun kodikEndpoint(js: String): String? = Regex("""atob\("([A-Za-z0-9+/=]+)"\)""").find(js)?.groupValues?.get(1)?.let { base64(it) }?.takeIf { it.startsWith("/") }

/** Ссылка приходит как есть или как base64 с циклическим сдвигом букв; сдвиг подбирается, чтобы пережить его смену. */
internal fun decodeKodik(src: String): String? {
    if (src.isEmpty()) return null
    if (src.contains("//")) return src
    for (n in listOf(18) + (0..25)) {
        val s = src.map { c -> when (c) { in 'A'..'Z' -> 'A' + (c - 'A' + n) % 26; in 'a'..'z' -> 'a' + (c - 'a' + n) % 26; else -> c } }.joinToString("")
        base64(s)?.let { if (it.contains("//") && (it.contains(".m3u8") || it.contains(".mp4"))) return it }
    }
    return null
}

private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
/** java.util.Base64 есть только с Android 8, а android.util.Base64 недоступен в тестах. */
internal fun base64(s: String): String? {
    val out = StringBuilder(); var buf = 0; var bits = 0
    for (c in s.trimEnd('=')) { val i = B64.indexOf(if (c == '-') '+' else if (c == '_') '/' else c); if (i < 0) return null; buf = (buf shl 6) or i; bits += 6; if (bits >= 8) { bits -= 8; out.append(((buf shr bits) and 255).toChar()) } }
    return out.toString()
}
