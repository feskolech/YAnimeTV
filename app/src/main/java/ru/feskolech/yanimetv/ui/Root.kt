package ru.feskolech.yanimetv.ui

import android.content.Context
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ru.feskolech.yanimetv.App
import ru.feskolech.yanimetv.data.Anime
import ru.feskolech.yanimetv.data.Details
import ru.feskolech.yanimetv.data.MONTHS
import ru.feskolech.yanimetv.data.cut
import ru.feskolech.yanimetv.data.large
import ru.feskolech.yanimetv.data.meta
import java.util.Calendar
import java.util.Date

sealed interface Screen {
    data class Tab(val name: String) : Screen
    data class Title(val id: Int) : Screen
    data class Play(val id: Int, val ep: String?) : Screen
    data object Login : Screen
}

class Entry(val screen: Screen, val id: Int) {
    /** Фокус ещё не попадал в содержимое: пока экран грузится, меню его не удерживает. */
    var fresh = true
    val page = Page().apply { if (screen is Screen.Title) pending = "main"; if (screen == Screen.Tab("home")) pending = "new:0"; if (screen == Screen.Tab("profile")) pending = "login"; if (screen == Screen.Login) pending = "mail"; if (screen == Screen.Tab("search")) pending = "key:й" } }

val TABS = listOf("home" to ("Главная" to Ic.Home), "search" to ("Поиск" to Ic.Search), "catalog" to ("Каталог" to Ic.Catalog), "fav" to ("Избранное" to Ic.Heart),
    "schedule" to ("Расписание" to Ic.Cal), "soon" to ("Анонсы" to Ic.Spark), "profile" to ("Профиль" to Ic.User), "settings" to ("Настройки" to Ic.Gear))

/** Состояние приложения: стек экранов, окно поверх и сообщение. */
class Ui(val app: App) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val api get() = app.api
    val store get() = app.store
    private var seq = 0
    val stack = mutableStateListOf(Entry(Screen.Tab("home"), seq++))
    var overlay by mutableStateOf<(@Composable BoxScope.() -> Unit)?>(null); private set
    var overlayPage by mutableStateOf(Page()); private set
    var toast by mutableStateOf<String?>(null); private set
    var backdrop by mutableStateOf<Pair<Anime, String?>?>(null)
    private var toastJob: Job? = null
    /** Стиль, на который идёт переход. Пока он идёт, пульт молчит. */
    var swap by mutableStateOf<String?>(null)
    var film by mutableStateOf<Film?>(null)
    fun restyle(to: String) { if (swap != null || store.data.value.settings.style == to) return; if (to == "kino") film = Film(this); swap = to }
    /** Постеры для плёнки готовим, пока открыты настройки: к нажатию они уже в кэше. */
    suspend fun warm(ctx: android.content.Context) { Film(this).load(ctx) }
    val update by lazy { UpdateModel(this) }
    /** Окно закрывается: ему пора отпустить фокус. */
    var closing = false; private set

    val tab get() = (stack.first().screen as Screen.Tab).name
    fun tab(name: String) { close0(); stack.clear(); stack.add(Entry(Screen.Tab(name), seq++).also { if (name == "settings") it.page.pending = "style:${store.now.settings.style}" }) }
    private fun push(s: Screen) { close0(); stack.add(Entry(s, seq++)) }
    fun open(a: Anime) = push(Screen.Title(a.id))
    fun open(id: Int) = push(Screen.Title(id))
    fun play(id: Int, ep: String? = null) = push(Screen.Play(id, ep))
    private fun close0() { overlay = null }
    fun show(pending: String? = null, c: @Composable BoxScope.() -> Unit) { overlayPage = Page().apply { this.pending = pending }; overlay = c }
    /** Фокус возвращаем до того, как окно исчезнет: иначе система на мгновение отдаёт его меню. */
    fun hide() { if (overlay == null) return; val p = stack.last().page; closing = true; p.last?.let { p.focus(it) }; overlay = null; closing = false; p.pending = p.last }
    /** false — выходить больше некуда. */
    fun back(): Boolean {
        if (overlay != null) { hide(); return true }
        if (stack.size > 1) { stack.removeAt(stack.lastIndex); stack.last().page.let { it.pending = it.last }; return true }
        if (tab != "home") { tab("home"); return true }
        return false
    }
    fun say(s: String) { toast = s; toastJob?.cancel(); toastJob = scope.launch { delay(2400); toast = null } }
    fun fav(a: Anime) { val on = store.toggleFav(a); app.sync.fav(a.id, on); say(if (on) "Добавлено в избранное" else "Убрано из избранного") }
    /** Филлеры и пересказы тайтла. У фильмов и коротких сериалов их не ищем. */
    suspend fun extra(d: Details): Set<String> {
        if (store.now.settings.filler == "off" || d.mal <= 0 || d.anime.isMovie || d.episodes.size <= 12) return emptySet()
        val on = d.anime.status == "ongoing"; return app.marks.get(d.mal, on)?.fit(d.episodes, on).orEmpty()
    }
    fun login() = push(Screen.Login)
    fun remind(a: Anime) = say(if (store.toggleRemind(a)) "Тайтл в списке ожидания" else "Убрано из ожидания")
    fun close() = scope.cancel()
}

