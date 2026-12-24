package ru.feskolech.yanimetv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.data.*

/** Горизонтальная лента: выбранная карточка держится у левого края, при возврате стрелкой фокус помнит место. */
@Composable
fun <X : Any> Strip(items: List<X>, pad: Dp, gap: Dp, start: Int = 0, near: (Int) -> Unit = {}, state: LazyListState = rememberLazyListState(maxOf(0, start)), end: Dp = 40.dp, bleed: Boolean = LocalLook.current.manga, item: @Composable (Int, X, Modifier, () -> Unit) -> Unit) {
    val g = rememberGroup(); val sc = rememberCoroutineScope()
    // Сбоку меню: лента начинается у его края, иначе уехавшие карточки видны под подписями
    val edge = if (bleed) 0.dp else maxOf(0.dp, pad - 4.dp)
    NoAutoScroll {
        LazyRow(Modifier.padding(start = edge).fillMaxWidth().group(g, start), state, PaddingValues(start = pad - edge, end = end), horizontalArrangement = Arrangement.spacedBy(gap)) {
            itemsIndexed(items) { i, x -> item(i, x, Modifier.groupItem(g, i)) { near(i); sc.launch { state.animateScrollToItem(i) } } }
        }
    }
}

class HomeRow(val key: String, val title: String, val paged: Paged<Tile>?, val live: Boolean = false)

class HomeModel(ui: Ui) {
    private val api = ui.api; private val scope = ui.scope
    private val feed = scope.asyncFeed(api)
    val schedule = Load(scope) { api.schedule() }
    val rows = mutableStateListOf<HomeRow>()
    var hero by mutableStateOf<Tile?>(null)

    private fun paged(f: suspend (Int) -> List<Anime>) = Paged<Tile>(scope, { it.anime.id }) { o -> f(o).map { Tile(it) } }
    private fun once(f: suspend () -> List<Tile>) = Paged<Tile>(scope, { it.anime.id }) { o -> if (o == 0) f() else emptyList() }
    private fun q(vararg p: Pair<String, String>) = paged { api.list(p.toList(), it) }
    init {
        rows += HomeRow("new", "Новые эпизоды", once { feed.get().fresh })
        rows += HomeRow("cont", "Продолжить просмотр", null, true)
        rows += HomeRow("today", "Выходит сегодня", null, true)
        // Советуем по жанрам избранного и истории, а если их нет, то просто хорошее
        val d = ui.store.now; val liked = (d.fav.flatMap { it.genres } + d.progress.values.flatMap { it.anime.genres }).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).map { it.key }
        val known = (d.fav.map { it.id } + d.progress.keys).toSet()
        rows += HomeRow("rec", "Рекомендуем", paged { o ->
            val ids = if (liked.isEmpty()) emptyList() else runCatching { api.genres() }.getOrDefault(emptyList()).filter { it.title in liked }.map { it.id }
            if (ids.isNotEmpty()) api.list(ids.map { "genres" to "$it" } + listOf("min_rating" to "7.5", "min_rating_counters" to "300", "status" to "ongoing", "status" to "released", "sort" to "rating", "sort_forward" to "false"), o).ifEmpty { if (o == 0) api.list(listOf("sort" to "top"), o) else emptyList() }.sortedBy { it.id in known }
            else api.list(listOf("min_rating" to "8", "min_rating_counters" to "300", "sort" to "random"), o)
        })
        rows += HomeRow("season", "Сейчас в сезоне", once { feed.get().season.map { Tile(it) } })
        rows += HomeRow("movies", "Полнометражные", q("types" to "movie", "sort" to "top", "status" to "released"))
        rows += HomeRow("top", "Лучшее по оценкам", q("min_rating_counters" to "500", "sort" to "rating", "sort_forward" to "false"))
        scope.launch {
            val g = runCatching { api.genres() }.getOrDefault(emptyList()); val first = listOf("Комедия", "Фэнтези", "Романтика", "Экшен", "Драма", "Детектив", "Повседневность", "Фантастика", "Приключения", "Мистика", "Спорт", "Исэкай")
            (first.mapNotNull { n -> g.find { it.title == n } } + g.filter { it.title !in first }).forEach { x -> rows += HomeRow("g${x.id}", x.title, q("genres" to "${x.id}", "sort" to "top", "status" to "ongoing", "status" to "released")) }
        }
    }
}
private class Shared<T>(private val scope: kotlinx.coroutines.CoroutineScope, private val f: suspend () -> T) { private var d: kotlinx.coroutines.Deferred<Result<T>>? = null
    suspend fun get(): T { val x = d ?: scope.async0(f).also { d = it }; return x.await().onFailure { d = null }.getOrThrow() } }
