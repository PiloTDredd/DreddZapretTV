package com.pilotdredd.dreddzapret.engine

import com.pilotdredd.dreddzapret.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Проверка YouTube через стратегию.
 *
 * Как это устроено (проверено на МГТС, 12.12.2026):
 *  - фильтр провайдера решает по имени сервера (SNI), а не по адресу;
 *  - часть IP-адресов Google у провайдеров заблокирована целиком — это не вина стратегии;
 *  - любой живой фронтенд Google отвечает на любое своё имя, в том числе rrN---sn-xxx.googlevideo.com.
 * Поэтому сначала (без обхода, с «нейтральным» именем www.google.com) находим живые адреса Google,
 * а потом через стратегию шлём на них запросы с именами YouTube и видеосерверов.
 * Успех = TLS-рукопожатие + заголовки ответа (любой HTTP-код).
 */
object Tester {
    private const val TIMEOUT = 4000
    private val ESSENTIAL = listOf("www.youtube.com", "youtubei.googleapis.com")

    data class Result(val ok: Int, val total: Int, val failed: List<String>, val videoOk: Int) {
        val allOk get() = ok == total
        /** Сайт и API открываются. Без них приложение YouTube пишет «нет сети», даже если видеосерверы живы. */
        val uiOk get() = ESSENTIAL.none { it in failed }
    }

    /** Интерфейс YouTube: сайт, API приложений (в т.ч. ТВ), картинки. */
    private val uiHosts = listOf("www.youtube.com", "youtubei.googleapis.com", "i.ytimg.com")

    /** Имена видеосерверов: фильтру важно только имя *.googlevideo.com. */
    private val videoHosts = listOf(
        "rr1---sn-4g5e6nsz.googlevideo.com",
        "rr2---sn-n8v7kn7k.googlevideo.com",
        "rr3---sn-q4flrnek.googlevideo.com",
        "rr5---sn-u15hn5-5t.googlevideo.com",
    )

    /** Живые адреса Google (без обхода отвечают на www.google.com). Ищем один раз. */
    @Volatile private var aliveIps: List<InetAddress>? = null

    /** Для отладки с ПК: задать адреса вручную (например, кэш Google у провайдера). */
    @Volatile var forcedIps: List<InetAddress> = emptyList()

    fun reset() { aliveIps = null }

    private fun resolveAll(host: String): List<InetAddress> = try {
        InetAddress.getAllByName(host).filter { it is Inet4Address }
    } catch (e: Exception) {
        emptyList()
    }

    /** Один HTTPS-запрос к конкретному IP с нужным SNI; возвращает начало ответа или null. */
    fun request(host: String, ip: InetAddress, proxy: Proxy, path: String = "/", method: String = "HEAD"): String? {
        var raw: Socket? = null
        return try {
            raw = Socket(proxy)
            raw.connect(InetSocketAddress(ip, 443), TIMEOUT)
            raw.soTimeout = TIMEOUT
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, host, 443, true) as SSLSocket
            ssl.use { s ->
                s.startHandshake()
                s.outputStream.write(
                    "$method $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: DreddZapret\r\nConnection: close\r\n\r\n"
                        .toByteArray()
                )
                s.outputStream.flush()
                val buf = ByteArray(8192)
                val sb = StringBuilder()
                while (sb.length < 16384) {
                    val n = s.inputStream.read(buf)
                    if (n <= 0) break
                    sb.append(String(buf, 0, n, Charsets.ISO_8859_1))
                    if (method == "HEAD" && sb.contains("\r\n\r\n")) break
                }
                sb.toString().takeIf { it.startsWith("HTTP/") }
            }
        } catch (e: Exception) {
            AppLog.add("tester", "$host@${ip.hostAddress}: ${e.javaClass.simpleName} ${e.message}")
            null
        } finally {
            try { raw?.close() } catch (_: Exception) {}
        }
    }

    /** Находим до 3 живых адресов Google: без обхода, с незаблокированным именем. */
    private suspend fun findAliveIps(): List<InetAddress> = coroutineScope {
        val candidates = (uiHosts + "www.google.com").flatMap { resolveAll(it) }.distinct().take(12)
        val alive = candidates.map { ip ->
            async { ip.takeIf { request("www.google.com", it, Proxy.NO_PROXY) != null } }
        }.awaitAll().filterNotNull().take(3)
        AppLog.add("tester", "alive Google IPs: ${alive.joinToString { it.hostAddress ?: "" }}")
        alive
    }

    private suspend fun checkHost(host: String, ips: List<InetAddress>, proxy: Proxy): Boolean = coroutineScope {
        fun one(ip: InetAddress): Boolean {
            val t0 = System.currentTimeMillis()
            val r = request(host, ip, proxy) ?: return false
            AppLog.add("tester", "$host@${ip.hostAddress}: OK ${r.substringBefore("\r\n")} ${System.currentTimeMillis() - t0}ms")
            return true
        }
        if (ips.isEmpty()) return@coroutineScope false
        if (one(ips.first())) return@coroutineScope true
        // Первый адрес не ответил — остальные сразу, чтобы нерабочий вариант не тянулся по 16 секунд
        ips.drop(1).map { async(Dispatchers.IO) { one(it) } }.awaitAll().any { it }
    }

    /**
     * Быстрая проверка после включения: сайт и API (без API ТВ-приложение пишет «нет сети»)
     * на адресах, которые выдал DNS внутри VPN. Возвращает имена, которые не ответили.
     */
    suspend fun quick(socksPort: Int, dns: String): List<String> = withContext(Dispatchers.IO) {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        ESSENTIAL.map { h ->
            async { h.takeUnless { checkHost(h, DnsProbe.query(socksPort, dns, h).take(3), proxy) } }
        }.awaitAll().filterNotNull()
    }

    /** socksPort = null — проверка напрямую, без обхода. */
    suspend fun check(socksPort: Int?): Result = withContext(Dispatchers.IO) {
        val proxy = socksPort?.let { Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", it)) }
            ?: Proxy.NO_PROXY
        val alive = forcedIps.ifEmpty { aliveIps ?: findAliveIps().also { aliveIps = it } }
        val hosts = uiHosts + videoHosts
        val res = coroutineScope {
            hosts.map { h ->
                async {
                    // Свои адреса сайта + живые адреса Google (на случай блокировки по IP)
                    val ips = if (h.endsWith("googlevideo.com")) alive
                        else (resolveAll(h).take(2) + alive).distinct().take(4)
                    h to checkHost(h, ips, proxy)
                }
            }.awaitAll()
        }
        val failed = res.filter { !it.second }.map { it.first }
        val videoOk = res.count { it.second && it.first.endsWith("googlevideo.com") }
        val ok = res.count { it.second }
        AppLog.add("tester", "result $ok/${hosts.size} video=$videoOk/${videoHosts.size} via ${socksPort ?: "direct"}")
        if (failed.isNotEmpty()) AppLog.add("tester", "не прошли: ${failed.joinToString()}")
        Result(ok, hosts.size, failed, videoOk)
    }
}