/** Разовая загрузка с повтором. */
class Load<T : Any>(private val scope: CoroutineScope, private val f: suspend () -> T) {
    var value by mutableStateOf<T?>(null); private set
    var error by mutableStateOf(false); private set
    init { reload() }
    fun reload() { error = false; scope.launch { runCatching { f() }.onSuccess { value = it }.onFailure { if (value == null) error = true } } }
}

/** Бесконечный список: следующая порция грузится, когда фокус подходит к концу. */
class Paged<T : Any>(private val scope: CoroutineScope, private val id: (T) -> Any, private val f: suspend (Int) -> List<T>) {
    val items = mutableStateListOf<T>()
    var loading by mutableStateOf(false); private set
    var end by mutableStateOf(false); private set
    var error by mutableStateOf(false); private set
    private var offset = 0; private val seen = HashSet<Any>()
    fun near(i: Int) { if (i >= items.size - 12) more() }
    fun more() {
        if (loading || end) return
        loading = true; error = false
        scope.launch { runCatching { f(offset) }.onSuccess { l -> offset += l.size; items.addAll(l.filter { seen.add(id(it)) }); if (l.isEmpty()) end = true }.onFailure { error = true }; loading = false; if (!error && !end && items.size < 12) more() }
    }
}

val Ui.err: String get() = api.quota?.takeIf { it.out }?.let { q -> val c = Calendar.getInstance().apply { timeInMillis = q.reset * 1000 }
    "YummyAnime дал приложению лимит запросов на месяц, и он кончился. Обновится ${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]}. То, что вы уже открывали, работает." } ?: "Не получилось загрузить. Проверьте интернет."

