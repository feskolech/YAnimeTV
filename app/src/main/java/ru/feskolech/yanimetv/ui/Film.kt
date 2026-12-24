package ru.feskolech.yanimetv.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Переход в «Кинозал»: экран оказывается кадром киноплёнки, она проносится мимо постеров и останавливается на новом виде приложения.
 * Старый и новый экран на плёнке живые: это само приложение, сдвинутое в нужный кадр. Стиль меняется, пока его кадра не видно.
 */

private const val W = 960f
private const val H = 540f
private const val LAST = 9
private const val STEP = 1010f
private val Turn = CubicBezierEasing(.77f, 0f, .175f, 1f)
private val Run = CubicBezierEasing(.62f, 0f, .12f, 1f)
private fun part(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

class Film(private val ui: Ui) {
    val t = Animatable(0f)
    /** В каком кадре стоит приложение: в первом старый стиль, в последнем новый. */
    var at by mutableIntStateOf(0)
    val frames = mutableStateMapOf<Int, List<ImageBitmap>>()

    val pos get() = LAST * Run.transform(part(t.value, .09f, .88f))
    val far get() = min(Turn.transform(part(t.value, 0f, .25f)), 1f - Turn.transform(part(t.value, .74f, 1f)))
    val zoom get() = 1f - .54f * far
    val angle get() = -8.6f * far

    /** Постеры берём из избранного, истории и расписания: они обычно уже в кэше. */
    suspend fun load(ctx: Context) = coroutineScope {
        val d = ui.store.now; val more = runCatching { ui.api.schedule() }.getOrDefault(emptyList()).sortedByDescending { it.rating }
        val urls = (d.progress.values.sortedByDescending { it.at }.map { it.anime.poster } + d.fav.map { it.poster } + more.map { it.poster }).filter { it.isNotEmpty() }.distinct().take((LAST - 1) * 3)
        urls.chunked(3).filter { it.size == 3 }.forEachIndexed { i, row -> launch {
            val l = row.map { u -> async { (SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(u).size(360, 510).build()) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap() } }.awaitAll().filterNotNull()
            if (l.size == 3) frames[i + 1] = l
        } }
    }
}

/** Ставит приложение в его кадр на плёнке. */
fun Modifier.onFilm(ui: Ui) = graphicsLayer {
    val f = ui.film ?: return@graphicsLayer; val z = f.zoom; val k = f.at - f.pos; val d = k * STEP / W * size.width * z; val a = f.angle * Math.PI.toFloat() / 180f
    scaleX = z; scaleY = z; rotationZ = f.angle; translationX = d * cos(a); translationY = d * sin(a); alpha = if (abs(k) > 2.4f) 0f else 1f; clip = true
}

@Composable
fun FilmStrip(ui: Ui) {
    val f = ui.film ?: return; val ctx = LocalContext.current
    LaunchedEffect(f) {
        val load = ui.scope.launch { f.load(ctx) }
        coroutineScope {
            launch { f.t.animateTo(1f, tween(2900, easing = LinearEasing)) }
            snapshotFlow { f.pos }.first { it >= LAST / 2f }
            ui.store.settings { it.copy(style = "kino") }; f.at = LAST
        }
        load.cancel(); ui.film = null; ui.swap = null
    }
    val tm = rememberTextMeasurer(); val mark = remember { tm.measure("YANIME", TextStyle(Color(0xFFFFB347), 21.sp, FontWeight.Bold, fontFamily = Geologica), density = Density(1f, 1f)) }
    val base = remember { Path().apply {
        fillType = PathFillType.EvenOdd; addRect(Rect(-STEP / 2 - 1f, -352f, STEP / 2 + 1f, 352f))
        for (i in 0 until 8) for (s in listOf(-1, 1)) { val x = -STEP / 2 + i * STEP / 8 + 38f; addRoundRect(RoundRect(x, s * 312f - 21f, x + 52f, s * 312f + 21f, CornerRadius(10f))) }
    } }
    val glow = Tint.color
    Canvas(Modifier.fillMaxSize()) {
        val k = max(size.width / W, size.height / H); val far = f.far; val p = f.pos
        drawRect(Color(0xFF070709)); drawRect(Brush.radialGradient(listOf(glow.copy(.38f * far), Color.Transparent), center, size.width * .66f))
        // Две тусклые ленты позади едут навстречу и дают глубину
        side(f, base, k, .2f, -184f, f.angle * .4f, 40f - p * 1.5f); side(f, base, k, .24f, 200f, f.angle * .7f, 40f + p * 1.5f)
        withTransform({ translate(center.x, center.y); rotate(f.angle, Offset.Zero); scale(k * f.zoom, k * f.zoom, Offset.Zero) }) {
            val v = (LAST * (Run.transform(part(f.t.value + .006f, .09f, .88f)) - Run.transform(part(f.t.value, .09f, .88f)))).coerceAtLeast(0f)
            for (i in floor(p).toInt() - 2..floor(p).toInt() + 3) withTransform({ translate((i - p) * STEP, 0f) }) { cell(f, i, base, mark, v) }
        }
    }
}

private fun DrawScope.cell(f: Film, i: Int, base: Path, mark: TextLayoutResult?, blur: Float) {
    drawPath(base, Color(0xFF141015)); if (i != f.at) drawRect(Color(0xFF1D181F), Offset(-W / 2, -H / 2), Size(W, H))
    if (mark != null) drawText(mark, topLeft = Offset(-STEP / 2 + 24f, -300f))
    if (i == f.at) return
    f.frames[i]?.forEachIndexed { n, b ->
        val x = -W / 2 + n * W / 3; poster(b, x, 1f)
        // На скорости постеры смазываются вдоль ленты
        if (blur > .03f) for (g in 1..2) poster(b, x + g * blur * STEP * .35f, .34f)
    }
}

private fun DrawScope.poster(b: ImageBitmap, x: Float, alpha: Float) {
    val w = W / 3; val s = max(w / b.width, H / b.height); val sw = (w / s).roundToInt().coerceIn(1, b.width); val sh = (H / s).roundToInt().coerceIn(1, b.height)
    drawImage(b, IntOffset((b.width - sw) / 2, (b.height - sh) / 2), IntSize(sw, sh), IntOffset(x.roundToInt(), (-H / 2).roundToInt()), IntSize(w.roundToInt(), H.roundToInt()), alpha)
}

private fun DrawScope.side(f: Film, base: Path, k: Float, s: Float, y: Float, angle: Float, off: Float) {
    if (f.far <= 0f) return
    withTransform({ translate(center.x, center.y + y * k); rotate(angle, Offset.Zero); scale(k * s, k * s, Offset.Zero) }) {
        for (i in floor(off).toInt() - 3..floor(off).toInt() + 4) withTransform({ translate((i - off) * STEP, 0f) }) { drawPath(base, Color(0xFF141015), .5f * f.far); f.frames[1 + Math.floorMod(i, LAST - 1)]?.forEachIndexed { n, b -> poster(b, -W / 2 + n * W / 3, .3f * f.far) } }
    }
}
