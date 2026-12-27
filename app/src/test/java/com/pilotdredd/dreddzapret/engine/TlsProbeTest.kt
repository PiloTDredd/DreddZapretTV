package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class TlsProbeTest {
    private fun record(type: Int, body: ByteArray) =
        byteArrayOf(type.toByte(), 3, 3, (body.size shr 8).toByte(), body.size.toByte()) + body

    private fun answer(vararg records: ByteArray): String =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { srv ->
            thread {
                srv.accept().use { s ->
                    DataInputStream(s.getInputStream()).readFully(ByteArray(TlsProbe.HELLO_SIZE))
                    records.forEach { s.getOutputStream().write(it) }
                }
            }
            Socket(srv.inetAddress, srv.localPort).use { it.soTimeout = 3000; TlsProbe.handshake(it, "www.youtube.com") }
        }

    private val serverHello = record(22, byteArrayOf(2, 0, 0, 38, 3, 3) + ByteArray(36) { 7 })

    @Test fun helloHasFixedSizeAndContainsHost() {
        for (h in listOf("i.ytimg.com", "rr1---sn-xguxaxjvh-8v1e.googlevideo.com")) {
            val d = TlsProbe.clientHello(h)
            assertEquals(TlsProbe.HELLO_SIZE, d.size)
            assertEquals(d.size - 5, ((d[3].toInt() and 0xFF) shl 8) or (d[4].toInt() and 0xFF))
            assertTrue(String(d, Charsets.ISO_8859_1).contains(h))
        }
    }

    @Test fun encryptedDataAfterServerHelloIsSuccess() {
        assertEquals("TLS 1.3", answer(serverHello, record(20, byteArrayOf(1)), record(23, ByteArray(100))))
    }

    @Test fun serverHelloAloneOrAlertIsFailure() {
        for (r in listOf(arrayOf(serverHello), arrayOf(record(21, byteArrayOf(2, 40))))) {
            try { answer(*r); fail("должна быть ошибка") } catch (_: IOException) {}
        }
    }

    @Test fun busyPortIsReplaced() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use {
            assertNotEquals(it.localPort, ByeDpi.freePort(it.localPort))
        }
        val free = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        assertEquals(free, ByeDpi.freePort(free))
    }
}
