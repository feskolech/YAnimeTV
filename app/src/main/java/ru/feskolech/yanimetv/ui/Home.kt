package ru.feskolech.yanimetv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.data.*
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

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
    init {
        // Онгоинги когда-нибудь кончаются, дальше лента продолжается недавно вышедшим целиком
        rows += HomeRow("new", "Новые эпизоды", Paged(scope, { it.anime.id }) { o -> val first = feed.get().fresh; if (o == 0 && first.isNotEmpty()) first else api.list(listOf("status" to "released", "sort" to "year", "sort_forward" to "false"), o - first.size).map { Tile(it) } })
        rows += HomeRow("cont", "Продолжить просмотр", null, true)
        rows += HomeRow("favnew", "Новое в избранном", null, true)
        rows += HomeRow("today", "Выходит сегодня", null, true)
        // Советуем по жанрам избранного и истории, а если их нет, то просто хорошее
        val d = ui.store.now; val liked = (d.fav.flatMap { it.genres } + d.progress.values.flatMap { it.anime.genres }).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).map { it.key }
        val known = (d.fav.map { it.id } + d.progress.keys).toSet()
        rows += HomeRow("rec", "Рекомендуем", paged { o ->
            val ids = if (liked.isEmpty()) emptyList() else runCatching { api.genres() }.getOrDefault(emptyList()).filter { it.title in liked }.map { it.id }
            if (ids.isNotEmpty()) api.list(ids.map { "genres" to "$it" } + listOf("min_rating" to "7.5", "min_rating_counters" to "300", "status" to "ongoing", "status" to "released", "sort" to "rating", "sort_forward" to "false"), o).ifEmpty { if (o == 0) api.list(listOf("sort" to "top"), o) else emptyList() }.sortedBy { it.id in known }
            else api.list(listOf("min_rating" to "8", "min_rating_counters" to "300", "sort" to "random"), o)
        })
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
    val favnew = remember(m.schedule.value, d.fav, d.progress) { val now = System.currentTimeMillis() / 1000; freshFav(d.fav, m.schedule.value.orEmpty(), d.progress, now).map { Tile(it, "${it.aired}", "Серия ${it.aired} · ${ago(it.prevAt, now)}", "${it.aired}") } }
    val rows = m.rows.filter { r -> when (r.key) { "cont" -> cont.isNotEmpty(); "favnew" -> favnew.isNotEmpty(); "today" -> today.isNotEmpty(); else -> !(r.paged!!.end && r.paged.items.isEmpty()) } }
    val state = rememberLazyListState(); val sc = rememberCoroutineScope()
    fun tiles(r: HomeRow) = when (r.key) { "cont" -> cont; "favnew" -> favnew; "today" -> today; else -> r.paged!!.items }

    Box(Modifier.fillMaxSize()) {
        if (!l.manga) Hero(ui, m.hero)
        NoAutoScroll {
            LazyColumn(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else HERO).clipToBounds(), state, contentPadding = PaddingValues(top = if (l.manga) 8.dp else 0.dp, bottom = if (l.manga) 94.dp else 400.dp)) {
                itemsIndexed(rows, key = { _, r -> r.key }) { ri, r ->
                    LaunchedEffect(r.key) { r.paged?.near(0) }
                    val list = tiles(r); var inside by remember { mutableStateOf(false) }
                    val alpha by animateFloatAsState(if (inside || l.manga) 1f else .55f, tween(200), label = "row")
                    Column(Modifier.height(if (l.manga) 198.dp else 180.dp).graphicsLayer { this.alpha = alpha }.onFocusIn { inside = it }) {
                        H2(r.title, Modifier.padding(start = padStart(), top = 4.dp, bottom = if (l.manga) 7.dp else 6.dp))
                        if (list.isEmpty()) Box(Modifier.padding(start = padStart(), top = 40.dp)) { if (r.paged?.error == true) Btn("Повторить загрузку", { r.paged.more() }, key = "retry:${r.key}", small = true) else Dots() }
                        else {
                            fun focused(t: Tile) { if (m.hero?.anime?.id != t.anime.id || m.hero?.note != t.note) m.hero = t; if (state.firstVisibleItemIndex != ri || state.firstVisibleItemScrollOffset != 0) sc.launch { state.animateScrollToItem(ri) } }
                            if (l.manga) Strip(list, padStart(), 0.dp, near = { r.paged?.near(it) }) { i, t, mod, onFocus -> MangaCard(ui, r.key, i, t, mod) { onFocus(); focused(t) } }
                            else Glide(list, inside, near = { r.paged?.near(it) }) { i, t, mod, open, onFocus -> KinoCard(ui, r.key, i, t, mod, open) { onFocus(); focused(t) } }
                        }
                    }
                }
            }
        }
        if (rows.isEmpty()) Dots(Modifier.align(Alignment.Center))
    }
}

