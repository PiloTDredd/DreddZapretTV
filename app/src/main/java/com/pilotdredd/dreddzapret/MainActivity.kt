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
import com.pilotdredd.dreddzapret.engine.StrategySelectionPolicy
import com.pilotdredd.dreddzapret.engine.NetworkProfiles
import com.pilotdredd.dreddzapret.ui.MainScreen
import com.pilotdredd.dreddzapret.ui.UiState
import com.pilotdredd.dreddzapret.update.HolidayPolicy
import com.pilotdredd.dreddzapret.update.Updater
import com.pilotdredd.dreddzapret.update.WhatsNewPolicy
import com.pilotdredd.dreddzapret.engine.Route
import com.pilotdredd.dreddzapret.engine.Strategies
import com.pilotdredd.dreddzapret.engine.ProbeDiagnostics
import com.pilotdredd.dreddzapret.engine.Tester
import com.pilotdredd.dreddzapret.vpn.DzVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : ComponentActivity() {
    private val picking = MutableStateFlow(false)
    private val pickText = MutableStateFlow("")
    private val pickProgress = MutableStateFlow(0f)
    private var enableAfterPermission = false
    private var showWhatsNew by mutableStateOf(false)
    private var greeting by mutableStateOf<HolidayPolicy.Greeting?>(null)

    private val vpnPermission = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == RESULT_OK && enableAfterPermission) DzVpnService.start(this)
        else if (r.resultCode != RESULT_OK) AppState.message.value = "Нужно разрешить VPN: без него обход не работает"
        enableAfterPermission = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppState.loadPreferences(this)
        showWhatsNew = WhatsNewTracker.begin(this)
        setContent {
            val status by AppState.status.collectAsState()
            val problem by AppState.problem.collectAsState()
            val msg by AppState.message.collectAsState()
            val isPicking by picking.collectAsState()
            val pText by pickText.collectAsState()
            val progress by pickProgress.collectAsState()
            val update by Updater.state.collectAsState()
            val autoStart by AppState.autoStartEnabled.collectAsState()
            MainScreen(
                s = UiState(
                    status = status,
                    picking = isPicking,
                    progress = if (isPicking) progress else null,
                    // «Готово ✅» рядом с «YouTube не отвечает» сбивает с толку
                    message = if (isPicking) pText else msg.ifEmpty { if (problem.isEmpty()) pText else "" },
                    problem = problem,
                    strategy = AppState.strategy(this),
                    isTv = isTv(),
                    version = BuildConfig.VERSION_NAME,
                    update = update,
                    autoStart = autoStart,
                    showWhatsNew = showWhatsNew,
                    greeting = greeting,
                ),
                onToggle = { toggle() },
                onPick = { autopick(enableAfter = false) },
                onNoVideo = { if (!picking.value) { pickText.value = ""; DzVpnService.nextStrategy(this) } },
                onDonateLink = { openDonate() },
                onUpdate = { startUpdate() },
                onSettings = { openTelegram() },
                onAutoStartChange = { AppState.setAutoStart(this, it) },
                onWhatsNewDismissed = {
                    WhatsNewTracker.acknowledge(this)
                    showWhatsNew = false
                },
                onGreetingDismissed = {
                    GreetingTracker.markSeen(this, it)
                    greeting = null
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        greeting = GreetingTracker.toShow(this)
        // Каждый раз, когда приложение на экране: на ТВ его редко закрывают совсем, и onCreate не повторяется
        lifecycleScope.launch { Updater.check(this@MainActivity) }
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

    private fun openTelegram() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_URL)))
        } catch (_: Exception) {
            AppState.message.value = "Не нашёл приложение для ссылки: $TELEGRAM_URL"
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
        AppState.allTried = false
        AppState.stuckOnHost = null
        AppState.pickedEarlier += AppState.videoRejected
        AppState.videoRejected.clear()
        AppState.videoTraffic.clear()
        DzVpnService.cancelSearch()
        lifecycleScope.launch {
            val ctx: Context = this@MainActivity
            Tester.reset()
            pickProgress.value = 0f
            // Без обхода YouTube не проверяем: открытые запросы к YouTube у части провайдеров (Скайнет,
            // Ростелеком) закрывают адреса Google на минуты, и весь подбор потом идёт по закрытым адресам
            val dpi = ByeDpi(ctx, 10810)
            try {
            var best: Pair<String, Tester.Result>? = null
            pickText.value = "Ищу DNS без подмены…"
            // Те же DNS и адреса, что потом получит YouTube
            val route = withContext(Dispatchers.IO) {
                try { Route.find(ctx, dpi, Strategies.DEFAULT) } catch (e: Exception) { AppLog.add("pick", "${e.message}"); null }
            }
            if (route == null) {
                withContext(Dispatchers.IO) { dpi.stop() }
                pickText.value = "DNS не отвечает или подменяется. Проверь интернет и пришли нам лог: «Лог» → «Отправить лог»"
                picking.value = false
                return@launch
            }
            val ips = Tester.resolve(dpi.port, route)
            if (!Tester.online(ips)) {
                withContext(Dispatchers.IO) { dpi.stop() }
                pickText.value = "Google не отвечает — проверь интернет и попробуй ещё раз"
                picking.value = false
                return@launch
            }
            // Сначала — пропускает ли движок трафик вообще (без хитростей). Если нет, перебор бессмысленен
            pickText.value = "Проверяю движок…"
            val engine = if (withContext(Dispatchers.IO) { dpi.start("") }) Tester.engineCheck(dpi.port) else Tester.Engine.BROKEN
            if (engine == Tester.Engine.BROKEN) {
                withContext(Dispatchers.IO) { dpi.stop() }
                pickText.value = "Движок не работает на этом устройстве. Пришли нам лог: «Лог» → «Отправить лог»"
                picking.value = false
                return@launch
            }
            val waits = AtomicInteger()
            val extraTries = StrategySelectionPolicy.ExtraTries()
            var onlyEarlier = false
            val shaky = StrategySelectionPolicy.addressesShaky(route.aliveShare)
            // До конца списка в такой сети не дойдём, поэтому прежние варианты назад не отодвигаем
            val earlier = if (shaky) emptySet() else AppState.pickedEarlier.toSet()
            val all = StrategySelectionPolicy.pickOrder(Strategies.list, earlier)
            if (shaky) AppLog.add("pick", "отвечает ${route.aliveShare}% адресов YouTube: пробую только первые ${StrategySelectionPolicy.SHAKY_MANUAL_TRIES} вариантов")
            val sameHost = StrategySelectionPolicy.SameHost()
            var blamed = 0
            var blockedInRow = 0
            for ((i, s) in all.withIndex()) {
                // Новые варианты лучше не нашли — остаётся сравнить с теми, что выбирали раньше
                if (onlyEarlier && s !in earlier) continue
                if (shaky && i >= StrategySelectionPolicy.SHAKY_MANUAL_TRIES) break
                if (!ByeDpi.supported(s)) { AppLog.add("pick", "${i + 1}/${all.size}: пропускаю, нужен -S :: $s"); continue }
                pickText.value = "Пробую вариант ${i + 1} из ${all.size}…"
                pickProgress.value = (i + 1f) / (all.size + 1f)
                val started = withContext(Dispatchers.IO) {
                    // UDP нужен для DNS: без него проверка не узнает, с какого видеосервера пойдёт видео
                    dpi.start(s, allowUdp = true, dnsFakeTtl = route.fakeTtl)
                }
                if (!started) { AppLog.add("pick", "${i + 1}/${all.size}: движок не запустился"); continue }
                val r = Tester.checkPatient(dpi.port, ips, waits, fast = true) { sec ->
                    for (left in sec downTo 1) {
                        pickText.value = "${ProbeDiagnostics.retryMessage(left)} (вариант ${i + 1} из ${all.size})"
                        delay(1000)
                    }
                    true
                }
                withContext(Dispatchers.IO) { dpi.stop() }
                AppLog.add("pick", "${i + 1}/${all.size}: ${r.ok}/${r.total}, видео ${r.videoOk} :: $s")
                if (best == null || r.score > best.second.score) best = s to r
                if (StrategySelectionPolicy.stopSearch(r)) break
                if (sameHost.spend(r)) {
                    AppLog.add("pick", ProbeDiagnostics.sameHostLog(sameHost.stuckOn.orEmpty()))
                    break
                }
                blamed = if (r.addressesToBlame) blamed + 1 else 0
                if (blamed >= StrategySelectionPolicy.BLAMED_IN_ROW) {
                    AppLog.add("pick", "видео отвечает, а адреса сайта YouTube нет: дальше перебирать бесполезно")
                    break
                }
                // Подходящий вариант уже есть, но видеосервер не ответил: ищем лучше, но недолго
                if (best?.second?.let(StrategySelectionPolicy::enoughForSearch) == true && extraTries.spend(r)) onlyEarlier = true
                blockedInRow = if (r.ipBlocked) blockedInRow + 1 else 0
                if (StrategySelectionPolicy.addressesClosed(blockedInRow, waits.get())) {
                    AppLog.add("pick", "адреса YouTube не отвечают совсем, останавливаю перебор")
                    break
                }
            }
            // Быстрый отсев отбросил всё: одна полная проверка, чтобы в логе и сообщении было, что именно не открывается
            if (best != null && best.second.ok == 0 && !best.second.ipBlocked) {
                pickText.value = "Проверяю, что не открывается…"
                val saved = AppState.strategy(ctx)
                if (withContext(Dispatchers.IO) { dpi.start(saved, allowUdp = true, dnsFakeTtl = route.fakeTtl) }) best = saved to Tester.check(dpi.port, ips)
                withContext(Dispatchers.IO) { dpi.stop() }
            }
            picking.value = false
            val b = best
            if (b?.second?.usable != true) Route.forget()
            if (b == null || b.second.ok == 0) {
                // The full list has already been checked. Do not immediately launch the same
                // long scan again when the user turns the VPN on after this failed attempt.
                AppState.allTried = StrategySelectionPolicy.skipImmediateRetry(searchCompleted = true, result = b?.second)
                pickText.value = if (b?.second?.ipBlocked == true)
                    ProbeDiagnostics.CONNECTION_FAILURE
                else "Не нашёл рабочую стратегию. Пришли нам лог: «Лог» → «Отправить лог»"
                return@launch
            }
            // Partial probe success is not a usable strategy. Keep the last known selection
            // instead of persisting the best failing candidate from this scan.
            // Исключение: перебор упёрся в один адрес, на который вариант не влияет, — оставляем лучший
            val keep = StrategySelectionPolicy.worthKeeping(b.second) || sameHost.stuckOn != null
            val persisted = if (sameHost.stuckOn != null) b.first
                else StrategySelectionPolicy.persistedStrategy(AppState.strategy(ctx), b.first, b.second)
            if (persisted != AppState.strategy(ctx)) AppState.setStrategy(ctx, persisted)
            if (keep) {
                val transport = NetworkProfiles.transport(ctx)
                NetworkProfiles.remember(ctx, transport, b.first)
                NetworkProfiles.markSearched(ctx, transport, b.first, b.second)
                // Круг закончился: снова пришли к уже выбранному
                if (b.first in earlier) AppState.pickedEarlier.clear()
                AppState.pickedEarlier += b.first
            }
            AppState.allTried = StrategySelectionPolicy.skipImmediateRetry(searchCompleted = true, result = b.second)
            AppState.stuckOnHost = sameHost.stuckOn
            pickText.value = ProbeDiagnostics.warning(b.second).ifEmpty {
                if (sameHost.stuckOn != null) ProbeDiagnostics.ADDRESS_FAILURE else
                if (StrategySelectionPolicy.enoughForSearch(b.second)) "Проверка соединения пройдена — проверь видео ✅"
                else if (!b.second.coreOk) "YouTube пока не открывается (${b.second.ok} из ${b.second.total}). Пришли нам лог: «Лог» → «Отправить лог»"
                else if (b.second.videoOk == 0) "Видео пока не проходит (${b.second.ok} из ${b.second.total}). Пришли нам лог: «Лог» → «Отправить лог»"
                else if (!b.second.imagesOk) "Нашёл настройку, но превью могут не грузиться"
                else "Лучшее, что нашёл: ${b.second.ok} из ${b.second.total} проверок"
            }
            if (AppState.status.value == Status.ON || AppState.status.value == Status.STARTING) {
                DzVpnService.restart(ctx)
            } else if (enableAfter) enable()
            } finally {
                // Экран могли закрыть во время подбора: корутина отменяется, но движок надо остановить
                withContext(NonCancellable + Dispatchers.IO) { dpi.stop() }
                picking.value = false
            }
        }
    }
}

