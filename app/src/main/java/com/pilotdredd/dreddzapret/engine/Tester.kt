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
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Проверка YouTube через стратегию.
 *
 * Как это устроено (проверено на МГТС, 12.12.2026):
 *  - фильтр провайдера решает по имени сервера (SNI), а не по адресу;
 *  - часть IP-адресов Google у провайдеров заблокирована целиком — это не вина стратегии;
 *  - любой живой фронтенд Google отвечает на любое своё имя, в том числе rrN---sn-xxx.googlevideo.com.
 * Видеосерверы проверяем на живых адресах Google (они отвечают без обхода на «нейтральное» имя
 * www.google.com), а сайт, API и превью — только на тех адресах, которые выдаст DNS самому YouTube.
 * Подставлять сюда другие живые адреса нельзя: проверка пройдёт, а YouTube работать не будет.
 * Успех = TLS-рукопожатие + заголовки ответа (любой HTTP-код).
 */
object Tester {
    private const val TIMEOUT = 4000
    /** Без них приложение YouTube пишет «нет сети», даже если видеосерверы живы. */
    private val CORE = listOf("www.youtube.com", "youtubei.googleapis.com")
    /** Превью видео (i.ytimg.com) и аватарки каналов (yt3.ggpht.com). */
    private val IMAGES = listOf("i.ytimg.com", "yt3.ggpht.com")
    /** Интерфейс YouTube: сайт, API приложений (в т.ч. ТВ), превью. */
    val UI_HOSTS = CORE + IMAGES

    /**
     * attempts/connFails — сколько было попыток и сколько из них не дошли даже до TCP-соединения.
     * Массовый отказ может иметь разные причины; эти счётчики не устанавливают виновную сторону.
     */
    data class Result(
        val ok: Int, val total: Int, val failed: List<String>, val videoOk: Int,
        val attempts: Int = 0, val connFails: Int = 0,
        /** Видеосервер, с которого YouTube реально отдаёт видео этому человеку: null — пока не узнали. */
        val localOk: Boolean? = null,
    ) {
        val allOk get() = ok == total
        /** Сайт и API открываются. */
        val coreOk get() = CORE.none { it in failed }
        val imagesOk get() = IMAGES.none { it in failed }
        /** Массовый отказ соединений: полезно повторить проверку; причина и виновная сторона неизвестны. */
        val ipBlocked get() = ok == 0 && attempts > 0 && connFails * 2 >= attempts
        /** YouTube можно пользоваться: открываются сайт/API и хотя бы один видеосервер.
         * Проверка вычисленного локального кэша полезна для диагностики, но отдельный отказ
         * этого адреса не должен блокировать рабочую стратегию: Google может выдать другой узел. */
        val usable get() = coreOk && videoOk > 0
        /** Сначала — чтобы YouTube работал, потом превью, потом число видеосерверов, потом остальное. */
        val score get() = (if (usable) 1000 else 0) + (if (imagesOk) 500 else 0) + (if (localOk == true) 300 else 0) + videoOk * 100 + ok
    }

    /** Имена видеосерверов: фильтру важно только имя *.googlevideo.com. */
    private const val REDIRECTOR = "redirector.googlevideo.com"

    // Google возвращает человекочитаемое имя GGC в report_mapping, а в DNS использует
    // зашифрованное имя sn-... Это обратная таблица из формата имён Googlevideo:
    // 0123456789abcdefghijklmnopqrstuvwxyz -> uzpkfa50vqlgb61wrmhc72xsnid83ytoje94.
    private const val CLUSTER_PLAIN = "0123456789abcdefghijklmnopqrstuvwxyz"
    private const val CLUSTER_CIPHER = "uzpkfa50vqlgb61wrmhc72xsnid83ytoje94"

    private fun encryptedCluster(name: String): String? {
        if (name.isEmpty() || name.any { it != '-' && !it.isLetterOrDigit() }) return null
        return buildString(name.length) {
            for (c in name.lowercase()) {
                if (c == '-') append(c)
                else {
                    val i = CLUSTER_CIPHER.indexOf(c)
                    if (i < 0) return null
                    append(CLUSTER_PLAIN[i])
                }
            }
        }
    }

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

    fun reset() { aliveIps = null; localNode = null; nodeTries = 0 }

