package com.pilotdredd.dreddzapret.vpn

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.Os
import com.pilotdredd.dreddzapret.AppLog
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Часть прошивок не слушает список приложений VPN и заворачивает в туннель всю приставку вместе с нашим движком.
 * Тогда он соединяется сам с собой по кругу, и места под соединения кончаются за секунды.
 * Движок передаёт сюда каждый свой сокет (-P), а мы выводим его из туннеля.
 */
internal class LoopGuard(private val vpn: VpnService) {
    val path: String = File(vpn.filesDir, "protect.sock").absolutePath
    private var bound: LocalSocket? = null
    private var server: LocalServerSocket? = null
    @Volatile private var closed = false

    fun start() {
        File(path).delete()
        val b = LocalSocket().also { bound = it }
        b.bind(LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM))
        val s = LocalServerSocket(b.fileDescriptor).also { server = it }
        Thread({
            var failed = false
            while (!closed) {
                val c = try { s.accept() } catch (_: Exception) { if (closed) break; Thread.sleep(50); continue }
                try {
                    c.use {
                        it.soTimeout = 1000
                        it.inputStream.read()
                        for (fd in it.ancillaryFileDescriptors.orEmpty()) {
                            val ok = ParcelFileDescriptor.dup(fd).use { d -> vpn.protect(d.fd) }
                            if (!ok && !failed) { failed = true; AppLog.add(DzVpnService.TAG, "Android не дал вывести движок из туннеля") }
                            Os.close(fd)
                        }
                        it.outputStream.write(1)
                    }
                } catch (_: Exception) {}
            }
        }, "loop-guard").apply { isDaemon = true }.start()
    }

    fun stop() {
        if (closed) return
        closed = true
        // accept() не прерывается закрытием: будим его пустым соединением
        try { LocalSocket().use { it.connect(LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM)) } } catch (_: Exception) {}
        try { server?.close() } catch (_: Exception) {}
        try { bound?.close() } catch (_: Exception) {}
        File(path).delete()
    }

    companion object {
        /** Попал ли в туннель сам DreddZapret. connect() у UDP ничего не отправляет, только выбирает маршрут. */
        fun ownTrafficCaptured(tunAddress: String): Boolean = try {
            DatagramSocket().use {
                it.connect(InetSocketAddress(InetAddress.getByName("8.8.8.8"), 53))
                it.localAddress?.hostAddress == tunAddress
            }
        } catch (_: Exception) { false }
    }
}
