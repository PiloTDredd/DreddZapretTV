package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class SafeDnsTest {
    private val body = ByteArray(20) { it.toByte() }

    private fun http(head: String) = (head.replace("\n", "\r\n").toByteArray() + body).inputStream()

    @Test
    fun readsDohAnswer() {
        assertArrayEquals(body, SafeDns.readHttp(http("HTTP/1.1 200 OK\ncontent-length: 20\n\n")))
    }

    @Test
    fun rejectsBadDohAnswers() {
        listOf("HTTP/1.1 505 No\nContent-Length: 20\n\n", "HTTP/1.1 200 OK\n\n", "HTTP/1.1 200 OK\nContent-Length: 999999\n\n")
            .forEach { assertThrows(it, Exception::class.java) { SafeDns.readHttp(http(it)) } }
    }

    @Test
    fun cachedAnswerGetsIdOfNewQuery() {
        val r = SafeDns.withId(byteArrayOf(1, 2, 3), byteArrayOf(9, 8, 7))
        assertArrayEquals(byteArrayOf(9, 8, 3), r)
    }

    /** Живая проверка серверов: только вручную, DZ_LIVE=1. */
    @Test
    fun liveUpstreamsAnswer() {
        assumeTrue(System.getenv("DZ_LIVE") == "1")
        val q = DnsProbe.buildQuery(7, "www.youtube.com")
        val bad = SafeDns.UPSTREAMS.mapNotNull { u ->
            try { if (DnsProbe.parseAnswer(SafeDns.ask(u, q)).isEmpty()) "$u: пусто" else null } catch (e: Exception) { "$u: $e" }
        }
        assertEquals(emptyList<String>(), bad)
        // Чужое имя в сертификате должно отвергаться
        assertThrows(javax.net.ssl.SSLException::class.java) { SafeDns.ask(SafeDns.Upstream("1.1.1.1", 443, "8.8.8.8"), q) }
        val port = SafeDns.start()!!
        DatagramSocket().use { s ->
            s.soTimeout = 5000
            // Второй раз — из памяти, но с номером нового запроса
            for (id in listOf(0x1234, 0x4321)) {
                val ask = DnsProbe.buildQuery(id, "i.ytimg.com")
                s.send(DatagramPacket(ask, ask.size, InetAddress.getByName("127.0.0.1"), port))
                val p = DatagramPacket(ByteArray(2048), 2048).also(s::receive)
                val a = p.data.copyOf(p.length)
                assertEquals(id, ((a[0].toInt() and 0xFF) shl 8) or (a[1].toInt() and 0xFF))
                assertTrue(DnsProbe.parseAnswer(a).isNotEmpty())
            }
        }
    }
}