    /**
     * Свой видеосервер пользователя: YouTube отдаёт видео с ближайшего кэша Google, часто прямо у провайдера
     * (rrN---sn-<код>.googlevideo.com). Общие адреса Google могут открываться, а этот — нет: тогда меню
     * и превью грузятся, а видео — чёрный экран. Узнаём его у самого Google (report_mapping).
     */
    @Volatile private var localNode: Pair<String, List<InetAddress>>? = null
    @Volatile private var nodeTries = 0
    @Volatile private var dnsPort = 0
    @Volatile private var dnsServer: String? = null
    private const val MAX_NODE_TRIES = 6

    private fun discoverNode(proxy: Proxy) {
        val dns = dnsServer ?: return
        if (localNode != null || nodeTries >= MAX_NODE_TRIES) return
        nodeTries++
        val ips = try { DnsProbe.query(dnsPort, dns, REDIRECTOR).take(2) } catch (_: Exception) { emptyList() }
        for (ip in ips) {
            val r = request(REDIRECTOR, ip, proxy, "/report_mapping?di=no", "GET") ?: continue
            val body = r.substringAfter("\r\n\r\n", r)
            val mapping = body.lineSequence().firstOrNull { "=>" in it }
                ?.substringAfter("=>")?.trim()?.substringBefore(' ')?.substringBefore('\t')
            val directSn = Regex("""\bsn-[a-z0-9]+(?:-[a-z0-9]+)*\b""")
                .find(body)?.value
            val sn = directSn ?: mapping?.let(::encryptedCluster)?.let { "sn-$it" }
            if (sn == null) {
                // Непонятный ответ не закрепляем навсегда: следующая проверка стратегии
                // может получить нормальный ответ от redirector.
                AppLog.add("tester", "узел видео у Google: ${mapping ?: "не понял ответ"}; не смог собрать адрес кэша")
                return
            }
            val host = "rr1---$sn.googlevideo.com"
            val hostIps = try { DnsProbe.query(dnsPort, dns, host).take(2) } catch (_: Exception) { emptyList() }
            if (hostIps.isEmpty()) {
                AppLog.add("tester", "видеосервер $host: DNS не дал адрес")
                return
            }
            localNode = host to hostIps
            AppLog.add("tester", "видеосервер провайдера: $host (${hostIps.joinToString { it.hostAddress ?: "" }})")
            return
        }
    }

    private fun resolveAll(host: String): List<InetAddress> = try {
        InetAddress.getAllByName(host).filter { it is Inet4Address }
    } catch (e: Exception) {
        emptyList()
    }

    /** Умеет ли системный TLS версию 1.3. Смотрим на неё, а не на номер Android: у приставок он бывает ненастоящим. */
    private val nativeTls13: Boolean by lazy {
        val ok = try {
            "TLSv1.3" in SSLContext.getDefault().defaultSSLParameters.protocols
        } catch (_: Exception) { false }
        AppLog.add("tester", if (ok) "проверка: системный TLS 1.3" else "проверка: свой TLS 1.3, система умеет только 1.2")
        ok
    }

