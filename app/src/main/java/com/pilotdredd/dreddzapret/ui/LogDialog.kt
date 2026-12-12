package com.pilotdredd.dreddzapret.ui

import android.os.Build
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
import com.pilotdredd.dreddzapret.AppLog
import kotlinx.coroutines.launch

/** Журнал на весь экран: чтобы сфотографировать и прислать. Листается кнопками — удобно с пульта. */
@Composable
internal fun LogDialog(s: UiState, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val lines = remember { AppLog.snapshot() }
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
                Pill("▲ Выше", onClick = { scope.launch { scroll.animateScrollTo(scroll.value - scroll.viewportSize * 3 / 4) } })
                Pill("▼ Ниже", onClick = { scope.launch { scroll.animateScrollTo(scroll.value + scroll.viewportSize * 3 / 4) } })
            }
        }
    }
}