private fun <T> kotlinx.coroutines.CoroutineScope.async0(f: suspend () -> T) = kotlinx.coroutines.CompletableDeferred<Result<T>>().also { c -> launch { c.complete(runCatching { f() }) } }
private fun kotlinx.coroutines.CoroutineScope.asyncFeed(api: Api) = Shared(this) { api.feed() }

@Composable
fun contTiles(d: UserData): List<Tile> = remember(d.progress) {
    d.progress.values.filter { !it.hidden }.sortedByDescending { it.at }.map { p -> val left = (p.dur - p.pos) / 60000; Tile(p.anime, p.ep, (if (p.anime.isMovie) "" else "Серия ${p.ep}") + (if (p.pos > 0) (if (p.anime.isMovie) "" else ", ") + "осталось $left мин" else ""), if (p.anime.isMovie) "" else p.ep, p.part) }
}

@Composable
fun HomeScreen(ui: Ui) {
    val page = LocalPage.current; val m = page.keep("home") { HomeModel(ui) }; val d by ui.store.data.collectAsState(); val l = LocalLook.current
    val cont = contTiles(d); val today = remember(m.schedule.value) { m.schedule.value?.let { week(it)[0].items.map { x -> Tile(x.anime, "${x.ep}", "Серия ${x.ep} · " + if (x.out) "уже вышла" else "выйдет в ${x.time}", x.time) } }.orEmpty() }
    val rows = m.rows.filter { r -> when (r.key) { "cont" -> cont.isNotEmpty(); "today" -> today.isNotEmpty(); else -> !(r.paged!!.end && r.paged.items.isEmpty()) } }
    val state = rememberLazyListState(); val sc = rememberCoroutineScope()
    fun tiles(r: HomeRow) = when (r.key) { "cont" -> cont; "today" -> today; else -> r.paged!!.items }

    Box(Modifier.fillMaxSize()) {
        if (!l.manga) Hero(ui, m.hero)
        NoAutoScroll {
            LazyColumn(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 212.dp).clipToBounds(), state, contentPadding = PaddingValues(top = if (l.manga) 8.dp else 0.dp, bottom = 400.dp)) {
                itemsIndexed(rows, key = { _, r -> r.key }) { ri, r ->
                    LaunchedEffect(r.key) { r.paged?.near(0) }
                    val list = tiles(r); var inside by remember { mutableStateOf(false) }
                    val alpha by animateFloatAsState(if (inside || l.manga) 1f else .55f, tween(200), label = "row")
                    Column(Modifier.height(if (l.manga) 198.dp else 180.dp).graphicsLayer { this.alpha = alpha }.onFocusIn { inside = it }) {
                        H2(r.title, Modifier.padding(start = padStart(), top = 4.dp, bottom = if (l.manga) 7.dp else 6.dp))
                        if (list.isEmpty()) Box(Modifier.padding(start = padStart(), top = 40.dp)) { if (r.paged?.error == true) Btn("Повторить загрузку", { r.paged.more() }, key = "retry:${r.key}", small = true) else Dots() }
                        else Strip(list, padStart() - if (l.manga) 0.dp else 4.dp, if (l.manga) 0.dp else 7.dp, near = { r.paged?.near(it) }) { i, t, mod, onFocus ->
                            HomeCard(ui, r.key, i, t, mod) { onFocus(); if (m.hero?.anime?.id != t.anime.id || m.hero?.note != t.note) m.hero = t; sc.launch { state.animateScrollToItem(ri) } }
                        }
                    }
                }
            }
        }
        if (rows.isEmpty()) Dots(Modifier.align(Alignment.Center))
    }
}

fun Modifier.onFocusIn(f: (Boolean) -> Unit): Modifier = onFocusChanged { f(it.hasFocus) }

