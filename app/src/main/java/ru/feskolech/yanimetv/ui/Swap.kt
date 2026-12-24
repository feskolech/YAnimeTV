package ru.feskolech.yanimetv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/*
 * Переход в «Мангу» (в «Кинозал» ведёт киноплёнка, см. Film.kt). Заставка закрывает экран, под ней меняется стиль, потом она уходит тем же путём, каким пришла.
 * Всё нарисовано на сетке 960×540, как и остальной интерфейс. Если в системе отключены анимации, стиль меняется сразу.
 */

private const val W = 960f
private const val H = 540f
private val Out = CubicBezierEasing(.23f, 1f, .32f, 1f)
private val InOut = CubicBezierEasing(.77f, 0f, .175f, 1f)
private val Pop = CubicBezierEasing(.34f, 1.56f, .64f, 1f)
private val Black = Color(0xFF121014)

/** Доля пути на отрезке [a, b] общей шкалы. */
private fun seg(t: Float, a: Float, b: Float, e: Easing = LinearEasing) = e.transform(((t - a) / (b - a)).coerceIn(0f, 1f))

@Composable
fun StyleSwap(ui: Ui) {
    val to = ui.swap?.takeIf { it == "manga" } ?: return
    val look = remember(to) { lookOf(ui.store.data.value.settings.copy(style = to)) }
    val px = LocalWindowInfo.current.containerSize
    val cover = remember(to) { Animatable(0f) }; val hold = remember(to) { Animatable(0f) }; val leave = remember(to) { Animatable(0f) }
    var panels by remember(to) { mutableStateOf<List<InkPanel>>(emptyList()) }
    LaunchedEffect(to) {
        panels = withContext(Dispatchers.Default) { inkPanels(look, max(px.width / W, px.height / H).coerceIn(.5f, 2f)) }
        cover.animateTo(1f, tween(640, easing = LinearEasing))
        ui.store.settings { it.copy(style = to) }
        // Новый стиль собирается здесь, под закрытой заставкой
        repeat(3) { withFrameNanos { } }
        hold.animateTo(1f, tween(1000, easing = LinearEasing))
        leave.animateTo(1f, tween(600, easing = LinearEasing))
        ui.swap = null
    }
    val tm = rememberTextMeasurer()
    fun text(s: String, size: Float) = tm.measure(s, TextStyle(fontSize = size.sp, fontFamily = Dela), density = Density(1f, 1f))
    val word = remember(to) { text("МАНГА!", 104f) }
    val sfx = remember(to) { listOf(text("ВЖУХ!", 58f), text("БАМ!", 66f)) }
    val bursts = remember(to) { List(3) { burst(it) } }
    Canvas(Modifier.fillMaxSize()) {
        val k = max(size.width / W, size.height / H)
        withTransform({ translate((size.width - W * k) / 2f, (size.height - H * k) / 2f); scale(k, k, Offset.Zero) }) {
            mangaPage(look, panels, bursts, word, sfx, cover.value, hold.value, leave.value)
        }
    }
}

/* ---------- в «Мангу»: страница собирается из кадров ---------- */

/** Кадр, заранее отрисованный в картинку: растр из сотен точек нельзя рисовать каждый кадр. */
private class InkPanel(val img: ImageBitmap, val at: Offset, val scale: Float, val from: Offset, val inner: Path)

private fun split(x: Float) = 290f - 65f * x / W

