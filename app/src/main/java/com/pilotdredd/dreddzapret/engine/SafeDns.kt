package com.pilotdredd.dreddzapret.engine

import com.pilotdredd.dreddzapret.AppLog
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Запасной DNS для сетей, где провайдер подменяет ответы всех обычных серверов. Слушает UDP на 127.0.0.1,
 * запросы уходят по зашифрованному каналу (DoH или DoT). Движок сам переправляет сюда DNS из туннеля (-J).
 */
object SafeDns {
    private const val TIMEOUT = 3000
    private const val CACHE_MS = 60_000L
    private const val CACHE_MAX = 256

    /** name — имя в сертификате; для DoH это сам адрес: тогда в запросе нет имени, по которому его можно отсечь. */
    internal class Upstream(val ip: String, val port: Int, val name: String) {
        val doh get() = port == 443
        override fun toString() = "$ip (${if (doh) "DoH" else "DoT"})"
    }

    // Яндекс по DoH отвечает только через HTTP/2, поэтому он здесь по DoT
    internal val UPSTREAMS = listOf(
        Upstream("8.8.8.8", 443, "8.8.8.8"),
        Upstream("1.1.1.1", 443, "1.1.1.1"),
        Upstream("77.88.8.8", 853, "common.dot.dns.yandex.net"),
    )

    /** Вывести соединение из туннеля, если прошивка завернула в него всю приставку. */
    @Volatile var protect: ((Socket) -> Unit)? = null

    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var working: List<Upstream> = emptyList()
    private val pool by lazy { Executors.newFixedThreadPool(6) { Thread(it, "safe-dns").apply { isDaemon = true } } }
    private val cache = object : LinkedHashMap<String, Pair<Long, ByteArray>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, ByteArray>>) = size > CACHE_MAX
    }

    /** Порт на 127.0.0.1 или null, если не отвечает ни один защищённый сервер. */
    @Synchronized fun start(): Int? {
        val query = DnsProbe.buildQuery(1, "www.youtube.com")
        val ok = java.util.Collections.synchronizedSet(mutableSetOf<Upstream>())
        UPSTREAMS.map { u ->
            Thread {
                try {
                    if (DnsProbe.parseAnswer(ask(u, query)).isNotEmpty()) ok += u else AppLog.add("dns", "защищённый $u: пустой ответ")
                } catch (e: Exception) { AppLog.add("dns", "защищённый $u: ${e.javaClass.simpleName} ${e.message}") }
            }.apply { start() }
        }.forEach { it.join() }
        working = UPSTREAMS.filter { it in ok }
        AppLog.add("dns", "защищённый DNS: ${working.joinToString().ifEmpty { "не отвечает ни один" }}")
        if (working.isEmpty()) return null
        socket?.takeIf { !it.isClosed }?.let { return it.localPort }
        val s = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        socket = s
        Thread({ listen(s) }, "safe-dns-listen").apply { isDaemon = true }.start()
        return s.localPort
    }

    private fun listen(s: DatagramSocket) {
        while (!s.isClosed) {
            val p = DatagramPacket(ByteArray(2048), 2048)
            try { s.receive(p) } catch (_: Exception) { if (s.isClosed) return else continue }
            val q = p.data.copyOf(p.length)
            pool.execute {
                val a = answer(q) ?: return@execute
                try { s.send(DatagramPacket(a, a.size, p.socketAddress)) } catch (_: Exception) {}
            }
        }
    }

    private fun answer(q: ByteArray): ByteArray? {
        if (q.size < 12) return null
        val key = String(q, 2, q.size - 2, Charsets.ISO_8859_1)
        val now = System.nanoTime() / 1_000_000
        synchronized(cache) { cache[key] }?.takeIf { now - it.first < CACHE_MS }?.let { return withId(it.second, q) }
        for (u in working) {
            try {
                val a = ask(u, q)
                if (a.size < 12) continue
                // Помним только удачные ответы: разовый сбой не должен держаться минуту
                if (a[3].toInt() and 0x0F == 0) synchronized(cache) { cache[key] = now to a }
                return withId(a, q)
            } catch (_: Exception) {}
        }
        return null
    }

    internal fun withId(answer: ByteArray, query: ByteArray): ByteArray =
        answer.copyOf().also { it[0] = query[0]; it[1] = query[1] }

    internal fun ask(u: Upstream, query: ByteArray): ByteArray = Socket().use { raw ->
        // bind() создаёт сам сокет: до него выводить из туннеля ещё нечего
        protect?.let { raw.bind(InetSocketAddress(0)); it(raw) }
        raw.connect(InetSocketAddress(u.ip, u.port), TIMEOUT)
        raw.soTimeout = TIMEOUT
        ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, u.name, u.port, true) as SSLSocket).use { s ->
            // Без этого сертификат проверялся бы, а имя в нём — нет
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            s.startHandshake()
            val out = ByteArrayOutputStream()
            if (u.doh) out.write(
                ("POST /dns-query HTTP/1.1\r\nHost: ${u.name}\r\nContent-Type: application/dns-message\r\n" +
                    "Accept: application/dns-message\r\nContent-Length: ${query.size}\r\nConnection: close\r\n\r\n").toByteArray()
            ) else { out.write(query.size shr 8); out.write(query.size and 0xFF) }
            out.write(query)
            s.outputStream.write(out.toByteArray())
            s.outputStream.flush()
            if (u.doh) readHttp(s.inputStream)
            else DataInputStream(s.inputStream).let { i -> ByteArray(i.readUnsignedShort()).also(i::readFully) }
        }
    }

    internal fun readHttp(input: InputStream): ByteArray {
        val i = DataInputStream(input)
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            if (head.length > 16384) error("слишком длинный ответ")
            head.append(i.readUnsignedByte().toChar())
        }
        val lines = head.lines()
        if (lines.first().split(' ').getOrNull(1) != "200") error(lines.first())
        val size = lines.firstOrNull { it.startsWith("content-length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: error("нет длины ответа")
        if (size !in 12..65535) error("длина ответа $size")
        return ByteArray(size).also(i::readFully)
    }
}
