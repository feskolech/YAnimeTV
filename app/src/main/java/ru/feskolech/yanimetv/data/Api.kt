package ru.feskolech.yanimetv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Фильтр каталога; он же хранится как «свой фильтр». */
@Serializable
data class Filter(
    val kind: String = "all", val inc: List<Int> = emptyList(), val exc: List<Int> = emptyList(), val year: String = "any", val status: String = "any",
    val len: String = "any", val rate: Int = 0, val sort: String = "top",
) {
    fun params(): List<Pair<String, String>> = buildList {
        when (kind) { "tv" -> { add("types" to "tv"); add("types" to "shorttv") } "movie" -> { add("types" to "movie"); add("types" to "shortfilm") } "ova" -> listOf("ova", "ona", "special").forEach { add("types" to it) } }
        inc.forEach { add("genres" to "$it") }; exc.forEach { add("exclude_genres" to "$it") }
        when (year) { "y26" -> add("from_year" to "2026"); "y20" -> { add("from_year" to "2020"); add("to_year" to "2025") } "y10" -> { add("from_year" to "2010"); add("to_year" to "2019") } "y00" -> add("to_year" to "2009") }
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

class HttpError(val code: Int) : IOException("HTTP $code")

class Api(private val http: OkHttpClient, private val token: String) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val details = object : LinkedHashMap<Int, Details>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Details>?) = size > 40 }
    private val lock = Mutex()
    private var scheduleAt = 0L; private var scheduleData: List<Anime> = emptyList()

    private suspend fun get(path: String, params: List<Pair<String, String>> = emptyList()): JsonElement = withContext(Dispatchers.IO) {
        val url = "https://api.yani.tv$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val rq = Request.Builder().url(url).header("Lang", "ru").header("Accept", "application/json, image/webp").apply { if (token.isNotEmpty()) header("X-Application", token) }.build()
        http.newCall(rq).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            json.parseToJsonElement(r.body!!.string()).jsonObject["response"] ?: throw IOException("Пустой ответ")
        }
    }
    private fun JsonElement.list() = arr.mapNotNull { it.obj?.toAnime() }.filter { it.id > 0 }

    suspend fun list(params: List<Pair<String, String>>, offset: Int, limit: Int = 30) = get("/anime", params + listOf("offset" to "$offset", "limit" to "$limit")).list()
    suspend fun catalog(f: Filter, offset: Int, limit: Int = 30) = list(f.params(), offset, limit)
    suspend fun search(q: String) = get("/search", listOf("q" to q, "limit" to "20")).list()
    suspend fun similar(id: Int) = get("/anime/$id/recommendations").list()
    suspend fun genres() = get("/anime/genres").let { it.obj?.get("genres").arr }.mapNotNull { it.obj?.let { g -> Genre(g["value"].int, g["title"].str) } }

    suspend fun schedule(): List<Anime> = lock.withLock {
        if (System.currentTimeMillis() - scheduleAt > 10 * 60_000) { scheduleData = get("/anime/schedule").list(); scheduleAt = System.currentTimeMillis() }
        scheduleData
    }

    suspend fun feed(): Feed = coroutineScope {
        val sched = async { runCatching { schedule() }.getOrDefault(emptyList()) }
        val f = get("/feed").jsonObject
        val fresh = f["new_videos"].arr.mapNotNull { it.obj }.distinctBy { it["anime_id"].int }.map {
            val ep = it["ep_title"].str; Tile(it.toAnime(), ep, "Серия $ep · ${dubName(it["dub_title"].str)} · ${ago(it["date"].long)}", ep)
        }
        // Лента API короткая: дальше идут онгоинги, у которых серия вышла недавно
        val have = fresh.map { it.anime.id }.toSet(); val now = System.currentTimeMillis() / 1000
        val more = sched.await().filter { it.id !in have && it.aired > 0 && it.prevAt in 1..now }.sortedByDescending { it.prevAt }.map { Tile(it, "${it.aired}", "Серия ${it.aired} · ${ago(it.prevAt)}", "${it.aired}") }
        Feed(fresh + more, f["top_carousel"].obj?.get("items").arr.mapNotNull { it.obj?.toAnime() })
    }

    fun cached(id: Int): Details? = synchronized(details) { details[id] }
    suspend fun details(id: Int, fresh: Boolean = false): Details {
        if (!fresh) cached(id)?.let { return it }
        return get("/anime/$id", listOf("need_videos" to "true")).jsonObject.toDetails().also { synchronized(details) { details[id] = it } }
    }
}

fun ago(at: Long, now: Long = System.currentTimeMillis() / 1000): String {
    val m = (now - at) / 60
    return when { at <= 0 || m < 0 -> "скоро"; m < 5 -> "только что"; m < 60 -> "$m мин назад"; m < 24 * 60 -> "${m / 60} ч назад"; m < 48 * 60 -> "вчера"; else -> "${m / 1440} дн назад" }
}
