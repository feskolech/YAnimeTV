package ru.feskolech.yanimetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.BuildConfig
import ru.feskolech.yanimetv.data.*
import java.util.Calendar

/* ---------- расписание ---------- */

@Composable
fun ScheduleScreen(ui: Ui) {
    val m = LocalPage.current.keep("sched") { Load(ui.scope) { ui.api.schedule() } }; val l = LocalLook.current; val w = remember(m.value) { m.value?.let { week(it) } }
    if (w == null) { Box(Modifier.fillMaxSize().padding(start = padStart(), top = padTop())) { if (m.error) Message(ui.err) { m.reload() } else Dots(Modifier.align(Alignment.Center)) }; return }
    if (l.manga) WeekBoard(ui, w) else KeepInView(.2f) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 28.dp, bottom = 80.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { H1("Расписание", Modifier.padding(start = padStart())) }
        items(w.filter { it.items.isNotEmpty() }, key = { it.name }) { d ->
            Row { Column(Modifier.padding(start = padStart(), top = 50.dp).width(110.dp)) { T(if (d.today) "Сегодня" else d.name, 15.5.sp, color = if (d.today) l.acc else l.fg, w = FontWeight.Bold, head = true, lines = 1); T(d.date, 11.5.sp, color = l.mut) }
                Strip(d.items, 6.dp, 8.dp, start = d.items.indexOfFirst { !it.out }.coerceAtLeast(0)) { i, x, mod, f -> Cell(x.anime, "Серия ${x.ep}" + if (x.out) ", уже вышла" else "", { ui.open(x.anime) }, mod.width(108.dp), "${d.short}:$i", x.time, { quickMenu(ui, x.anime) }, f) } }
        }
    } }
}

@Composable
private fun WeekBoard(ui: Ui, w: List<Day>) {
    val l = LocalLook.current
    Row(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 62.dp), Arrangement.spacedBy(8.dp)) {
        w.forEach { d ->
            Column(Modifier.weight(if (d.today) 1.35f else 1f).fillMaxHeight().background(l.pan).border(2.5.dp, l.ink)) {
                Row(Modifier.fillMaxWidth().background(if (d.today) l.acc else l.ink).padding(horizontal = 9.dp, vertical = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(d.short, 16.sp, color = Color.White, head = true); T("${d.num}", 16.sp, color = Color.White, head = true) }
                val g = rememberGroup()
                KeepInView(.15f) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (d.items.isEmpty()) item { T("Выходной", 11.sp, color = l.mut) }
                    itemsIndexed(d.items) { i, x ->
                        Tap({ ui.open(x.anime) }, Modifier.groupItem(g, i), "${d.short}:$i", { quickMenu(ui, x.anime) }) { on ->
                            Column(Modifier.fillMaxWidth().background(if (on) l.acc else l.pan).border(2.dp, l.ink).padding(2.dp)) {
                                Box { Img(x.anime.poster, Modifier.fillMaxWidth().height(if (d.today) 74.dp else 54.dp), top = true); T(x.time, 11.sp, Modifier.background(if (x.out) l.acc else Color(0xFF121014)).padding(horizontal = 5.dp, vertical = 2.dp), Color.White, FontWeight.Bold, line = 1.2f) }
                                val c = if (on) Color.White else l.fg; Column(Modifier.padding(horizontal = 5.dp, vertical = 4.dp)) { T(x.anime.title, 9.5.sp, color = c, w = FontWeight.SemiBold, lines = 3, line = 1.2f); T("Серия ${x.ep}", 9.sp, color = c) }
                            }
                        }
                    }
                } }
            }
        }
    }
}

/* ---------- анонсы ---------- */

