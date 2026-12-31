package com.pilotdredd.dreddzapret.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pilotdredd.dreddzapret.R
import com.pilotdredd.dreddzapret.Status
import com.pilotdredd.dreddzapret.update.HolidayPolicy
import com.pilotdredd.dreddzapret.update.Updater

// Палитра в стиле роликов PILOTDREDD: тёмно-синий, синее и оранжевое свечение
internal val BgTop = Color(0xFF060B1C)
internal val BgBottom = Color(0xFF0D1A3A)
private val GlowBlue = Color(0xFF2F6BFF)
private val Orange = Color(0xFFFF8A1F)
private val OrangeLight = Color(0xFFFFB547)
private val Green = Color(0xFF4ADE80)
internal val Text1 = Color(0xFFF4F6FB)
internal val Text2 = Color(0xFF9AA4BF)
private val Surface = Color(0xFF16244A)
internal val SurfaceLine = Color(0xFF2A3B6B)

data class UiState(
    val status: Status,
    val picking: Boolean,
    /** 0..1 во время подбора, иначе null */
    val progress: Float?,
    val message: String,
    val strategy: String,
    /** Включено, но YouTube не ответил */
    val problem: String = "",
    val isTv: Boolean,
    val version: String,
    val update: Updater.State = Updater.State.Idle,
    val autoStart: Boolean = false,
    val showWhatsNew: Boolean = false,
    /** Новогоднее поздравление, если его ещё не видели */
    val greeting: HolidayPolicy.Greeting? = null,
)

