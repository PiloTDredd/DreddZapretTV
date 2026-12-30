package com.pilotdredd.dreddzapret.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.pilotdredd.dreddzapret.TELEGRAM_URL

@Composable
internal fun SettingsDialog(
    state: UiState,
    onClose: () -> Unit,
    onAutoStartChange: (Boolean) -> Unit,
    onTelegram: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp))
                .background(BgBottom)
                .border(1.dp, SurfaceLine, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Настройки", color = Text1, fontSize = 22.sp)
            Spacer(Modifier.height(16.dp))
            Text("Автозапуск после включения ТВ", color = Text1, fontSize = 17.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(5.dp))
            Text(
                "Запустит обход после перезагрузки, если Android уже разрешил VPN. Некоторые прошивки также требуют разрешить автозапуск DreddZapret TV в системных настройках.",
                color = Text2, fontSize = 13.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Pill(
                text = if (state.autoStart) "Автозапуск: включён" else "Автозапуск: выключен",
                accent = state.autoStart,
                onClick = { onAutoStartChange(!state.autoStart) },
                modifier = Modifier.focusRequester(focus)
            )
            Spacer(Modifier.height(18.dp))
            if (state.isTv) {
                val code = remember { telegramQr() }
                if (code != null) {
                    Spacer(Modifier.height(16.dp))
                    Text("Наш Telegram — сканируй QR камерой", color = Text1, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    Image(code, contentDescription = "QR-код Telegram DreddZapret", modifier = Modifier.size(190.dp))
                    Text(TELEGRAM_URL, color = Text2, fontSize = 12.sp)
                }
            } else {
                Pill("Наш Telegram", onClick = onTelegram)
            }
            Spacer(Modifier.height(18.dp))
            Pill("Закрыть", onClick = onClose)
        }
    }
}

@Composable
internal fun WhatsNewDialog(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp))
                .background(BgBottom)
                .border(1.dp, SurfaceLine, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 30.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Что нового в 2.4.2", color = Text1, fontSize = 24.sp)
            Spacer(Modifier.height(14.dp))
            Text(
                "• Приложение находит Electric Eel и пускает его через обход.\n\n" +
                    "• Если адреса YouTube отвечают через раз, приложение больше не запускает длинный перебор.\n\n" +
                    "• Подбор на Android 7–9 снова быстрый.\n\n" +
                    "• Обход действует только на сайты YouTube: обновления и перевод внутри приложений идут напрямую.\n\n" +
                    "• Запасной защищённый DNS, если провайдер подменяет обычный.",
                color = Text1, fontSize = 15.sp, textAlign = TextAlign.Start
            )
            Spacer(Modifier.height(20.dp))
            Pill("ОК", accent = true, onClick = onClose, modifier = Modifier.focusRequester(focus))
        }
    }
}

private fun telegramQr(): ImageBitmap? = try {
    val size = 380
    val matrix = QRCodeWriter().encode(TELEGRAM_URL, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i ->
        if (matrix[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
} catch (_: Exception) { null }