    /** Проверка адреса тем TLS, с которым ходят современные клиенты. Описание ответа или null. */
    private fun probe(host: String, ip: InetAddress, proxy: Proxy, onConnFail: () -> Unit): String? {
        if (nativeTls13) return request(host, ip, proxy, onConnFail = onConnFail)?.substringBefore("\r\n")
        return try {
            Socket(proxy).use { s ->
                s.connect(InetSocketAddress(ip, 443), TIMEOUT)
                s.soTimeout = TIMEOUT
                TlsProbe.handshake(s, host)
            }
        } catch (e: Exception) {
            if (e is SocketException && e.message.orEmpty().startsWith("SOCKS")) onConnFail()
            AppLog.add("tester", "$host@${ip.hostAddress}: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    /** Один HTTPS-запрос к конкретному IP с нужным SNI; возвращает начало ответа или null. */
    fun request(
        host: String, ip: InetAddress, proxy: Proxy, path: String = "/", method: String = "HEAD",
        onConnFail: (() -> Unit)? = null,
    ): String? {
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
            // byedpi отвечает «SOCKS: Host unreachable», когда сам не смог соединиться с адресом
            if (e is SocketException && e.message.orEmpty().startsWith("SOCKS")) onConnFail?.invoke()
            AppLog.add("tester", "$host@${ip.hostAddress}: ${e.javaClass.simpleName} ${e.message}")
            null
        } finally {
            try { raw?.close() } catch (_: Exception) {}
        }
    }

    /** Адрес не закрыт провайдером: отвечает без обхода на незаблокированное имя. */
    fun alive(ip: InetAddress) = request("www.google.com", ip, Proxy.NO_PROXY) != null

    /** Находим до 3 живых адресов Google. */
    private suspend fun findAliveIps(extra: List<InetAddress>): List<InetAddress> = coroutineScope {
        val candidates = (resolveAll("www.google.com").take(4) + extra + UI_HOSTS.flatMap { resolveAll(it) }).distinct().take(12)
        val alive = candidates.map { ip ->
            async(Dispatchers.IO) { ip.takeIf { alive(it) } }
        }.awaitAll().filterNotNull().take(3)
        AppLog.add("tester", "alive Google IPs: ${alive.joinToString { it.hostAddress ?: "" }}")
        alive
    }

    private suspend fun checkHost(
        host: String, ips: List<InetAddress>, proxy: Proxy, attempts: AtomicInteger, connFails: AtomicInteger,
    ): Boolean = coroutineScope {
        fun one(ip: InetAddress): Boolean {
            val t0 = System.currentTimeMillis()
            attempts.incrementAndGet()
            val r = probe(host, ip, proxy) { connFails.incrementAndGet() } ?: return false
            AppLog.add("tester", "$host@${ip.hostAddress}: OK $r ${System.currentTimeMillis() - t0}ms")
            return true
        }
        if (ips.isEmpty()) return@coroutineScope false
        if (one(ips.first())) return@coroutineScope true
        // Первый адрес не ответил — остальные сразу, чтобы нерабочий вариант не тянулся по 16 секунд
        ips.drop(1).map { async(Dispatchers.IO) { one(it) } }.awaitAll().any { it }
    }

    /** Адреса сайта, API и превью от того же DNS, который получит YouTube внутри VPN. */
    suspend fun resolve(socksPort: Int, route: Route): Map<String, List<InetAddress>> = coroutineScope {
        dnsPort = socksPort
        dnsServer = route.dns.first()
        UI_HOSTS.map { h ->
            async(Dispatchers.IO) { h to DnsProbe.query(socksPort, route.dns.first(), h).take(3) }
        }.awaitAll().toMap()
    }

    /** Есть ли вообще связь с Google. Если нет — перебирать варианты бессмысленно. */
    suspend fun online(extra: Map<String, List<InetAddress>>): Boolean = withContext(Dispatchers.IO) {
        aliveIps(extra).isNotEmpty()
    }

    private suspend fun aliveIps(ui: Map<String, List<InetAddress>>): List<InetAddress> =
        forcedIps.ifEmpty {
            aliveIps ?: findAliveIps(ui.values.flatten()).also { if (it.isNotEmpty()) aliveIps = it }
        }

    /**
     * socksPort = null — проверка напрямую, без обхода.
     * ui — адреса от [resolve]; без них берём адреса от системного DNS.
     */
    suspend fun check(socksPort: Int?, ui: Map<String, List<InetAddress>>? = null): Result = withContext(Dispatchers.IO) {
        val proxy = socksPort?.let { Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", it)) }
            ?: Proxy.NO_PROXY
        if (socksPort != null) dnsPort = socksPort
        val alive = aliveIps(ui.orEmpty())
        // Сначала дожидаемся ответа Google и узнаём реальный кэш провайдера. Иначе снимок
        // node оставался null, пока фоновый discovery шёл параллельно, и тест принимал
        // любой доступный фронтенд googlevideo за работающий видеосервер пользователя.
        if (localNode == null && socksPort != null) discoverNode(proxy)
        val node = localNode
        val hosts = UI_HOSTS + videoHosts + listOfNotNull(node?.first)
        val attempts = AtomicInteger()
        val connFails = AtomicInteger()
        val res = hosts.map { h ->
            async {
                val ips = when {
                    h in videoHosts -> alive
                    h == node?.first -> node.second
                    else -> ui?.get(h) ?: resolveAll(h).take(3)
                }
                h to checkHost(h, ips, proxy, attempts, connFails)
            }
        }.awaitAll()
        val failed = res.filter { !it.second }.map { it.first }
        val videoOk = res.count { it.second && it.first in videoHosts }
        val ok = res.count { it.second }
        val localOk = node?.let { n -> n.first !in failed }
        AppLog.add("tester", "result $ok/${hosts.size} video=$videoOk/${videoHosts.size}${if (localOk != null) " свой=${if (localOk) "да" else "НЕТ"}" else ""} via ${socksPort ?: "direct"}")
        if (failed.isNotEmpty()) AppLog.add("tester", "не прошли: ${failed.joinToString()}")
        val r = Result(ok, hosts.size, failed, videoOk, attempts.get(), connFails.get(), localOk)
        if (r.ipBlocked) AppLog.add("tester", ProbeDiagnostics.connectionFailureLog(r))
        r
    }

    /**
     * При массовом отказе соединений ждём и проверяем ещё раз, прежде чем менять вариант.
     * Это не устанавливает причину отказа и не доказывает блокировку со стороны провайдера.
     * wait(секунды) — показать человеку, что ждём; вернуть false, если ждать уже не нужно (отмена).
     */
    suspend fun checkPatient(
        socksPort: Int, ui: Map<String, List<InetAddress>>, waits: AtomicInteger,
        wait: suspend (Int) -> Boolean,
    ): Result {
        var r = check(socksPort, ui)
        while (r.ipBlocked && waits.get() < MAX_WAITS) {
            waits.incrementAndGet()
            AppLog.add("tester", "жду ${BLOCK_WAIT_S} с и проверяю этот вариант ещё раз")
            if (!wait(BLOCK_WAIT_S)) return r
            r = check(socksPort, ui)
        }
        return r
    }

    /**
     * Только для лога: не обрывается ли поток после первых килобайт. Обычная проверка видит лишь начало ответа,
     * а при таком обрыве меню грузится, а видео стоит. На выбор варианта не влияет: ответы сервера
     * на такие запросы на реальных сетях ещё не изучены.
     */
    fun logStream(socksPort: Int) {
        val (host, ips) = localNode ?: return
        if (!nativeTls13) return
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        var total = 0
        val end = try {
            Socket(proxy).use { raw ->
                raw.connect(InetSocketAddress(ips.first(), 443), TIMEOUT)
                raw.soTimeout = TIMEOUT
                ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 443, true) as SSLSocket).use { s ->
                    val get = "GET / HTTP/1.1\r\nHost: $host\r\nUser-Agent: DreddZapret\r\nConnection: "
                    s.outputStream.write(("${get}keep-alive\r\n\r\n".repeat(STREAM_REQUESTS - 1) + "${get}close\r\n\r\n").toByteArray())
                    s.outputStream.flush()
                    val buf = ByteArray(8192)
                    while (total < STREAM_LIMIT) {
                        val n = s.inputStream.read(buf)
                        if (n < 0) break
                        total += n
                    }
                    if (total < STREAM_LIMIT) "сервер закрыл соединение" else "без обрыва"
                }
            }
        } catch (e: Exception) {
            "остановился: ${e.javaClass.simpleName}"
        }
        AppLog.add("tester", "поток с $host: ${total / 1024} КБ, $end")
    }

    private const val STREAM_REQUESTS = 40
    private const val STREAM_LIMIT = 48 * 1024
    private const val BLOCK_WAIT_S = 30
    /** Больше пауз за один подбор не делаем: иначе он растянется на полчаса. */
    const val MAX_WAITS = 3

    enum class Engine { OK, BROKEN, NO_NET }

    /**
     * Пропускает ли движок трафик вообще: запрос к незаблокированному www.google.com через него.
     * Не прошло, а напрямую тот же адрес отвечает — сломан движок на этом устройстве, а не стратегия.
     */
    suspend fun engineCheck(socksPort: Int): Engine = withContext(Dispatchers.IO) {
        val ips = aliveIps(emptyMap()).take(2)
        if (ips.isEmpty()) return@withContext Engine.NO_NET
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        if (ips.any { request("www.google.com", it, proxy) != null }) {
            AppLog.add("tester", "движок исправен: www.google.com через него открывается")
            return@withContext Engine.OK
        }
        if (ips.any { alive(it) }) {
            AppLog.add("tester", "движок НЕ пропускает трафик: напрямую www.google.com открывается, через движок нет")
            Engine.BROKEN
        } else {
            AppLog.add("tester", "www.google.com не отвечает ни напрямую, ни через движок")
            Engine.NO_NET
        }
    }
}