@Composable
fun MainScreen(
    s: UiState,
    onToggle: () -> Unit,
    onPick: () -> Unit,
    onDonateLink: () -> Unit,
    onNoVideo: () -> Unit = {},
    onUpdate: () -> Unit = {},
    onSettings: () -> Unit = {},
    onAutoStartChange: (Boolean) -> Unit = {},
    onWhatsNewDismissed: () -> Unit = {},
    onGreetingDismissed: (HolidayPolicy.Greeting) -> Unit = {},
) {
    var showLog by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val powerFocus = remember { FocusRequester() }
    val greeting = s.greeting.takeIf { !s.showWhatsNew }
    // Пока открыто поздравление, кнопки ещё нет: фокус отдаём, когда она появится
    LaunchedEffect(greeting == null) { if (greeting == null) runCatching { powerFocus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
    ) {
        // Мягкое свечение: синее сверху слева, оранжевое снизу справа
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(
                    listOf(GlowBlue.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.15f, size.height * 0.1f), radius = size.maxDimension * 0.55f
                ),
                radius = size.maxDimension * 0.55f, center = Offset(size.width * 0.15f, size.height * 0.1f)
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(Orange.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.9f, size.height * 0.95f), radius = size.maxDimension * 0.5f
                ),
                radius = size.maxDimension * 0.5f, center = Offset(size.width * 0.9f, size.height * 0.95f)
            )
        }
        // Поздравление закрывает весь экран: главный под ним не рисуем, иначе его анимации зря грузят приставку
        if (greeting != null) {
            NewYearGreeting(greeting, onClose = onGreetingDismissed)
            return@Box
        }
        val festive = isSnowSeason()
        if (festive) Snowfall()
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val wideScreen = conf.screenWidthDp > conf.screenHeightDp

        // Шапка
        Row(
            // В праздники шапка чуть ниже — сверху висит гирлянда
            Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = if (festive) 64.dp else 28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LogoMark()
            Spacer(Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("DreddZapret", color = Text1, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    TvBadge()
                }
                // На ТВ эта фраза — крупный заголовок слева, в шапке не дублируем
                if (!wideScreen) Text("YouTube без тормозов", color = Text2, fontSize = 13.sp)
            }
            Spacer(Modifier.weight(1f))
            Text("v${s.version}", color = Text2.copy(alpha = 0.7f), fontSize = 12.sp)
        }

        // Центр. На широком экране (ТВ) кнопка и карточка с QR — одна группа ровно по центру.
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(top = if (festive) 96.dp else 64.dp, bottom = 16.dp)
        ) {
            val wide = maxWidth > maxHeight
            if (wide) HeroLayout(s, onToggle, onPick, onNoVideo, onUpdate, powerFocus, onQr = { showQr = true }, onLog = { showLog = true }, onSettings = { showSettings = true }) else Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Вариант C: на ТВ всё главное — в одной «стеклянной» карточке
                val panel = RoundedCornerShape(28.dp)
                Column(
                    Modifier.then(
                        if (wide) Modifier.width(500.dp).clip(panel)
                            .background(Surface.copy(alpha = 0.45f))
                            .border(1.dp, SurfaceLine, panel)
                            .padding(horizontal = 28.dp, vertical = 18.dp)
                        else Modifier.fillMaxWidth()
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PowerButton(
                        status = s.status, busy = s.picking, size = if (wide) 124.dp else 176.dp,
                        halo = if (wide) 30.dp else 56.dp,
                        onClick = onToggle, modifier = Modifier.focusRequester(powerFocus)
                    )
                    Spacer(Modifier.height(12.dp))
                    val (title, color) = when {
                        s.picking -> "Подбираю настройку…" to OrangeLight
                        s.status == Status.ON && s.problem.isNotEmpty() -> "Проверь воспроизведение" to Orange
                        s.status == Status.ON -> "Соединение с YouTube есть" to Green
                        s.status == Status.STARTING -> "Включаю…" to OrangeLight
                        s.status == Status.ERROR -> "Не получилось включить" to Orange
                        else -> "Нажми, чтобы включить" to Text1
                    }
                    Text(title, color = color, fontSize = if (wide) 26.sp else 28.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    val hint = (if (s.picking) s.message else s.problem.ifEmpty { s.message }).ifEmpty {
                        when (s.status) {
                            Status.ON -> "Открой YouTube и проверь видео"
                            Status.OFF -> "YouTube, YouTube Music и SmartTube"
                            else -> ""
                        }
                    }
                    Text(
                        hint, color = Text2, fontSize = 16.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 440.dp).heightIn(min = 22.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    ProgressLine(s.progress)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (val u = s.update) {
                            is Updater.State.Available ->
                                Pill("⬇  Обновить до ${u.version}", accent = true, onClick = onUpdate)
                            is Updater.State.Downloading ->
                                Pill("Скачиваю… ${(u.progress * 100).toInt()}%", enabled = false, onClick = {})
                            is Updater.State.Installing ->
                                Pill("Устанавливаю…", enabled = false, onClick = {})
                            else -> {}
                        }
                        Pill("Подобрать заново", enabled = !s.picking, onClick = onPick)
                        if (!wide) Pill("☕  На кофе", accent = true, onClick = { if (s.isTv) showQr = true else onDonateLink() })
                    }
                    if (s.status == Status.ON && !s.picking) {
                        Spacer(Modifier.height(12.dp))
                        Pill("Видео не идёт", onClick = onNoVideo)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pill("Лог", onClick = { showLog = true })
                        Pill("Настройки", onClick = { showSettings = true })
                    }
                }
                if (wide) {
                    Spacer(Modifier.width(64.dp))
                    Box(Modifier.width(240.dp)) { DonateSide() }
                }
            }
        }

        if (festive) Garland(Modifier.align(Alignment.TopCenter))

        if (showLog) LogDialog(s, onClose = { showLog = false })
        if (showQr) DonateQrDialog(onClose = { showQr = false })
        if (showSettings) SettingsDialog(s, onClose = { showSettings = false }, onAutoStartChange, onSettings)
        if (s.showWhatsNew) WhatsNewDialog(onClose = onWhatsNewDismissed)
    }
}

@Composable
private fun TvBadge() {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp))
            .background(Brush.linearGradient(listOf(Orange, OrangeLight)))
            .padding(horizontal = 7.dp, vertical = 1.dp)
    ) {
        Text("TV", color = BgTop, fontSize = 15.sp, fontWeight = FontWeight.Black)
    }
}