private fun inkPanels(l: Look, k: Float): List<InkPanel> {
    val paper = if (l.theme == "night") Color(0xFFE9E6F2) else Color.White
    fun p(x: Float) = Offset(x, split(x))
    val m = 3f
    val shapes = listOf(
        listOf(Offset(-m, -m), Offset(575f, -m), p(470f), Offset(-m, split(0f))) to Offset(-1000f, 0f),
        listOf(Offset(575f, -m), Offset(W + m, -m), Offset(W + m, split(W)), p(470f)) to Offset(0f, -560f),
        listOf(Offset(-m, split(0f)), p(300f), Offset(360f, H + m), Offset(-m, H + m)) to Offset(-700f, 0f),
        listOf(p(300f), p(700f), Offset(640f, H + m), Offset(360f, H + m)) to Offset(0f, 560f),
        listOf(p(700f), Offset(W + m, split(W)), Offset(W + m, H + m), Offset(640f, H + m)) to Offset(700f, 0f),
    )
    return shapes.mapIndexed { i, (outer, from) ->
        val ip = poly(inset(outer, 8f))
        // Чуть шире кадра, чтобы на стыках не просвечивал старый экран
        val box = Rect(outer.minOf { it.x } - 1f, outer.minOf { it.y } - 1f, outer.maxOf { it.x } + 1f, outer.maxOf { it.y } + 1f)
        val img = ImageBitmap(ceil(box.width * k).toInt(), ceil(box.height * k).toInt())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(img.width.toFloat(), img.height.toFloat())) {
            withTransform({ scale(k, k, Offset.Zero); translate(-box.left, -box.top) }) {
                val op = poly(outer); drawPath(op, paper); drawPath(op, paper, style = Stroke(1.5f))
                clipPath(ip) {
                    when (i) {
                        0 -> { drawRect(l.bg, box.topLeft, box.size); dots(box, l.dot, Offset(0f, 0f), 620f, 13f, 7.4f) }
                        1 -> { drawRect(Color.White, box.topLeft, box.size); rays(Offset(690f, 170f), 92f, 7) }
                        2 -> drawRect(Black, box.topLeft, box.size)
                        3 -> { drawRect(l.fixedAcc ?: Black, box.topLeft, box.size); dots(box, Black.copy(.55f), Offset(500f, 560f), 330f, 11f, 6.2f) }
                        else -> { drawRect(Color.White, box.topLeft, box.size); dots(box, Black, Offset(960f, 540f), 400f, 10f, 6.4f) }
                    }
                }
                drawPath(ip, Black, style = Stroke(5f, join = StrokeJoin.Miter))
            }
        }
        InkPanel(img, box.topLeft, k, from, ip)
    }
}

private fun poly(p: List<Offset>) = Path().apply { p.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; close() }

/** Выпуклый многоугольник (по часовой стрелке), сжатый внутрь на d. */
private fun inset(p: List<Offset>, d: Float): List<Offset> {
    val e = p.indices.map { i -> val a = p[i]; val v = p[(i + 1) % p.size] - a; val n = Offset(-v.y, v.x) / v.getDistance(); a + n * d to v }
    return e.indices.map { i ->
        val (a, u) = e[(i + e.size - 1) % e.size]; val (b, v) = e[i]
        a + u * (((b.x - a.x) * v.y - (b.y - a.y) * v.x) / (u.x * v.y - u.y * v.x))
    }
}

/** Скринтон: точки мельчают по мере удаления от угла. */
private fun DrawScope.dots(b: Rect, c: Color, from: Offset, reach: Float, step: Float, r: Float) {
    var row = 0; var y = b.top
    while (y < b.bottom + step) {
        var x = b.left + if (row % 2 == 0) 0f else step / 2
        while (x < b.right + step) { val q = r * (1f - hypot(x - from.x, y - from.y) / reach); if (q > .5f) drawCircle(c, q, Offset(x, y)); x += step }
        y += step * .62f; row++
    }
}

/** Линии концентрации: сходятся к точке и обрываются на разном расстоянии от неё. */
private fun DrawScope.rays(o: Offset, hole: Float, seed: Int) {
    val rnd = Random(seed); var a = 0f; val path = Path(); val rad = PI.toFloat() / 180f
    while (a < 360f) {
        val r = a * rad; val w = (.5f + rnd.nextFloat() * 1.9f) * rad; val h = hole + rnd.nextFloat() * 90f
        path.moveTo(o.x + cos(r) * h, o.y + sin(r) * h); path.lineTo(o.x + cos(r - w) * 900f, o.y + sin(r - w) * 900f); path.lineTo(o.x + cos(r + w) * 900f, o.y + sin(r + w) * 900f); path.close()
        a += 2.6f + rnd.nextFloat() * 4.4f
    }
    drawPath(path, Black)
}

/** Рваный «взрыв» под надписью. Три варианта чередуются, и контур дрожит, как в рисованной анимации. */
private fun burst(seed: Int): Path {
    val rnd = Random(seed * 31 + 5); val n = 22
    return poly(List(n * 2) { i -> val a = i * PI.toFloat() / n; val q = if (i % 2 == 0) .88f + rnd.nextFloat() * .24f else .66f + rnd.nextFloat() * .06f; Offset(cos(a) * 370f * q, sin(a) * 178f * q) })
}