@Composable
fun Root(ui: Ui, exit: () -> Unit) {
    val data by ui.store.data.collectAsState(); val s = data.settings
    val look = remember(s.style, s.kinoTheme, s.mangaTheme, s.menu) { lookOf(s) }
    // Макет нарисован на сетке 960×540: приводим к ней любой экран, и сюда же подмешиваем размер интерфейса
    val w = LocalWindowInfo.current.containerSize.width
    val density = if (w > 0) Density(w / 960f * s.ui, 1f) else LocalDensity.current
    CompositionLocalProvider(LocalLook provides look, LocalDensity provides density) {
        val entry = ui.stack.last(); val playing = entry.screen is Screen.Play
        val content = remember { FocusRequester() }; val over = remember { FocusRequester() }
        var has by remember { mutableStateOf(false) }; var insideOf by remember { mutableIntStateOf(-1) }; val inside = insideOf == entry.id; var overHas by remember { mutableStateOf(false) }
        val navPage = remember { Page() }; val holder = rememberSaveableStateHolder()
        var exitAt by remember { mutableLongStateOf(0L) }
        BackHandler { if (ui.swap == null && !ui.back()) { val n = System.currentTimeMillis(); if (n - exitAt < 2500) exit() else { exitAt = n; ui.say("Нажмите «Назад» ещё раз, чтобы выйти") } } }
        // Без фокуса пульт мёртвый: если он потерялся (экран сменился, элемент исчез), возвращаем его
        LaunchedEffect(entry.id, ui.overlay != null) {
            var waited = 0
            while (true) {
                delay(if (waited < 600) 60 else 200); waited += 60
                val pg = if (ui.overlay != null) ui.overlayPage else entry.page
                if (pg.pending != null && waited > 4000) pg.pending = null
                if (ui.overlay != null) { if (!overHas && pg.pending == null) runCatching { over.requestFocus() } } else if ((!has || entry.fresh && insideOf != entry.id) && pg.pending == null) runCatching { content.requestFocus() }
                if (has || overHas) waited = maxOf(waited, 600)
            }
        }
        fun toContent() { if (entry.page.last?.let { entry.page.focus(it) } != true) runCatching { content.requestFocus() } }
        // Пока фокус переходит с окна или прошлого экрана, меню его не ловит. «Внутри» считаем для каждого экрана отдельно: у нового фокуса ещё не было
        var nav by remember { mutableStateOf(false) }; val busy = entry.page.pending != null || ui.overlay != null; val locked = remember { mutableStateOf(false) }; locked.value = busy && !nav && !inside
        Box(Modifier.fillMaxSize().onFocusChanged { has = it.hasFocus }.onPreviewKeyEvent { if (has) entry.fresh = false; ui.swap != null }) {
            FilmStrip(ui)
            Box(Modifier.fillMaxSize().onFilm(ui)) {
            if (!playing) Background(ui, look, entry.screen)
            key(entry.id) {
                holder.SaveableStateProvider(entry.id) {
                    CompositionLocalProvider(LocalPage provides entry.page) {
                        Box(Modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) { insideOf = entry.id; entry.fresh = false } else if (insideOf == entry.id) insideOf = -1 }.focusRequester(content).focusProperties {
                            onEnter = { if (requestedFocusDirection == FocusDirection.Right || requestedFocusDirection == FocusDirection.Down) entry.page.last?.let { entry.page.focus(it) } }
                        }.focusGroup()) {
                            when (val sc = entry.screen) {
                                is Screen.Tab -> when (sc.name) {
                                    "home" -> HomeScreen(ui); "search" -> SearchScreen(ui); "catalog" -> CatalogScreen(ui); "fav" -> FavScreen(ui)
                                    "schedule" -> ScheduleScreen(ui); "soon" -> SoonScreen(ui); "profile" -> ProfileScreen(ui); else -> SettingsScreen(ui)
                                }
                                is Screen.Title -> TitleScreen(ui, sc.id)
                                is Screen.Play -> PlayerScreen(ui, sc.id, sc.ep)
                                Screen.Login -> LoginScreen(ui)
                            }
                        }
                    }
                }
            }
            if (!playing) Box(Modifier.onFocusChanged { nav = it.hasFocus }) { CompositionLocalProvider(LocalPage provides navPage) { val open = { !locked.value }; if (look.manga) TopNav(ui, navPage, open, ::toContent) else SideNav(ui, navPage, open, ::toContent) } }
            if (s.clock != "off") Clock(s.clock == "box", Modifier.align(Alignment.TopEnd), playing)
            ui.overlay?.let { c ->
                CompositionLocalProvider(LocalPage provides ui.overlayPage) {
                    Box(Modifier.fillMaxSize().background(if (look.manga) look.bg.copy(.88f) else Color.Black.copy(.7f)).onFocusChanged { overHas = it.hasFocus }.focusRequester(over).trap { ui.closing }) { c() }
                }
            }
            AnimatedVisibility(ui.toast != null, Modifier.align(if (playing) Alignment.TopCenter else Alignment.BottomCenter).padding(vertical = 40.dp), fadeIn(), fadeOut()) {
                var last by remember { mutableStateOf("") }; ui.toast?.let { last = it }
                T(last, 12.5.sp, Modifier.background(if (look.manga) Color(0xFF121014) else Color.White, RoundedCornerShape(look.r)).padding(horizontal = 18.dp, vertical = 10.dp), if (look.manga) Color.White else Color(0xFF111111), FontWeight.SemiBold, 1)
            }
            }
            StyleSwap(ui)
        }
    }
}