fun Modifier.onFocusIn(f: (Boolean) -> Unit): Modifier = onFocusChanged { f(it.hasFocus) }

/** Кадр для красоты: с устройства сразу, а в сеть только если на карточке задержались и лимит запросов позволяет. */
private suspend fun Ui.peek(id: Int): Details? = api.saved(id) ?: run { delay(900); if (api.quota?.low == true) null else runCatching { api.details(id) }.getOrNull() }

/** Описание выбранного тайтла. Кадр для фона догружается, когда фокус задержался на карточке. */
@Composable
private fun Hero(ui: Ui, t: Tile?) {
    val l = LocalLook.current; val a = t?.anime ?: return
    val tint = rememberTint(a.poster)
    LaunchedEffect(a.id, Tint.known[a.poster]) { delay(120); Tint.known[a.poster]?.let { Tint.color = it } }
    LaunchedEffect(a.id) {
        delay(160); val d = ui.api.cached(a.id); ui.backdrop = a to d?.let { it.cover ?: a.large }
        // Одна картинка на тайтл: или кадр, или большой постер, если кадров нет. Смены одного на другое не бывает
        if (d == null) { val c = ui.peek(a.id)?.cover ?: a.large; ensureActive(); ui.backdrop = a to c }
    }
    // Прижато к ленте: свободное место остаётся сверху, а не между описанием и сериями
    Column(Modifier.padding(start = padStart()).width(440.dp).height(HERO - 12.dp), Arrangement.Bottom) {
        T(a.title, 27.sp, w = FontWeight.Bold, head = true, lines = 2, line = 1.08f)
        Row(Modifier.padding(top = 9.dp, bottom = 7.dp), Arrangement.spacedBy(10.dp)) {
            if (a.rating > 0) T("★ %.1f".format(a.rating), 12.sp, color = l.acc, w = FontWeight.SemiBold); if (a.meta().isNotEmpty()) T(a.meta(), 12.sp, color = l.mut, lines = 1); if (t.note.isNotEmpty()) T(t.note, 12.sp, w = FontWeight.SemiBold, lines = 1)
        }
        T(a.desc.replace('\n', ' '), 12.sp, Modifier.width(400.dp), l.mut, lines = 3, line = 1.42f)
    }
}

private val HERO = 212.dp
private val SMALL = 98.dp
private val BIG = 238.dp

/**
 * Лента «Кинозала»: выбранная карточка раскрывается в кадр. Ширина карточек и сдвиг ленты считаются из одного числа [pos],
 * поэтому соседняя сжимается ровно настолько, насколько растёт выбранная, и ряд не дёргается даже при зажатой стрелке.
 */
