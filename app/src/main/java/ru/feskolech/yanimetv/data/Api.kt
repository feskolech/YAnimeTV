package ru.feskolech.yanimetv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Фильтр каталога; он же хранится как «свой фильтр». */
@Serializable
data class Filter(
    val kind: String = "all", val inc: List<Int> = emptyList(), val exc: List<Int> = emptyList(), val year: String = "any", val status: String = "any",
    val len: String = "any", val rate: Int = 0, val sort: String = "top",
) {
    fun params(): List<Pair<String, String>> = buildList {
        when (kind) { "tv" -> { add("types" to "tv"); add("types" to "shorttv") } "movie" -> { add("types" to "movie"); add("types" to "shortfilm") } "ova" -> listOf("ova", "ona", "special").forEach { add("types" to it) } }
        inc.forEach { add("genres" to "$it") }; exc.forEach { add("exclude_genres" to "$it") }
        when (year) { "y26" -> add("from_year" to "2026"); "y20" -> { add("from_year" to "2020"); add("to_year" to "2025") } "y10" -> { add("from_year" to "2010"); add("to_year" to "2019") } "y00" -> add("to_year" to "2009"); else -> year.toIntOrNull()?.let { add("from_year" to "$it"); add("to_year" to "$it") } }
        if (status == "any") { add("status" to "ongoing"); add("status" to "released") } else add("status" to status)
        when (len) { "s" -> add("ep_to" to "13"); "m" -> { add("ep_from" to "14"); add("ep_to" to "26") } "l" -> add("ep_from" to "27") }
        if (rate > 0) add("min_rating" to "$rate")
        // Без порога по числу оценок сверху оказываются тайтлы с одной десяткой
        if (sort == "rating" || rate > 0) add("min_rating_counters" to "100")
        add("sort" to sort); if (sort == "rating" || sort == "year") add("sort_forward" to "false")
    }
    val extras get() = inc.size + exc.size + listOf(year, status, len).count { it != "any" } + if (rate > 0) 1 else 0
}

data class Genre(val id: Int, val title: String)
data class Feed(val fresh: List<Tile>, val season: List<Anime>)

private val JSON = "application/json; charset=utf-8".toMediaType()
/** «Любимое» в списках пользователя. */
private const val FAV_LIST = 4

/** [kind] и [say]: номер ошибки и её текст из ответа сервера, если он их прислал. */
class HttpError(val code: Int, val kind: Int = 0, val say: String = "") : IOException("HTTP $code") {
    /** О проверке «я не робот» сервер может сказать и кодом ответа, и только в тексте. */
    val captcha get() = code == 420 || kind == 5 || say.contains("captcha", true) || say.contains("капч", true)
}

