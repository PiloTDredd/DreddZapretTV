package com.pilotdredd.dreddzapret.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pilotdredd.dreddzapret.update.HolidayPolicy
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private val Gold = Color(0xFFFFD36B)
private val GoldDeep = Color(0xFFFF9A3D)
private val FestiveColors = listOf(
    Color(0xFFFF5D5D), Color(0xFFFFD84D), Color(0xFF4DFF9A), Color(0xFF5DB0FF), Color(0xFFFF9A3D), Color(0xFFE08CFF),
)

/**
 * Поздравление на весь экран: ёлка, салют, снег и отсчёт до полуночи.
 * Если оно открыто в полночь, само меняется на «С Новым годом».
 */
@Composable
internal fun NewYearGreeting(initial: HolidayPolicy.Greeting, onClose: (HolidayPolicy.Greeting) -> Unit) {
    var now by remember { mutableStateOf(Calendar.getInstance()) }
    LaunchedEffect(Unit) {
        while (true) { delay(250); now = Calendar.getInstance() }
    }
    val greeting = HolidayPolicy.greeting(now) ?: initial

    // Отдельное окно: пульт не уйдёт на кнопки под поздравлением, «Назад» закрывает
    Dialog(
        onDismissRequest = { onClose(greeting) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val time = rememberSeconds()
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(BgTop, BgBottom, Color(0xFF23204F))))
        ) {
            Fireworks(time, rockets = if (greeting.arrived) 5 else 3)
            Snowfall(count = 45)
            val h = maxHeight
            if (maxWidth > maxHeight) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tree(time, Modifier.height(h * 0.68f).aspectRatio(0.8f))
                    Spacer(Modifier.width(48.dp))
                    Message(greeting, now, compact = h < 440.dp, onClose, Modifier.widthIn(max = 460.dp))
                }
            } else {
                val small = h < 640.dp
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = if (small) 20.dp else 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Tree(time, Modifier.height(h * if (small) 0.27f else 0.36f).aspectRatio(0.8f))
                    Spacer(Modifier.height(if (small) 10.dp else 24.dp))
                    Message(greeting, now, compact = small, onClose, Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}

/** Время в секундах; читать только при рисовании, чтобы экран не пересобирался каждый кадр. */
@Composable
private fun rememberSeconds(): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { time.floatValue = (it - start) / 1000f }
    }
    return time
}

