package com.pilotdredd.dreddzapret

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import com.pilotdredd.dreddzapret.engine.ByeDpi
import com.pilotdredd.dreddzapret.engine.Tester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * adb shell am start-foreground-service -n com.pilotdredd.dreddzapret/.ProbeService
 *   --es probe "стр1|стр2" [--es ips 1.2.3.4,5.6.7.8] [--es apply "стратегия"]
 */
class ProbeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("probe", "Probe", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "probe").setContentTitle("DreddZapret probe")
            .setSmallIcon(R.drawable.ic_stat).build()
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)

        Tester.forcedIps = intent?.getStringExtra("ips")
            ?.split(",")?.map { java.net.InetAddress.getByName(it.trim()) } ?: emptyList()
        intent?.getStringExtra("apply")?.let { AppState.setStrategy(this, it); Log.i("probe", "APPLIED $it") }
        // --es raw "ip/sni;ip/sni" — прямой TLS-запрос к IP с заданным SNI (без обхода)
        intent?.getStringExtra("raw")?.let { raw ->
            scope.launch {
                for (pair in raw.split(";")) {
                    val (ip, sni) = pair.split("/")
                    val r = Tester.request(sni, java.net.InetAddress.getByName(ip), java.net.Proxy.NO_PROXY)
                    Log.i("probe", "RAW $ip sni=$sni -> ${r?.substringBefore("\r\n") ?: "FAIL"}")
                }
                Log.i("probe", "DONE"); stopSelf()
            }
            return START_NOT_STICKY
        }
        // --es route "стратегия" — поиск DNS, запасные адреса и проверка, как при включении, но без VPN.
        // --es dead 192.0.2.1 — считать этот адрес адресом YouTube: движок должен сам уйти на запасной
        intent?.getStringExtra("route")?.let { strategy ->
            val dead = intent.getStringExtra("dead")
            scope.launch {
                val dpi = ByeDpi(this@ProbeService, 10811)
                try {
                    val route = com.pilotdredd.dreddzapret.engine.Route.find(this@ProbeService, dpi, strategy)
                    Log.i("probe", "ROUTE dns=${route?.dns} share=${route?.aliveShare} detour=${dpi.detour?.arg()}")
                    if (route != null) {
                        Tester.reset()
                        var ips = Tester.resolve(dpi.port, route)
                        if (dead != null) {
                            val ip = java.net.InetAddress.getByName(dead)
                            dpi.detour = dpi.detour?.let { it.copy(known = it.known + dead) }
                            dpi.start(strategy, allowUdp = true, dnsFakeTtl = route.fakeTtl)
                            ips = ips.mapValues { listOf(ip) }
                        }
                        repeat(2) {
                            val t0 = System.currentTimeMillis()
                            val r = Tester.check(dpi.port, ips)
                            Log.i("probe", "ROUTE ok=${r.ok}/${r.total} video=${r.videoOk} local=${r.localOk} fail=${r.failed} ${System.currentTimeMillis() - t0}ms")
                            dpi.restart()
                        }
                        Log.i("probe", "ROUTE learned=${dpi.detour?.arg()}")
                    }
                } catch (e: Throwable) { Log.i("probe", "ROUTE $e") }
                dpi.stop()
                Log.i("probe", "DONE"); stopSelf()
            }
            return START_NOT_STICKY
        }
        val list = intent?.getStringExtra("probe")?.split("|")?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (list.isNullOrEmpty()) { Log.i("probe", "DONE"); stopSelf(); return START_NOT_STICKY }
        scope.launch {
            val dpi = ByeDpi(this@ProbeService, 10811)
            for (s in list) {
                if (!dpi.start(s)) { Log.i("probe", "FAILSTART $s"); continue }
                val r = Tester.check(10811)
                dpi.stop()
                Log.i("probe", "RES ok=${r.ok}/${r.total} video=${r.videoOk} fail=${r.failed.joinToString(",") { it.substringBefore('.') }} :: $s")
            }
            Log.i("probe", "DONE")
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