private fun DrawScope.mangaPage(l: Look, panels: List<InkPanel>, bursts: List<Path>, word: TextLayoutResult, sfx: List<TextLayoutResult>, cover: Float, hold: Float, leave: Float) {
    panels.forEachIndexed { i, p ->
        val back = (panels.size - 1 - i) * .07f
        val far = if (leave > 0f) seg(leave, .1f + back, .72f + back, InOut) else 1f - seg(cover, i * .11f, .56f + i * .11f, Out)
        if (far >= 1f) return@forEachIndexed
        translate(p.from.x * far, p.from.y * far) {
            withTransform({ translate(p.at.x, p.at.y); scale(1f / p.scale, 1f / p.scale, Offset.Zero) }) { drawImage(p.img) }
            if (i == 2) clipPath(p.inner) { streaks(cover + hold * 1.6f + leave) }
            if (i == 0) shout(sfx[0], Offset(150f, 88f), -11f, Color.White, seg(cover, .5f, .8f))
            if (i == 4) shout(sfx[1], Offset(818f, 450f), 8f, if (l.theme == "night") Color(0xFFFFD21F) else l.bg, seg(cover, .8f, 1f))
        }
    }
    val pop = seg(hold, 0f, .24f, Pop); val gone = seg(leave, 0f, .24f, Out)
    val alpha = seg(hold, 0f, .08f) * (1f - gone); if (alpha <= 0f) return
    val s = (.72f + .28f * pop) * (1f - .08f * gone)
    withTransform({ translate(W / 2, H / 2); rotate(-5f, Offset.Zero); scale(s, s, Offset.Zero) }) {
        val b = bursts[(hold * 9f).toInt() % bursts.size]
        translate(9f, 11f) { drawPath(b, Black, alpha) }
        drawPath(b, Color.White, alpha); drawPath(b, Black, alpha, Stroke(6f, join = StrokeJoin.Miter))
        val at = Offset(-word.size.width / 2f, -word.size.height / 2f - 12f); val line = Stroke(18f, join = StrokeJoin.Round)
        drawText(word, Black, at + Offset(5f, 7f), alpha, drawStyle = line); drawText(word, Black, at, alpha, drawStyle = line)
        // TextLayoutResult запоминает последний стиль рисования, поэтому заливку просим явно
        drawText(word, l.fixedAcc ?: Color.White, at, alpha, drawStyle = Fill)
        // Мазок туши под надписью и есть полоса загрузки
        brush(seg(hold, .2f, .92f, InOut), alpha)
    }
}

private fun DrawScope.shout(t: TextLayoutResult, c: Offset, deg: Float, fill: Color, p: Float) {
    if (p <= 0f) return
    val s = .7f + .3f * Pop.transform(p); val a = (p * 3f).coerceAtMost(1f)
    withTransform({ translate(c.x, c.y); rotate(deg, Offset.Zero); scale(s, s, Offset.Zero) }) {
        val at = Offset(-t.size.width / 2f, -t.size.height / 2f)
        drawText(t, Black, at, a, drawStyle = Stroke(12f, join = StrokeJoin.Round)); drawText(t, fill, at, a, drawStyle = Fill)
    }
}

private fun DrawScope.streaks(t: Float) {
    for (i in 0 until 16) {
        val z = (i * .618f) % 1f; val len = 70f + 150f * z; val x = ((t * (1.1f + z) + z * 3.7f) % 1f) * (420f + len) - len; val y = 282f + i * 17f
        val w = 1.2f + 3.2f * ((i * .37f) % 1f)
        drawPath(Path().apply { moveTo(x, y); lineTo(x + len, y - w / 2 - len * .07f); lineTo(x + len, y + w / 2 - len * .07f); close() }, Color.White)
    }
}

private fun DrawScope.brush(p: Float, alpha: Float) {
    if (p <= 0f) return
    val x0 = -218f; val x1 = x0 + 436f * p; val y = 72f; val n = 28
    val path = Path().apply {
        moveTo(x0, y + 2f)
        for (i in 0..n) { val q = i / n.toFloat(); lineTo(x0 + (x1 - x0) * q, y - 5f - 4f * sin(q * 2.6f) + sin(i * 2.3f)) }
        lineTo(x1 + 9f, y - 2f); lineTo(x1 + 2f, y + 1f); lineTo(x1 + 13f, y + 4f)
        for (i in n downTo 0) { val q = i / n.toFloat(); lineTo(x0 + (x1 - x0) * q, y + 5f + 2.5f * sin(q * 3f) + sin(i * 1.7f)) }
        close()
    }
    drawPath(path, Black, alpha)
}
