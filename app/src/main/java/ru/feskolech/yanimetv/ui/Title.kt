package ru.feskolech.yanimetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.feskolech.yanimetv.data.*
import java.util.Calendar

private class TitleModel(ui: Ui, id: Int) { val d = Load(ui.scope) { ui.api.details(id) }; val similar = Load(ui.scope) { ui.api.similar(id) }; var extra by mutableStateOf(emptySet<String>()) }

@Composable
fun TitleScreen(ui: Ui, id: Int) {
    val m = LocalPage.current.keep("title") { TitleModel(ui, id) }; val l = LocalLook.current
    val d = m.d.value ?: ui.api.cached(id)
    if (d == null) { Box(Modifier.fillMaxSize().padding(start = padStart(), top = padTop())) { if (m.d.error) Message(ui.err) { m.d.reload() } else Dots(Modifier.align(Alignment.Center)) }; return }
    val a = d.anime; rememberTint(a.poster)
    LaunchedEffect(a.id, Tint.known[a.poster]) { Tint.known[a.poster]?.let { Tint.color = it }; ui.backdrop = a to (d.cover ?: a.large) }
    LaunchedEffect(d) { m.extra = ui.extra(d); ui.store.advance(a.id, if (ui.store.now.settings.filler == "skip") line(d.episodes, m.extra, ui.store.now.progress[a.id]?.ep) else d.episodes) }
    val scroll = rememberScrollState()
    KeepInView(.16f) { Column(Modifier.fillMaxSize().padding(top = if (l.manga) 50.dp else 0.dp).verticalScroll(scroll)) {
        Box(Modifier.topOf(scroll)) { if (l.manga) MangaHead(ui, d) else KinoHead(ui, d) }
        if (!a.isMovie && d.episodes.isNotEmpty()) { Section("Серии", listOf(episodesNote(a), if (m.extra.isNotEmpty()) "с точкой: филлеры и пересказы, их ${m.extra.size}" else "").filter { it.isNotEmpty() }.joinToString(" · ")) { EpisodeNumbers(ui, d, m.extra) } }
        val rel = remember(d) { if (d.related.none { it.anime.id != a.id }) emptyList() else (d.related.filter { it.anime.id != a.id } + Related(a, "вы здесь")).sortedBy { if (it.anime.year > 0) it.anime.year else 9999 } }
        if (rel.isNotEmpty()) Section("Порядок просмотра") { Strip(rel, padStart(), 10.dp) { i, r, mod, f -> RelatedCard(r, i, r.anime.id == a.id, mod, f) { if (r.anime.id != a.id) ui.open(r.anime) } } }
        m.similar.value?.takeIf { it.isNotEmpty() }?.let { s -> Section("Похожее") { Strip(s, padStart() - 4.dp, 8.dp) { i, x, mod, f -> Cell(x, x.meta(), { ui.open(x) }, mod.width(108.dp), "sim:$i", onLong = { quickMenu(ui, x) }, onFocus = f) } } }
        Spacer(Modifier.height(60.dp))
    } }
}