/** Постоянная карточка на ТВ: QR на CloudTips + короткий текст. Не фокусируется — не мешает пульту. */
@Composable
private fun DonateCard() {
    Column(
        Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Surface.copy(alpha = 0.55f))
            .border(1.dp, SurfaceLine, RoundedCornerShape(22.dp))
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Нравится? Угости автора кофе ☕", color = Text1, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(8.dp)) {
            Image(
                painterResource(R.drawable.donate_qr), contentDescription = "QR: поддержать проект",
                modifier = Modifier.size(150.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("— наведи камеру телефона", color = Text2, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text("Бесплатно навсегда, донат — по желанию ❤️", color = Text2.copy(alpha = 0.75f),
            fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

/** Вариант C: QR справа от карточки, без рамки — заметный, но тише главной кнопки. */
@Composable
private fun DonateSide() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(8.dp)) {
            Image(
                painterResource(R.drawable.donate_qr), contentDescription = "QR: поддержать проект",
                modifier = Modifier.size(128.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("Нравится? Угости автора кофе ☕", color = Text1, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(2.dp))
        Text("— наведи камеру телефона", color = Text2, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("Бесплатно навсегда,\nдонат — по желанию ❤️", color = Text2.copy(alpha = 0.75f),
            fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LogoMark() {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Orange, OrangeLight))),
        contentAlignment = Alignment.Center
    ) {
        Text("D", color = BgTop, fontSize = 22.sp, fontWeight = FontWeight.Black)
    }
}

/** Большая круглая кнопка питания. Фокус пульта — увеличение и белое кольцо. */
@Composable
private fun PowerButton(
    status: Status, busy: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, size: Dp = 176.dp, halo: Dp = 56.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val on = status == Status.ON
    val working = busy || status == Status.STARTING
    val inf = rememberInfiniteTransition(label = "power")
    val breathe by inf.animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe"
    )
    val spin by inf.animateFloat(
        0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin"
    )
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, tween(160), label = "scale")
    val fill by animateColorAsState(if (on) Orange else Surface, tween(400), label = "fill")
    val icon by animateColorAsState(if (on) BgTop else Text1, tween(400), label = "icon")

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size + halo)) {
        // Свечение вокруг включённой кнопки
        Canvas(Modifier.fillMaxSize()) {
            val glow = if (on) Orange else if (working) OrangeLight else GlowBlue
            val a = when { on -> 0.45f * breathe; working -> 0.3f; else -> 0.12f }
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = a), Color.Transparent)))
            if (working) {
                val stroke = 5.dp.toPx()
                val inset = (this.size.minDimension - (size.toPx() + 22.dp.toPx())) / 2
                drawArc(
                    color = OrangeLight, startAngle = spin, sweepAngle = 80f, useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(this.size.minDimension - 2 * inset, this.size.minDimension - 2 * inset),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
        }
        Box(
            modifier
                .scale(scale)
                .size(size)
                .clip(CircleShape)
                .background(
                    if (on) Brush.linearGradient(listOf(Orange, OrangeLight))
                    else Brush.linearGradient(listOf(fill, fill))
                )
                .border(
                    width = if (focused) 4.dp else 2.dp,
                    color = if (focused) Color.White else if (on) OrangeLight else SurfaceLine,
                    shape = CircleShape
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(
                    enabled = !busy,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null, onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            PowerIcon(icon, Modifier.size(78.dp))
        }
    }
}

/** Значок питания: дуга + вертикальная черта. */
@Composable
private fun PowerIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        // Толщина линии — от размера значка, чтобы и маленький читался
        val w = size.minDimension * 0.09f
        drawArc(
            color = color, startAngle = -60f, sweepAngle = 300f, useCenter = false,
            topLeft = Offset(w, w + size.height * 0.05f),
            size = androidx.compose.ui.geometry.Size(size.width - 2 * w, size.height - 2 * w - size.height * 0.05f),
            style = Stroke(w, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(size.width / 2, 0f + w / 2), Offset(size.width / 2, size.height * 0.45f), w, StrokeCap.Round)
    }
}

@Composable
private fun ProgressLine(progress: Float?) {
    val p by animateFloatAsState(progress ?: 0f, tween(400), label = "progress")
    Box(
        Modifier.width(360.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
            .background(if (progress == null) Color.Transparent else SurfaceLine)
    ) {
        if (progress != null) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0.02f, 1f))
                    .background(Brush.horizontalGradient(listOf(Orange, OrangeLight)))
            )
        }
    }
}

