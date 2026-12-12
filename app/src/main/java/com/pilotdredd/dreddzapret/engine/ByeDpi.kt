package com.pilotdredd.dreddzapret.engine

import android.content.Context
import com.pilotdredd.dreddzapret.AppLog
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/** Запускает byedpi (ciadpi) отдельным процессом как локальный SOCKS5-прокси. */
class ByeDpi(private val ctx: Context, val port: Int) {
    @Volatile private var process: Process? = null

    val isRunning: Boolean get() = process?.isAlive == true

    /** allowUdp=false — только TCP (для проверки); в VPN UDP нужен для DNS. */
    fun start(strategy: String, allowUdp: Boolean = false, dnsFakeTtl: Int? = null, onCrash: () -> Unit = {}): Boolean {
        stop()
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libbyedpi.so").absolutePath
        val cmd = mutableListOf(bin, "-i", "127.0.0.1", "-p", port.toString())
        if (!allowUdp) cmd += "-U"
        // Буфер побольше: меньше системных вызовов на слабых приставках (видео 4K)
        cmd += listOf("-b", "65536")
        // DNS (UDP 53) — отдельной группой: фейки для него включаем, только если ответы подменяют,
        // и не зависим от того, есть ли -a в самой стратегии
        if (allowUdp) {
            cmd += listOf("-Ku", "-V53")
            if (dnsFakeTtl != null) cmd += listOf("-a1", "-t$dnsFakeTtl")
            cmd += "-An"
        }
        cmd += strategy.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        AppLog.add(TAG, "start: ${cmd.drop(1).joinToString(" ")}")
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        process = p
        Thread({
            try {
                p.inputStream.bufferedReader().forEachLine { AppLog.add(TAG, it) }
            } catch (_: Exception) {}
            val code = try { p.waitFor() } catch (_: InterruptedException) { -1 }
            // stop() обнуляет process до завершения, значит здесь движок упал сам
            if (process === p) {
                AppLog.add(TAG, "движок остановился сам, код $code")
                onCrash()
            }
        }, "byedpi-log-$port").apply { isDaemon = true }.start()
        return waitListening()
    }

    private fun waitListening(): Boolean {
        repeat(40) {
            if (process?.isAlive != true) return false
            try {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 100) }
                return true
            } catch (_: Exception) {
                Thread.sleep(50)
            }
        }
        return false
    }

    fun stop() {
        val p = process ?: return
        process = null
        p.destroy()
        try { p.waitFor() } catch (_: Exception) {}
    }

    companion object { const val TAG = "byedpi" }
}
