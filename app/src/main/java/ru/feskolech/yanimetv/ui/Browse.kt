package ru.feskolech.yanimetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.data.*

val KINDS = listOf("all" to "Всё", "tv" to "Сериалы", "movie" to "Фильмы", "ova" to "OVA и спешлы")
private val YEARS = listOf("any" to "Любые годы", "y26" to "2026 и новее", "y20" to "2020–2025", "y10" to "2010–2019", "y00" to "До 2010")
private val STATUS = listOf("any" to "Любой статус", "ongoing" to "Выходит", "released" to "Вышло целиком")
private val LEN = listOf("any" to "Любая длина", "s" to "До 13 серий", "m" to "14–26", "l" to "Больше 26")
private val RATE = listOf(0 to "Любая оценка", 7 to "От 7", 8 to "От 8", 9 to "От 9")
private val SORT = listOf("top" to "По популярности", "rating" to "По оценке", "year" to "Сначала новые", "title" to "По алфавиту")

private class Preset(val name: String, val filter: (Map<String, Int>) -> Filter)
private val PRESETS = listOf(
    Preset("Сейчас выходит") { Filter(status = "ongoing") }, Preset("На пару вечеров") { Filter("tv", status = "released", len = "s") }, Preset("Кино на вечер") { Filter("movie", sort = "rating") },
    Preset("Оценка 9+") { Filter(rate = 9, sort = "rating") }, Preset("Посмеяться") { g -> Filter(inc = listOfNotNull(g["Комедия"])) }, Preset("Новинки") { Filter(year = "y26") },
    Preset("Надолго") { Filter(len = "l") }, Preset("Романтика без драмы") { g -> Filter(inc = listOfNotNull(g["Романтика"]), exc = listOfNotNull(g["Драма"])) }, Preset("Классика") { Filter(year = "y00") },
)

private class CatalogModel(val ui: Ui) {
    var filter by mutableStateOf(Filter()); private set
    var list by mutableStateOf(make(Filter())); private set
    val genres = Load(ui.scope) { ui.api.genres() }
    private fun make(f: Filter) = Paged<Anime>(ui.scope, { it.id }) { ui.api.catalog(f, it) }.also { it.more() }
    fun set(f: Filter) { if (f != filter) { filter = f; list = make(f) } }
    fun describe(f: Filter = filter): String { val g = genres.value.orEmpty().associate { it.id to it.title }
        return (listOf(if (f.kind != "all") KINDS.first { it.first == f.kind }.second else null) + f.inc.map { g[it] } + f.exc.map { "без: ${g[it]}" } + listOf(if (f.year != "any") YEARS.first { it.first == f.year }.second else null, if (f.status != "any") STATUS.first { it.first == f.status }.second else null, if (f.len != "any") LEN.first { it.first == f.len }.second else null, if (f.rate > 0) "оценка от ${f.rate}" else null)).filterNotNull().joinToString() }
}

