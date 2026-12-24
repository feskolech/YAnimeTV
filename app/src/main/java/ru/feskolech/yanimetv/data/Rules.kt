package ru.feskolech.yanimetv.data

import java.util.Calendar

/** Чистые правила просмотра и дат: без Android, проверяются тестами. */

const val DONE = 0.93f

/** Что записать в историю: досмотренная серия переводит на следующую, последняя остаётся досмотренной. */
fun nextProgress(old: Progress?, anime: Anime, eps: List<String>, ep: String, pos: Long, dur: Long, at: Long): Progress {
    val seen = (old?.seen.orEmpty()); val done = dur > 0 && pos >= dur * DONE
    if (!done) return Progress(anime, ep, pos, dur, at, seen)
    val all = (seen + ep).distinct(); val next = eps.getOrNull(eps.indexOf(ep) + 1)
    return if (next != null) Progress(anime, next, 0, 0, at, all) else Progress(anime, ep, dur, dur, at, all, hidden = true)
}

/** Озвучки серии: сначала с большим числом просмотров, в конце те, что есть лишь во встроенном плеере; только те, что приложение умеет играть. */
fun voices(videos: List<Video>, ep: String): List<Video> = videos.filter { it.ep == ep && it.supported() }.groupBy { it.dub }
    .map { (_, v) -> v.minBy { x -> PLAYERS.indexOfFirst { x.player.contains(it, true) } } to v.sumOf { it.views } }.sortedWith(compareBy({ it.first.isEmbed() }, { -it.second })).map { it.first }

fun pickVoice(list: List<Video>, remembered: String?, prefer: String): Video? = list.firstOrNull { it.dub == remembered }
    ?: list.firstOrNull { prefer == "dub" && it.kind == DubKind.Dub || prefer == "sub" && it.kind == DubKind.Sub } ?: list.firstOrNull()

/** Эндинг считаем настоящим, только если он во второй половине: в базе встречаются мусорные метки. */
fun hasEnding(v: Video, durSec: Int) = v.ending?.let { durSec > 0 && it.start > durSec / 2 && it.start < durSec - 10 } == true
fun endingOf(v: Video, durSec: Int): Skip = v.ending?.takeIf { durSec > 0 && it.start > durSec / 2 && it.start < durSec - 10 }?.let { Skip(it.start, minOf(it.end, durSec)) } ?: Skip(maxOf(0, durSec - 10), durSec)

val DAYS = listOf("Воскресенье", "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота")
val DAYS_SHORT = listOf("Вс", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")
val MONTHS = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
val SEASONS = listOf("", "Зима", "Весна", "Лето", "Осень")

data class Airing(val anime: Anime, val time: String, val ep: Int, val out: Boolean, val minutes: Int)
data class Day(val name: String, val short: String, val date: String, val num: Int, val today: Boolean, val items: List<Airing>)

/** Неделя вперёд. Сегодняшние серии, которые уже вышли, API переносит в prev_date, поэтому смотрим обе даты. */
fun week(all: List<Anime>, nowMs: Long = System.currentTimeMillis()): List<Day> = (0..6).map { k ->
    val c = Calendar.getInstance().apply { timeInMillis = nowMs; add(Calendar.DAY_OF_YEAR, k) }
    fun same(sec: Long) = sec > 0 && Calendar.getInstance().run { timeInMillis = sec * 1000; get(Calendar.YEAR) == c.get(Calendar.YEAR) && get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR) }
    fun air(a: Anime, sec: Long, ep: Int) = Calendar.getInstance().run { timeInMillis = sec * 1000; val h = get(Calendar.HOUR_OF_DAY); val m = get(Calendar.MINUTE); Airing(a, "%02d:%02d".format(h, m), ep, sec * 1000 <= nowMs, h * 60 + m) }
    val items = all.mapNotNull { a -> when { same(a.nextAt) -> air(a, a.nextAt, a.aired + 1); k == 0 && same(a.prevAt) -> air(a, a.prevAt, a.aired); else -> null } }.sortedBy { it.minutes }
    val d = c.get(Calendar.DAY_OF_WEEK) - 1
    Day(DAYS[d], DAYS_SHORT[d], "${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]}", c.get(Calendar.DAY_OF_MONTH), k == 0, items)
}

fun whenOut(a: Anime, year: Int, quarter: Int): String = if (a.year < year || a.year == year && (a.season == 0 || a.season <= quarter)) "Скоро" else listOf(SEASONS.getOrElse(a.season) { "" }, "${a.year}").filter { it.isNotEmpty() }.joinToString(" ")