@Composable
private fun <X : Any> Glide(items: List<X>, inside: Boolean, near: (Int) -> Unit, item: @Composable (Int, X, Modifier, () -> Float, () -> Unit) -> Unit) {
    val g = rememberGroup(); val sc = rememberCoroutineScope(); val d = LocalDensity.current; val pad = padStart() - 4.dp; val gap = 7.dp
    var saved by rememberSaveable { mutableIntStateOf(0) }; val pos = remember { Animatable(saved.toFloat()) }; val open = remember { Animatable(0f) }; val state = rememberLazyListState(saved)
    fun share(i: Int) = (1f - abs(pos.value - i)).coerceIn(0f, 1f) * open.value
    fun place() { val i = floor(pos.value).toInt().coerceAtLeast(0); state.requestScrollToItem(i, with(d) { ((SMALL + (BIG - SMALL) * share(i) + gap).toPx() * (pos.value - i)).roundToInt() }) }
    LaunchedEffect(inside) { open.animateTo(if (inside) 1f else 0f, tween(220)) { place() } }
    NoAutoScroll {
        LazyRow(Modifier.padding(start = pad - 4.dp).fillMaxWidth().group(g), state, PaddingValues(start = 4.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(gap), userScrollEnabled = false) {
            itemsIndexed(items) { i, x -> item(i, x, Modifier.groupItem(g, i).layout { m, _ -> val w = (SMALL + (BIG - SMALL) * share(i)).roundToPx(); val p = m.measure(Constraints.fixed(w, 143.dp.roundToPx())); layout(w, p.height) { p.place(0, 0) } }, { share(i) }) {
                near(i); saved = i; sc.launch { pos.animateTo(i.toFloat(), spring(1f, 420f, .001f)) { place() } }
            } }
        }
    }
}

private val PANEL_W = listOf(236, 150, 184, 150, 262, 166)

@Composable
private fun MangaCard(ui: Ui, row: String, i: Int, t: Tile, mod: Modifier, onFocus: () -> Unit) {
    val l = LocalLook.current; val a = t.anime; val w = PANEL_W[(i + row.length) % PANEL_W.size]; val kind = when { i == 0 -> 0; i % 2 == 1 -> 1; else -> 2 }
    // Кадр крупнее и живее постера, но он есть только у загруженных тайтлов: подгружаем для выбранного
    var shot by remember(a.id) { mutableStateOf(ui.api.cached(a.id)?.let { it.shot(t.ep) ?: it.cover }) }; var on0 by remember { mutableStateOf(false) }
    if (on0 && shot == null) LaunchedEffect(Unit) { delay(160); shot = ui.peek(a.id)?.let { it.shot(t.ep) ?: it.cover } }
    Tap({ if (row == "cont") ui.play(a.id) else ui.open(a) }, mod.zIndex(if (on0) 1f else 0f).padding(vertical = 5.dp), "$row:$i", { quickMenu(ui, a) }, onFocus) { on ->
        on0 = on; val s by animateFloatAsState(if (on) 1.05f else 1f, tween(130), label = "pn")
        Box(Modifier.graphicsLayer { scaleX = s; scaleY = s }.width((w - 9).dp)) {
            Panel(on, kind, Modifier.requiredWidth(w.dp).height(148.dp)) { Img(shot ?: a.poster, Modifier.fillMaxSize(), a.poster, top = shot == null); if (t.progress > 0) Bar(t.progress, Modifier.align(Alignment.BottomStart), 5.dp) }
            if (t.badge.isNotEmpty()) Outlined(t.badge, if (t.badge.length > 3) 22.sp else 40.sp, if (on) (if (l.theme == "night") Color(0xFFFFD21F) else l.bg) else Color.White, Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 5.dp))
            Caption(a.title, t.note.ifEmpty { a.meta() }, on, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 26.dp, bottom = 12.dp))
        }
    }
}

@Composable
private fun KinoCard(ui: Ui, row: String, i: Int, t: Tile, mod: Modifier, open: () -> Float, onFocus: () -> Unit) {
    val l = LocalLook.current; val a = t.anime
    Tap({ if (row == "cont") ui.play(a.id) else ui.open(a) }, mod, "$row:$i", { quickMenu(ui, a) }, onFocus) { on ->
        Box(Modifier.fillMaxSize().then(if (on) Modifier.border(2.dp, l.foc, RoundedCornerShape(9.dp)) else Modifier).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(l.pan)) {
            Img(a.poster, Modifier.fillMaxSize(), top = true)
            var shot by remember(a.id) { mutableStateOf(ui.api.cached(a.id)?.shot(t.ep)) }
            if (on) LaunchedEffect(a.id) { if (shot == null) { delay(160); shot = ui.peek(a.id)?.let { d -> d.shot(t.ep) ?: d.shots.getOrNull(1)?.second } } }
            shot?.let { if (on) Img(it, Modifier.fillMaxSize().graphicsLayer { alpha = open() }, a.poster) }
            if (on) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().graphicsLayer { alpha = open() }.drawBehind { drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000)))) }.padding(start = 10.dp, end = 10.dp, top = 28.dp, bottom = 9.dp)) { T(a.title, 12.sp, color = Color.White, w = FontWeight.SemiBold, lines = 2, line = 1.2f) }
            if (t.badge.isNotEmpty()) T(t.badge, 10.5.sp, Modifier.padding(5.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp), Color.White, FontWeight.Bold, 1, line = 1.2f)
            if (t.progress > 0) Bar(t.progress, Modifier.align(Alignment.BottomStart))
        }
    }
}
