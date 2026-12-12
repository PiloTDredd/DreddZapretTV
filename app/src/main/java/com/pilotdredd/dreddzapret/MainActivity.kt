package com.pilotdredd.dreddzapret

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.pilotdredd.dreddzapret.engine.ByeDpi
import com.pilotdredd.dreddzapret.engine.Strategies
import com.pilotdredd.dreddzapret.engine.Tester
import com.pilotdredd.dreddzapret.vpn.DzVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val picking = MutableStateFlow(false)
    private val pickText = MutableStateFlow("")
    private var enableAfterPermission = false

    private val vpnPermission = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == RESULT_OK && enableAfterPermission) DzVpnService.start(this)
        else if (r.resultCode != RESULT_OK) AppState.message.value = "Нужно разрешить VPN: без него обход не работает"
        enableAfterPermission = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val status by AppState.status.collectAsState()
            val msg by AppState.message.collectAsState()
            val isPicking by picking.collectAsState()
            val pText by pickText.collectAsState()
            MainScreen(
                status = status,
                message = if (isPicking) pText else msg.ifEmpty { pText },
                strategy = AppState.strategy(this),
                picking = isPicking,
                onToggle = { toggle() },
                onPick = { autopick(enableAfter = false) },
                isTv = isTv(),
                onDonateLink = { openDonate() },
            )
        }
        handleDebug(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebug(intent)
    }

    /**
     * Только в отладочной сборке, для подбора с ПК по adb:
     *  --es probe "стр1|стр2"  — проверить список стратегий и записать результат в лог
     *  --es apply "стратегия"  — сохранить стратегию и перезапустить VPN
     *  --es cluster "sn-xxx"   — задать кластер видеосерверов вручную
     */
    private fun handleDebug(i: Intent?) {
        if (!BuildConfig.DEBUG || i == null) return
        i.getStringExtra("apply")?.let { s ->
            AppState.setStrategy(this, s)
            if (AppState.status.value == Status.ON) DzVpnService.stop(this)
            lifecycleScope.launch { kotlinx.coroutines.delay(1500); DzVpnService.start(this@MainActivity) }
        }
        val list = i.getStringExtra("probe")?.split("|")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: return
        i.removeExtra("probe")
        lifecycleScope.launch {
            val dpi = ByeDpi(this@MainActivity, 10811)
            for (s in list) {
                if (!withContext(Dispatchers.IO) { dpi.start(s) }) { Log.i("probe", "FAILSTART $s"); continue }
                val r = Tester.check(10811)
                withContext(Dispatchers.IO) { dpi.stop() }
                Log.i("probe", "RES ok=${r.ok}/${r.total} video=${r.videoOk} fail=${r.failed.joinToString(",") { it.substringBefore('.') }} :: $s")
            }
            Log.i("probe", "DONE")
        }
    }

    private fun isTv() = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun openDonate() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DONATE_URL)))
        } catch (_: Exception) {
            AppState.message.value = "Не нашёл браузер. Ссылка: $DONATE_URL"
        }
    }

    private fun toggle() {
        when (AppState.status.value) {
            Status.ON, Status.STARTING -> DzVpnService.stop(this)
            else -> if (!AppState.hasPicked(this)) autopick(enableAfter = true) else enable()
        }
    }

    private fun enable() {
        val intent = VpnService.prepare(this)
        if (intent != null) {
            enableAfterPermission = true
            vpnPermission.launch(intent)
        } else {
            DzVpnService.start(this)
        }
    }

    private fun autopick(enableAfter: Boolean) {
        if (picking.value) return
        picking.value = true
        AppState.message.value = ""
        lifecycleScope.launch {
            val ctx: Context = this@MainActivity
            Tester.reset()
            pickText.value = "Проверяю YouTube без обхода…"
            val direct = Tester.check(null)
            if (direct.allOk) {
                pickText.value = "YouTube и так открывается без обхода. Если видео всё равно тормозит — включи обход."
                AppState.setStrategy(ctx, Strategies.DEFAULT)
                picking.value = false
                return@launch
            }
            val dpi = ByeDpi(ctx, 10810)
            var best: Pair<String, Tester.Result>? = null
            val all = Strategies.list
            for ((i, s) in all.withIndex()) {
                pickText.value = "Подбираю: ${i + 1} из ${all.size}…"
                val started = withContext(Dispatchers.IO) { dpi.start(s) }
                if (!started) continue
                val r = Tester.check(10810)
                withContext(Dispatchers.IO) { dpi.stop() }
                // Главное — видео: сначала число рабочих видеосерверов, потом остальное
                fun score(x: Tester.Result) = x.videoOk * 100 + x.ok
                if (best == null || score(r) > score(best.second)) best = s to r
                if (r.allOk) break
            }
            picking.value = false
            val b = best
            if (b == null || b.second.ok == 0) {
                pickText.value = "Не нашёл рабочую стратегию. Проверь интернет и попробуй ещё раз."
                return@launch
            }
            AppState.setStrategy(ctx, b.first)
            pickText.value = if (b.second.allOk) "Готово: нашёл рабочую стратегию ✅"
                else "Лучшее, что нашёл: ${b.second.ok} из ${b.second.total} проверок"
            if (AppState.status.value == Status.ON) {
                DzVpnService.stop(ctx); DzVpnService.start(ctx)
            } else if (enableAfter) enable()
        }
    }
}