/** Кнопка-«таблетка», удобная для пульта: в фокусе подсвечивается и чуть растёт. */
@Composable
internal fun Pill(
    text: String, accent: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit, modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(140), label = "pill")
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .scale(scale)
            .clip(shape)
            .background(
                when {
                    focused -> Color.White
                    accent -> Orange.copy(alpha = 0.14f)
                    else -> Surface.copy(alpha = 0.85f)
                }
            )
            .border(1.5.dp, if (focused) Color.White else if (accent) Orange.copy(alpha = 0.6f) else SurfaceLine, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onClick
            )
            .padding(horizontal = 26.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            color = when {
                !enabled -> Text2.copy(alpha = 0.5f)
                focused -> BgTop
                accent -> OrangeLight
                else -> Text1
            }
        )
    }
}

@Composable
fun DonateQrDialog(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(BgBottom, BgTop)))
                .border(1.dp, SurfaceLine, RoundedCornerShape(24.dp))
                // Окно ниже экрана с запасом: многие ТВ обрезают края картинки
                .heightIn(max = 470.dp)
                .padding(horizontal = 28.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Нравится? Угости автора кофе ☕", color = Text1, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Text(
                "Наведи камеру телефона на код — откроется оплата.\nБесплатно навсегда, донат — по желанию ❤️",
                color = Text2, fontSize = 13.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
                Image(
                    painterResource(R.drawable.donate_qr), contentDescription = "QR на кофе",
                    modifier = Modifier.size(250.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Pill("Закрыть", onClick = onClose, modifier = Modifier.focusRequester(focus))
        }
    }
}


// ---------- Вариант A для ТВ: «герой слева» ----------

@Composable
private fun HeroLayout(
    s: UiState, onToggle: () -> Unit, onPick: () -> Unit, onNoVideo: () -> Unit, onUpdate: () -> Unit, focus: FocusRequester,
    onQr: () -> Unit, onLog: () -> Unit, onSettings: () -> Unit,
) {
    val on = s.status == Status.ON
    // После «Видео не идёт» фокус переходит на большую кнопку: второе нажатие ОК подряд не должно выключить обход
    var noVideoAt by remember { mutableLongStateOf(0L) }
    Box(Modifier.fillMaxSize()) {
        // Справа — крупный полупрозрачный значок «play»: заполняет пустоту, при включении светится
        HeroArt(on = on, busy = s.picking || s.status == Status.STARTING,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 170.dp)
                .offset(y = (-56).dp).size(230.dp))

        Column(Modifier.align(Alignment.CenterStart).padding(start = 92.dp).widthIn(max = 540.dp)) {
            Text(
                "YouTube\nбез тормозов", color = Text1, fontSize = 46.sp,
                lineHeight = 50.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(16.dp))
            StatusLine(s)
            if (s.progress != null) {
                Spacer(Modifier.height(12.dp))
                ProgressLine(s.progress)
            }
            Spacer(Modifier.height(26.dp))
            BigButton(s, { if (android.os.SystemClock.elapsedRealtime() - noVideoAt > 2000) onToggle() }, Modifier.focusRequester(focus))
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                when (val u = s.update) {
                    is Updater.State.Available ->
                        Pill("⬇  Обновить до ${u.version}", accent = true, onClick = onUpdate)
                    is Updater.State.Downloading ->
                        Pill("Скачиваю… ${(u.progress * 100).toInt()}%", enabled = false, onClick = {})
                    is Updater.State.Installing ->
                        Pill("Устанавливаю…", enabled = false, onClick = {})
                    else -> {}
                }
                Pill("Подобрать заново", enabled = !s.picking, onClick = onPick)
                Pill("Лог", onClick = onLog)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Pill("Настройки", onClick = onSettings)
                if (on && !s.picking) Pill("Видео не идёт", onClick = {
                    // Кнопка сейчас исчезнет: переводим фокус пульта, чтобы он не потерялся
                    noVideoAt = android.os.SystemClock.elapsedRealtime()
                    runCatching { focus.requestFocus() }
                    onNoVideo()
                })
            }
        }

        Box(Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 22.dp)) { DonateCorner(onQr) }
    }
}