@Composable
private fun Background(ui: Ui, l: Look, s: Screen) {
    if (l.manga) {
        Spacer(Modifier.fillMaxSize().drawWithDots(l)); return
    }
    val deep by animateColorAsState(l.deep(Tint.color), tween(500), label = "bg")
    Box(Modifier.fillMaxSize().drawBehind { drawRect(deep) }) {
        val b = ui.backdrop
        if (b != null && (s is Screen.Title || s == Screen.Tab("home"))) Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(.70f).fillMaxHeight(if (s is Screen.Title) .9f else .74f).clipToBounds()
            .drawWithContent { drawContent(); drawRect(Brush.horizontalGradient(0f to deep, .5f to deep.copy(.25f), 1f to Color.Transparent)); drawRect(Brush.verticalGradient(0f to deep.copy(.25f), .3f to Color.Transparent, .6f to Color.Transparent, 1f to deep)) }) {
            // Кадр показываем, только когда он загружен целиком. До этого держим прошлый, а если новый задержался, под ним видно мягкое свечение: постер, сжатый до двух десятков точек и растянутый обратно
            val ctx = LocalContext.current; var shown by remember { mutableStateOf<String?>(null) }; val url = b.second
            LaunchedEffect(b.first.id, url) {
                if (url == shown && url != null) return@LaunchedEffect
                val wait = launch { delay(300); shown = null }
                // Сервер с кадрами открывается не из каждой сети, тогда выручает большой постер
                val got = listOfNotNull(url, b.first.large.takeIf { url != null }).distinct().firstOrNull { u -> withTimeoutOrNull(6000) { SingletonImageLoader.get(ctx).execute(backdrop(ctx, u)) } is SuccessResult }
                if (got != null) { wait.cancel(); shown = got }
            }
            Crossfade(b.first.poster, animationSpec = tween(500), label = "glow") { p -> AsyncImage(remember(p) { ImageRequest.Builder(ctx).data(p).size(14, 20).memoryCacheKey("glow:$p").build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, alpha = .7f, filterQuality = FilterQuality.High) }
            Crossfade(shown, animationSpec = tween(500), label = "backdrop") { u -> if (u != null) AsyncImage(remember(u) { backdrop(ctx, u) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = if (u == b.first.large) Alignment.TopCenter else Alignment.Center) }
        }
    }
}

/** Один и тот же запрос для загрузки и показа: вторая картинка берётся из памяти сразу. */
private fun backdrop(ctx: Context, url: String) = ImageRequest.Builder(ctx).data(url).size(1344, 756).memoryCacheKey("bg:$url").placeholderMemoryCacheKey("bg:$url").build()

/** Растр манги. Рисуется один раз в плитку: сотни точек каждый кадр на приставке заметны. */
@Composable
private fun Modifier.drawWithDots(l: Look): Modifier {
    val px = with(LocalDensity.current) { 11.dp.toPx() }.toInt().coerceAtLeast(4)
    val brush = remember(l.theme, px) {
        val b = ImageBitmap(px, px); val c = Canvas(b)
        c.drawRect(0f, 0f, px.toFloat(), px.toFloat(), Paint().apply { color = l.bg }); c.drawCircle(Offset(px / 2f, px / 2f), px * .27f, Paint().apply { color = l.dot; isAntiAlias = true })
        ShaderBrush(ImageShader(b, TileMode.Repeated, TileMode.Repeated))
    }
    return drawBehind { drawRect(brush) }
}

/** Содержимое лежит под меню, и поиск по направлению его «не видит»: выходим из меню явно. */
private fun Modifier.leave(code: Int, out: () -> Unit) = onPreviewKeyEvent { e -> if (e.nativeKeyEvent.keyCode != code) false else { if (e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) out(); true } }
private fun Modifier.navEnter(ui: Ui, p: Page) = focusProperties { onEnter = { if (requestedFocusDirection != FocusDirection.Enter) p.focus("nav:${ui.tab}") } }.focusGroup()

@Composable
private fun SideNav(ui: Ui, p: Page, open: () -> Boolean, out: () -> Unit) {
    val l = LocalLook.current; val deep = l.deep(Tint.color)
    Column(Modifier.fillMaxHeight().width(if (l.icons) 52.dp else 66.dp).drawBehind { drawRect(Brush.horizontalGradient(0f to deep, .7f to deep, 1f to deep.copy(0f))) }.leave(KeyEvent.KEYCODE_DPAD_RIGHT, out).navEnter(ui, p), Arrangement.Center, Alignment.CenterHorizontally) {
        TABS.forEach { (k, v) ->
            val sel = ui.tab == k
            Tap({ ui.tab(k) }, Modifier.focusProperties { canFocus = open() }.padding(vertical = 1.dp), "nav:$k", align = Alignment.Center) { on ->
                Column(Modifier.size(if (l.icons) 40.dp else 58.dp, if (l.icons) 40.dp else 44.dp).background(if (on) l.foc else Color.Transparent, RoundedCornerShape(7.dp)), Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(v.second, if (on) l.onFoc else if (sel) l.acc else l.mut, 15.dp)
                    if (!l.icons) T(v.first, 8.5.sp, Modifier.padding(top = 3.dp), if (on) l.onFoc else if (sel) l.fg else l.mut, FontWeight.SemiBold, 1, line = 1.15f)
                }
            }
        }
    }
}

@Composable
private fun TopNav(ui: Ui, p: Page, open: () -> Boolean, out: () -> Unit) {
    val l = LocalLook.current; val ink = Color(0xFF121014); val compact = l.icons || LocalDensity.current.density * 960 > LocalWindowInfo.current.containerSize.width * 1.2f
    Row(Modifier.fillMaxWidth().height(50.dp).background(if (l.theme == "night") Color.Black else ink).padding(horizontal = 24.dp).leave(KeyEvent.KEYCODE_DPAD_DOWN, out).navEnter(ui, p), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        T("YA!", 20.sp, Modifier.padding(end = 14.dp).graphicsLayer { rotationZ = -6f }, if (l.theme == "night") l.acc else l.bg, head = true)
        TABS.forEach { (k, v) ->
            val sel = ui.tab == k
            Tap({ ui.tab(k) }, Modifier.focusProperties { canFocus = open() }, "nav:$k") { on ->
                Row(Modifier.graphicsLayer { if (on) { rotationZ = -2f; scaleX = 1.05f; scaleY = 1.05f } }.background(if (on) l.acc else if (sel) Color.White else Color.Transparent).height(32.dp).padding(horizontal = 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    val c = if (on) Color.White else if (sel) ink else Color.White
                    Icon(v.second, c, 13.dp); if (!compact || on || sel) T(v.first, 11.sp, color = c, w = FontWeight.SemiBold, lines = 1)
                }
            }
        }
    }
}

/** Время в правом верхнем углу; формат берём из настроек устройства. */
@Composable
private fun Clock(box: Boolean, modifier: Modifier, film: Boolean = false) {
    val l = LocalLook.current; val ctx = LocalContext.current; var now by remember { mutableStateOf(DateFormat.getTimeFormat(ctx).format(Date())) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); now = DateFormat.getTimeFormat(ctx).format(Date()) } }
    // Поверх видео цвет темы не спасает: там подложка всегда тёмная, а «без фона» лишь слегка затемнена
    if (film) { T(now, 12.sp, modifier.padding(top = 22.dp, end = if (l.manga) 26.dp else 36.dp).background(if (box) Color(0xFF121014) else Color(0x59000000), RoundedCornerShape(if (l.manga) 0.dp else 6.dp)).padding(horizontal = 9.dp, vertical = 3.dp), Color.White, FontWeight.Bold, 1, line = 1.2f); return }
    val m = modifier.padding(top = if (l.manga) 15.dp else 5.dp, end = if (l.manga) 26.dp else 22.dp)
    if (box) T(now, 12.sp, m.background(if (l.manga) Color.White else l.sheet, RoundedCornerShape(if (l.manga) 0.dp else 6.dp)).padding(horizontal = 9.dp, vertical = 3.dp), if (l.manga) Color(0xFF121014) else l.fg, FontWeight.Bold, 1, line = 1.2f)
    else T(now, 12.sp, m.padding(horizontal = 9.dp, vertical = 3.dp), if (l.manga) Color.White else l.fg, FontWeight.Bold, 1, line = 1.2f)
}

