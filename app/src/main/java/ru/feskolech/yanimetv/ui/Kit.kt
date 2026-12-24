package ru.feskolech.yanimetv.ui

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.data.Anime

/* ---------- фокус ---------- */

/** Память фокуса одного экрана: какой элемент был выбран и какой нужно вернуть после «Назад». */
class Page {
    var last: String? = null
    var pending by mutableStateOf<String?>(null)
    val reg = HashMap<String, FocusRequester>()
    val bag = HashMap<String, Any>()
    @Suppress("UNCHECKED_CAST") fun <T : Any> keep(k: String, make: () -> T): T = bag.getOrPut(k, make) as T
    fun focus(key: String): Boolean = reg[key]?.let { r -> runCatching { r.requestFocus() }.isSuccess } == true
}

val LocalPage = staticCompositionLocalOf { Page() }

/** Всё, на чём может стоять фокус пульта. ОК срабатывает на отпускании, удержание открывает быстрое меню. */
@Composable
fun Tap(onClick: () -> Unit, modifier: Modifier = Modifier, key: String? = null, onLong: (() -> Unit)? = null, onFocus: (() -> Unit)? = null, align: Alignment = Alignment.TopStart, content: @Composable BoxScope.(Boolean) -> Unit) {
    val page = LocalPage.current; val fr = remember { FocusRequester() }
    var on by remember { mutableStateOf(false) }
    val st = remember { BooleanArray(2) } // [0] нажатие началось здесь, [1] уже сработало удержание
    if (key != null) {
        DisposableEffect(key, page) { page.reg[key] = fr; onDispose { if (page.reg[key] === fr) page.reg.remove(key) } }
        if (page.pending == key) LaunchedEffect(Unit) { withFrameNanos { }; runCatching { fr.requestFocus() }; page.pending = null }
    }
    Box(
        modifier.focusRequester(fr).onFocusChanged { f -> if (f.isFocused != on) { on = f.isFocused; st[0] = false; if (on) { if (key != null) page.last = key; onFocus?.invoke() } } }
            .onPreviewKeyEvent { e ->
                val n = e.nativeKeyEvent
                if (n.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && n.keyCode != KeyEvent.KEYCODE_ENTER && n.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (n.keyCode == KeyEvent.KEYCODE_MENU && onLong != null) { if (n.action == KeyEvent.ACTION_UP) onLong(); true } else false
                } else {
                    if (n.action == KeyEvent.ACTION_DOWN) { if (n.repeatCount == 0) { st[0] = true; st[1] = false } else if (st[0] && !st[1] && onLong != null) { st[1] = true; onLong() } }
                    else if (st[0]) { st[0] = false; if (!st[1]) onClick() }
                    true
                }
            }
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        align,
    ) { content(on) }
}

/** Группа, в которую фокус при входе стрелкой возвращается на прошлое место. */
class GroupMemory { internal val items = HashMap<Int, FocusRequester>(); internal var last = -1 }

@Composable fun rememberGroup() = remember { GroupMemory() }

/** [fresh]: сверху всегда попадаем на первый элемент, а снизу возвращаемся туда, где были. */
fun Modifier.group(m: GroupMemory, first: Int = 0, fresh: Boolean = false): Modifier = focusProperties {
    onEnter = { val d = requestedFocusDirection; if (d == FocusDirection.Up || d == FocusDirection.Down) (m.items[m.last].takeIf { !fresh || d == FocusDirection.Up } ?: m.items[first].takeIf { !fresh || d == FocusDirection.Down })?.let { r -> runCatching { r.requestFocus() } } }
}.focusGroup()

@Composable
fun Modifier.groupItem(m: GroupMemory, i: Int): Modifier {
    val r = remember { FocusRequester() }
    DisposableEffect(m, i) { m.items[i] = r; onDispose { if (m.items[i] === r) m.items.remove(i) } }
    return focusRequester(r).onFocusChanged { if (it.isFocused) m.last = i }
}

/** Фокус не выходит за пределы панели или окна. */
fun Modifier.trap(open: () -> Boolean = { false }): Modifier = focusProperties { onExit = { if (!open() && requestedFocusDirection != FocusDirection.Exit) cancelFocusChange() } }.focusGroup()

@OptIn(ExperimentalFoundationApi::class)
private class Spec(val f: (Float, Float, Float) -> Float) : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = f(offset, size, containerSize) }