@Composable
private fun Message(
    greeting: HolidayPolicy.Greeting, now: Calendar, compact: Boolean,
    onClose: (HolidayPolicy.Greeting) -> Unit, modifier: Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (greeting.arrived) "С Новым годом!" else "С наступающим!",
            color = Text1, fontSize = if (compact) 26.sp else 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
        Text(
            "${greeting.year}",
            style = TextStyle(brush = Brush.verticalGradient(listOf(Gold, GoldDeep))),
            fontSize = if (compact) 56.sp else 88.sp, fontWeight = FontWeight.Black,
        )
        if (!greeting.arrived) {
            Text("До Нового года", color = Text2, fontSize = 14.sp)
            Text(
                HolidayPolicy.countdown(HolidayPolicy.millisLeft(now, greeting.year)),
                // Цифры одной ширины, иначе строка дрожит каждую секунду
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = Gold, fontSize = if (compact) 22.sp else 28.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
        Text(
            "Крепкого здоровья, счастья и исполнения желаний.\nСпасибо, что вы со мной! ❤️",
            color = Text1, fontSize = if (compact) 15.sp else 18.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text("PiloTDredd", color = Text2, fontSize = 14.sp)
        Spacer(Modifier.height(if (compact) 10.dp else 22.dp))
        // Отступ — запас под увеличение кнопки в фокусе: прокрутка обрезает края
        Box(Modifier.padding(6.dp)) {
            Pill("С праздником! 🥂", accent = true, onClick = { onClose(greeting) }, modifier = Modifier.focusRequester(focus))
        }
    }
}

private const val RAYS = 26
private const val PERIOD = 3.4f

/** Салют без хранения частиц: каждая ракета вычисляется из времени и своего номера. */
@Composable
private fun Fireworks(time: State<Float>, rockets: Int) {
    Canvas(Modifier.fillMaxSize()) {
        for (k in 0 until rockets) {
            val t = time.value / PERIOD + k.toFloat() / rockets
            val shot = floor(t)
            rocket(t - shot, Random(shot.toInt() * 97 + k))
        }
    }
}

private fun DrawScope.rocket(u: Float, rnd: Random) {
    val center = Offset(size.width * (0.08f + 0.84f * rnd.nextFloat()), size.height * (0.1f + 0.35f * rnd.nextFloat()))
    val color = FestiveColors[rnd.nextInt(FestiveColors.size)]
    val radius = size.minDimension * (0.16f + 0.12f * rnd.nextFloat())
    val rise = 0.28f
    if (u < rise) {
        val p = 1 - (1 - u / rise).pow(2)
        val y = size.height + (center.y - size.height) * p
        drawLine(
            Brush.verticalGradient(listOf(Gold.copy(alpha = 0.8f), Color.Transparent), y, y + 40.dp.toPx()),
            Offset(center.x, y), Offset(center.x, y + 40.dp.toPx()), 2.dp.toPx(), StrokeCap.Round,
        )
        return
    }
    val v = (u - rise) / (1 - rise)
    val spread = 1 - (1 - v).pow(3)
    val tail = 1 - (1 - (v - 0.08f).coerceAtLeast(0f)).pow(3)
    val alpha = (1 - v).pow(1.4f)
    val fall = size.height * 0.07f * v * v
    for (i in 0 until RAYS) {
        val angle = 2 * PI.toFloat() * i / RAYS
        val reach = radius * if (i % 2 == 0) 1f else 0.62f
        val dir = Offset(cos(angle), sin(angle)) * reach
        val head = center + dir * spread + Offset(0f, fall)
        drawLine(color.copy(alpha = alpha * 0.45f), center + dir * tail + Offset(0f, fall), head, 1.5.dp.toPx(), StrokeCap.Round)
        drawCircle(if (i % 2 == 0) color.copy(alpha = alpha) else Color.White.copy(alpha = alpha * 0.8f), 2.2.dp.toPx(), head)
    }
}

/** Игрушки на ёлке: доля ширины от середины и доля высоты. */
private val Baubles = listOf(
    -0.05f to 0.25f, 0.07f to 0.33f, -0.13f to 0.42f, 0.03f to 0.47f, 0.17f to 0.53f, -0.21f to 0.62f,
    -0.05f to 0.60f, 0.10f to 0.66f, 0.27f to 0.74f, -0.30f to 0.82f, -0.14f to 0.77f, 0.02f to 0.83f, 0.18f to 0.84f,
)

@Composable
private fun Tree(time: State<Float>, modifier: Modifier) {
    Canvas(modifier) {
        val t = time.value
        val w = size.width
        val h = size.height
        val cx = w / 2
        // Тёплый свет вокруг
        drawCircle(
            Brush.radialGradient(listOf(Gold.copy(alpha = 0.16f), Color.Transparent), Offset(cx, h * 0.55f), h * 0.6f),
            h * 0.6f, Offset(cx, h * 0.55f),
        )
        drawRect(Color(0xFF6B4226), Offset(cx - w * 0.055f, h * 0.88f), Size(w * 0.11f, h * 0.1f))
        // Ярусы снизу вверх, чтобы верхний лежал поверх нижнего
        tier(cx, h * 0.52f, h * 0.90f, w * 0.44f)
        tier(cx, h * 0.31f, h * 0.70f, w * 0.34f)
        tier(cx, h * 0.12f, h * 0.49f, w * 0.23f)
        val r = w * 0.024f
        Baubles.forEachIndexed { i, (dx, y) ->
            val c = Offset(cx + w * dx, h * y)
            val color = FestiveColors[i % FestiveColors.size]
            val glow = 0.4f + 0.6f * (sin(t * 2.2f + i * 1.9f) + 1) / 2
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.6f * glow), Color.Transparent), c, r * 3.2f), r * 3.2f, c)
            drawCircle(color, r, c)
            drawCircle(Color.White.copy(alpha = 0.75f), r * 0.3f, c + Offset(-r * 0.3f, -r * 0.35f))
        }
        star(Offset(cx, h * 0.11f), w * 0.085f, 0.75f + 0.25f * sin(t * 1.8f))
    }
}

/** Ярус ёлки с провисшим нижним краем и снегом на нём. */
private fun DrawScope.tier(cx: Float, top: Float, bottom: Float, half: Float) {
    val sag = (bottom - top) * 0.12f
    val shape = Path().apply {
        moveTo(cx, top)
        quadraticTo(cx + half * 0.35f, top + (bottom - top) * 0.62f, cx + half, bottom - sag)
        quadraticTo(cx, bottom + sag, cx - half, bottom - sag)
        quadraticTo(cx - half * 0.35f, top + (bottom - top) * 0.62f, cx, top)
        close()
    }
    drawPath(shape, Brush.verticalGradient(listOf(Color(0xFF2FA866), Color(0xFF0E5A3A)), top, bottom))
    val snow = Path().apply {
        moveTo(cx + half, bottom - sag)
        quadraticTo(cx, bottom + sag, cx - half, bottom - sag)
        quadraticTo(cx, bottom + sag * 0.35f, cx + half, bottom - sag)
        close()
    }
    drawPath(snow, Color.White.copy(alpha = 0.85f))
}

private fun DrawScope.star(c: Offset, r: Float, glow: Float) {
    drawCircle(Brush.radialGradient(listOf(Gold.copy(alpha = 0.7f * glow), Color.Transparent), c, r * 3f), r * 3f, c)
    val path = Path().apply {
        for (i in 0 until 10) {
            val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5
            val d = if (i % 2 == 0) r else r * 0.45f
            if (i == 0) moveTo(c.x + cos(a) * d, c.y + sin(a) * d) else lineTo(c.x + cos(a) * d, c.y + sin(a) * d)
        }
        close()
    }
    drawPath(path, Gold)
}