/** Общая сетка постеров с шапкой. */
@Composable
fun PosterGrid(list: List<Anime>, ui: Ui, near: (Int) -> Unit = {}, header: LazyGridScope.() -> Unit, sub: (Anime) -> String = { it.meta() }, footer: LazyGridScope.() -> Unit = {}) {
    val l = LocalLook.current
    KeepInView(.2f) {
        LazyVerticalGrid(GridCells.Adaptive(106.dp), Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 0.dp), rememberLazyGridState(), PaddingValues(start = padStart() - 4.dp, end = 26.dp, top = if (l.manga) 14.dp else 28.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(if (l.manga) 16.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(if (l.manga) 14.dp else 8.dp)) {
            header()
            itemsIndexed(list, key = { _, a -> a.id }) { i, a -> Cell(a, sub(a), { ui.open(a) }, Modifier, "c:${a.id}", onLong = { quickMenu(ui, a) }, onFocus = { near(i); Tint.known[a.poster]?.let { Tint.color = it } }); if (i % 3 == 0) rememberTint(a.poster) }
            footer()
        }
    }
}
private fun LazyGridScope.full(key: Any, c: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { c() }

@Composable
fun CatalogScreen(ui: Ui) {
    val m = LocalPage.current.keep("catalog") { CatalogModel(ui) }; val u by ui.store.data.collectAsState(); val l = LocalLook.current; val f = m.filter; val p = m.list
    val gmap = m.genres.value.orEmpty().associate { it.title to it.id }
    PosterGrid(p.items, ui, p::near, header = {
        full("head") { Row(Modifier.padding(start = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { H1("Каталог", Modifier.padding(end = 14.dp)); KINDS.forEach { (k, n) -> Btn(n, { m.set(f.copy(kind = k)) }, sel = f.kind == k, small = true, key = "kind:$k") } } }
        full("presets") {
            val chips: List<Triple<String, Filter?, () -> Unit>> = u.filters.map { Triple(it.name, it.filter as Filter?) { m.set(it.filter) } } + PRESETS.map { x -> val pf = x.filter(gmap); Triple(x.name, pf as Filter?) { m.set(if (f == pf) Filter() else pf) } }
            Strip(chips, 4.dp, 8.dp, end = 60.dp) { i, c, mod, foc ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (i == 0) { Btn("Настроить" + if (f.extras > 0) " · ${f.extras}" else "", { ui.show("kind:${f.kind}") { FilterPanel(ui, m) } }, icon = Ic.Gear, sel = f.extras > 0, small = true, key = "filters", onFocus = foc)
                        Btn("Мне повезёт", { ui.scope.launch { runCatching { ui.api.list(f.params().filter { it.first != "sort" && it.first != "sort_forward" } + ("sort" to "random"), 0, 1) }.getOrNull()?.firstOrNull()?.let { ui.open(it) } ?: ui.say("Ничего не нашлось") } }, icon = Ic.Dice, small = true, key = "lucky") }
                    Btn(c.first, c.third, mod, sel = f == c.second, small = true, icon = if (i < u.filters.size) Ic.HeartOn else null, key = "p:${c.first}", onFocus = foc)
                }
            }
        }
        full("sum") { T(listOf(m.describe(), SORT.first { it.first == f.sort }.second.lowercase()).filter { it.isNotEmpty() }.joinToString(" · ").replaceFirstChar { it.uppercase() }, 11.5.sp, Modifier.padding(start = 4.dp), l.mut, lines = 1) }
    }, footer = {
        if (p.error) full("err") { Message(ERR) { p.more() } } else if (p.end && p.items.isEmpty()) full("none") { Column(Modifier.padding(20.dp), Arrangement.spacedBy(14.dp)) { T("Под такой набор ничего не подошло.", 14.sp); Btn("Сбросить фильтры", { m.set(Filter(f.kind)) }, key = "reset") } } else if (p.loading) full("load") { Dots(Modifier.padding(20.dp)) }
    })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.FilterPanel(ui: Ui, m: CatalogModel) {
    val l = LocalLook.current; val f = m.filter
    @Composable fun <X> group(title: String, opts: List<Pair<X, String>>, cur: X, id: String, set: (X) -> Unit) { T(title, 11.sp, Modifier.padding(top = 9.dp, bottom = 5.dp), l.mut); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { opts.forEach { (k, n) -> Btn(n, { set(k) }, sel = k == cur, small = true, key = "$id:$k") } } }
    Column(Modifier.align(Alignment.CenterEnd).width(460.dp).fillMaxHeight().background(l.sheet).then(if (l.manga) Modifier.border(3.dp, l.ink) else Modifier).padding(horizontal = 24.dp, vertical = 20.dp)) {
        T("Свой фильтр", 20.sp, w = FontWeight.Bold, head = true)
        KeepInView(.18f) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(4.dp)) {
            group("Что ищем", KINDS, f.kind, "kind") { m.set(f.copy(kind = it)) }; group("Статус", STATUS, f.status, "st") { m.set(f.copy(status = it)) }; group("Годы", YEARS, f.year, "y") { m.set(f.copy(year = it)) }
            group("Длина", LEN, f.len, "len") { m.set(f.copy(len = it)) }; group("Оценка", RATE, f.rate, "r") { m.set(f.copy(rate = it)) }; group("Порядок", SORT, f.sort, "s") { m.set(f.copy(sort = it)) }
            T("Жанры. ОК добавляет, ещё раз ОК исключает", 11.sp, Modifier.padding(top = 9.dp, bottom = 5.dp), l.mut)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { m.genres.value.orEmpty().forEach { g ->
                val inc = g.id in f.inc; val exc = g.id in f.exc
                Btn(g.title, { m.set(when { inc -> f.copy(inc = f.inc - g.id, exc = f.exc + g.id); exc -> f.copy(exc = f.exc - g.id); else -> f.copy(inc = f.inc + g.id) }) }, sel = inc, off = exc, small = true, icon = if (inc) Ic.Check else if (exc) Ic.X else null, key = "g:${g.id}")
            } }
        } }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            Btn("Показать", { ui.hide() }, main = true, key = "ok")
            Btn("Сохранить", { val n = cut(m.describe().ifEmpty { "Все тайтлы" }, 28); ui.store.update { d -> d.copy(filters = (listOf(SavedFilter(n, f)) + d.filters.filter { it.filter != f }).take(6)) }; ui.hide(); ui.say("Фильтр сохранён, он первый в ряду") }, key = "save")
            Btn("Сбросить", { m.set(Filter()) }, key = "drop")
        }
    }
}

@Composable
fun FavScreen(ui: Ui) {
    val u by ui.store.data.collectAsState(); val l = LocalLook.current; val list = remember(u.fav) { u.fav.sortedBy { if (it.status == "ongoing") 0 else 1 } }; val on = list.count { it.status == "ongoing" }
    if (list.isEmpty()) Column(Modifier.padding(start = padStart(), top = padTop()), Arrangement.spacedBy(16.dp)) { H1("Избранное"); T("Здесь появятся тайтлы, у которых вы нажмёте «В избранное».", 14.sp); Btn("Открыть каталог", { ui.tab("catalog") }, main = true) }
    else PosterGrid(list, ui, header = { full("head") { Column(Modifier.padding(start = 4.dp)) { H1("Избранное"); T("${list.size} ${plural(list.size, "тайтл", "тайтла", "тайтлов")}" + if (on > 0) " · сейчас выходят: $on, они первые" else "", 11.5.sp, Modifier.padding(top = 4.dp), l.mut) } } })
}

/** Короче API не ищет. */
private const val MIN_QUERY = 3

private class SearchModel(val ui: Ui) {
    var q by mutableStateOf(""); var found by mutableStateOf<List<Anime>?>(null); var busy by mutableStateOf(false); var error by mutableStateOf(false); private var job: Job? = null
    val ideas = Load(ui.scope) { ui.api.list(listOf("sort" to "top", "status" to "ongoing"), 0, 18) }
    fun type(s: String) { q = s; job?.cancel(); if (s.trim().length < MIN_QUERY) { found = null; busy = false; error = false; return }; busy = true; error = false
        job = ui.scope.launch { delay(380); val r = runCatching { try { ui.api.search(s.trim()) } catch (e: HttpError) { if (e.code == 400) emptyList() else throw e } }; if (q == s) { error = r.isFailure; found = r.getOrNull(); busy = false } } }
}

@Composable
fun SearchScreen(ui: Ui) {
    val m = LocalPage.current.keep("search") { SearchModel(ui) }; val l = LocalLook.current; var lat by remember { mutableStateOf(false) }
    val keys = (if (lat) "abcdefghijklmnopqrstuvwxyz" else "абвгдеёжзийклмнопрстуфхцчшщъыьэюя") + "0123456789"
    Row(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 0.dp)) {
        Column(Modifier.padding(start = padStart(), top = if (l.manga) 14.dp else 28.dp).width(300.dp)) {
            H1("Поиск")
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) { T(m.q.ifEmpty { "Название тайтла" }, if (m.q.isEmpty()) 14.sp else 18.sp, color = if (m.q.isEmpty()) l.mut else l.fg, lines = 1) }
            Box(Modifier.fillMaxWidth().height(2.dp).background(l.acc)); Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                keys.toList().chunked(8).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { r.forEach { c -> Key("$c", 33) { m.type(m.q + c) } } } }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { Key("пробел", 90) { m.type(m.q + " ") }; Key("стереть", 90) { m.type(m.q.dropLast(1)) }; Key(if (lat) "АБВ" else "ABC", 48) { lat = !lat } }
            }
        }
        val few = m.q.trim().length < MIN_QUERY; val list = if (few) m.ideas.value.orEmpty() else m.found.orEmpty()
        KeepInView(.12f) { LazyVerticalGrid(GridCells.Adaptive(98.dp), Modifier.weight(1f).fillMaxHeight().padding(start = 22.dp), contentPadding = PaddingValues(top = if (l.manga) 16.dp else 32.dp, end = 26.dp, bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(if (l.manga) 12.dp else 6.dp)) {
            full("sum") { if (m.error) Message(ERR) { m.type(m.q) } else T(if (m.q.isBlank()) "Сейчас популярно" else if (few) "Введите хотя бы $MIN_QUERY буквы" else if (m.busy) "Ищем…" else if (list.isEmpty()) "Ничего не нашлось. Попробуйте короче или на другом языке" else "Нашлось: ${list.size}", 11.5.sp, Modifier.padding(start = 4.dp), l.mut) }
            itemsIndexed(list, key = { _, a -> a.id }) { _, a -> Cell(a, a.meta(), { ui.open(a) }, Modifier, "s:${a.id}", onLong = { quickMenu(ui, a) }) }
        } }
    }
}

@Composable
private fun Key(s: String, w: Int, onClick: () -> Unit) { val l = LocalLook.current
    Tap(onClick, key = "key:$s") { on -> Box(Modifier.size(w.dp, 32.dp).background(if (on) l.foc else l.pan, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.dp, l.ink) else Modifier), Alignment.Center) { T(s, if (s.length > 1) 11.sp else 14.sp, color = if (on) l.onFoc else l.fg, w = FontWeight.SemiBold) } }
}