/** Прокрутка страниц: выбранный элемент держится в стороне от краёв, соседний ряд всегда виден. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KeepInView(margin: Float = .2f, content: @Composable () -> Unit) {
    val s = remember(margin) { Spec { o, s, c -> val m = minOf(c * margin, maxOf(0f, (c - s) / 2)); if (o < m) o - m else if (o + s > c - m) o + s - c + m else 0f } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides s, content = content)
}
/** В лентах прокруткой управляем сами: выбранная карточка всегда у левого края. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoAutoScroll(content: @Composable () -> Unit) { val s = remember { Spec { _, _, _ -> 0f } }; CompositionLocalProvider(LocalBringIntoViewSpec provides s, content = content) }

/** Фокус вернулся в шапку: показываем её целиком, а не только выбранную кнопку. */
@Composable
fun Modifier.topOf(scroll: ScrollState): Modifier { val sc = rememberCoroutineScope(); return onFocusChanged { if (it.hasFocus && scroll.value > 0) sc.launch { withFrameNanos { }; scroll.animateScrollTo(0, tween(260)) } } }

/* ---------- текст, картинки, кнопки ---------- */

@Composable
fun T(text: String, size: TextUnit = 12.sp, modifier: Modifier = Modifier, color: Color = LocalLook.current.fg, w: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, head: Boolean = false, line: Float = 1.35f, align: TextAlign = TextAlign.Start, deco: TextDecoration? = null) {
    val l = LocalLook.current
    BasicText(text, modifier, TextStyle(color, size, if (head && l.manga) FontWeight.Normal else w, fontFamily = if (head) l.head else l.body, lineHeight = size * line, textAlign = align, textDecoration = deco, letterSpacing = if (head) (-.01f * size.value).sp else 0.sp), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** Картинка с запасной: кадры серий есть не всегда, а AVIF открывают только новые версии Android. */
@Composable
fun Img(url: String?, modifier: Modifier = Modifier, fallback: String? = null, top: Boolean = false) {
    val spare = fallback != null && fallback != url; var bad by remember(url) { mutableStateOf(url.isNullOrEmpty()) }; var ready by remember(url) { mutableStateOf(false) }
    // Кадры иногда грузятся по нескольку секунд: до этого на их месте постер, а не пустая плашка
    Box(modifier) {
        if (spare && !ready) Pic(fallback, if (bad || top) Alignment.TopCenter else Alignment.Center)
        if (!bad) Pic(url, if (top) Alignment.TopCenter else Alignment.Center, if (spare) 1 else 5, { ready = true }) { if (spare) bad = true }
    }
}

/** Одна ошибка сети не должна оставить карточку пустой навсегда: пробуем ещё, каждый раз чуть позже. */
@Composable
private fun BoxScope.Pic(url: String?, align: Alignment, tries: Int = 5, ok: () -> Unit = {}, fail: () -> Unit = {}) {
    var n by remember(url) { mutableIntStateOf(0) }; var lost by remember(url) { mutableStateOf(false) }
    if (lost) LaunchedEffect(Unit) { delay(500L * (n + 1)); n++; lost = false }
    key(n) { AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = align, onSuccess = { ok() }, onError = { if (n + 1 < tries) lost = true else fail() }) }
}

/** Самый живой цвет постера. Считается один раз на уменьшенной копии. */
@Composable
fun rememberTint(url: String): Color {
    val ctx = LocalContext.current
    Tint.known[url]?.let { return it }
    LaunchedEffect(url) {
        if (url.isEmpty()) return@LaunchedEffect
        val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).size(48).allowHardware(false).build())
        if (r is SuccessResult) Tint.known[url] = vivid(r.image.toBitmap(24, 36, Bitmap.Config.ARGB_8888))
    }
    return Tint.color
}

private fun vivid(b: Bitmap): Color {
    val w = FloatArray(12); val rgb = Array(12) { FloatArray(3) }; val h = FloatArray(3)
    for (y in 0 until b.height) for (x in 0 until b.width) {
        val p = b.getPixel(x, y); android.graphics.Color.colorToHSV(p, h); val l = h[2] * (1 - h[1] / 2); val k = h[1] * h[2] * (1 - kotlin.math.abs(l - .5f) * 1.4f)
        if (k <= .05f) continue; val i = (h[0] / 30f).toInt().coerceIn(0, 11); w[i] += k; rgb[i][0] += k * (p shr 16 and 255); rgb[i][1] += k * (p shr 8 and 255); rgb[i][2] += k * (p and 255)
    }
    val i = w.indices.maxBy { w[it] }; if (w[i] < 4f) return Color(0xFF7A6A66)
    android.graphics.Color.RGBToHSV((rgb[i][0] / w[i]).toInt(), (rgb[i][1] / w[i]).toInt(), (rgb[i][2] / w[i]).toInt(), h)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(h[0], h[1].coerceIn(.35f, .8f), h[2].coerceIn(.5f, .8f))))
}

