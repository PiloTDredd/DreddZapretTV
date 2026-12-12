package com.pilotdredd.dreddzapret

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.pilotdredd.dreddzapret.engine.ByeDpi
import com.pilotdredd.dreddzapret.ui.MainScreen
import com.pilotdredd.dreddzapret.ui.UiState
import com.pilotdredd.dreddzapret.update.Updater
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
    private val pickProgress = MutableStateFlow(0f)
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
            val problem by AppState.problem.collectAsState()
            val msg by AppState.message.collectAsState()
            val isPicking by picking.collectAsState()
            val pText by pickText.collectAsState()
            val progress by pickProgress.collectAsState()
            val update by Updater.state.collectAsState()
            MainScreen(
                s = UiState(
                    status = status,
                    picking = isPicking,
                    progress = if (isPicking) progress else null,
                    message = if (isPicking) pText else msg.ifEmpty { pText },
                    problem = problem,
                    strategy = AppState.strategy(this),
                    isTv = isTv(),
                    version = BuildConfig.VERSION_NAME,
                    update = update,
                ),
                onToggle = { toggle() },
                onPick = { autopick(enableAfter = false) },
                onDonateLink = { openDonate() },
                onUpdate = { startUpdate() },
            )
        }
        lifecycleScope.launch { Updater.check(this@MainActivity) }
    }

    override fun onResume() {
        super.onResume()
        // Вернулись из настроек «Установка неизвестных приложений» — продолжаем обновление
        if (pendingUpdate && Updater.canInstall(this)) {
            pendingUpdate = false
            lifecycleScope.launch { Updater.downloadAndInstall(this@MainActivity) }
        }
        (Updater.state.value as? Updater.State.Failed)?.let {
            AppState.message.value = it.message
            Updater.state.value = Updater.State.Idle
            lifecycleScope.launch { Updater.check(this@MainActivity, force = true) }
        }
    }

    private var pendingUpdate = false

    private fun startUpdate() {
        if (!Updater.canInstall(this)) {
            // Один раз: Android попросит разрешить установку из DreddZapret TV
            pendingUpdate = true
            AppState.message.value = "Разреши установку обновлений для DreddZapret TV и вернись назад"
            try { startActivity(Updater.permissionIntent(this)) } catch (_: Exception) {}
            return
        }
        lifecycleScope.launch { Updater.downloadAndInstall(this@MainActivity) }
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
            pickProgress.value = 0f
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
                pickText.value = "Пробую вариант ${i + 1} из ${all.size}…"
                pickProgress.value = (i + 1f) / (all.size + 1f)
                val started = withContext(Dispatchers.IO) { dpi.start(s) }
                if (!started) { AppLog.add("pick", "${i + 1}/${all.size}: движок не запустился"); continue }
                val r = Tester.check(10810)
                withContext(Dispatchers.IO) { dpi.stop() }
                // Сначала — чтобы работали и сайт с API, и хоть одно видео; потом число видеосерверов, потом остальное
                fun score(x: Tester.Result) =
                    (if (x.uiOk && x.videoOk > 0) 1000 else 0) + x.videoOk * 100 + x.ok
                AppLog.add("pick", "${i + 1}/${all.size}: ${r.ok}/${r.total}, видео ${r.videoOk} :: $s")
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
            pickText.value = if (b.second.allOk) "Готово: нашёл рабочую настройку ✅"
                else if (!b.second.uiOk) "YouTube пока не открывается (${b.second.ok} из ${b.second.total}). Открой «Лог» и пришли нам фото"
                else if (b.second.videoOk == 0) "Видео пока не проходит (${b.second.ok} из ${b.second.total}). Открой «Лог» и пришли нам фото"
                else "Лучшее, что нашёл: ${b.second.ok} из ${b.second.total} проверок"
            if (AppState.status.value == Status.ON) {
                DzVpnService.restart(ctx)
            } else if (enableAfter) enable()
        }
    }
}

const val DONATE_URL = "https://pay.cloudtips.ru/p/129557e1"
