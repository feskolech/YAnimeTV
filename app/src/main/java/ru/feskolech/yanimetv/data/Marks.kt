package ru.feskolech.yanimetv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Каких серий нет в манге: филлеры и пересказы. [count] — сколько серий знает база. */
data class Marks(val count: Int, val extra: Set<String>) {
    /** Если у нас серий заметно больше, чем в базе, то это разные сборки сезонов и номера не совпадут. */
    fun fit(eps: List<String>, ongoing: Boolean): Set<String> {
        val last = eps.maxOfOrNull { it.toDoubleOrNull() ?: 0.0 } ?: 0.0
        return if (!ongoing && last > count + 3) emptySet() else extra.intersect(eps.toSet()).takeIf { it.size < eps.size }.orEmpty()
    }
}

/** Порядок просмотра без [extra]; серия [keep], которая идёт сейчас, остаётся на месте. */
fun line(eps: List<String>, extra: Set<String>, keep: String? = null): List<String> = if (extra.isEmpty()) eps else eps.filter { it !in extra || it == keep }

/** Открытая база с данными MyAnimeList. Лимит YummyAnime она не тратит, ответы лежат на диске неделями. */
class MarksApi(private val http: OkHttpClient, private val cache: Cache, private val base: String = "https://api.tenrai.org") {
    suspend fun get(mal: Int, ongoing: Boolean): Marks? = withContext(Dispatchers.IO) {
        val key = "marks/$mal"; val old = cache.read(key); val stored = old?.let { decode(it.text) }
        if (stored != null && System.currentTimeMillis() - old.at in 0 until (if (ongoing) 3 else 60) * 24 * 3600_000L) return@withContext stored
        try { load(mal).also { cache.write(key, "${it.count};${it.extra.joinToString(",")}", System.currentTimeMillis()) } } catch (e: IOException) { stored } catch (e: IllegalArgumentException) { stored }
    }

    private fun decode(s: String) = s.split(';').takeIf { it.size == 2 }?.let { (n, l) -> n.toIntOrNull()?.let { Marks(it, l.split(',').filter { x -> x.isNotEmpty() }.toSet()) } }

    /** Неполный список хуже никакого: ошибка на любой странице отменяет всё. */
    private suspend fun load(mal: Int): Marks {
        var page = 1; var count = 0; val extra = LinkedHashSet<String>()
        while (page <= 30) {
            val o = http.newCall(Request.Builder().url("$base/v1/anime/$mal/episodes?page=$page").build()).execute().use { r ->
                if (r.code == 404) return Marks(0, emptySet()); if (!r.isSuccessful) throw HttpError(r.code)
                Json.parseToJsonElement(r.body!!.string()).jsonObject
            }
            o["data"].arr.mapNotNull { it.obj }.forEach { e -> val n = e["mal_id"].int; count = maxOf(count, n); if (e["filler"].str == "true" || e["recap"].str == "true") extra += "$n" }
            if (o["pagination"].obj?.get("has_next_page").str != "true") break
            page++; delay(350)
        }
        return Marks(count, extra)
    }
}
