package com.pilotdredd.dreddzapret.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import java.util.Calendar
import kotlin.math.sin
import kotlin.random.Random

/** Снег показываем только в праздники: с 1 декабря по 15 января. */
fun isSnowSeason(now: Calendar = Calendar.getInstance()): Boolean {
    val m = now.get(Calendar.MONTH)
    val d = now.get(Calendar.DAY_OF_MONTH)
    return m == Calendar.DECEMBER || (m == Calendar.JANUARY && d <= 15)
}

private class Flake(
    var x: Float, var y: Float,
    val r: Float, val speed: Float, val sway: Float, val phase: Float, val alpha: Float,
)

/**
 * Лёгкий снег на Canvas: ~70 хлопьев, одна перерисовка на кадр.
 * Координаты в долях экрана (0..1), чтобы не зависеть от размера.
 */
@Composable
fun Snowfall(modifier: Modifier = Modifier, count: Int = 70) {
    val flakes = remember {
        List(count) {
            Flake(
                x = Random.nextFloat(), y = Random.nextFloat(),
                r = 1.2f + Random.nextFloat() * 2.8f,
                speed = 0.025f + Random.nextFloat() * 0.05f,   // доля экрана в секунду
                sway = 0.004f + Random.nextFloat() * 0.01f,
                phase = Random.nextFloat() * 6.28f,
                alpha = 0.35f + Random.nextFloat() * 0.5f,
            )
        }
    }
    var time by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameMillis { t ->
                val dt = if (last == 0L) 0f else ((t - last).coerceAtMost(100)) / 1000f
                last = t
                for (f in flakes) {
                    f.y += f.speed * dt
                    if (f.y > 1.02f) { f.y = -0.02f; f.x = Random.nextFloat() }
                }
                time = t
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val t = time / 1000f
        for (f in flakes) {
            val dx = sin(t * 0.8f + f.phase) * f.sway
            // Крупные хлопья ближе — чуть ярче
            drawCircle(
                color = Color.White.copy(alpha = f.alpha),
                radius = f.r * density,
                center = Offset((f.x + dx) * size.width, f.y * size.height),
            )
        }
    }
}