class Api(private val http: OkHttpClient, private val token: String, private val base: String = "https://api.yani.tv", private val cache: Cache? = null) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val details = object : LinkedHashMap<Int, Pair<Long, Details>>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Pair<Long, Details>>?) = size > 40 }
    private val locks = ConcurrentHashMap<String, Mutex>()
    @Volatile var quota: Quota? = null; private set

    private suspend fun get(path: String, params: List<Pair<String, String>> = emptyList(), user: String? = null) = call("GET", path, params, user)

    private fun key(path: String, params: List<Pair<String, String>>) = path + params.joinToString("&", "?") { "${it.first}=${it.second}" }
    private fun parse(e: Cache.Entry) = runCatching { json.parseToJsonElement(e.text) }.getOrNull()

    /**
     * Общие для всех данные: сначала с диска, в сеть только за устаревшим. Одинаковые запросы, начатые одновременно, ждут первого.
     * Если сервер не ответил, годится и старое: лучше вчерашняя карточка, чем ошибка.
     */
    private suspend fun kept(path: String, params: List<Pair<String, String>>, fresh: Boolean = false, good: (JsonElement, Long, Long) -> Boolean): Pair<Long, JsonElement> = withContext(Dispatchers.IO) {
        val k = key(path, params); fun stored() = cache?.read(k)?.let { e -> parse(e)?.let { e.at to it } }
        fun ok(e: Pair<Long, JsonElement>) = System.currentTimeMillis().let { now -> if (fresh) now - e.first in 0 until 5 * 60_000 else good(e.second, e.first, now) }
        stored()?.takeIf(::ok)?.let { return@withContext it }
        locks.getOrPut(k) { Mutex() }.withLock {
            val old = stored(); if (old != null && ok(old)) return@withContext old
            try { val r = get(path, params); val at = System.currentTimeMillis(); cache?.write(k, r.toString(), at); at to r }
            catch (e: IOException) { if (old == null || e is HttpError && e.code == 404) throw e; old }
        }
    }
    private suspend fun kept(path: String, ttl: Long, params: List<Pair<String, String>> = emptyList()) = kept(path, params) { _, at, now -> now - at in 0 until ttl }.second

    /** [user] — токен вошедшего. Каталог и карточки ходят без него: просроченный вход не должен их ломать. */
    private suspend fun call(method: String, path: String, params: List<Pair<String, String>> = emptyList(), user: String? = null, body: JsonObject? = null): JsonElement = withContext(Dispatchers.IO) {
        val url = "$base$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val rq = Request.Builder().url(url).header("Lang", "ru").header("Accept", "application/json, image/webp").apply { if (token.isNotEmpty()) header("X-Application", token); if (user != null) header("Authorization", "Bearer $user") }
            .method(method, body?.toString()?.toRequestBody(JSON) ?: if (method == "GET" || method == "DELETE") null else "{}".toRequestBody(JSON)).build()
        http.newCall(rq).execute().use { r ->
            r.header("X-Quota-Remaining")?.toIntOrNull()?.let { quota = Quota(r.header("X-Quota-Limit")?.toIntOrNull() ?: 0, it, r.header("X-Quota-Reset")?.toLongOrNull() ?: 0) }
            if (!r.isSuccessful) { val e = runCatching { json.parseToJsonElement(r.peekBody(8192).string()).obj }.getOrNull(); throw HttpError(r.code, e?.get("error_code").int, e?.get("error").str.trim()) }
            json.parseToJsonElement(r.body!!.string()).jsonObject["response"] ?: throw IOException("Пустой ответ")
        }
    }
    private fun JsonElement.list() = arr.mapNotNull { it.obj?.toAnime() }.filter { it.id > 0 }

    suspend fun list(params: List<Pair<String, String>>, offset: Int, limit: Int = 30) = kept("/anime", Ttl.LIST, params + listOf("offset" to "$offset", "limit" to "$limit")).list()
    suspend fun lucky(f: Filter) = get("/anime", f.params().filter { it.first != "sort" && it.first != "sort_forward" } + listOf("sort" to "random", "limit" to "1")).list().firstOrNull()
    suspend fun catalog(f: Filter, offset: Int, limit: Int = 30) = list(f.params(), offset, limit)
    suspend fun search(q: String) = kept("/search", Ttl.SEARCH, listOf("q" to q.lowercase(), "limit" to "20")).list()
    suspend fun similar(id: Int) = kept("/anime/$id/recommendations", Ttl.SIMILAR).list()
    suspend fun genres() = kept("/anime/genres", Ttl.GENRES).let { it.obj?.get("genres").arr }.mapNotNull { it.obj?.let { g -> Genre(g["value"].int, g["title"].str) } }

    suspend fun schedule(): List<Anime> = kept("/anime/schedule", Ttl.SCHEDULE).list()

    suspend fun feed(): Feed = coroutineScope {
        val sched = async { runCatching { schedule() }.getOrDefault(emptyList()) }
        val f = kept("/feed", Ttl.FEED).jsonObject
        val fresh = f["new_videos"].arr.mapNotNull { it.obj }.distinctBy { it["anime_id"].int }.map {
            val ep = it["ep_title"].str; Tile(it.toAnime(), ep, "Серия $ep · ${dubName(it["dub_title"].str)} · ${ago(it["date"].long)}", ep)
        }
        // Лента API короткая: дальше идут онгоинги, у которых серия вышла недавно
        val have = fresh.map { it.anime.id }.toSet(); val now = System.currentTimeMillis() / 1000
        val more = sched.await().filter { it.id !in have && it.aired > 0 && it.prevAt in 1..now }.sortedByDescending { it.prevAt }.map { Tile(it, "${it.aired}", "Серия ${it.aired} · ${ago(it.prevAt)}", "${it.aired}") }
        Feed(fresh + more, f["top_carousel"].obj?.get("items").arr.mapNotNull { it.obj?.toAnime() })
    }

    suspend fun byIds(ids: List<Int>) = kept("/anime", Ttl.LIST, ids.sorted().map { "ids" to "$it" } + ("limit" to "${ids.size}")).list()

    suspend fun login(mail: String, password: String, captcha: String?): String = call("POST", "/profile/login", body = buildJsonObject {
        put("login", mail); put("password", password); put("need_json", true); if (captcha != null) put("recaptcha_response", captcha)
    }).obj?.get("token").str.ifEmpty { throw HttpError(401) }
    suspend fun refresh(user: String): String = get("/profile/token", user = user).obj?.get("token").str.ifEmpty { throw IOException("Пустой токен") }
    suspend fun logout(user: String) { call("POST", "/profile/logout", user = user) }
    suspend fun profile(user: String): Account = get("/profile", user = user).jsonObject.let { p -> Account(p["id"].int.also { if (it <= 0) throw IOException("Нет профиля") }, p["nickname"].str, fullUrl(p["avatars"].obj?.get("big").str), user, System.currentTimeMillis()) }
    suspend fun favs(user: String, id: Int): List<Anime> = (get("/users/$id/lists/$FAV_LIST", user = user) as? JsonArray ?: throw IOException("Не список")).mapNotNull { it.obj }.sortedByDescending { it["date"].long }.map { it.toAnime() }.filter { it.id > 0 }
    suspend fun fav(user: String, id: Int, on: Boolean) { call(if (on) "PUT" else "DELETE", "/anime/$id/list/fav", user = user, body = if (on) buildJsonObject { put("date", System.currentTimeMillis() / 1000) } else null) }
    /** Сколько записей пришло и те, что удалось разобрать. */
    suspend fun history(user: String, offset: Int, limit: Int): Pair<Int, List<Watched>> = get("/video/watch-history", listOf("limit" to "$limit", "offset" to "$offset"), user).arr.let { l ->
        l.size to l.mapNotNull { e -> e.obj?.let { Watched(it.toAnime(), it["ep_title"].str, it["end_time"].int, it["duration"].int, it["date"].long) } }
    }
    suspend fun watched(user: String, video: Long, op: WatchOp) { call("PUT", "/video/$video", user = user, body = buildJsonObject { put("time", op.time); put("duration", op.dur); put("date", op.date); putJsonArray("times") { op.times.forEach { add(it) } } }) }

    fun cached(id: Int): Details? = synchronized(details) { details[id]?.second }
    private fun remember(id: Int, at: Long, d: Details) = d.also { synchronized(details) { details[id] = at to it } }

    /** Карточка, если она уже есть на устройстве. В сеть не ходит. */
    suspend fun saved(id: Int): Details? = cached(id) ?: withContext(Dispatchers.IO) { cache?.read(key("/anime/$id", VIDEOS))?.let { e -> parse(e)?.let { remember(id, e.at, it.jsonObject.toDetails()) } } }

    /** [fresh]: не верить сохранённому, если ему больше пяти минут. Нужно, когда ни одна ссылка не открылась. */
    suspend fun details(id: Int, fresh: Boolean = false): Details {
        if (!fresh) synchronized(details) { details[id] }?.let { (at, d) -> if (Ttl.details(d.anime, at, System.currentTimeMillis())) return d }
        val (at, e) = kept("/anime/$id", VIDEOS, fresh) { r, at, now -> r.obj?.toAnime()?.let { Ttl.details(it, at, now) } == true }
        return remember(id, at, e.jsonObject.toDetails())
    }
}

private val VIDEOS = listOf("need_videos" to "true")

fun ago(at: Long, now: Long = System.currentTimeMillis() / 1000): String {
    val m = (now - at) / 60
    return when { at <= 0 || m < 0 -> "скоро"; m < 5 -> "только что"; m < 60 -> "$m мин назад"; m < 24 * 60 -> "${m / 60} ч назад"; m < 48 * 60 -> "вчера"; else -> "${m / 1440} дн назад" }
}