@Composable
fun Bar(part: Float, modifier: Modifier = Modifier, h: Dp = 3.dp) { val l = LocalLook.current; Box(modifier.fillMaxWidth().height(h).background(Color(0x99000000))) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(l.acc)) } }

/** Кнопка и переключатель. Вид берётся из стиля: в «Кинозале» мягкая, в «Манге» с тушью и тенью. */
@Composable
fun Btn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Ic? = null, main: Boolean = false, sel: Boolean = false, small: Boolean = false, key: String? = null, off: Boolean = false, swatch: List<Color>? = null, onFocus: (() -> Unit)? = null) {
    val l = LocalLook.current
    Tap(onClick, modifier, key ?: "b:$text", onFocus = onFocus) { on ->
        val bg = when { on -> l.foc; main -> l.acc; l.manga && sel -> if (l.theme == "night") Color.White else l.ink; else -> l.pan }
        val fg = when { on -> l.onFoc; main -> l.onAcc; l.manga && sel -> if (l.theme == "night") l.bg else Color.White; else -> l.fg }
        val shape = RoundedCornerShape(l.r)
        Row(
            Modifier.then(if (l.manga && on) Modifier.offset((-2).dp, (-2).dp).drawBehind { drawRect(if (l.theme == "night") Color.White else l.ink, Offset(4.dp.toPx(), 4.dp.toPx())) } else Modifier)
                .background(if (l.manga && main && !on) l.acc else bg, shape).then(if (l.manga) Modifier.border(2.dp, l.ink) else if (sel && !on) Modifier.border(1.5.dp, l.acc, shape) else Modifier)
                .height(if (small) 28.dp else 34.dp).padding(horizontal = if (small) 11.dp else 15.dp),
            Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
        ) {
            if (swatch != null) Box(Modifier.size(12.dp).background(if (swatch.size > 2) Brush.sweepGradient(swatch) else Brush.linearGradient(swatch), RoundedCornerShape(50)).border(1.dp, Color.White.copy(.6f), RoundedCornerShape(50)))
            if (icon != null) Icon(icon, fg, if (small) 12.dp else 14.dp)
            T(text, if (small) 11.5.sp else 12.5.sp, color = fg, w = FontWeight.SemiBold, lines = 1, deco = if (off) TextDecoration.LineThrough else null)
        }
    }
}

@Composable
fun H1(text: String, modifier: Modifier = Modifier) = T(text, 27.sp, modifier, w = FontWeight.Bold, head = true, line = 1.1f, lines = 2)
@Composable
fun H2(text: String, modifier: Modifier = Modifier) = T(text, if (LocalLook.current.manga) 18.sp else 15.5.sp, modifier, w = FontWeight.Bold, head = true, line = 1.15f, lines = 1)

@Composable
fun Message(text: String, retry: (() -> Unit)? = null) = Column(Modifier.padding(vertical = 30.dp), Arrangement.spacedBy(14.dp)) { T(text, 14.sp); if (retry != null) Btn("Повторить", retry, main = true, key = "retry") }

/** Три точки: загрузка. */
@Composable
fun Dots(modifier: Modifier = Modifier, color: Color = LocalLook.current.fg) {
    var n by remember { mutableIntStateOf(0) }; LaunchedEffect(Unit) { while (true) { delay(260); n = (n + 1) % 3 } }
    Row(modifier, Arrangement.spacedBy(6.dp)) { repeat(3) { Box(Modifier.size(8.dp).background(color.copy(if (it == n) 1f else .3f), RoundedCornerShape(50))) } }
}

/* ---------- карточки ---------- */

/** Панель манги: косой край, рамка тушью, в фокусе линии скорости. kind: 0 левая, 1 и 2 чередуются, -1 прямая. */
@Composable
fun Panel(on: Boolean, kind: Int, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val l = LocalLook.current; val cut = 15.dp
    val shape = remember(kind) { GenericShape { s, _ -> val k = if (kind < 0) 0f else cut.value * (s.height / 155f).coerceIn(1f, 6f)
        when (kind) { 0 -> { moveTo(0f, 0f); lineTo(s.width, 0f); lineTo(s.width - k, s.height); lineTo(0f, s.height) } 1 -> { moveTo(k, 0f); lineTo(s.width - k, 0f); lineTo(s.width, s.height); lineTo(0f, s.height) }
            2 -> { moveTo(0f, 0f); lineTo(s.width, 0f); lineTo(s.width - k, s.height); lineTo(k, s.height) } 3 -> { moveTo(k, 0f); lineTo(s.width, 0f); lineTo(s.width - k, s.height); lineTo(0f, s.height) } else -> { lineTo(s.width, 0f); lineTo(s.width, s.height); lineTo(0f, s.height) } }; close() } }
    Box(modifier.clip(shape).background(if (on) l.acc else l.ink).padding(if (on) 4.dp else 3.dp).clip(shape)) { content(); if (on) SpeedLines() }
}

