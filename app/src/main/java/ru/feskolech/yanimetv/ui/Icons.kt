package ru.feskolech.yanimetv.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Значки в сетке 24×24, общие для обоих стилей. */
enum class Ic(val d: String, val fill: Boolean = false) {
    Home("M3 11.5 L12 4 L21 11.5 M5.5 10 V20 H18.5 V10"), Catalog("M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z"),
    Heart("M12 20 C12 20 4.5 15.3 4.5 9.800 A4.3 4.3 0 0 1 12 7.2 A4.3 4.3 0 0 1 19.5 9.800 C19.5 15.3 12 20 12 20 Z"), HeartOn(Heart.d, true),
    Cal("M4 6 H20 V20 H4 Z M4 10.5 H20 M8 3.5 V7.5 M16 3.5 V7.5"), Spark("M12 3 L14.2 9.3 L20.5 11.5 L14.2 13.7 L12 20 L9.800 13.7 L3.5 11.5 L9.800 9.3 Z"),
    User("M12 12 A4 4 0 1 0 12 4 A4 4 0 0 0 12 12 Z M4.5 20.5 C5.5 16.5 8.5 15 12 15 C15.5 15 18.5 16.5 19.5 20.5"), Gear("M4 7 H13 M17 7 H20 M4 17 H7 M11 17 H20 M15 4.5 V9.5 M9 14.5 V19.5"),
    Search("M10.5 17 A6.5 6.5 0 1 0 10.5 4 A6.5 6.5 0 0 0 10.5 17 Z M15.5 15.5 L20.5 20.5"), Play("M7 4.5 V19.5 L19 12 Z", true), Pause("M8 5 V19 M16 5 V19"),
    Next("M5 5 V19 L15 12 Z M18.5 5 V19", true), Prev("M19 5 V19 L9 12 Z M5.5 5 V19", true), Check("M4.5 12.5 L10 18 L20 6.5"),
    Mic("M12 15 A3.5 3.5 0 0 0 15.5 11.5 V6.5 A3.5 3.5 0 0 0 8.5 6.5 V11.5 A3.5 3.5 0 0 0 12 15 Z M5.5 11.5 A6.5 6.5 0 0 0 18.5 11.5 M12 18 V21"),
    Hd("M3 5.5 H21 V18.5 H3 Z M7 9.5 V14.5 M11 9.5 V14.5 M7 12 H11 M14 9.5 V14.5 H15.5 A2 2 0 0 0 17.5 12.5 V11.5 A2 2 0 0 0 15.5 9.5 Z"), Speed("M4.5 18 A9 9 0 1 1 19.5 18 M12 14 L16 9"),
    List("M8 6 H20 M8 12 H20 M8 18 H20 M4 6 H4.1 M4 12 H4.1 M4 18 H4.1"), Skip("M4 6 L11 12 L4 18 Z M12 6 L19 12 L12 18 Z", true), Dice("M4 4 H20 V20 H4 Z M8.5 8.5 H8.6 M15.5 15.5 H15.6 M12 12 H12.1 M15.5 8.5 H15.6 M8.5 15.5 H8.6"),
    Bell("M6 16 V11 A6 6 0 0 1 18 11 V16 L19.5 18 H4.5 Z M10 20.5 H14"), X("M6 6 L18 18 M18 6 L6 18"),
}

@Composable
fun Icon(i: Ic, tint: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    val p = remember(i) { PathParser().parsePathString(i.d).toPath() }
    Spacer(modifier.size(size).drawBehind {
        scale(this.size.width / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            if (i.fill) drawPath(p, tint, style = Fill)
            drawPath(p, tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    })
}
