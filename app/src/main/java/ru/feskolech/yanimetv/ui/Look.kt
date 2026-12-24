package ru.feskolech.yanimetv.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.feskolech.yanimetv.R
import ru.feskolech.yanimetv.data.Settings

internal val Geologica = FontFamily(Font(R.font.geologica_regular), Font(R.font.geologica_semibold, FontWeight.SemiBold), Font(R.font.geologica_bold, FontWeight.Bold))
private val Golos = FontFamily(Font(R.font.golos_regular), Font(R.font.golos_semibold, FontWeight.SemiBold), Font(R.font.golos_bold, FontWeight.Bold))
internal val Dela = FontFamily(Font(R.font.dela))

/** Вид приложения: стиль («Кинозал» или «Манга») вместе с выбранной темой. */
@Immutable
data class Look(
    val manga: Boolean, val theme: String, val bg: Color, val dot: Color, val fg: Color, val mut: Color, val pan: Color, val sheet: Color, val line: Color,
    val foc: Color, val onFoc: Color, val fixedAcc: Color?, val onAcc: Color, val ink: Color, val r: Dp, val body: FontFamily, val head: FontFamily, val icons: Boolean,
)

class Theme(val id: String, val name: String, val swatch: List<Color>)

val KINO_THEMES = listOf(
    Theme("poster", "Цвет постера", listOf(Color(0xFFDD4444), Color(0xFFDDBB44), Color(0xFF44AA88), Color(0xFF4488DD), Color(0xFFAA44DD), Color(0xFFDD4444))),
    Theme("velvet", "Бархат", listOf(Color(0xFF8D1C42), Color(0xFF3A0A1B))), Theme("dusk", "Ночь", listOf(Color(0xFF2A3047), Color(0xFF141722))), Theme("black", "Чёрный OLED", listOf(Color(0xFF000000), Color(0xFF000000))), Theme("day", "Утро", listOf(Color(0xFFF5F2EC), Color(0xFFE2D8C8))),
)
val MANGA_THEMES = listOf(
    Theme("mag", "Журнал", listOf(Color(0xFFFFD21F), Color(0xFFF3B800))), Theme("pink", "Розовый том", listOf(Color(0xFFFF9EC2), Color(0xFFFF82B0))),
    Theme("mint", "Мятный том", listOf(Color(0xFF6FDCBD), Color(0xFF52CBA9))), Theme("night", "Ночной выпуск", listOf(Color(0xFF1A1922), Color(0xFF3A3750))),
)

private val Ink = Color(0xFF121014)
private val White = Color.White

fun lookOf(s: Settings): Look = if (s.style == "manga") {
    val (bg, dot, acc) = when (s.mangaTheme) {
        "pink" -> Triple(Color(0xFFFF9EC2), Color(0xFFFF82B0), Color(0xFF5A2BE0)); "mint" -> Triple(Color(0xFF6FDCBD), Color(0xFF52CBA9), Color(0xFFD91E60))
        "night" -> Triple(Color(0xFF1A1922), Color(0xFF262433), Color(0xFFE8372B)); else -> Triple(Color(0xFFFFD21F), Color(0xFFF3B800), Color(0xFFE02D21))
    }
    val n = s.mangaTheme == "night"
    Look(true, s.mangaTheme, bg, dot, if (n) White else Ink, if (n) White.copy(.8f) else Ink.copy(.8f), if (n) Color(0xFF2C2A3A) else White, if (n) Color(0xFF2C2A3A) else White,
        if (n) White.copy(.25f) else Ink.copy(.33f), acc, White, acc, White, if (n) Color.Black else Ink, 0.dp, Golos, Dela, s.menu == "icons")
} else {
    val day = s.kinoTheme == "day"; val fg = if (day) Color(0xFF1B1712) else White
    Look(false, s.kinoTheme, when (s.kinoTheme) { "velvet" -> Color(0xFF3A0A1B); "black" -> Color.Black; "dusk" -> Color(0xFF141722); "day" -> Color(0xFFF5F2EC); else -> Color(0xFF0A0A0C) }, Color.Transparent, fg, fg.copy(.74f), fg.copy(when (s.kinoTheme) { "day" -> .1f; "black" -> .09f; else -> .13f }),
        when (s.kinoTheme) { "velvet" -> Color(0xFF4D1026); "black" -> Color.Black; "dusk" -> Color(0xFF1D2130); "day" -> Color(0xFFFFFDF8); else -> Color(0xFF1B1A1E) }, fg.copy(.13f), fg, if (day) White else Color(0xFF0B0B0D),
        if (s.kinoTheme == "velvet") Color(0xFFFF8F77) else null, if (day) White else Color(0xFF111111), Color.Black, 5.dp, Geologica, Geologica, s.menu == "icons")
}

val LocalLook = staticCompositionLocalOf { lookOf(Settings()) }

/** Цвет выбранного тайтла. «Кинозал» красит в него фон и акценты; читают его только те, кому он нужен. */
object Tint {
    var color by mutableStateOf(Color(0xFFA33A3A))
    val known = mutableStateMapOf<String, Color>()
}

fun Look.deep(c: Color): Color = when {
    manga -> bg; theme == "poster" -> lerp(bg, c, .40f); theme == "day" -> lerp(bg, c, .18f); else -> bg
}
/** Акцент читается на фоне: в тёмных темах осветляем, в светлой притемняем. */
val Look.acc: Color get() = fixedAcc ?: if (theme == "day") lerp(Tint.color, Color.Black, .25f) else lerp(Tint.color, White, .45f)