fun plural(n: Int, one: String, few: String, many: String) = when { n % 100 in 11..19 -> many; n % 10 == 1 -> one; n % 10 in 2..4 -> few; else -> many }
fun Anime.meta(): String = listOf(if (year > 0) "$year" else "", if (isMovie) "Фильм" else typeName, when { isMovie || aired == 0 -> ""; status == "ongoing" -> "$aired из ${if (count > 0) count else "?"}"; else -> "$aired ${plural(aired, "серия", "серии", "серий")}" }).filter { it.isNotEmpty() }.joinToString(" · ")
fun clock(ms: Long): String { val s = maxOf(0, ms / 1000); val h = s / 3600; return if (h > 0) "%d:%02d:%02d".format(h, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
fun cut(s: String, n: Int) = if (s.length <= n) s else s.take(n).substringBeforeLast(' ').trimEnd(',', '.', ';', ':', '—', '-', ' ') + "…"

/* ---------- объединение с аккаунтом ---------- */

/** Просмотр серии на любом устройстве; время в секундах. */
data class Watched(val anime: Anime, val ep: String, val sec: Int, val dur: Int, val at: Long) {
    /** Хвост серии на сервер не уходит, поэтому конец считаем чуть раньше. */
    val done get() = dur > 0 && sec >= minOf(dur * DONE, dur - 12f)
}

/** Список с сервера плюс то, что ещё не отправлено. Подробности тайтла берём местные: на сервере их меньше. */
fun mergeFav(local: List<Anime>, server: List<Anime>, ops: Map<Int, Boolean>): List<Anime> {
    val mine = local.associateBy { it.id }; val have = server.map { it.id }.toSet()
    return local.filter { it.id !in have && ops[it.id] == true } + server.filter { ops[it.id] != false }.map { s -> mine[s.id]?.copy(status = s.status.ifEmpty { mine.getValue(s.id).status }) ?: s }
}

/** Чужой просмотр заменяет местный, только если он новее и сообщает что-то новое. Досмотренные серии складываются. */
fun mergeHistory(local: Map<Int, Progress>, remote: List<Watched>): Map<Int, Progress> = local + remote.filter { it.sec >= 30 && it.ep.isNotEmpty() && it.anime.id > 0 }.groupBy { it.anime.id }.map { (id, all) ->
    val old = local[id]; val last = all.maxBy { it.at }; val seen = (old?.seen.orEmpty() + all.filter { it.done }.sortedBy { it.at }.map { it.ep }).distinct()
    val known = old != null && (last.at * 1000 <= old.at || last.done && last.ep in old.seen || last.ep == old.ep && kotlin.math.abs(last.sec * 1000L - old.pos) < 15_000)
    // Досмотренную серию прячем, пока не знаем, есть ли следующая
    id to if (known) old!!.copy(seen = seen) else (last.dur * 1000L).let { dur -> Progress(old?.anime ?: last.anime, last.ep, if (last.done) dur else last.sec * 1000L, dur, last.at * 1000, seen, hidden = last.done) }
}

/** Серия досмотрена, а следующая уже вышла: ставим её. */
fun advance(p: Progress, eps: List<String>, show: Boolean): Progress = if (p.part < DONE) p else eps.getOrNull(eps.indexOf(p.ep).takeIf { it >= 0 }?.plus(1) ?: -1)?.let { p.copy(ep = it, pos = 0, dur = 0, hidden = p.hidden && !show) } ?: p

/* ---------- новое и главный экран ---------- */

private const val TWO_WEEKS = 14 * 24 * 3600L
/** Что вышло у избранных тайтлов за две недели и ещё не просмотрено. Время в секундах. */
fun freshFav(fav: List<Anime>, sched: List<Anime>, seen: Map<Int, Progress>, now: Long): List<Anime> {
    val ids = fav.map { it.id }.toSet()
    return sched.filter { a -> val p = seen[a.id]; a.id in ids && a.aired > 0 && a.prevAt in now - TWO_WEEKS..now && !(p != null && ("${a.aired}" in p.seen || p.ep == "${a.aired}" && p.part >= DONE)) }.distinctBy { it.id }.sortedByDescending { it.prevAt }
}

/** Что отдать главному экрану телевизора: недосмотренное за два месяца. */
fun shelf(d: UserData, now: Long): List<Progress> = if (!d.settings.shelf) emptyList() else d.progress.values.filter { !it.hidden && now - it.at < 60 * 24 * 3600_000L }.sortedByDescending { it.at }.take(8)