@Composable
fun SoonScreen(ui: Ui) {
    val m = LocalPage.current.keep("soon") { Paged<Anime>(ui.scope, { it.id }) { ui.api.list(listOf("status" to "announcement", "sort" to "views", "sort_forward" to "false"), it, 100) }.also { it.more() } }
    val u by ui.store.data.collectAsState(); val c = remember { Calendar.getInstance() }; val year = c.get(Calendar.YEAR); val q = c.get(Calendar.MONTH) / 3 + 1
    val groups = remember(m.items.size, u.remind) {
        val now = year * 10 + q
        val o = { x: Anime -> x.year * 10 + x.season }
        val known = { x: Anime -> (x.year > year) || (x.year == year && x.season > q) }
        listOf("Вы ждёте" to u.remind, "Уже скоро" to m.items.filter { known(it) && it.season > 0 && o(it) - now < 12 }.sortedBy(o), "Позже" to m.items.filter { known(it) && !(it.season > 0 && o(it) - now < 12) }.sortedBy { if (it.season > 0) o(it) else it.year * 10 + 9 }, "Дату ещё не назвали" to m.items.filter { !known(it) }).filter { it.second.isNotEmpty() }
    }
    val l = LocalLook.current
    KeepInView(.2f) { LazyColumn(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 0.dp), contentPadding = PaddingValues(top = if (l.manga) 14.dp else 28.dp, bottom = 80.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { H1("Анонсы", Modifier.padding(start = padStart())) }
        if (m.items.isEmpty()) item { Box(Modifier.padding(start = padStart())) { if (m.error) Message(ui.err) { m.more() } else Dots() } }
        items(groups, key = { it.first }) { (n, list) -> Column { H2(n, Modifier.padding(start = padStart(), bottom = 7.dp)); Strip(list, padStart() - 4.dp, if (l.manga) 13.dp else 8.dp) { i, a, mod, f -> Cell(a, whenOut(a, year, q), { ui.open(a) }, mod.width(if (l.manga) 116.dp else 124.dp), "$n:$i", if (u.remind.any { it.id == a.id } && n != "Вы ждёте") "Ждёте" else "", { quickMenu(ui, a) }, f) } } }
    } }
}

/* ---------- профиль ---------- */

@Composable
fun ProfileScreen(ui: Ui) {
    val u by ui.store.data.collectAsState(); val l = LocalLook.current; val hist = remember(u.progress) { u.progress.values.sortedByDescending { it.at } }
    val eps = u.progress.values.sumOf { it.seen.size }; val h = (u.watchedMs / 3_600_000).toInt(); val min = (u.watchedMs / 60000).toInt()
    val taste = remember(u.fav, u.progress) { (u.fav + hist.map { it.anime }).distinctBy { it.id }.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5) }
    val scroll = rememberScrollState()
    KeepInView(.2f) { Column(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 0.dp).verticalScroll(scroll).padding(top = if (l.manga) 14.dp else 28.dp, bottom = 60.dp)) {
        Row(Modifier.topOf(scroll).padding(start = padStart(), end = 26.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { AccountHead(ui) }
        Row(Modifier.padding(start = padStart(), end = 26.dp, top = 16.dp, bottom = 22.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
            listOf("$eps" to "${plural(eps, "серия", "серии", "серий")} просмотрено", (if (h > 0) "$h" else "$min") to if (h > 0) "${plural(h, "час", "часа", "часов")} за просмотром" else "${plural(min, "минута", "минуты", "минут")} за просмотром", "${u.fav.size}" to "в избранном").forEach { (n, t) -> Column(Modifier.weight(1f).fillMaxHeight().background(l.pan, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.5.dp, l.ink) else Modifier).padding(14.dp)) { T(n, 32.sp, w = FontWeight.Bold, head = true, line = 1.1f); T(t, 11.5.sp, color = l.mut) } }
            Column(Modifier.weight(2f).background(l.pan, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.5.dp, l.ink) else Modifier).padding(14.dp), Arrangement.spacedBy(4.dp)) { T("Чаще всего смотрите", 11.5.sp, color = l.mut)
                if (taste.isEmpty()) T("Появится, когда вы что-нибудь посмотрите", 12.sp)
                taste.forEach { (g, n) -> Box(Modifier.fillMaxWidth().height(17.dp)) { Box(Modifier.fillMaxWidth(n.toFloat() / taste[0].value).fillMaxHeight().background(l.acc.copy(.45f), RoundedCornerShape(3.dp))); T(g, 10.5.sp, Modifier.padding(start = 6.dp), lines = 1) } } }
        }
        H2("История просмотра", Modifier.padding(start = padStart(), bottom = 8.dp))
        if (hist.isEmpty()) T("Пока пусто", 12.sp, Modifier.padding(start = padStart()), l.mut)
        else Strip(hist, padStart() - 4.dp, if (l.manga) 13.dp else 8.dp) { i, p, mod, f -> Cell(p.anime, if (p.anime.isMovie) "Фильм" else "Серия ${p.ep}", { ui.open(p.anime) }, mod.width(108.dp), "h:$i", "", { quickMenu(ui, p.anime) }, f) }
    } }
}