@Composable
private fun BoxScope.SpeedLines() = Canvas(Modifier.matchParentSize()) {
    val c = Offset(size.width / 2, size.height / 2); val r = size.maxDimension
    for (i in 0 until 60) rotate(i * 6f + (i * 37 % 5) * .5f, c) { val from = minOf(size.width, size.height) * (.52f + (i * 13 % 7) * .03f); drawPath(Path().apply { moveTo(c.x + from, c.y); lineTo(c.x + r, c.y - 2.2.dp.toPx()); lineTo(c.x + r, c.y + 2.2.dp.toPx()); close() }, Color.White.copy(.75f)) }
}

/** Номер серии крупной обводкой. */
@Composable
fun Outlined(text: String, size: TextUnit, fill: Color, modifier: Modifier = Modifier) {
    val l = LocalLook.current; val st = TextStyle(fontSize = size, fontFamily = l.head, lineHeight = size)
    Box(modifier) { BasicText(text, style = st.copy(color = Color(0xFF121014), drawStyle = Stroke(with(androidx.compose.ui.platform.LocalDensity.current) { 7.dp.toPx() }, join = StrokeJoin.Round))); BasicText(text, style = st.copy(color = fill)) }
}

/** Подпись-плашка манги. */
@Composable
fun Caption(title: String, sub: String, on: Boolean, modifier: Modifier = Modifier) {
    val l = LocalLook.current; val ink = Color(0xFF121014)
    Column(modifier.background(if (on) ink else Color.White).border(1.5.dp, l.ink).padding(horizontal = 7.dp, vertical = 4.dp)) {
        T(title, 10.sp, color = if (on) Color.White else ink, w = FontWeight.Bold, lines = 2, line = 1.2f); if (sub.isNotEmpty()) T(sub, 9.sp, color = if (on) Color.White else ink, lines = 1, line = 1.25f)
    }
}

/** Карточка тайтла в сетках и коротких рядах. */
@Composable
fun Cell(a: Anime, sub: String, onClick: () -> Unit, modifier: Modifier = Modifier, key: String? = null, badge: String = if (a.rating > 0) "%.1f".format(a.rating) else "", onLong: (() -> Unit)? = null, onFocus: (() -> Unit)? = null) {
    val l = LocalLook.current
    Tap(onClick, modifier, key, onLong, onFocus) { on ->
        val s by animateFloatAsState(if (on) 1.05f else 1f, tween(140), label = "cell")
        if (l.manga) Box(Modifier.graphicsLayer { scaleX = s; scaleY = s; rotationZ = (s - 1f) * -28f }.padding(top = 5.dp, end = 3.dp, bottom = 4.dp)) {
            Panel(on, -1, Modifier.fillMaxWidth().aspectRatio(.69f)) { Img(a.poster, Modifier.fillMaxSize()) }
            if (badge.isNotEmpty()) T(badge, 11.sp, Modifier.align(Alignment.TopEnd).offset(4.dp, (-5).dp).background(l.acc).border(1.5.dp, l.ink).padding(horizontal = 6.dp, vertical = 2.dp), Color.White, head = true, line = 1.1f, lines = 1)
            Caption(a.title, sub, on, Modifier.align(Alignment.BottomStart).offset((-3).dp, 4.dp).padding(end = 6.dp))
        } else Column {
            Box(Modifier.graphicsLayer { scaleX = s; scaleY = s }.then(if (on) Modifier.border(2.dp, l.foc, RoundedCornerShape(9.dp)).padding(4.dp) else Modifier.padding(4.dp)).clip(RoundedCornerShape(6.dp)).background(l.pan)) {
                Img(a.poster, Modifier.fillMaxWidth().aspectRatio(.667f))
                if (badge.isNotEmpty()) T(badge, 9.5.sp, Modifier.align(Alignment.TopEnd).padding(5.dp).background(Color(0xBF000000), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp), Color.White, FontWeight.SemiBold, 1, line = 1.2f)
            }
            T(a.title, 10.5.sp, Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp), w = FontWeight.SemiBold, lines = 2, line = 1.25f)
            if (sub.isNotEmpty()) T(sub, 9.5.sp, Modifier.padding(start = 4.dp), l.mut, lines = 1)
        }
    }
}