/** Отступы содержимого: в «Кинозале» меню слева, в «Манге» сверху. */
@Composable fun padStart() = if (LocalLook.current.manga) 26.dp else if (LocalLook.current.icons) 60.dp else 74.dp
@Composable fun padTop() = if (LocalLook.current.manga) 64.dp else 28.dp

/** Быстрое меню по удержанию «ОК». */
fun quickMenu(ui: Ui, a: Anime, resume: String? = null) = ui.show("main") {
    val d by ui.store.data.collectAsState(); val l = LocalLook.current; val p = d.progress[a.id]; val fav = d.fav.any { it.id == a.id }
    Row(Modifier.align(Alignment.Center).background(l.sheet, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(3.dp, l.ink) else Modifier).padding(24.dp), Arrangement.spacedBy(22.dp)) {
        Img(a.poster, Modifier.size(150.dp, 225.dp))
        Column(Modifier.width(290.dp), Arrangement.spacedBy(8.dp)) {
            T(cut(a.title, 70), 18.sp, w = FontWeight.Bold, head = true, lines = 3, line = 1.15f); T(a.meta(), 11.5.sp, color = l.mut); Spacer(Modifier.height(4.dp))
            if (!a.isAnnounce) Btn(if (p != null) (if (a.isMovie) "Продолжить" else "Продолжить с ${p.ep} серии") else "Смотреть", { ui.play(a.id, resume) }, icon = Ic.Play, main = true, key = "main")
            Btn(if (fav) "Убрать из избранного" else "В избранное", { ui.fav(a); ui.hide() }, icon = if (fav) Ic.HeartOn else Ic.Heart, key = if (a.isAnnounce) "main" else "fav")
            Btn("Открыть карточку", { ui.open(a) }, icon = Ic.List)
            if (p != null && !p.hidden) Btn("Убрать из «Продолжить»", { ui.store.hide(a.id); ui.hide() }, icon = Ic.X)
        }
    }
}