@Composable
private fun Section(title: String, note: String = "", content: @Composable () -> Unit) = Column(Modifier.padding(bottom = 20.dp)) {
    Row(Modifier.padding(start = padStart(), bottom = 9.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) { H2(title); if (note.isNotEmpty()) T(note, 11.sp, color = LocalLook.current.mut) }
    content()
}

private fun episodesNote(a: Anime): String {
    if (a.status != "ongoing" || a.nextAt * 1000 < System.currentTimeMillis()) return ""
    val c = Calendar.getInstance().apply { timeInMillis = a.nextAt * 1000 }
    return "${a.aired + 1}-я выйдет ${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]} в %02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

@Composable
private fun Facts(d: Details) { val l = LocalLook.current; val a = d.anime
    Row(Modifier.padding(top = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (a.rating > 0) { if (l.manga) T("%.1f".format(a.rating), 12.sp, Modifier.background(Color(0xFF121014)).padding(horizontal = 7.dp, vertical = 1.dp), Color.White, FontWeight.Bold) else T("★ %.1f".format(a.rating), 12.sp, color = l.acc, w = FontWeight.SemiBold) }
        T(listOf(a.meta(), a.age, d.studios.take(2).joinToString()).filter { it.isNotBlank() }.joinToString(" · "), 12.sp, color = l.mut, lines = 1)
    }
    if (a.genres.isNotEmpty()) T(a.genres.take(6).joinToString(), 11.5.sp, Modifier.padding(top = 3.dp), l.mut, lines = 1)
}

@Composable
private fun Actions(ui: Ui, d: Details) {
    val u by ui.store.data.collectAsState(); val a = d.anime; val p = u.progress[a.id]; val fav = u.fav.any { it.id == a.id }; val wait = u.remind.any { it.id == a.id }
    val g = rememberGroup()
    Row(Modifier.group(g, 0, fresh = true), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (d.episodes.isEmpty()) Btn(if (wait) "Вы ждёте этот тайтл" else "Жду выхода", { ui.remind(a) }, Modifier.groupItem(g, 0), icon = if (wait) Ic.Check else Ic.Bell, main = true, key = "main")
        else Btn(when { p == null || p.hidden && a.isMovie -> if (a.isMovie) "Смотреть" else "Смотреть с ${d.episodes.first()} серии"; a.isMovie -> "Продолжить"; p.hidden -> "Пересмотреть ${p.ep} серию"; else -> "Продолжить с ${p.ep} серии" }, { ui.play(a.id) }, Modifier.groupItem(g, 0), icon = Ic.Play, main = true, key = "main")
        Btn(if (fav) "В избранном" else "В избранное", { ui.fav(a) }, Modifier.groupItem(g, 1), icon = if (fav) Ic.HeartOn else Ic.Heart, sel = fav, key = "fav")
    }
}

/** Короткое описание; если оно обрезано, по «ОК» открывается полное. */
@Composable
private fun Desc(ui: Ui, a: Anime, n: Int, modifier: Modifier) {
    val l = LocalLook.current; val text = a.desc.replace(Regex("\n+"), " ")
    if (text.isEmpty()) { T("Описания пока нет", 12.sp, modifier.padding(horizontal = 10.dp, vertical = 7.dp), l.mut); return }
    if (text.length <= n) { T(text, 12.sp, modifier.padding(horizontal = 10.dp, vertical = 7.dp), line = 1.45f); return }
    Tap({ ui.show("close") { FullText(ui, a) } }, modifier, "desc") { on ->
        Column(Modifier.background(if (on) l.foc else Color.Transparent, RoundedCornerShape(if (l.manga) 14.dp else 6.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) { T(cut(text, n), 12.sp, color = if (on) l.onFoc else l.fg, line = 1.45f) }
    }
}

@Composable
private fun BoxScope.FullText(ui: Ui, a: Anime) { val l = LocalLook.current
    Column(Modifier.align(Alignment.Center).width(620.dp).heightIn(max = 480.dp).background(l.sheet, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(3.dp, l.ink) else Modifier).padding(26.dp)) {
        T(a.title, 19.sp, w = FontWeight.Bold, head = true, lines = 2, line = 1.15f); Spacer(Modifier.height(12.dp))
        T(a.desc, if (a.desc.length > 1100) 11.sp else 13.sp, Modifier.weight(1f, false), line = 1.5f); Spacer(Modifier.height(16.dp)); Btn("Закрыть", { ui.hide() }, main = true, key = "close")
    }
}

@Composable
private fun KinoHead(ui: Ui, d: Details) = Column(Modifier.padding(start = padStart(), top = 52.dp, bottom = 26.dp).width(470.dp)) {
    T(d.anime.title, 30.sp, w = FontWeight.Bold, head = true, lines = 3, line = 1.06f); Facts(d); Spacer(Modifier.height(6.dp)); Desc(ui, d.anime, 240, Modifier.offset((-10).dp)); Spacer(Modifier.height(10.dp)); Actions(ui, d)
}

@Composable
private fun MangaHead(ui: Ui, d: Details) { val l = LocalLook.current
    Row(Modifier.padding(start = padStart(), end = 26.dp, top = 18.dp, bottom = 24.dp), Arrangement.spacedBy(24.dp)) {
        Panel(false, 0, Modifier.size(196.dp, 280.dp)) { Img(d.anime.poster, Modifier.fillMaxSize()) }
        Column(Modifier.weight(1f)) {
            T(d.anime.title, 25.sp, head = true, lines = 3, line = 1.15f); Facts(d); Spacer(Modifier.height(12.dp))
            // Реплика: пузырь с хвостом к обложке
            Box(Modifier.drawBehind { val y = 26.dp.toPx(); drawPath(Path().apply { moveTo(-14.dp.toPx(), y); lineTo(4.dp.toPx(), y - 9.dp.toPx()); lineTo(4.dp.toPx(), y + 9.dp.toPx()); close() }, l.ink) }
                .background(l.pan, RoundedCornerShape(20.dp)).border(2.5.dp, l.ink, RoundedCornerShape(20.dp)).padding(6.dp)) { Desc(ui, d.anime, 270, Modifier.padding(horizontal = 4.dp)) }
            Spacer(Modifier.height(16.dp)); Actions(ui, d)
        }
    }
}

const val CHUNK = 60
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeNumbers(ui: Ui, d: Details, extra: Set<String>) {
    val u by ui.store.data.collectAsState(); val p = u.progress[d.anime.id]; val parts = d.episodes.chunked(CHUNK); var part by rememberSaveable { mutableIntStateOf(0) }; val gp = rememberGroup(); val ge = remember(part) { GroupMemory() }
    Column(Modifier.padding(start = padStart(), end = 26.dp), Arrangement.spacedBy(9.dp)) {
        if (parts.size > 1) FlowRow(Modifier.group(gp, 0, fresh = true), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { parts.forEachIndexed { i, x -> Btn(if (x.size == 1) x[0] else "${x.first()}–${x.last()}", { part = i }, Modifier.groupItem(gp, i), sel = i == part, small = true, key = "part:$i") } }
        FlowRow(Modifier.group(ge, 0, fresh = true), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { parts.getOrElse(part) { emptyList() }.forEachIndexed { i, ep -> Num(ep, p != null && ep in p.seen, p?.ep == ep && !p.hidden, p?.part ?: 0f, "ep:$ep", ep in extra, Modifier.groupItem(ge, i)) { ui.play(d.anime.id, ep) } } }
    }
}

/** Номер серии в клетке: просмотренная залита, текущая залита по прогрессу. */
@Composable
private fun Num(ep: String, seen: Boolean, cur: Boolean, part: Float, key: String, extra: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val l = LocalLook.current; val shape = RoundedCornerShape(if (l.manga) 0.dp else 7.dp); val fill = if (!l.manga) l.acc.copy(.34f) else if (l.theme == "night") Color(0xFF5C5779) else l.bg.copy(.8f)
    Tap(onClick, modifier, key) { on ->
        Box(Modifier.graphicsLayer { if (on) { scaleX = 1.14f; scaleY = 1.14f; if (l.manga) rotationZ = -4f } }.widthIn(min = 45.dp).height(45.dp).clip(shape).background(if (on) (if (l.manga) l.acc else l.foc) else l.pan)
            .drawBehind { val k = if (seen) 1f else if (cur) part else 0f; if (!on && k > 0) drawRect(fill, Offset(0f, this.size.height * (1 - k)), Size(this.size.width, this.size.height * k)) }
            .then(if (l.manga) Modifier.border(if (cur && !on) 3.5.dp else 2.dp, if (cur && !on) l.acc else l.ink) else if (cur && !on) Modifier.border(2.dp, l.acc, shape) else Modifier).padding(horizontal = 6.dp), Alignment.Center) {
            if (extra) Box(Modifier.align(Alignment.TopEnd).offset(1.dp, 5.dp).size(6.dp).background(if (on) (if (l.manga) Color.White else l.onFoc) else l.acc, RoundedCornerShape(50)))
            T(ep, if (ep.length > 3) 12.sp else 16.sp, color = if (on) (if (l.manga) Color.White else l.onFoc) else l.fg, w = FontWeight.SemiBold, head = true, lines = 1)
        }
    }
}

@Composable
private fun RelatedCard(r: Related, i: Int, here: Boolean, mod: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    val l = LocalLook.current; val shape = RoundedCornerShape(l.r)
    Tap(onClick, mod.padding(top = if (l.manga) 8.dp else 0.dp), "rel:${r.anime.id}", onFocus = onFocus) { on ->
        val fg = if (on) l.onFoc else l.fg
        Row(Modifier.size(206.dp, 96.dp).background(if (on) l.foc else if (l.manga) l.pan else lerp(l.deep(Tint.color), l.fg, .14f), shape).then(if (l.manga) Modifier.border(2.dp, l.ink) else Modifier).clip(shape)) {
            Img(r.anime.poster, Modifier.width(64.dp).fillMaxHeight())
            Column(Modifier.padding(start = if (l.manga) 14.dp else 10.dp, end = 8.dp, top = 9.dp)) { T(r.relation, 9.5.sp, color = if (on) fg else if (here || !l.manga) l.acc else l.mut, w = FontWeight.SemiBold, lines = 1); T(r.anime.title, 11.sp, color = fg, w = FontWeight.Bold, lines = 3, line = 1.2f); T(listOf(if (r.anime.year > 0) "${r.anime.year}" else "", r.anime.typeName).filter { it.isNotEmpty() }.joinToString(" · "), 9.5.sp, color = if (on) fg else l.mut) }
        }
        if (l.manga) Outlined("${i + 1}", 24.sp, if (l.theme == "night") Color(0xFFFFD21F) else l.bg, Modifier.offset(5.dp, (-9).dp))
    }
}