@Composable
private fun StatusLine(s: UiState) {
    val (text, color) = when {
        s.picking -> (s.message.ifEmpty { "Подбираю настройку…" }) to OrangeLight
        s.status == Status.ON && s.problem.isNotEmpty() -> s.problem to Orange
        s.status == Status.ON -> "Соединение проверено — проверь видео" to Green
        s.status == Status.STARTING -> "Включаю…" to OrangeLight
        s.status == Status.ERROR -> (s.message.ifEmpty { "Не получилось включить" }) to Orange
        else -> "Сейчас выключено" to Text2
    }
    val inf = rememberInfiniteTransition(label = "dot")
    val pulse by inf.animateFloat(0.4f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).clip(CircleShape)
                .background(color.copy(alpha = if (s.status == Status.ON || s.picking) pulse else 1f))
        )
        Spacer(Modifier.width(10.dp))
        Text(text, color = color, fontSize = 18.sp)
    }
    // Итог подбора и другие сообщения — второй строкой
    if (!s.picking && s.status != Status.ERROR && s.message.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(s.message, color = Text2, fontSize = 14.sp)
    }
}

/** Широкая главная кнопка. Выключено — оранжевая «Включить», включено — тёмная «Выключить». */
@Composable
private fun BigButton(s: UiState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val on = s.status == Status.ON
    val busy = s.picking || s.status == Status.STARTING
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(150), label = "big")
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .scale(scale)
            .height(66.dp)
            .widthIn(min = 300.dp)
            .clip(shape)
            .background(
                if (on || busy) Brush.linearGradient(listOf(Surface, Surface))
                else Brush.linearGradient(listOf(Orange, OrangeLight))
            )
            .border(
                if (focused) 3.dp else 1.5.dp,
                if (focused) Color.White else if (on || busy) SurfaceLine else OrangeLight, shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                enabled = !s.picking,
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onClick
            )
            .padding(horizontal = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        val fg = if (on || busy) Text1 else BgTop
        PowerIcon(fg, Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            when { s.picking -> "Подбираю…"; s.status == Status.STARTING -> "Включаю…"; on -> "Выключить"; else -> "Включить" },
            color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold
        )
    }
}

/** Декоративный значок справа: круг с треугольником «play». */
@Composable
private fun HeroArt(on: Boolean, busy: Boolean, modifier: Modifier) {
    val inf = rememberInfiniteTransition(label = "art")
    val breathe by inf.animateFloat(0.6f, 1f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
    val accent = when { on -> Orange; busy -> OrangeLight; else -> GlowBlue }
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = (if (on) 0.35f else 0.18f) * breathe), Color.Transparent), c, r * 1.4f),
            radius = r * 1.4f, center = c
        )
        drawCircle(accent.copy(alpha = if (on) 0.9f else 0.35f), radius = r * 0.78f, center = c, style = Stroke(3.dp.toPx()))
        val tri = androidx.compose.ui.graphics.Path().apply {
            moveTo(c.x - r * 0.22f, c.y - r * 0.32f)
            lineTo(c.x + r * 0.34f, c.y)
            lineTo(c.x - r * 0.22f, c.y + r * 0.32f)
            close()
        }
        drawPath(tri, accent.copy(alpha = if (on) 0.95f else 0.35f))
    }
}

/** QR «на кофе» в правом нижнем углу. Можно выбрать пультом: ОК — показать QR крупно. */
@Composable
private fun DonateCorner(onOpen: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, tween(150), label = "qr")
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.scale(scale).clip(shape)
            .background(Surface.copy(alpha = if (focused) 0.85f else 0.5f))
            .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else SurfaceLine, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onOpen
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White).padding(5.dp)) {
            Image(painterResource(R.drawable.donate_qr), contentDescription = "QR: поддержать проект",
                modifier = Modifier.size(84.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Нравится? Угости автора кофе ☕", color = Text1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("— наведи камеру телефона", color = Text2, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text("Бесплатно навсегда, донат — по желанию ❤️", color = Text2.copy(alpha = 0.75f), fontSize = 11.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                if (focused) "ОК — показать крупно" else "Выбери пультом, чтобы увеличить",
                color = if (focused) OrangeLight else Text2.copy(alpha = 0.6f), fontSize = 11.sp
            )
        }
    }
}
