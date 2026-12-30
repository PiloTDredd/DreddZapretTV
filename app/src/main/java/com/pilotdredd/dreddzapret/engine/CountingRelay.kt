package com.pilotdredd.dreddzapret.engine

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Пропускает соединение через себя и считает, сколько байт прислал сервер. Системный TLS этого не говорит,
 * а разница важна: 0 байт — не пропустили запрос, несколько килобайт — оборвали ответ с сертификатом.
 */
internal class CountingRelay(private val upstream: Socket) : Closeable {
    private val count = AtomicInteger()
    val received get() = count.get()
    /** Сюда подключается клиент. */
    val client: Socket
    private val inner: Socket

    init {
        val local = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, local).use { server ->
            server.soTimeout = 2000
            client = Socket(local, server.localPort)
            inner = try { server.accept() } catch (e: Exception) { client.close(); throw e }
        }
        pump(upstream, inner) { count.addAndGet(it) }
        pump(inner, upstream) {}
    }

    private fun pump(from: Socket, to: Socket, onBytes: (Int) -> Unit) {
        Thread({
            try {
                val buf = ByteArray(8192)
                while (true) {
                    val n = from.getInputStream().read(buf)
                    if (n < 0) break
                    onBytes(n)
                    to.getOutputStream().apply { write(buf, 0, n); flush() }
                }
            } catch (_: Exception) {}
            // Одна сторона закрылась — вторая должна узнать об этом сразу, а не по таймауту
            try { to.shutdownOutput() } catch (_: Exception) {}
        }, "tls-relay").apply { isDaemon = true }.start()
    }

    override fun close() {
        for (s in listOf(client, inner, upstream)) try { s.close() } catch (_: Exception) {}
    }
}
