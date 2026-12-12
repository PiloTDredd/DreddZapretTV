package com.pilotdredd.dreddzapret.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/** Запускает byedpi (ciadpi) отдельным процессом как локальный SOCKS5-прокси. */
class ByeDpi(private val ctx: Context, val port: Int) {
    private var process: Process? = null

    val isRunning: Boolean get() = process?.isAlive == true

    /** allowUdp=false — только TCP (для проверки); в VPN UDP нужен для DNS. */
    fun start(strategy: String, allowUdp: Boolean = false): Boolean {
        stop()
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libbyedpi.so").absolutePath
        val cmd = mutableListOf(bin, "-i", "127.0.0.1", "-p", port.toString())
        if (!allowUdp) cmd += "-U"
        // Буфер побольше: меньше системных вызовов на слабых приставках (видео 4K)
        cmd += listOf("-b", "65536")
        cmd += strategy.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        Log.i(TAG, "start: ${cmd.joinToString(" ")}")
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        process = p
        Thread({
            try {
                p.inputStream.bufferedReader().forEachLine { Log.i(TAG, it) }
            } catch (_: Exception) {}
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
        process?.let {
            it.destroy()
            try { it.waitFor() } catch (_: Exception) {}
        }
        process = null
    }

    companion object { const val TAG = "byedpi" }
}
