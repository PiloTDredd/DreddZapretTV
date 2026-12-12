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
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.pilotdredd.dreddzapret.AppState
import com.pilotdredd.dreddzapret.BuildConfig
import com.pilotdredd.dreddzapret.MainActivity
import com.pilotdredd.dreddzapret.R
import com.pilotdredd.dreddzapret.Status
import com.pilotdredd.dreddzapret.engine.ByeDpi
import java.io.File

/**
 * VPN только для приложений YouTube: их трафик идёт в hev-socks5-tunnel,
 * оттуда в byedpi (локальный SOCKS5), который и обходит замедление.
 * Остальные приложения VPN не трогает.
 */
class DzVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var dpi: ByeDpi? = null
    /** Всё включение/выключение — в одном фоновом потоке: Android запрещает сеть в главном. */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { worker.execute { stopAll(); stopSelf() }; return START_NOT_STICKY }
            else -> {
                // Уведомление нужно показать сразу (требование Android к foreground-сервису)
                startForegroundCompat()
                worker.execute { startAll() }
            }
        }
        return START_STICKY
    }

    private fun startAll() {
        if (tun != null) return
        AppState.status.value = Status.STARTING
        try {
            val d = ByeDpi(this, PORT)
            if (!d.start(AppState.strategy(this), allowUdp = true)) error("движок не запустился")
            dpi = d

            val b = Builder()
                .setSession("DreddZapret TV")
                .setMtu(MTU)
                .addAddress("10.111.222.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(DNS)
                .addDnsServer("1.1.1.1")
                .setBlocking(false)
            // IPv6 не выдаём: у большинства провайдеров его нет, и приложения
            // зря шли бы на IPv6-адреса Google. Без IPv6-адреса они используют IPv4.
            var added = 0
            for (pkg in targetApps()) {
                try { b.addAllowedApplication(pkg); added++ } catch (_: PackageManager.NameNotFoundException) {}
            }
            if (added == 0) error("не найдено приложение YouTube")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) b.setMetered(false)

            val fd = b.establish() ?: error("Android не дал включить VPN")
            tun = fd
            val cfg = File(filesDir, "tunnel.yml").apply { writeText(tunnelConfig()) }
            if (!TunnelNative.TProxyStartService(cfg.absolutePath, fd.fd)) error("туннель не запустился")

            AppState.status.value = Status.ON
            AppState.message.value = "YouTube через обход ($added прил.)"
            Log.i(TAG, "started, apps=$added")
        } catch (e: Throwable) {
            Log.e(TAG, "start failed", e)
            stopAll()
            AppState.status.value = Status.ERROR
            AppState.message.value = "Ошибка: ${e.message}"
            stopSelf()
        }
    }

    private fun stopAll() {
        try { TunnelNative.TProxyStopService() } catch (_: Throwable) {}
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        dpi?.stop(); dpi = null
        if (AppState.status.value != Status.ERROR) {
            AppState.status.value = Status.OFF
            AppState.message.value = ""
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() { worker.execute { stopAll(); stopSelf() } }
    override fun onDestroy() {
        worker.execute { stopAll() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun targetApps(): List<String> = YOUTUBE_APPS + if (BuildConfig.DEBUG) DEBUG_APPS else emptyList()

    private fun tunnelConfig() = """
        tunnel:
          mtu: $MTU
        socks5:
          port: $PORT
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
            .setContentText("YouTube работает через обход")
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
        const val TAG = "dzvpn"
        const val ACTION_STOP = "com.pilotdredd.dreddzapret.STOP"
        const val PORT = 10800
        const val MTU = 8500
        /** DNS для приложений YouTube внутри VPN (запросы идут через движок). */
        const val DNS = "8.8.8.8"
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
            "app.revanced.android.youtube",
            "app.rvx.android.youtube",
        )
        /** Только в отладочной сборке: чтобы проверять обход в браузере эмулятора. */
        val DEBUG_APPS = listOf("com.android.chrome")

        fun start(ctx: Context) {
            val i = Intent(ctx, DzVpnService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, DzVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
