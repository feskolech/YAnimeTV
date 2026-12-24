package ru.feskolech.yanimetv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Ссылки по качествам (высота кадра → адрес). */
data class Stream(val urls: Map<Int, String>, val hls: Boolean, val backup: String? = null, val dash: Boolean = false, val referer: String? = null) {
    /** Те же ссылки на запасном узле: подпись от узла не зависит. */
    fun moved(): Stream? = backup?.let { h -> copy(urls = urls.mapValues { it.value.toHttpUrl().newBuilder().host(h).build().toString() }, backup = null) }

    /** Лучшее качество не выше желаемого; если такого нет, самое низкое из доступных. */
    fun pick(want: Int): Int = urls.keys.filter { it <= want }.maxOrNull() ?: urls.keys.min()
}

const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36"

/** Плееры, из которых приложение умеет брать поток, в порядке предпочтения. */
val PLAYERS = listOf("Kodik", "CVH", "Aksor", "Alloha")
/** Прямого потока Alloha не даёт, поэтому показываем её собственный плеер. Нужна, только если озвучки нет в других местах. */
fun Video.isEmbed() = player.contains("Alloha", true)
/** Сообщение встроенного плеера: событие и время в секундах. У "boot" вместо времени 1, если зритель уже нажал «играть». */
internal fun embedEvent(s: String): Pair<String, Double>? = runCatching { Json.parseToJsonElement(s).obj }.getOrNull()?.let { o -> if (o["__ap"].str == "boot") "boot" to o["p"].num else o["event"].str.takeIf { it.isNotEmpty() }?.let { it to o["time"].num } }
/** Источники, у которых бывает 1080p. */
fun Video.isFullHd() = isCvh() || player.contains("Aksor", true)
fun Video.isCvh() = player.contains("CVH", true)
fun Video.supported() = PLAYERS.any { player.contains(it, true) }

class Streams(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var kodikPath: Pair<String, String>? = null

    suspend fun resolve(v: Video): Stream = withContext(Dispatchers.IO) { when { v.isCvh() -> cvh(v); v.player.contains("Aksor", true) -> aksor(v); else -> kodik(v) } }

    /** Серверы CVH иногда принимают соединение и молчат: ждём недолго и пробуем ещё раз. */
    private val quick = http.newBuilder().connectTimeout(2, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()

    private fun call(b: Request.Builder, client: OkHttpClient = http): Pair<String, List<String>> = client.newCall(b.header("User-Agent", BROWSER_UA).build()).execute().use { r ->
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

    /**
     * Живой адрес Kodik. Файл каждого качества лежит на одном-двух узлах, и они могут не отвечать: спрашиваем балансировщик несколько раз сразу
     * и берём того, кто откликнулся. Если молчат все, при [other] подойдёт ближайшее качество, оно лежит на других узлах.
     */
    suspend fun live(s: Stream, q: Int, other: Boolean): Pair<Int, String>? = withContext(Dispatchers.IO) {
        s.urls[q]?.let { race(it) }?.let { return@withContext q to it }
        if (!other) null else coroutineScope { s.urls.filterKeys { it != q }.toList().sortedBy { abs(it.first - q) }.map { (k, u) -> k to async { race(u) } }.firstNotNullOfOrNull { (k, r) -> r.await()?.let { k to it } } }
    }

    internal suspend fun race(url: String): String? = coroutineScope {
        val calls = List(3) { quick.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()) }; val done = Channel<String?>(calls.size)
        calls.forEach { c -> launch { done.send(runCatching { c.execute().use { r -> r.request.url.toString().takeIf { r.isSuccessful } } }.getOrNull()) } }
        var first: String? = null; for (i in calls.indices) { first = done.receive(); if (first != null) break }
        calls.forEach { it.cancel() }; first
    }

    private fun aksor(v: Video): Stream {
        val id = v.iframe.toHttpUrl().pathSegments.last { it.isNotEmpty() }
        val q = json.parseToJsonElement(call(Request.Builder().url("https://player.aksor.tv/api/video/$id").header("Referer", "https://player.aksor.tv/"), quick).first).jsonObject["qualities"].obj.orEmpty()
        val urls = parseAksor(q); if (urls.isEmpty()) throw IOException("Aksor не отдал ссылку")
        return Stream(urls, hls = false, dash = urls.values.first().contains(".mpd"), referer = "https://player.aksor.tv/")
    }

    /** Referer здесь лишний: с ним видеоузел отвечает 400. */
    private fun alive(url: String) = runCatching { quick.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Range", "bytes=0-1").build()).execute().use { it.isSuccessful } }.getOrDefault(false)

    private fun cvh(v: Video): Stream {
        val u = v.iframe.toHttpUrl(); val id = u.queryParameter("anime_id") ?: throw IOException("CVH: нет номера тайтла")
        val api = "https://plapi.cdnvideohub.com/api/v1/player/sv"
        fun get(p: String) = Request.Builder().url(api + p).header("Referer", "https://ru.yummyani.me/").header("Origin", "https://ru.yummyani.me").let { rq -> json.parseToJsonElement((try { call(rq, quick) } catch (e: InterruptedIOException) { call(rq, quick) }).first).jsonObject }
        val list = get("/playlist?pub=745&id=$id&aggr=mali")["items"].arr.mapNotNull { it.obj }
        val studio = u.queryParameter("dubbing_code").orEmpty(); val ep = u.queryParameter("episode")?.toIntOrNull() ?: 1
        val item = pickCvh(list, ep, studio) ?: throw IOException("CVH: серии нет")
        val s = get("/video/${item["vkId"].str}").let { r -> (r["sources"].obj ?: r).let { it + ("failoverHost" to (it["failoverHost"] ?: r["failoverHost"] ?: JsonNull)) } }
        val urls = CVH_KEYS.mapNotNull { (k, h) -> s[k].str.takeIf { it.startsWith("http") }?.let { h to it } }.toMap()
        if (urls.isEmpty()) throw IOException("CVH не отдал ссылку")
        val main = Stream(urls, hls = false, backup = s["failoverHost"].str.takeIf { h -> h.isNotEmpty() && urls.values.none { it.toHttpUrl().host == h } })
        return if (main.backup == null || alive(urls.values.first())) main else main.moved()!!
    }
}

/** У фильмов номера серии в ответе нет. */
internal fun pickCvh(items: List<JsonObject>, ep: Int, studio: String) = items.firstOrNull { (it["episode"].str.isEmpty() || it["episode"].int == ep) && it["voiceStudio"].str.equals(studio, true) }

private val AKSOR_KEYS = listOf("q4k" to 2160, "q2k" to 1440, "q1080" to 1080, "q720" to 720, "q480" to 480, "q360" to 360)
/** В папках озвучек встречаются пробелы, а серверу нужны закодированные. */
internal fun parseAksor(q: Map<String, JsonElement>) = AKSOR_KEYS.mapNotNull { (k, h) -> q[k].str.takeIf { it.startsWith("http") }?.let { h to it.replace(" ", "%20") } }.toMap()

private val CVH_KEYS = listOf("mpeg4kUrl" to 2160, "mpeg2kUrl" to 1440, "mpegQhdUrl" to 1440, "mpegFullHdUrl" to 1080, "mpegHighUrl" to 720, "mpegMediumUrl" to 480, "mpegLowUrl" to 360, "mpegLowestUrl" to 240)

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
