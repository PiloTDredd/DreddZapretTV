package com.pilotdredd.dreddzapret.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private val BulbColors = listOf(
    Color(0xFFFF4D4D), // красный
    Color(0xFFFFD84D), // жёлтый
    Color(0xFF4DFF88), // зелёный
    Color(0xFF4DA6FF), // синий
    Color(0xFFFF9A3D), // оранжевый
)

/**
 * Гирлянда вдоль верхнего края: провод провисает дугами, на нём мигающие лампочки.
 * Каждая лампочка мигает в своём ритме (фаза зависит от номера).
 */
@Composable
fun Garland(modifier: Modifier = Modifier, height: Dp = 70.dp, swags: Int = 4, bulbsPerSwag: Int = 7) {
    val inf = rememberInfiniteTransition(label = "garland")
    val t by inf.animateFloat(
        0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "t"
    )
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val top = 2.dp.toPx()
        val sag = size.height * 0.55f
        val swagW = w / swags
        val wire = Color(0xFF1E2A44)

        // Провод: на каждой дуге — квадратичная кривая от крепления к креплению
        val path = Path().apply {
            moveTo(0f, top)
            for (i in 0 until swags) {
                val x0 = i * swagW
                quadraticTo(x0 + swagW / 2, top + sag * 2, x0 + swagW, top)
            }
        }
        drawPath(path, wire, style = Stroke(2.5.dp.toPx()))

        // Лампочки: точки на той же кривой (параметр u в 0..1 на дуге)
        var n = 0
        for (i in 0 until swags) {
            val x0 = i * swagW
            for (k in 1..bulbsPerSwag) {
                val u = k / (bulbsPerSwag + 1f)
                // точка квадратичной Безье: P0=(x0,top), P1=(x0+w/2, top+2sag), P2=(x0+w, top)
                val x = x0 + swagW * u
                val y = top + 2 * u * (1 - u) * (sag * 2)
                val color = BulbColors[n % BulbColors.size]
                // мигание: у соседних лампочек разная фаза, яркость 0.35..1
                val glow = 0.35f + 0.65f * ((sin(t + n * 1.7f) + 1f) / 2f)
                val r = 5.dp.toPx()
                // ореол
                drawCircle(
                    Brush.radialGradient(
                        listOf(color.copy(alpha = 0.55f * glow), Color.Transparent),
                        center = Offset(x, y + r), radius = r * 4.5f
                    ),
                    radius = r * 4.5f, center = Offset(x, y + r)
                )
                // цоколь
                drawRect(
                    wire, topLeft = Offset(x - r * 0.45f, y - r * 0.2f),
                    size = androidx.compose.ui.geometry.Size(r * 0.9f, r * 0.7f)
                )
                // лампочка
                drawCircle(color.copy(alpha = 0.45f + 0.55f * glow), radius = r, center = Offset(x, y + r))
                // блик
                drawCircle(Color.White.copy(alpha = 0.6f * glow), radius = r * 0.3f, center = Offset(x - r * 0.3f, y + r * 0.65f))
                n++
            }
        }
    }
}