/** Detect an update from PackageManager's install/update timestamps or existing app preferences. */
private object WhatsNewTracker {
    private const val KEY = "whats_new_seen"

    fun begin(ctx: Context): Boolean {
        val prefs = ctx.getSharedPreferences("dz", Context.MODE_PRIVATE)
        val seen = prefs.getString(KEY, null)
        val packageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val previousInstall = packageInfo.lastUpdateTime > packageInfo.firstInstallTime ||
            prefs.all.keys.any { it != KEY }
        val show = WhatsNewPolicy.shouldShow(seen, BuildConfig.VERSION_NAME, previousInstall)
        // Mark at display time so process recreation or a reboot cannot show the same release twice.
        if (show || seen == null) prefs.edit().putString(KEY, BuildConfig.VERSION_NAME).apply()
        return show
    }

    fun acknowledge(ctx: Context) {
        ctx.getSharedPreferences("dz", Context.MODE_PRIVATE).edit()
            .putString(KEY, BuildConfig.VERSION_NAME).apply()
    }
}

/** Отдельный файл настроек: по ключам в «dz» [WhatsNewTracker] отличает обновление от новой установки. */
private object GreetingTracker {
    private const val KEY = "seen"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("greetings", Context.MODE_PRIVATE)
    private fun seen(ctx: Context) = prefs(ctx).getStringSet(KEY, null).orEmpty()

    fun toShow(ctx: Context) = HolidayPolicy.toShow(Calendar.getInstance(), seen(ctx))

    fun markSeen(ctx: Context, greeting: HolidayPolicy.Greeting) =
        prefs(ctx).edit().putStringSet(KEY, seen(ctx) + greeting.key).apply()
}

const val DONATE_URL = "https://pay.cloudtips.ru/p/129557e1"
const val TELEGRAM_URL = "https://t.me/pilotdreddtech"