const val DONATE_URL = "https://pay.cloudtips.ru/p/129557e1"

private val Navy = Color(0xFF0B1530)
private val Accent = Color(0xFFFF8A1F)
private val Muted = Color(0xFF9AA4BF)
private val Green = Color(0xFF3DDC84)

@Composable
fun MainScreen(
    status: Status,
    message: String,
    strategy: String,
    picking: Boolean,
    onToggle: () -> Unit,
    onPick: () -> Unit,
    isTv: Boolean,
    onDonateLink: () -> Unit,
) {
    var showQr by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val on = status == Status.ON
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Navy)) {
        Column(
            Modifier.fillMaxSize().background(Navy).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("DreddZapret", color = Color.White, fontSize = 32.sp)
            Text("YouTube без тормозов", color = Muted, fontSize = 16.sp)
            Spacer(Modifier.height(24.dp))
            Text(
                when (status) {
                    Status.ON -> "Включено"
                    Status.STARTING -> "Включаю…"
                    Status.ERROR -> "Ошибка"
                    Status.OFF -> "Выключено"
                },
                color = when (status) { Status.ON -> Green; Status.ERROR -> Accent; else -> Muted },
                fontSize = 20.sp
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onToggle,
                enabled = !picking,
                modifier = Modifier.height(64.dp).widthIn(min = 260.dp).focusRequester(focus)
            ) {
                Text(if (on) "Выключить" else "Включить", fontSize = 20.sp)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onPick, enabled = !picking, modifier = Modifier.widthIn(min = 260.dp)) {
                Text("Подобрать заново", fontSize = 16.sp)
            }
            Spacer(Modifier.height(20.dp))
            if (picking) {
                CircularProgressIndicator(color = Accent)
                Spacer(Modifier.height(12.dp))
            }
            if (message.isNotEmpty()) {
                Text(message, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            Text("Стратегия: $strategy", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(20.dp))
            // На ТВ — QR (сканировать телефоном), на телефоне — сразу ссылка
            TextButton(onClick = { if (isTv) showQr = true else onDonateLink() }) {
                Text("☕ Поддержать: на кофе", color = Accent, fontSize = 16.sp)
            }
        }
        if (showQr) DonateQrDialog(onClose = { showQr = false })
    }
}

@Composable
fun DonateQrDialog(onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.background(Navy).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Поддержать DreddZapret", color = Color.White, fontSize = 22.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Наведи камеру телефона на код — откроется оплата.\nДобровольно, программа бесплатная ❤️",
                color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Image(
                painterResource(R.drawable.donate_qr), contentDescription = "QR на кофе",
                modifier = Modifier.size(260.dp).background(Color.White)
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onClose, modifier = Modifier.focusRequester(focus)) { Text("Закрыть") }
        }
    }
}
