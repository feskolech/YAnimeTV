package ru.feskolech.yanimetv.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Тайтл в списках. Сериализуется, чтобы избранное и история открывались без сети. */
@Serializable
data class Anime(
    val id: Int,
    val title: String,
    val poster: String = "",
    val desc: String = "",
    val year: Int = 0,
    val season: Int = 0,
    val rating: Double = 0.0,
    val genres: List<String> = emptyList(),
    val status: String = "",
    val type: String = "",
    val typeName: String = "",
    val age: String = "",
    val aired: Int = 0,
    val count: Int = 0,
    val nextAt: Long = 0,
    val prevAt: Long = 0,
) {
    val isMovie get() = type == "movie"
    val isAnnounce get() = status == "announcement"
}

/** Карточка в ленте: тайтл и, если есть, серия с пояснением. */
data class Tile(val anime: Anime, val ep: String? = null, val note: String = "", val badge: String = "", val progress: Float = 0f)

data class Skip(val start: Int, val end: Int) { val valid get() = end > start }

data class Video(
    val id: Long, val ep: String, val dub: String, val kind: DubKind, val player: String, val iframe: String,
    val duration: Int, val opening: Skip?, val ending: Skip?, val views: Long,
)

enum class DubKind(val label: String) { Dub("Дубляж"), Voice("Озвучка"), Sub("Субтитры") }

data class Related(val anime: Anime, val relation: String)

data class Details(
    val anime: Anime, val videos: List<Video>, val related: List<Related>, val shots: List<Pair<String, String>>, val studios: List<String>, val mal: Int = 0,
) {
    /** Номера серий по порядку: «1», «2», «12.5». */
    val episodes: List<String> = videos.map { it.ep }.distinct().sortedWith(compareBy({ it.toDoubleOrNull() ?: Double.MAX_VALUE }, { it }))

    fun shot(ep: String?): String? = shots.firstOrNull { it.first == ep }?.second
    val cover: String? get() = shots.getOrNull(shots.size / 2)?.second
}

internal val JsonElement?.obj get() = this as? JsonObject
internal val JsonElement?.arr get() = this as? JsonArray ?: JsonArray(emptyList())
internal val JsonElement?.str get() = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
internal val JsonElement?.num get() = (this as? JsonPrimitive)?.doubleOrNull ?: 0.0
internal val JsonElement?.int get() = num.toInt()
internal val JsonElement?.long get() = (this as? JsonPrimitive)?.longOrNull ?: 0L

/** Тот же постер в полном размере: на большой фон обычный растягивается в кашу. */
val Anime.large get() = poster.replace("/posters/big/", "/posters/full/").replace(".webp", ".jpg")

fun fullUrl(u: String) = if (u.startsWith("//")) "https:$u" else u

private val TAGS = Regex("""\[/?[^\]]+]|<[^>]+>|\*\*""")
fun cleanText(s: String) = s.replace(TAGS, "").replace(Regex("\n{3,}"), "\n\n").trim()

fun JsonObject.toAnime(): Anime {
    val r = this["rating"]; val e = this["episodes"].obj; val p = this["poster"].obj
    return Anime(
        id = this["anime_id"].int, title = this["title"].str.trim(), poster = fullUrl((p?.get("big") ?: p?.get("medium")).str), desc = cleanText(this["description"].str),
        year = this["year"].int, season = this["season"].int, rating = if (r is JsonObject) r["average"].num else r.num,
        genres = this["genres"].arr.map { it.obj?.get("title").str }.filter { it.isNotEmpty() }, status = this["anime_status"].obj?.get("alias").str,
        type = this["type"].obj?.get("alias").str, typeName = this["type"].obj?.get("shortname").str, age = this["min_age"].obj?.get("title").str,
        aired = e?.get("aired").int, count = e?.get("count").int, nextAt = e?.get("next_date").long, prevAt = e?.get("prev_date").long,
    )
}

fun dubName(raw: String) = raw.replace(Regex("^(Озвучка|Дубляж)\\s+"), "").ifBlank { raw }
fun dubKind(raw: String) = when { raw.contains("убтитр") -> DubKind.Sub; raw.startsWith("Дубляж") || raw.contains("Дублирован") -> DubKind.Dub; else -> DubKind.Voice }

private fun JsonObject?.skip(k: String): Skip? = this?.get(k).obj?.let { Skip(it["time"].int, it["time"].int + it["length"].int) }?.takeIf { it.valid }

fun JsonObject.toVideo(): Video {
    val d = this["data"].obj; val dub = d?.get("dubbing").str; val s = this["skips"].obj
    return Video(this["video_id"].long, this["number"].str, dubName(dub), dubKind(dub), d?.get("player").str.removePrefix("Плеер "), fullUrl(this["iframe_url"].str),
        this["duration"].int, s.skip("opening"), s.skip("ending"), this["views"].long)
}

fun JsonObject.toDetails(): Details = Details(
    toAnime(), this["videos"].arr.mapNotNull { it.obj?.toVideo() }.filter { it.ep.isNotEmpty() && it.iframe.isNotEmpty() },
    this["viewing_order"].arr.mapNotNull { v -> v.obj?.let { Related(it.toAnime(), it["data"].obj?.get("text").str) } },
    this["random_screenshots"].arr.mapNotNull { s -> s.obj?.let { it["episode"].str to fullUrl(it["sizes"].obj?.get("full").str) } }.filter { it.second.isNotEmpty() },
    this["studios"].arr.map { it.obj?.get("title").str }, this["remote_ids"].obj?.get("myanimelist_id").int,
)
