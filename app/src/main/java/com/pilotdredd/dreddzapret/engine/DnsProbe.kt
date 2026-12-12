package com.pilotdredd.dreddzapret.engine

import com.pilotdredd.dreddzapret.AppLog
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Проверка DNS тем же путём, каким он пойдёт из YouTube: UDP через SOCKS5 движка.
 * Обычный DNS приложения идёт мимо VPN, поэтому по нему судить нельзя.
 */
object DnsProbe {
    private const val TIMEOUT = 1500
    private const val TRIES = 2

    /** Имена, без которых YouTube не живёт. Провайдер может подменять ответ только для части из них. */
    private val HOSTS = listOf(
        "www.youtube.com", "youtubei.googleapis.com", "i.ytimg.com", "redirector.googlevideo.com",
        // Подмена срабатывает не каждый раз — главное имя спрашиваем трижды
        "www.youtube.com", "www.youtube.com",
    )

    /** null — сервер честно отвечает на все имена YouTube, иначе причина отказа. */
    fun check(socksPort: Int, dns: String): String? {
        val ip = InetAddress.getByName(dns)
        for (h in HOSTS) {
            var err: String? = null
            for (t in 1..TRIES) {
                err = try {
                    if (once(socksPort, ip, h).isEmpty()) "$h: пустой ответ" else null
                } catch (e: java.net.SocketTimeoutException) {
                    "$h: нет ответа"
                } catch (e: Exception) {
                    "$h: ${e.message}"
                }
                // Повторяем только потерянный пакет; отказ — это уже подмена
                if (err == null || !err.endsWith("нет ответа")) break
            }
            if (err != null) return err
        }
        return null
    }

    /** IPv4-адреса host от сервера dns или пустой список, если сервер не ответил. */
    fun query(socksPort: Int, dns: String, host: String): List<InetAddress> {
        repeat(TRIES) {
            try {
                val r = once(socksPort, InetAddress.getByName(dns), host)
                if (r.isNotEmpty()) return r
            } catch (e: Exception) {
                AppLog.add("dns", "$dns: ${e.javaClass.simpleName} ${e.message}")
            }
        }
        return emptyList()
    }

    private fun once(socksPort: Int, dns: InetAddress, host: String): List<InetAddress> =
        Socket().use { tcp ->
            tcp.connect(InetSocketAddress("127.0.0.1", socksPort), TIMEOUT)
            tcp.soTimeout = TIMEOUT
            val inp = DataInputStream(tcp.getInputStream())
            tcp.getOutputStream().write(byteArrayOf(5, 1, 0))
            inp.readFully(ByteArray(2))
            // UDP ASSOCIATE 0.0.0.0:0
            tcp.getOutputStream().write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
            val head = ByteArray(4).also { inp.readFully(it) }
            if (head[1].toInt() != 0) error("UDP не разрешён движком")
            inp.readFully(ByteArray(if (head[3].toInt() == 4) 16 else 4))
            val relay = InetSocketAddress("127.0.0.1", inp.readUnsignedShort())

            DatagramSocket().use { udp ->
                udp.soTimeout = TIMEOUT
                val id = (System.nanoTime() and 0xFFFF).toInt()
                val out = ByteArrayOutputStream()
                out.write(byteArrayOf(0, 0, 0, 1)); out.write(dns.address); out.write(byteArrayOf(0, 53))
                out.write(buildQuery(id, host))
                val req = out.toByteArray()
                udp.send(DatagramPacket(req, req.size, relay))
                val until = System.currentTimeMillis() + TIMEOUT
                while (true) {
                    val buf = DatagramPacket(ByteArray(2048), 2048)
                    udp.receive(buf)
                    val d = buf.data
                    // Заголовок SOCKS5 UDP: IPv4 — 10 байт, IPv6 — 22
                    val offs = if (d[3].toInt() == 4) 22 else 10
                    val ans = d.copyOfRange(offs, maxOf(offs, buf.length))
                    // Сервер мог ответить и на фейковый пакет — такой ответ пропускаем
                    if (ans.size >= 12 && (((ans[0].toInt() and 0xFF) shl 8) or (ans[1].toInt() and 0xFF)) == id)
                        return parseAnswer(ans)
                    if (System.currentTimeMillis() > until) throw java.net.SocketTimeoutException("нет ответа")
                }
                @Suppress("UNREACHABLE_CODE") emptyList()
            }
        }

    internal fun buildQuery(id: Int, host: String): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(id shr 8); o.write(id and 0xFF)
        o.write(byteArrayOf(1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in host.split('.')) { o.write(label.length); o.write(label.toByteArray(Charsets.US_ASCII)) }
        o.write(byteArrayOf(0, 0, 1, 0, 1))
        return o.toByteArray()
    }

    internal fun parseAnswer(d: ByteArray): List<InetAddress> {
        fun u8(i: Int) = d[i].toInt() and 0xFF
        fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        if (u8(3) and 0x0F != 0) error("отказ DNS, код ${u8(3) and 0x0F}")
        fun skipName(start: Int): Int {
            var i = start
            while (true) {
                val n = u8(i)
                if (n == 0) return i + 1
                if (n and 0xC0 == 0xC0) return i + 2
                i += n + 1
            }
        }
        var p = 12
        repeat(u16(4)) { p = skipName(p) + 4 }
        val res = mutableListOf<InetAddress>()
        repeat(u16(6)) {
            p = skipName(p)
            val type = u16(p); val len = u16(p + 8)
            p += 10
            if (type == 1 && len == 4) {
                val ip = InetAddress.getByAddress(d.copyOfRange(p, p + 4))
                // 0.0.0.0, 127.x и домашние адреса — это заглушка, а не YouTube
                if (!ip.isAnyLocalAddress && !ip.isLoopbackAddress && !ip.isSiteLocalAddress) res += ip
            }
            p += len
        }
        return res
    }
}
