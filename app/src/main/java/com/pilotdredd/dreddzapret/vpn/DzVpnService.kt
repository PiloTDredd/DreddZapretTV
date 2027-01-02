package com.pilotdredd.dreddzapret.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.ParcelFileDescriptor
import com.pilotdredd.dreddzapret.AppLog
import com.pilotdredd.dreddzapret.AppState
import com.pilotdredd.dreddzapret.BuildConfig
import com.pilotdredd.dreddzapret.MainActivity
import com.pilotdredd.dreddzapret.R
import com.pilotdredd.dreddzapret.Status
import com.pilotdredd.dreddzapret.engine.ByeDpi
import com.pilotdredd.dreddzapret.engine.Route
import com.pilotdredd.dreddzapret.engine.SafeDns
import com.pilotdredd.dreddzapret.engine.Strategies
import com.pilotdredd.dreddzapret.engine.StrategySelectionPolicy
import com.pilotdredd.dreddzapret.engine.ProbeDiagnostics
import com.pilotdredd.dreddzapret.engine.Tester
import com.pilotdredd.dreddzapret.engine.NetworkProfiles
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * VPN только для приложений YouTube: их трафик идёт в hev-socks5-tunnel,
 * оттуда в byedpi (локальный SOCKS5), который и обходит замедление.
 * Остальные приложения VPN не трогает.
 */
class DzVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var dpi: ByeDpi? = null
    private var guard: LoopGuard? = null
    /** Адреса YouTube от последней проверки: для строк лога после включения. */
    @Volatile private var lastIps: Map<String, List<java.net.InetAddress>> = emptyMap()
    /** Всё включение/выключение — в одном фоновом потоке: Android запрещает сеть в главном. */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var activeTransport = "other"
    @Volatile private var pendingTransport: String? = null
    private val physicalNetworks = java.util.concurrent.ConcurrentHashMap<Network, String>()
    @Volatile private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    @Volatile private var networkSwitchAllowed = false
    @Volatile private var enabledAt = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // «Выключить» и перезапуск прерывают перебор вариантов: он может идти минуты
        if (intent?.action in listOf(ACTION_STOP, ACTION_RESTART, ACTION_NEXT)) commands.incrementAndGet()
        val no = commands.get()
        val searchNo = searches.get()
        when (intent?.action) {
            ACTION_BOOT_START -> {
                startForegroundCompat()
                worker.execute { startAll(startId, no, searchNo) }
            }
            ACTION_STOP -> {
                networkSwitchAllowed = false
                pendingTransport = null
                // Текущая проверка доработает несколько секунд — покажем, что нажатие принято
                if (AppState.status.value == Status.STARTING) AppState.message.value = "Останавливаю…"
                worker.execute { stopAll(); stopSelf(startId) }
                return START_NOT_STICKY
            }
            // Одной командой: «стоп» и «старт» подряд гасили сервис уже после нового запуска
            ACTION_RESTART -> {
                networkSwitchAllowed = false
                startForegroundCompat()
                worker.execute { teardown(); startAll(startId, no, searchNo) }
            }
            ACTION_NEXT -> {
                networkSwitchAllowed = false
                startForegroundCompat()
                worker.execute {
                    val bypassed = appBypassed()
                    rememberTraffic()
                    teardown()
                    startAll(startId, no, searchNo, next = true)
                    if (bypassed && AppState.status.value == Status.ON) {
                        AppLog.add(TAG, "YouTube почти не обращался к обходу; приложения Яндекса: ${yandexApps()}")
                        AppState.problem.value = ProbeDiagnostics.APP_BYPASSES
                    }
                }
            }
            else -> {
                // Уведомление нужно показать сразу (требование Android к foreground-сервису)
                startForegroundCompat()
                worker.execute { startAll(startId, no, searchNo) }
            }
        }
        return START_STICKY
    }

    /** Человек недоволен текущим вариантом: запоминаем, сколько с ним скачалось. */
    private fun rememberTraffic() {
        val strategy = dpi?.strategy
        if (tun == null || strategy.isNullOrEmpty()) return
        val st = try { TunnelNative.TProxyGetStats() } catch (_: Throwable) { null } ?: return
        AppState.videoTraffic[strategy] =
            StrategySelectionPolicy.Traffic(st[3], (android.os.SystemClock.elapsedRealtime() - enabledAt) / 1000)
    }

    /** С включения обхода через него почти ничего не прошло. */
    private fun appBypassed(): Boolean {
        if (tun == null) return false
        val st = try { TunnelNative.TProxyGetStats() } catch (_: Throwable) { null } ?: return false
        return StrategySelectionPolicy.appBypassesTunnel(st[3], (android.os.SystemClock.elapsedRealtime() - enabledAt) / 1000)
    }

    /** На Яндекс ТВ YouTube может открывать не сам плеер, а другое приложение Яндекса: для лога. */
    private fun yandexApps(): String = launchableApps().filter { it.startsWith("com.yandex.") }.joinToString().ifEmpty { "нет" }

    private fun startAll(startId: Int, commandNo: Int, searchNo: Int, next: Boolean = false) {
        if (tun != null) return
        // Предыдущий «стоп» в очереди мог снять уведомление — ставим снова
        startForegroundCompat()
        AppState.status.value = Status.STARTING
        AppState.message.value = ""
        AppState.problem.value = ""
        try {
            val route = startEngine(commandNo, searchNo, next) ?: return // дальше сработает следующая команда

            val b = Builder()
                .setSession("DreddZapret TV")
                .setMtu(MTU)
                .addAddress(TUN_ADDRESS, 32)
                .addRoute("0.0.0.0", 0)
                .setBlocking(false)
            route.dns.forEach { b.addDnsServer(it) }
            // IPv6 не выдаём: у большинства провайдеров его нет, и приложения
            // зря шли бы на IPv6-адреса Google. Без IPv6-адреса они используют IPv4.
            // Только установленные: на части прошивок addAllowedApplication не ругается на отсутствующие,
            // и раньше лог писал «приложений: 17», даже если YouTube на устройстве нет вовсе
            val installed = targetApps().filter { pkg ->
                try { packageManager.getPackageInfo(pkg, 0); true } catch (_: PackageManager.NameNotFoundException) { false }
            }
            AppLog.add(TAG, "приложения YouTube на устройстве: ${installed.joinToString().ifEmpty { "не нашёл ни одного" }}")
            logNetwork()
            var added = 0
            for (pkg in installed) {
                try { b.addAllowedApplication(pkg); added++ } catch (_: PackageManager.NameNotFoundException) {}
            }
            if (added == 0) error("не найдено приложение YouTube. Какое приложение YouTube у тебя стоит? Напиши нам")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) b.setMetered(false)

            val fd = b.establish() ?: error("Android не дал включить VPN")
            tun = fd
            val captured = LoopGuard.ownTrafficCaptured(TUN_ADDRESS)
            if (captured && guard == null) escapeLoop()
            else AppLog.add(TAG, "движок в туннеле: ${if (captured) "да" else "нет"}, защита от петли: ${if (guard != null) "включена" else "не нужна"}")
            val cfg = File(filesDir, "tunnel.yml").apply { writeText(tunnelConfig(dpi?.port ?: PORT)) }
            if (!TunnelNative.TProxyStartService(cfg.absolutePath, fd.fd)) error("туннель не запустился")

            watchUnderlyingNetworks()

            AppLog.add(TAG, "включено, приложений: $added, DNS: ${route.dns.joinToString()}")
            AppState.status.value = Status.ON
            enabledAt = android.os.SystemClock.elapsedRealtime()
            networkSwitchAllowed = true
            watchTraffic(fd)
            val port = dpi?.port ?: PORT
            val ips = lastIps
            watchLoop(fd)
            Thread({
                Tester.logStream(port)
                if (!Tester.logTls12(port, ips)) tryTls12(fd, ips)
            }, "stream-probe").apply { isDaemon = true }.start()
        } catch (e: Throwable) {
            AppLog.add(TAG, "ошибка: ${e.javaClass.simpleName} ${e.message}")
            stopAll()
            AppState.status.value = Status.ERROR
            AppState.message.value = "Ошибка: ${e.message}"
            stopSelf(startId)
        }
    }

    /** Прошивка завернула в туннель и нас: выводим из него соединения движка, иначе он ходит по кругу. */
    private fun escapeLoop() {
        AppLog.add(TAG, "прошивка направила в туннель всю приставку, вывожу из него движок")
        if (startGuard() && dpi?.restart() != true) error("движок не запустился")
    }

    private fun startGuard(): Boolean {
        guard?.stop()
        val g = LoopGuard(this)
        return try {
            g.start()
            guard = g
            SafeDns.protect = { protect(it) }
            ByeDpi.protectPath = g.path
            true
        } catch (e: Exception) {
            g.stop()
            guard = null
            AppLog.add(TAG, "защита от петли не запустилась: ${e.javaClass.simpleName} ${e.message}")
            false
        }
    }

    /**
     * Сразу после включения Android мог ещё не применить правила туннеля, и первая проверка ничего не увидит.
     * Смотрим ещё несколько раз; если движок попал в туннель без защиты — перезапускаем обход уже с ней.
     */
    private fun watchLoop(fd: ParcelFileDescriptor) {
        Thread({
            var seconds = 0
            for (pause in listOf(1, 2, 5)) {
                try { Thread.sleep(pause * 1000L) } catch (_: InterruptedException) { return@Thread }
                seconds += pause
                if (tun !== fd) return@Thread
                if (!LoopGuard.ownTrafficCaptured(TUN_ADDRESS)) continue
                AppLog.add(TAG, "через $seconds с после включения: движок в туннеле" + if (guard != null) ", защита работает" else ", перезапускаю с защитой")
                if (guard != null || alwaysGuard) return@Thread
                alwaysGuard = true
                val searchNo = searches.get()
                val commandNo = commands.incrementAndGet()
                try { worker.execute { teardown(); startAll(0, commandNo, searchNo) } }
                catch (_: java.util.concurrent.RejectedExecutionException) {}
                return@Thread
            }
            AppLog.add(TAG, "через $seconds с после включения: движок мимо туннеля")
        }, "loop-watch").apply { isDaemon = true }.start()
    }

    /**
     * Проба для лога на Android 7–9: сайт не отвечает по TLS 1.2, хотя по TLS 1.3 отвечает. В 1.2 сертификат идёт
     * открыто, и его могут узнавать по пути. Просим сервер слать ответ мелкими кусками и смотрим, пройдёт ли.
     * Отдельный движок: на тот, через который идёт YouTube, это не влияет.
     */
    private fun tryTls12(fd: ParcelFileDescriptor, ips: Map<String, List<java.net.InetAddress>>) {
        val strategy = dpi?.strategy ?: return
        val trial = ByeDpi(this, TRIAL_PORT).also { it.detour = dpi?.detour }
        try {
            for (mss in listOf(88, 200, 536)) {
                if (tun !== fd) return
                trial.mss = mss
                if (trial.start(strategy)) Tester.logTls12Trial(trial.port, ips, mss)
            }
        } catch (e: Exception) {
            AppLog.add(TAG, "проба TLS 1.2 не удалась: ${e.javaClass.simpleName} ${e.message}")
        } finally {
            trial.stop()
        }
    }

    /** Движок упал: без него у YouTube не будет сети совсем, поэтому снимаем VPN и говорим об этом. */
    private fun onEngineCrash(d: ByeDpi) {
        if (dpi !== d || AppState.status.value != Status.ON) return
        stopAll()
        AppState.status.value = Status.ERROR
        AppState.message.value = "Обход остановился — нажми «Включить» ещё раз"
        stopSelf()
    }

    /**
     * Запускает движок с сохранённой стратегией и проверяет, отвечает ли YouTube. Если нет — сам перебирает
     * остальные варианты. null — за это время нажали «Выключить» или перезапуск.
     */
    private fun startEngine(commandNo: Int, searchNo: Int, next: Boolean): Route? = runBlocking {
        val ctx = this@DzVpnService
        val d = ByeDpi(ctx, PORT)
        dpi?.stop()
        dpi = d
        ByeDpi.overflows.set(0)
        // На Android 7 петлю по логам поздно замечать: включаем защиту сразу, работе она не мешает
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.N_MR1 || alwaysGuard) startGuard()
        val onCrash: () -> Unit = {
            try { worker.execute { onEngineCrash(d) } } catch (_: java.util.concurrent.RejectedExecutionException) {}
        }
        // Ручной подбор только что всё перебрал — второй раз подряд не мучаем
        val justTried = AppState.allTried
        AppState.allTried = false
        val stuckEarlier = AppState.stuckOnHost
        AppState.stuckOnHost = null
        val transport = pendingTransport.also { pendingTransport = null } ?: NetworkProfiles.transport(ctx)
        activeTransport = transport
        val saved = NetworkProfiles.strategy(ctx, transport) ?: AppState.strategy(ctx)
        val route = Route.find(ctx, d, saved, onCrash)
            ?: error("DNS не отвечает или подменяется. Проверь интернет и пришли нам лог: «Лог» → «Отправить лог»")
        if (commands.get() != commandNo) return@runBlocking null

        fun good(r: Tester.Result) = StrategySelectionPolicy.enoughForSearch(r)
        Tester.reset()
        var ips = Tester.resolve(d.port, route).also { lastIps = it }
        val shaky = StrategySelectionPolicy.addressesShaky(route.aliveShare)
        if (shaky) AppLog.add(TAG, "отвечает ${route.aliveShare}% адресов YouTube: длинный перебор не запускаю")
        if (!Tester.online(ips)) {
            AppState.problem.value = "Google не отвечает — проверь интернет"
            return@runBlocking route
        }
        // Ручной подбор уже ждал: второй раз подряд паузы не повторяем
        val waits = AtomicInteger(if (justTried) Tester.MAX_WAITS else 0)
        var blockedInRow = 0
        val sameHost = StrategySelectionPolicy.SameHost()
        // Повторная проверка после массового отказа соединений. false — нас уже отменили
        val wait: suspend (Int) -> Boolean = { sec ->
            var left = sec
            while (left > 0 && commands.get() == commandNo && searches.get() == searchNo) {
                AppState.message.value = ProbeDiagnostics.retryMessage(left)
                delay(1000)
                left--
            }
            AppState.message.value = ""
            commands.get() == commandNo && searches.get() == searchNo
        }
        if (next) {
            AppState.videoRejected += saved
            AppLog.add(TAG, "человек сообщил: видео не идёт :: $saved")
            val candidates = StrategySelectionPolicy.nextCandidates(Strategies.list, saved, AppState.videoRejected)
                .filter(ByeDpi::supported)
            // Движок сейчас запущен с прежним вариантом: запоминаем, что с ним открывалось, чтобы не сменить на худший
            val current = Tester.check(d.port, ips)
            if (!current.usable) Route.forget()
            if (current.addressesToBlame) {
                AppState.videoRejected -= saved
                AppState.message.value = ""
                AppState.problem.value = ProbeDiagnostics.ADDRESSES_BUSY
                AppLog.add(TAG, AppState.problem.value)
                return@runBlocking route
            }
            sameHost.spend(current)
            var nodeDown = if (current.localUnreachable) 1 else 0
            var found: Pair<String, Tester.Result>? = null
            val extraTries = StrategySelectionPolicy.ExtraTries()
            val tested = mutableListOf<String>()
            for ((i, s) in candidates.withIndex()) {
                if (commands.get() != commandNo) return@runBlocking null
                if (shaky && i >= StrategySelectionPolicy.SHAKY_AUTO_TRIES) break
                AppState.message.value = "Ищу другой вариант для видео: ${i + 1} из ${candidates.size}"
                if (!d.start(s, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) continue
                val r = Tester.checkPatient(d.port, ips, waits, fast = true, wait = wait)
                tested += s
                if (r.quickRejected) AppState.videoRejected += s
                AppLog.add(TAG, "видео не идёт, вариант ${i + 1}/${candidates.size}: ${r.ok}/${r.total}, видео ${r.videoOk} :: $s")
                if (StrategySelectionPolicy.worthKeeping(r) && r.score > (found?.second?.score ?: -1)) found = s to r
                if (StrategySelectionPolicy.stopSearch(r)) break
                nodeDown = if (r.localUnreachable) nodeDown + 1 else 0
                if (nodeDown >= StrategySelectionPolicy.LOCAL_UNREACHABLE_TRIES && current.usable) {
                    // Меняли бы вариант по кругу, а видеосервер закрыт для всех: остаёмся на прежнем
                    if (!d.start(saved, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) error("движок не запустился")
                    AppState.videoRejected -= saved
                    AppState.message.value = ""
                    AppState.problem.value = ProbeDiagnostics.LOCAL_UNREACHABLE
                    AppLog.add(TAG, AppState.problem.value)
                    return@runBlocking route
                }
                if (sameHost.spend(r)) {
                    AppLog.add(TAG, ProbeDiagnostics.sameHostLog(sameHost.stuckOn.orEmpty()))
                    break
                }
                // Подходящий уже есть, но видеосервер человека с ним молчит: ищем лучше, но недолго
                if (found != null && extraTries.spend(r)) break
                blockedInRow = if (r.ipBlocked) blockedInRow + 1 else 0
                if (StrategySelectionPolicy.addressesClosed(blockedInRow, waits.get())) break
            }
            if (commands.get() != commandNo) return@runBlocking null
            // Нашли только хуже прежнего: остаёмся на нём, а следующее нажатие продолжит с непроверенных
            val keepCurrent = candidates.any { it !in tested } &&
                (if (found == null) (shaky || sameHost.stuckOn != null) && tested.isNotEmpty() else StrategySelectionPolicy.worseThanCurrent(current, found.second))
            val byTraffic = if (found == null && !keepCurrent) StrategySelectionPolicy.bestByTraffic(AppState.videoTraffic) else null
            val chosen = found?.first?.takeIf { !keepCurrent } ?: byTraffic ?: saved
            if (!d.start(chosen, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) error("движок не запустился")
            if (keepCurrent) {
                AppState.videoRejected += tested
                AppState.problem.value = ""
                AppState.message.value = "Лучше пока не нашёл, оставил прежний. Нажми «Видео не идёт» ещё раз — попробую остальные"
                AppLog.add(TAG, "лучше прежнего варианта не нашёл, оставляю прежний")
            } else if (found != null) {
                AppState.setStrategy(ctx, chosen)
                NetworkProfiles.remember(ctx, transport, chosen)
                // Выбор человека: при следующем включении сами его не меняем
                NetworkProfiles.markSearched(ctx, transport, chosen, found.second)
                AppState.problem.value = ProbeDiagnostics.warning(found.second)
                AppState.message.value = "Включил другой вариант — открой видео ещё раз. Не идёт — нажми «Видео не идёт» снова"
            } else {
                // Круг закончился: в следующий раз начинаем заново — сеть могла измениться
                AppState.videoRejected.clear()
                AppState.videoTraffic.clear()
                AppState.message.value = ""
                if (chosen != saved) {
                    AppState.setStrategy(ctx, chosen)
                    NetworkProfiles.remember(ctx, transport, chosen)
                    AppLog.add(TAG, "круг закончился, возвращаю вариант, с которым YouTube качал быстрее всего :: $chosen")
                }
                AppState.problem.value = (if (chosen != saved) "Проверил все варианты. Включил тот, с которым YouTube грузился быстрее всего."
                    else "Другие варианты не подошли, вернул прежний.") + " Пришли нам лог: «Лог» → «Отправить лог»"
            }
            return@runBlocking route
        }
        var first = Tester.checkPatient(d.port, ips, waits, wait = wait)
        if (commands.get() != commandNo) return@runBlocking null
        if (!good(first)) { // случайный сбой бывает — перепроверяем на свежих адресах
            ips = Tester.resolve(d.port, route)
            first = Tester.checkPatient(d.port, ips, waits, wait = wait)
        }
        if (!first.usable) Route.forget()
        if (first.ok == 0 && !first.ipBlocked) {
            // Ничего не открылось: сначала убедимся, что сам движок пропускает трафик (без хитростей)
            if (d.start("", allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)
                && Tester.engineCheck(d.port) == Tester.Engine.BROKEN
            ) {
                AppState.problem.value = "Движок не работает на этом устройстве. Выключи обход и пришли нам лог: «Лог» → «Отправить лог»"
                return@runBlocking route
            }
            if (!d.start(saved, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) error("движок не запустился")
        }
        // YouTube открылся, но видеосервер молчит: один раз ищем вариант лучше
        val searchBetter = !shaky && good(first) && !StrategySelectionPolicy.complete(first) && !justTried &&
            NetworkProfiles.searchedFor(ctx, transport) != saved
        if (!searchBetter && (good(first) || first.addressLimited || first.addressesToBlame)) {
            NetworkProfiles.remember(ctx, transport, saved)
            AppState.problem.value = ProbeDiagnostics.warning(first)
            if (good(first)) AppLog.add(TAG, "Основные проверки YouTube пройдены; воспроизведение не проверялось")
            if (AppState.problem.value.isNotEmpty()) AppLog.add(TAG, AppState.problem.value)
            return@runBlocking route
        }
        AppLog.add(TAG, if (searchBetter) "YouTube открылся, но не всё прошло — ищу вариант лучше"
            else "YouTube НЕ отвечает: ${first.failed.joinToString()}")
        var best = saved to first
        sameHost.spend(first)
        // Видео и сайт могут работать и без превью: тогда не держим человека минутами
        val others = Strategies.list.filter { it != saved }.let { if (first.usable && !first.imagesOk) it.take(IMAGES_TRIES) else it }
        val extraTries = StrategySelectionPolicy.ExtraTries()
        if (!justTried) for ((i, s) in others.withIndex()) {
            if (commands.get() != commandNo) return@runBlocking null
            if (searches.get() != searchNo) break
            if (shaky && i >= StrategySelectionPolicy.SHAKY_AUTO_TRIES) break
            if (!ByeDpi.supported(s)) continue
            AppState.message.value = (if (searchBetter) "Ищу вариант получше: " else "YouTube не ответил, пробую другой вариант: ") + "${i + 1} из ${others.size}"
            if (!d.start(s, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) continue
            val r = Tester.checkPatient(d.port, ips, waits, fast = true, wait = wait)
            AppLog.add(TAG, "вариант ${i + 1}/${others.size}: ${r.ok}/${r.total}, видео ${r.videoOk} :: $s")
            if (r.score > best.second.score) best = s to r
            if (StrategySelectionPolicy.stopSearch(r)) break
            if (sameHost.spend(r)) {
                AppLog.add(TAG, ProbeDiagnostics.sameHostLog(sameHost.stuckOn.orEmpty()))
                break
            }
            if (good(best.second) && extraTries.spend(r)) break
            blockedInRow = if (r.ipBlocked) blockedInRow + 1 else 0
            if (StrategySelectionPolicy.addressesClosed(blockedInRow, waits.get())) {
                AppLog.add(TAG, "адреса YouTube не отвечают совсем, останавливаю перебор")
                break
            }
        }
        if (commands.get() != commandNo) return@runBlocking null
        AppState.message.value = ""
        val (strategy, result) = best
        if (!d.start(strategy, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) error("движок не запустился")
        // Перебор упёрся в один адрес: вариант на него не влияет, поэтому лучший из проверенных тоже сохраняем
        val keep = StrategySelectionPolicy.worthKeeping(result) || sameHost.stuckOn != null
        if (searches.get() == searchNo && strategy != saved && keep) AppState.setStrategy(ctx, strategy)
        if (keep) {
            NetworkProfiles.remember(ctx, transport, strategy)
            // Поиск прервали — отметку не ставим, в следующий раз доищем
            if (searches.get() == searchNo) NetworkProfiles.markSearched(ctx, transport, strategy, result)
        }
        AppState.problem.value = ProbeDiagnostics.warning(result).ifEmpty {
            if (sameHost.stuckOn != null || (stuckEarlier != null && stuckEarlier == result.onlyCoreFailed)) ProbeDiagnostics.ADDRESS_FAILURE
            else if (!result.usable) "YouTube не отвечает ни с одним вариантом. Пришли нам лог: «Лог» → «Отправить лог»" else ""
        }
        if (AppState.problem.value.isNotEmpty()) AppLog.add(TAG, AppState.problem.value)
        if (result.usable && !result.imagesOk) AppState.message.value = "YouTube открывается, но превью могут не грузиться"
        route
    }

    /**
     * Сеть, в которой работает обход: есть ли IPv6 и включён ли «Частный DNS». Наша проверка ходит
     * своим DNS, а приложение YouTube — системным: если частный DNS (DoT) провайдер режет, проверка
     * пройдёт, а YouTube напишет «нет сети». По этой строке в логе такие случаи сразу видно.
     */
    private fun logNetwork() {
        try {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            val lp = cm.getLinkProperties(cm.activeNetwork)
            val v6 = lp?.linkAddresses.orEmpty().any {
                val a = it.address
                a is java.net.Inet6Address && !a.isLinkLocalAddress && !a.isSiteLocalAddress && !a.isLoopbackAddress
            }
            val mode = runCatching {
                android.provider.Settings.Global.getString(contentResolver, "private_dns_mode")
            }.getOrNull()
            val dot = when {
                // getPrivateDnsServerName() появился в API 29; isPrivateDnsActive() — в API 28.
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && lp?.privateDnsServerName != null ->
                    "строгий: ${lp.privateDnsServerName}"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && lp?.isPrivateDnsActive == true ->
                    "авто, работает"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                    "не используется" + (mode?.let { " ($it)" } ?: "")
                else -> "нет в этой версии Android"
            }
            AppLog.add(TAG, "сеть: ${lp?.interfaceName ?: "?"}, IPv6: ${if (v6) "есть" else "нет"}, частный DNS: $dot, Android ${Build.VERSION.RELEASE}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && lp?.privateDnsServerName != null) {
                AppLog.add(TAG, "включён строгий «Частный DNS» — если YouTube пишет «нет сети», выключи его в настройках сети")
            }
        } catch (e: Exception) {
            AppLog.add(TAG, "сеть: не смог прочитать (${e.javaClass.simpleName})")
        }
    }

    /** Re-check a saved transport profile when Android loses the physical network underneath VPN. */
    private fun watchUnderlyingNetworks() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        try {
            networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
            physicalNetworks.clear()
            val callback = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    cm.getNetworkCapabilities(network)?.let { NetworkProfiles.classify(it) }
                        ?.let { physicalNetworks[network] = it }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val transport = NetworkProfiles.classify(caps)
                    if (transport == null) physicalNetworks.remove(network) else physicalNetworks[network] = transport
                }

                override fun onLost(network: Network) {
                    val lost = physicalNetworks.remove(network) ?: return
                    if (lost != activeTransport) return
                    Thread({
                        try { Thread.sleep(800) } catch (_: InterruptedException) { return@Thread }
                        val next = physicalNetworks.values.minByOrNull(NetworkProfiles::priority) ?: return@Thread
                        if (!networkSwitchAllowed || next == activeTransport || AppState.status.value != Status.ON) return@Thread
                        pendingTransport = next
                        AppLog.add(TAG, "тип сети изменился: $activeTransport → $next; проверяю локальный профиль")
                        val commandNo = commands.incrementAndGet()
                        val searchNo = searches.get()
                        try { worker.execute { teardown(); startAll(0, commandNo, searchNo) } }
                        catch (_: java.util.concurrent.RejectedExecutionException) {}
                    }, "network-profile-switch").apply { isDaemon = true; start() }
                }
            }
            networkCallback = callback
            cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
        } catch (e: Exception) {
            AppLog.add(TAG, "не удалось следить за сменой сети (${e.javaClass.simpleName})")
        }
    }

    /**
     * Первые 10 минут после включения пишем в лог, сколько трафика прошло через туннель.
     * По логу сразу видно: YouTube вообще идёт через обход (0 — значит нет) и не душат ли скорость.
     */
    private fun watchTraffic(fd: ParcelFileDescriptor) {
        Thread({
            var last = -1L
            repeat(20) {
                try { Thread.sleep(30_000) } catch (_: InterruptedException) { return@Thread }
                if (tun !== fd) return@Thread
                val st = try { TunnelNative.TProxyGetStats() } catch (_: Throwable) { null } ?: return@Thread
                val total = st[1] + st[3]
                if (total != last) {
                    val lost = ByeDpi.overflows.get()
                    AppLog.add(TAG, "трафик YouTube через обход: отправлено ${st[1] / 1024} КБ, получено ${st[3] / 1024} КБ" +
                        if (lost > 0) ", не поместилось соединений: $lost" else "")
                    last = total
                }
            }
        }, "traffic-watch").apply { isDaemon = true }.start()
    }

    /** Снимает туннель и движок, не трогая статус и уведомление. */
    private fun teardown() {
        networkSwitchAllowed = false
        networkCallback?.let { cb -> runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(cb) } }
        networkCallback = null
        physicalNetworks.clear()
        try { TunnelNative.TProxyStopService() } catch (_: Throwable) {}
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        dpi?.stop(); dpi = null
        ByeDpi.protectPath = null
        guard?.stop(); guard = null
        SafeDns.protect = null
        AppState.problem.value = ""
    }

    private fun stopAll() {
        teardown()
        if (AppState.status.value != Status.ERROR) {
            AppState.status.value = Status.OFF
            AppState.message.value = ""
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() { commands.incrementAndGet(); worker.execute { stopAll(); stopSelf() } }
    override fun onDestroy() {
        commands.incrementAndGet()
        worker.execute { stopAll() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun launchableApps(): List<String> {
        val launcherIntents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        )
        return launcherIntents.flatMap { intent ->
            packageManager.queryIntentActivities(intent, 0).mapNotNull { it.activityInfo?.packageName }
        }.distinct()
    }

    private fun targetApps(): List<String> {
        val launchable = launchableApps()
        val markers = listOf("youtube", "smarttube", "revanced", "rvx", "meetube", "litetube", "electriceel", "electric eel", "ютуб")
        val detected = launchable.filter { pkg ->
            val label = runCatching {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault("")
            val identity = "$pkg $label".lowercase()
            markers.any(identity::contains)
        }
        return (YOUTUBE_APPS + detected + if (BuildConfig.DEBUG) DEBUG_APPS else emptyList()).distinct()
    }

    private fun tunnelConfig(port: Int) = """
        tunnel:
          mtu: $MTU
        socks5:
          port: $port
          address: 127.0.0.1
          udp: 'udp'
        misc:
          task-stack-size: 81920
          tcp-buffer-size: 131072
    """.trimIndent()

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Работа обхода", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else @Suppress("DEPRECATION") Notification.Builder(this))
            .setContentTitle("DreddZapret TV включён")
            .setContentText("Обход включён — проверь воспроизведение")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    companion object {
        const val ACTION_BOOT_START = "com.pilotdredd.dreddzapret.action.BOOT_START"
        const val TAG = "dzvpn"
        const val ACTION_STOP = "com.pilotdredd.dreddzapret.STOP"
        const val ACTION_RESTART = "com.pilotdredd.dreddzapret.RESTART"
        const val ACTION_NEXT = "com.pilotdredd.dreddzapret.NEXT"
        const val PORT = 10800
        /** Для пробы TLS 1.2: 10810 занимает ручной подбор. */
        private const val TRIAL_PORT = 10820
        /** Петлю уже ловили: до закрытия приложения включаем обход сразу с защитой. */
        @Volatile private var alwaysGuard = false
        const val MTU = 8500
        private const val TUN_ADDRESS = "10.111.222.1"
        /** Если не грузятся только превью, дольше этого не ищем. */
        private const val IMAGES_TRIES = 8
        private val commands = AtomicInteger()
        private val searches = AtomicInteger()

        /** Начат ручной подбор: сервису больше не нужно перебирать самому. */
        fun cancelSearch() { searches.incrementAndGet() }

        private const val CHANNEL = "vpn"

        val YOUTUBE_APPS = listOf(
            "com.google.android.youtube",            // YouTube (телефон)
            "com.google.android.youtube.tv",         // YouTube на Android TV
            "com.google.android.youtube.tvkids",
            "com.google.android.youtube.tvmusic",    // YouTube Music на ТВ
            "com.google.android.youtube.tvunplugged",
            "com.google.android.apps.youtube.kids",
            "com.google.android.apps.youtube.music",
            "com.google.android.apps.youtube.music.pwa",
            "com.teamsmart.videomanager.tv",         // SmartTube
            "com.liskovsoft.smarttubetv.beta",
            "com.liskovsoft.smarttubetv",
            "org.smarttube.stable",                  // SmartTube с новым именем пакета
            "org.smarttube.beta",
            "app.smarttube",
            "app.smarttube.fdroid",
            "app.revanced.android.youtube",
            "app.rvx.android.youtube",
            "ru.sberdevices.startube",               // YouTube Сбер
            "io.gh.reisxd.tizentube.cobalt",          // TizenTube Сбер
            "lite.tube",                             // LiteTube
            "org.cygnusx1.electriceel.stable",       // Electric Eel, форк SmartTube
        )
        /** Только в отладочной сборке: чтобы проверять обход в браузере эмулятора. */
        val DEBUG_APPS = listOf("com.android.chrome")

        fun start(ctx: Context) = launch(ctx, Intent(ctx, DzVpnService::class.java))

        fun restart(ctx: Context) =
            launch(ctx, Intent(ctx, DzVpnService::class.java).setAction(ACTION_RESTART))

        /** «Видео не идёт»: текущий вариант отвергнут, включить следующий рабочий. */
        fun nextStrategy(ctx: Context) =
            launch(ctx, Intent(ctx, DzVpnService::class.java).setAction(ACTION_NEXT))

        private fun launch(ctx: Context, i: Intent) {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, DzVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