@Composable
private fun AccountHead(ui: Ui) {
    val l = LocalLook.current; val st by ui.app.sync.state.collectAsState(); val busy by ui.app.sync.busy.collectAsState(); val a = st.account; val wait = st.favOps.size + st.watchOps.size
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (a != null && a.avatar.isNotEmpty()) Img(a.avatar, Modifier.size(46.dp).clip(RoundedCornerShape(if (l.manga) 0.dp else 23.dp)).then(if (l.manga) Modifier.border(2.5.dp, l.ink) else Modifier))
        Column { H1(a?.name ?: "Профиль")
            T(when { a == null -> "История и избранное хранятся на этом устройстве"; st.expired -> "Вход устарел, войдите ещё раз"; busy -> "Синхронизация…"; st.syncedAt == 0L -> "Не получилось связаться с YummyAnime"; else -> "Синхронизировано " + ago(st.syncedAt / 1000) + if (wait > 0) " · ждёт отправки: $wait" else "" }, 11.5.sp, Modifier.padding(top = 4.dp), l.mut) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (a == null || st.expired) Btn("Войти в аккаунт", ui::login, icon = Ic.User, main = true, key = "login") else Btn("Обновить", { ui.scope.launch { if (!ui.app.sync.sync()) ui.say("Не получилось связаться с YummyAnime") } }, key = "login")
        if (a != null) Btn("Выйти", { ui.show("stay") { Column(Modifier.align(Alignment.Center).width(420.dp).background(l.sheet, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(3.dp, l.ink) else Modifier).padding(24.dp), Arrangement.spacedBy(12.dp)) {
            H2("Выйти из аккаунта?"); T("Избранное и история останутся на телевизоре. Если потом войдёт другой человек, их заменят его списки.", 12.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Остаться", { ui.hide() }, main = true, key = "stay"); Btn("Выйти", { ui.app.sync.logout(); ui.hide(); ui.stack.last().page.pending = "login" }, key = "out") }
        } } }, key = "exit")
        Btn("Настройки", { ui.tab("settings") }, icon = Ic.Gear)
    }
}

/* ---------- настройки ---------- */

@Composable
fun SettingsScreen(ui: Ui) {
    val u by ui.store.data.collectAsState(); val s = u.settings; val l = LocalLook.current; val set = ui.store::settings
    @Composable fun <X> row(title: String, help: String, id: String, cur: X, opts: List<Pair<X, String>>, swatch: (X) -> List<Color>? = { null }, pick: (X) -> Unit) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(l.line))
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(236.dp).padding(end = 12.dp)) { T(title, 12.5.sp, w = FontWeight.SemiBold); T(help, 10.sp, color = l.mut) }
            val g = rememberGroup(); Row(Modifier.group(g, opts.indexOfFirst { it.first == cur }.coerceAtLeast(0)), Arrangement.spacedBy(7.dp)) { opts.forEachIndexed { i, (k, n) -> Btn(n, { pick(k) }, Modifier.groupItem(g, i), sel = k == cur, small = true, key = "$id:$k", swatch = swatch(k)) } }
        }
    }
    @Composable fun head(i: Ic, t: String) = Row(Modifier.padding(top = 16.dp, bottom = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(i, l.fg, 16.dp); H2(t) }
    val scroll = rememberScrollState(); if (l.manga) { val ctx = LocalContext.current; LaunchedEffect(Unit) { ui.warm(ctx) } }
    KeepInView(.24f) { Column(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 0.dp).verticalScroll(scroll).padding(start = padStart(), end = 26.dp, top = if (l.manga) 14.dp else 28.dp, bottom = 90.dp)) {
        H1("Настройки")
        head(Ic.Home, "Внешний вид")
        Box(Modifier.topOf(scroll)) { Column { row("Стиль", "Меняет все экраны, избранное и история остаются", "style", s.style, listOf("kino" to "Кинозал", "manga" to "Манга"), { if (it == "manga") listOf(Color(0xFFFFD21F), Color(0xFF121014)) else listOf(Color(0xFF8E2F3C), Color(0xFF2A1216)) }) { v -> ui.restyle(v) } } }
        val themes = if (l.manga) MANGA_THEMES else KINO_THEMES
        row("Тема", "У каждого стиля свои", "theme", if (l.manga) s.mangaTheme else s.kinoTheme, themes.map { it.id to it.name }, { k -> themes.first { it.id == k }.swatch }) { v -> set { if (l.manga) it.copy(mangaTheme = v) else it.copy(kinoTheme = v) } }
        row("Размер интерфейса", "Текст и карточки растут вместе", "ui", s.ui, listOf(.88f to "Мелкий", 1f to "Обычный", 1.12f to "Крупный", 1.25f to "Огромный")) { v -> set { it.copy(ui = v) } }
        row("Подписи в меню", "Значки освобождают место под постеры", "menu", s.menu, listOf("names" to "Показывать", "icons" to "Только значки")) { v -> set { it.copy(menu = v) } }
        row("Часы", "Время в правом верхнем углу, и во время просмотра тоже", "clock", s.clock, listOf("off" to "Не показывать", "plain" to "Без фона", "box" to "С фоном")) { v -> set { it.copy(clock = v) } }
        head(Ic.Play, "Просмотр")
        row("Качество по умолчанию", "Если такого нет, включится ближайшее ниже", "q", s.quality, listOf(1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")) { v -> set { it.copy(quality = v) } }
        row("Что включать первым", "Ваш выбор запоминается для каждого тайтла", "voice", s.voice, listOf("any" to "Популярную озвучку", "dub" to "Дубляж", "sub" to "Субтитры")) { v -> set { it.copy(voice = v) } }
        row("Скорость по умолчанию", "Поменять можно и в плеере", "sp", s.speed, listOf(1f to "1×", 1.25f to "1,25×", 1.5f to "1,5×")) { v -> set { it.copy(speed = v) } }
        row("Шаг перемотки", "Стрелки влево и вправо в плеере", "step", s.step, listOf(5 to "5 с", 10 to "10 с", 30 to "30 с")) { v -> set { it.copy(step = v) } }
        if (android.os.Build.VERSION.SDK_INT >= 26) row("Главный экран телевизора", "Недосмотренное в общем ряду «Продолжить просмотр»", "shelf", s.shelf, listOf(true to "Показывать", false to "Не показывать")) { v -> set { it.copy(shelf = v) } }
        head(Ic.Skip, "Пропуски")
        row("Филлеры и пересказы", "Серии, которых нет в манге. Данные есть не у всех тайтлов", "filler", s.filler, listOf("mark" to "Помечать", "skip" to "Помечать и пропускать", "off" to "Не показывать")) { v -> set { it.copy(filler = v) } }
        val sk = listOf("auto" to "Пропускать сам", "button" to "Показывать кнопку", "off" to "Не трогать")
        row("Опенинг", "Работает там, где в базе есть тайминги", "op", s.opening, sk) { v -> set { it.copy(opening = v) } }
        row("Эндинг", "С кнопкой не пропустите сцену после титров", "ed", s.ending, sk) { v -> set { it.copy(ending = v) } }
        row("Следующая серия", "Отсчёт 8 секунд, можно отменить", "next", s.autonext, listOf(true to "Включать саму", false to "Спрашивать")) { v -> set { it.copy(autonext = v) } }
        head(Ic.Spark, "О приложении")
        Tap({ ui.show("upd") { AboutPanel(ui) } }, Modifier.fillMaxWidth(), "about") { on -> val fg = if (on) l.onFoc else l.fg
            Row(Modifier.fillMaxWidth().background(if (on) l.foc else l.pan, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.dp, l.ink) else Modifier).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T("YAnimeTV ${BuildConfig.VERSION_NAME}", 14.sp, color = fg, w = FontWeight.Bold); T(ABOUT_SHORT, 11.sp, Modifier.padding(top = 3.dp), fg.copy(.8f), lines = 2) }
                T(ui.update.found?.let { "Есть версия ${it.version}" } ?: "Подробнее и обновление", 11.5.sp, color = fg, w = FontWeight.SemiBold)
            }
        }
    } }
}