/** Описание выбранного тайтла. Кадр для фона догружается, когда фокус задержался на карточке. */
@Composable
private fun Hero(ui: Ui, t: Tile?) {
    val l = LocalLook.current; val a = t?.anime ?: return
    val tint = rememberTint(a.poster)
    LaunchedEffect(a.id, Tint.known[a.poster]) { delay(120); Tint.known[a.poster]?.let { Tint.color = it } }
    LaunchedEffect(a.id) {
        delay(160); ui.backdrop = a to ui.api.cached(a.id)?.cover
        if (ui.api.cached(a.id) == null) { delay(320); runCatching { ui.api.details(a.id) }.getOrNull()?.cover?.let { ui.backdrop = a to it } }
    }
    Column(Modifier.padding(start = padStart(), top = 28.dp).width(440.dp)) {
        T(a.title, 27.sp, w = FontWeight.Bold, head = true, lines = 2, line = 1.08f)
        Row(Modifier.padding(top = 9.dp, bottom = 7.dp), Arrangement.spacedBy(10.dp)) {
            if (a.rating > 0) T("★ %.1f".format(a.rating), 12.sp, color = l.acc, w = FontWeight.SemiBold); if (a.meta().isNotEmpty()) T(a.meta(), 12.sp, color = l.mut, lines = 1); if (t.note.isNotEmpty()) T(t.note, 12.sp, w = FontWeight.SemiBold, lines = 1)
        }
        T(a.desc.replace('\n', ' '), 12.sp, Modifier.width(400.dp), l.mut, lines = 3, line = 1.42f)
    }
}

private val PANEL_W = listOf(236, 150, 184, 150, 262, 166)

@Composable
private fun HomeCard(ui: Ui, row: String, i: Int, t: Tile, mod: Modifier, onFocus: () -> Unit) {
    val l = LocalLook.current; val a = t.anime
    val click = { if (row == "cont") ui.play(a.id) else ui.open(a) }; val long = { quickMenu(ui, a) }
    if (l.manga) {
        val w = PANEL_W[(i + row.length) % PANEL_W.size]; val kind = when { i == 0 -> 0; i % 2 == 1 -> 1; else -> 2 }
        // Кадр крупнее и живее постера, но он есть только у загруженных тайтлов: подгружаем для выбранного
        var shot by remember(a.id) { mutableStateOf(ui.api.cached(a.id)?.let { it.shot(t.ep) ?: it.cover }) }; var on0 by remember { mutableStateOf(false) }
        if (on0 && shot == null) LaunchedEffect(Unit) { delay(400); shot = runCatching { ui.api.details(a.id) }.getOrNull()?.let { it.shot(t.ep) ?: it.cover } }
        Tap(click, mod.zIndex(if (on0) 1f else 0f).padding(vertical = 5.dp), "$row:$i", long, onFocus) { on ->
            on0 = on; val s by animateFloatAsState(if (on) 1.05f else 1f, tween(130), label = "pn")
            Box(Modifier.graphicsLayer { scaleX = s; scaleY = s }.width((w - 9).dp)) {
                Panel(on, kind, Modifier.requiredWidth(w.dp).height(148.dp)) { Img(shot ?: a.poster, Modifier.fillMaxSize(), a.poster, top = shot == null); if (t.progress > 0) Bar(t.progress, Modifier.align(Alignment.BottomStart), 5.dp) }
                if (t.badge.isNotEmpty()) Outlined(t.badge, if (t.badge.length > 3) 22.sp else 40.sp, if (on) (if (l.theme == "night") Color(0xFFFFD21F) else l.bg) else Color.White, Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 5.dp))
                Caption(a.title, t.note.ifEmpty { a.meta() }, on, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 26.dp, bottom = 12.dp))
            }
        }
    } else Tap(click, mod, "$row:$i", long, onFocus) { on ->
        val shape = RoundedCornerShape(6.dp)
        Box(Modifier.then(if (on) Modifier.border(2.dp, l.foc, RoundedCornerShape(9.dp)) else Modifier).padding(4.dp).size(if (on) 230.dp else 90.dp, 135.dp).clip(shape).background(l.pan)) {
            Img(a.poster, Modifier.fillMaxSize(), top = true)
            if (on) {
                var shot by remember(a.id) { mutableStateOf(ui.api.cached(a.id)?.shot(t.ep)) }
                LaunchedEffect(a.id) { if (shot == null) { delay(420); shot = runCatching { ui.api.details(a.id) }.getOrNull()?.let { d -> d.shot(t.ep) ?: d.shots.getOrNull(1)?.second } } }
                shot?.let { Img(it, Modifier.fillMaxSize(), a.poster) }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().drawBehind { drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000)))) }.padding(start = 10.dp, end = 10.dp, top = 28.dp, bottom = 9.dp)) { T(a.title, 12.sp, color = Color.White, w = FontWeight.SemiBold, lines = 2, line = 1.2f) }
            }
            if (t.badge.isNotEmpty()) T(t.badge, 10.5.sp, Modifier.padding(5.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp), Color.White, FontWeight.Bold, 1, line = 1.2f)
            if (t.progress > 0) Bar(t.progress, Modifier.align(Alignment.BottomStart))
        }
    }
}
