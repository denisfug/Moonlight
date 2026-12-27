package com.moonlight.android.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.moonlight.android.ui.theme.Periwinkle
import com.moonlight.android.ui.theme.Pink
import com.moonlight.android.ui.theme.Yellow
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/** Datas que mudam o enfeite do cabeçalho. */
enum class Season { NEW_YEAR, CARNIVAL, JUNE, HALLOWEEN, CHRISTMAS }

fun seasonNow(now: Calendar = Calendar.getInstance()): Season? = season(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))

fun season(year: Int, month: Int, day: Int): Season? = when {
    (month == 12 && day >= 26) || (month == 1 && day <= 6) -> Season.NEW_YEAR
    month == 12 -> Season.CHRISTMAS
    month == 6 -> Season.JUNE
    month == 10 && day >= 24 -> Season.HALLOWEEN
    carnival(year).let { (m, d) -> val a = m * 31 + d; month * 31 + day in a - 4..a + 1 } -> Season.CARNIVAL
    else -> null
}

/** Terça de carnaval: 47 dias antes da Páscoa. */
fun carnival(y: Int): Pair<Int, Int> {
    val a = y % 19; val b = y / 100; val c = y % 100
    val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val n = h + l - 7 * m + 114
    val easter = Calendar.getInstance().apply { clear(); set(y, n / 31 - 1, n % 31 + 1); add(Calendar.DAY_OF_YEAR, -47) }
    return easter.get(Calendar.MONTH) + 1 to easter.get(Calendar.DAY_OF_MONTH)
}

/** [planet] e [radius]: onde está o planeta do cabeçalho, para vestir o gorro ou a abóbora. */
fun DrawScope.drawSeason(s: Season, ink: Color, planet: Offset, radius: Float) {
    val w = size.width; val h = size.height; val st = 2.dp.toPx()
    fun dots(vararg p: Pair<Float, Float>, draw: (Int, Offset) -> Unit) = p.forEachIndexed { i, (x, y) -> draw(i, Offset(w * x, h * y)) }
    val colors = listOf(Yellow, Pink, Periwinkle)
    when (s) {
        Season.NEW_YEAR -> dots(0.42f to 0.22f, 0.60f to 0.80f, 0.93f to 0.86f) { i, c ->
            val big = listOf(17, 13, 10)[i].dp.toPx()
            repeat(10) { k -> val a = k * 0.628f; val d = Offset(cos(a), sin(a)); drawLine(ink, c + d * big * 0.38f, c + d * big, st * 2.4f, StrokeCap.Round); drawLine(colors[(i + k) % 3], c + d * big * 0.4f, c + d * big * 0.96f, st * 1.3f, StrokeCap.Round) }
        }
        Season.CARNIVAL -> dots(0.38f to 0.14f, 0.45f to 0.36f, 0.56f to 0.86f, 0.63f to 0.66f, 0.92f to 0.92f, 0.68f to 0.94f) { i, c ->
            rotate(i * 47f, c) { val z = Size(11.dp.toPx(), 6.dp.toPx()); drawRect(colors[i % 3], c, z); drawRect(ink, c, z, style = Stroke(st * 0.8f)) }
        }
        Season.JUNE -> {
            val y0 = h * 0.06f
            drawLine(ink, Offset(w * 0.02f, y0), Offset(w * 0.62f, y0), st)
            repeat(7) { i ->
                val x = w * (0.04f + i * 0.082f); val b = 17.dp.toPx(); val t = 21.dp.toPx()
                val p = Path().apply { moveTo(x, y0); lineTo(x + b, y0); lineTo(x + b, y0 + t); lineTo(x + b / 2, y0 + t * 0.66f); lineTo(x, y0 + t); close() }
                drawPath(p, colors[i % 3]); drawPath(p, ink, style = Stroke(st * 0.8f))
            }
        }
        Season.HALLOWEEN -> {
            drawCircle(Color(0xFFF39A3D), radius, planet); drawCircle(ink, radius, planet, style = Stroke(st))
            drawLine(ink, planet - Offset(0f, radius), planet - Offset(-radius * 0.2f, radius * 1.35f), st * 2.4f, StrokeCap.Round)
            for (d in listOf(-1f, 1f)) drawPath(Path().apply { val x = planet.x + d * radius * 0.38f; val y = planet.y - radius * 0.1f; moveTo(x, y - radius * 0.3f); lineTo(x + radius * 0.2f, y); lineTo(x - radius * 0.2f, y); close() }, ink)
            drawArc(ink, 10f, 160f, false, planet - Offset(radius * 0.5f, radius * 0.3f), Size(radius, radius * 0.85f), style = Stroke(st * 1.6f, cap = StrokeCap.Round))
            star(Offset(w * 0.40f, h * 0.22f), 9.dp.toPx(), Yellow, ink, st)
        }
        Season.CHRISTMAS -> {
            dots(0.38f to 0.18f, 0.47f to 0.40f, 0.60f to 0.86f, 0.93f to 0.84f, 0.66f to 0.70f) { i, c -> val z = (3 + i % 3).dp.toPx(); drawCircle(Color.White, z, c); drawCircle(ink, z, c, style = Stroke(st * 0.7f)) }
            val hat = Path().apply { moveTo(planet.x - radius * 0.8f, planet.y - radius * 0.68f); quadraticBezierTo(planet.x - radius * 0.1f, planet.y - radius * 2.1f, planet.x + radius * 1.25f, planet.y - radius * 1.45f); quadraticBezierTo(planet.x + radius * 0.7f, planet.y - radius * 1.3f, planet.x + radius * 0.8f, planet.y - radius * 0.68f); close() }
            drawPath(hat, Color(0xFFE5484D)); drawPath(hat, ink, style = Stroke(st))
            drawLine(ink, planet + Offset(-radius * 0.86f, -radius * 0.66f), planet + Offset(radius * 0.86f, -radius * 0.66f), radius * 0.36f + st * 2, StrokeCap.Round)
            drawLine(Color.White, planet + Offset(-radius * 0.86f, -radius * 0.66f), planet + Offset(radius * 0.86f, -radius * 0.66f), radius * 0.36f, StrokeCap.Round)
            drawCircle(Color.White, radius * 0.26f, planet + Offset(radius * 1.25f, -radius * 1.4f)); drawCircle(ink, radius * 0.26f, planet + Offset(radius * 1.25f, -radius * 1.4f), style = Stroke(st))
        }
    }
}
