package com.pilotdredd.dreddzapret.ui

import android.content.Intent
import android.content.ClipData
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.pilotdredd.dreddzapret.report.LogServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.pilotdredd.dreddzapret.AppLog
import kotlinx.coroutines.launch
import java.io.File

/** Журнал на весь экран: чтобы сфотографировать и прислать. Листается кнопками — удобно с пульта. */
@Composable
internal fun LogDialog(s: UiState, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val lines = remember { AppLog.snapshot().takeLast(400) } // весь журнал одним текстом слабая приставка не потянет; в файле он целиком
    var showSend by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Сразу показываем конец: там итог
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Поля — с запасом на обрезку краёв на ТВ
        Column(Modifier.fillMaxSize().background(BgTop).padding(horizontal = 40.dp, vertical = 26.dp)) {
            Text(
                "DreddZapret TV ${s.version} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Build.SUPPORTED_ABIS.firstOrNull()}",
                color = Text1, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
            Text("Статус: ${s.status} · Настройка: ${s.strategy}", color = Text2, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                Text(
                    lines.joinToString("\n").ifEmpty { "Пока пусто. Нажми «Подобрать заново» и открой лог снова." },
                    color = Text1, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Закрыть", onClick = onClose, modifier = Modifier.focusRequester(focus))
                Pill("📤 Отправить лог", accent = true, onClick = { showSend = true })
                Pill("▲ Выше", onClick = { scope.launch { scroll.animateScrollTo(scroll.value - scroll.viewportSize * 3 / 4) } })
                Pill("▼ Ниже", onClick = { scope.launch { scroll.animateScrollTo(scroll.value + scroll.viewportSize * 3 / 4) } })
            }
        }
    }
    if (showSend) SendLogDialog(s, onClose = { showSend = false })
}

/**
 * «Отправить лог»: на ТВ — QR с адресом, телефон в той же Wi-Fi открывает лог и копирует/скачивает его.
 * На телефоне — ещё и обычное «Поделиться».
 */
@Composable
private fun SendLogDialog(s: UiState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val focus = remember { FocusRequester() }
    val report = { LogServer.report(s.strategy, s.status.name) }
    val summary = { LogServer.summary(s.strategy, s.status.name) }
    var url by remember { mutableStateOf<String?>(null) }
    var qr by remember { mutableStateOf<ImageBitmap?>(null) }
    var started by remember { mutableStateOf(false) }
    // Фокус пульта — сразу на «Закрыть»: раньше он ставился только после запуска раздачи,
    // и до этого пульт ничего в окне не трогал — выглядело как зависание
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        val u = withContext(Dispatchers.IO) { runCatching { LogServer.start(summary, report) }.getOrNull() }
        qr = u?.let { withContext(Dispatchers.Default) { qrBitmap(it) } }
        url = u
        started = true
        runCatching { focus.requestFocus() }
    }
    DisposableEffect(Unit) { onDispose { LogServer.stop() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(BgBottom, BgTop)))
                .border(1.dp, SurfaceLine, RoundedCornerShape(24.dp))
                .heightIn(max = 470.dp)
                // Если на ТВ не влезает по высоте — листается, кнопки не обрезаются
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Отправить лог", color = Text1, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    url != null -> "Телефон в той же домашней сети: наведи камеру на QR и скачай лог (.txt)."
                    started -> "Не нашёл домашнюю сеть. Нажми «Поделиться логом-файлом»."
                    else -> "Готовлю…"
                },
                color = Text2, fontSize = 13.sp, textAlign = TextAlign.Center
            )
            // Кнопки — сразу под текстом, над QR: на ТВ их точно видно, и до них дотягивается пульт
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Закрыть", onClick = onClose, modifier = Modifier.focusRequester(focus))
                Pill("Поделиться файлом", onClick = {
                    try {
                        val file = File(ctx.cacheDir, "dreddzapret-log.txt")
                        file.writeText(report(), Charsets.UTF_8)
                        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "Лог DreddZapret TV ${s.version}")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        send.clipData = ClipData.newUri(ctx.contentResolver, "Лог DreddZapret TV", uri)
                        ctx.startActivity(Intent.createChooser(send, "Отправить лог").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                })
            }
            val code = qr
            if (code != null) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
                    Image(code, contentDescription = "QR: открыть лог на телефоне", modifier = Modifier.size(220.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(url.orEmpty(), color = Text2, fontSize = 12.sp)
            }
        }
    }
}

private fun qrBitmap(text: String): ImageBitmap? = try {
    val size = 440
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
} catch (_: Exception) { null }
