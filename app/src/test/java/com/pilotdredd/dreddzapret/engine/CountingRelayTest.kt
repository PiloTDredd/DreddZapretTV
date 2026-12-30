package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class CountingRelayTest {
    private val local = InetAddress.getByName("127.0.0.1")

    @Test fun passesBothWaysCountsServerBytesAndReportsClose() {
        ServerSocket(0, 1, local).use { server ->
            val answer = ByteArray(20_000) { it.toByte() }
            val asked = ByteArray(3)
            val t = Thread {
                server.accept().use {
                    java.io.DataInputStream(it.getInputStream()).readFully(asked)
                    it.getOutputStream().write(answer)
                }
            }.apply { start() }
            CountingRelay(Socket(local, server.localPort)).use { relay ->
                relay.client.soTimeout = 5000
                relay.client.getOutputStream().write(byteArrayOf(1, 2, 3))
                val got = relay.client.getInputStream().readBytes() // до закрытия сервером
                assertArrayEquals(answer, got)
                assertEquals(answer.size, relay.received)
            }
            t.join(5000)
            assertArrayEquals(byteArrayOf(1, 2, 3), asked)
        }
    }
}
