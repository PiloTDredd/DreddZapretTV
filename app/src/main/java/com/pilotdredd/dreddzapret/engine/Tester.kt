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
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import java.util.concurrent.ConcurrentHashMap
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
        /** Не прошли, потому что ни один адрес не принял даже TCP-соединение: вариант обхода тут ни при чём. */
        val unreachable: List<String> = emptyList(),
        /** Отброшен быстрым отсевом: полной проверки не было. */
        val quickRejected: Boolean = false,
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
        /** Сам вариант рабочий (видео и часть сайта/API открылись), мешают только неотвечающие адреса.
         * Другой вариант их не откроет: стратегия действует уже после TCP-соединения. */
        val addressLimited get() = !coreOk && videoOk > 0 && CORE.any { it !in failed } &&
            UI_HOSTS.all { it !in failed || it in unreachable }
        /** Видео с этим вариантом отвечает, а до сайта/API нет даже TCP-соединения: перебор тут не поможет. */
        val addressesToBlame get() = videoOk > 0 && !coreOk && CORE.filter { it in failed }.all { it in unreachable }
        /** Видео и превью открылись, а сайт или API молчит: единственный адрес, который мешает. Иначе null. */
        val onlyCoreFailed: String? get() =
            if (videoOk > 0 && imagesOk) CORE.filter { it in failed }.singleOrNull() else null
        fun coreAnswered(host: String) = videoOk > 0 && host !in failed
        /** YouTube открывается, но видеосервер человека не принимает даже TCP-соединение: вариант обхода на это не влияет. */
        val localUnreachable get() = usable && localOk == false &&
            failed.any { it.endsWith(".googlevideo.com") && it in unreachable }
        /** Сначала — чтобы YouTube работал, потом видеосервер человека, потом превью, потом остальное.
         * По логу Яндекс ТВ вариант с молчащим видеосервером побеждал рабочий из-за одних аватарок. */
        val score get() = (if (usable) 1000 else 0) + (if (localOk == true) 600 else 0) + (if (imagesOk) 500 else 0) + videoOk * 100 + ok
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

    /** Адреса, не принявшие TCP-соединение: в следующих проверках пробуем их последними. */
    private val deadIps: MutableSet<InetAddress> = ConcurrentHashMap.newKeySet()

    fun reset() { deadIps.clear(); aliveIps = null; localNode = null; nodeTries = 0 }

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
        var connected = false
        return try {
            Socket(proxy).use { s ->
                s.connect(InetSocketAddress(ip, 443), TIMEOUT)
                connected = true
                s.soTimeout = TIMEOUT
                TlsProbe.handshake(s, host)
            }
        } catch (e: Exception) {
            if (!connected && isConnFail(e)) onConnFail()
            AppLog.add("tester", "$host@${ip.hostAddress}: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    /** byedpi отвечает «SOCKS: Host unreachable», когда сам не смог соединиться с адресом, или молчит до таймаута. */
    internal fun isConnFail(e: Exception) =
        e is SocketTimeoutException || (e is SocketException && e.message.orEmpty().startsWith("SOCKS"))

    /** Один HTTPS-запрос к конкретному IP с нужным SNI; возвращает начало ответа или null. */
    fun request(
        host: String, ip: InetAddress, proxy: Proxy, path: String = "/", method: String = "HEAD",
        onConnFail: (() -> Unit)? = null,
    ): String? {
        var raw: Socket? = null
        var connected = false
        return try {
            raw = Socket(proxy)
            raw.connect(InetSocketAddress(ip, 443), TIMEOUT)
            connected = true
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
            if (!connected && isConnFail(e)) onConnFail?.invoke()
            AppLog.add("tester", "$host@${ip.hostAddress}: ${e.javaClass.simpleName} ${e.message}")
            null
        } finally {
            try { raw?.close() } catch (_: Exception) {}
        }
    }

    /** Адрес не закрыт провайдером: отвечает без обхода на незаблокированное имя. */
    fun alive(ip: InetAddress) = request("www.google.com", ip, Proxy.NO_PROXY) != null

    /** Пускает ли этот адрес на сайт YouTube через движок с текущим вариантом. */
    fun opensYouTube(socksPort: Int, ip: InetAddress) =
        probe(CORE.first(), ip, Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))) {} != null

    /** Находим до 3 живых адресов Google. */
    private suspend fun findAliveIps(extra: List<InetAddress>): List<InetAddress> = coroutineScope {
        val candidates = (resolveAll("www.google.com").take(4) + extra + UI_HOSTS.flatMap { resolveAll(it) }).distinct().take(12)
        suspend fun answering(ips: List<InetAddress>) =
            ips.map { ip -> async(Dispatchers.IO) { ip.takeIf { alive(it) } } }.awaitAll().filterNotNull()
        // Обычно хватает первых четырёх; остальные — только если из них ответило меньше двух
        val first = answering(candidates.take(FIRST_ALIVE))
        val alive = (if (first.size >= 2) first else first + answering(candidates.drop(FIRST_ALIVE))).take(3)
        AppLog.add("tester", "alive Google IPs: ${alive.joinToString { it.hostAddress ?: "" }}")
        alive
    }

    private suspend fun checkHost(
        host: String, all: List<InetAddress>, proxy: Proxy, attempts: AtomicInteger, connFails: AtomicInteger,
        unreachable: MutableSet<String>,
    ): Boolean = coroutineScope {
        val ips = addressOrder(all, deadIps)
        val hostConnFails = AtomicInteger()
        val hostAttempts = AtomicInteger()
        fun one(ip: InetAddress): Boolean {
            val t0 = System.currentTimeMillis()
            attempts.incrementAndGet()
            hostAttempts.incrementAndGet()
            val r = probe(host, ip, proxy) {
                connFails.incrementAndGet(); hostConnFails.incrementAndGet(); deadIps += ip
            } ?: return false
            deadIps -= ip
            AppLog.add("tester", "$host@${ip.hostAddress}: OK $r ${System.currentTimeMillis() - t0}ms")
            return true
        }
        if (ips.isEmpty()) return@coroutineScope false
        if (one(ips.first())) return@coroutineScope true
        // Первый адрес не ответил — остальные сразу, чтобы нерабочий вариант не тянулся по 16 секунд
        suspend fun any(list: List<InetAddress>) = list.map { async(Dispatchers.IO) { one(it) } }.awaitAll().any { it }
        fun onlyConnFails() = hostConnFails.get() == hostAttempts.get()
        if (any(ips.drop(1).take(FIRST_IPS - 1))) return@coroutineScope true
        // Не соединился ни один — дело в адресах, а не в варианте. DNS даёт YouTube и остальные, пробуем их
        if (onlyConnFails() && any(ips.drop(FIRST_IPS))) return@coroutineScope true
        if (onlyConnFails()) unreachable += host
        false
    }

    /** Сначала адреса, которые отвечали. Если не отвечает ни один, весь список на каждом варианте не повторяем. */
    internal fun addressOrder(all: List<InetAddress>, dead: Set<InetAddress>): List<InetAddress> =
        if (all.all { it in dead }) all.take(FIRST_IPS) else all.sortedBy { it in dead }

    /** Столько адресов пробуем всегда; остальные — только если к этим нет даже TCP-соединения. */
    private const val FIRST_IPS = 3
    private const val MAX_IPS = 8
    private const val FIRST_ALIVE = 4

    /** Адреса сайта, API и превью от того же DNS, который получит YouTube внутри VPN. */
    suspend fun resolve(socksPort: Int, route: Route): Map<String, List<InetAddress>> = coroutineScope {
        dnsPort = socksPort
        dnsServer = route.dns.first()
        // Объезд уже нашёл адреса, которые отвечают на имя YouTube: видеосерверы проверяем на них же
        if (route.detour.isNotEmpty()) aliveIps = route.detour.take(3)
        UI_HOSTS.map { h ->
            async(Dispatchers.IO) { h to DnsProbe.query(socksPort, route.dns.first(), h).take(MAX_IPS) }
        }.awaitAll().toMap().also { m ->
            m.forEach { (h, ips) -> AppLog.add("tester", "адреса $h: ${ips.joinToString { it.hostAddress ?: "" }.ifEmpty { "нет" }}") }
        }
    }

    /** Есть ли вообще связь с Google. Если нет — перебирать варианты бессмысленно. */
    suspend fun online(extra: Map<String, List<InetAddress>>): Boolean = withContext(Dispatchers.IO) {
        aliveIps(extra).isNotEmpty()
    }

    private suspend fun aliveIps(ui: Map<String, List<InetAddress>>): List<InetAddress> =
        forcedIps.ifEmpty {
            aliveIps ?: findAliveIps(ui.values.flatMap { it.take(FIRST_IPS) }).also { if (it.isNotEmpty()) aliveIps = it }
        }

    /**
     * socksPort = null — проверка напрямую, без обхода.
     * ui — адреса от [resolve]; без них берём адреса от системного DNS.
     * fast — для перебора: вариант, с которым не отвечают видеосерверы, бросаем сразу, без остальных проверок.
     */
    suspend fun check(socksPort: Int?, ui: Map<String, List<InetAddress>>? = null, fast: Boolean = false): Result = withContext(Dispatchers.IO) {
        val proxy = socksPort?.let { Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", it)) }
            ?: Proxy.NO_PROXY
        if (socksPort != null) dnsPort = socksPort
        val alive = aliveIps(ui.orEmpty())
        if (fast) quickReject(alive, proxy)?.let { return@withContext it }
        // Сначала дожидаемся ответа Google и узнаём реальный кэш провайдера. Иначе снимок
        // node оставался null, пока фоновый discovery шёл параллельно, и тест принимал
        // любой доступный фронтенд googlevideo за работающий видеосервер пользователя.
        if (localNode == null && socksPort != null) discoverNode(proxy)
        val node = localNode
        val hosts = UI_HOSTS + videoHosts + listOfNotNull(node?.first)
        val attempts = AtomicInteger()
        val connFails = AtomicInteger()
        val unreachable = ConcurrentHashMap.newKeySet<String>()
        val res = hosts.map { h ->
            async {
                val ips = when {
                    h in videoHosts -> alive
                    h == node?.first -> node.second
                    else -> ui?.get(h) ?: resolveAll(h).take(3)
                }
                // Видеосервер человека — обычно один адрес, и он изредка молчит сам по себе (3 раза из 24 на МГТС,
                // 02.01.2027, с любым вариантом). По одной неудаче вариант не бракуем
                h to (checkHost(h, ips, proxy, attempts, connFails, unreachable) ||
                    (h == node?.first && h !in unreachable && checkHost(h, ips, proxy, attempts, connFails, unreachable)))
            }
        }.awaitAll()
        val failed = res.filter { !it.second }.map { it.first }
        val videoOk = res.count { it.second && it.first in videoHosts }
        val ok = res.count { it.second }
        val localOk = node?.let { n -> n.first !in failed }
        AppLog.add("tester", "result $ok/${hosts.size} video=$videoOk/${videoHosts.size}${if (localOk != null) " свой=${if (localOk) "да" else "НЕТ"}" else ""} via ${socksPort ?: "direct"}")
        if (failed.isNotEmpty()) AppLog.add("tester", "не прошли: ${failed.joinToString()}")
        val r = Result(ok, hosts.size, failed, videoOk, attempts.get(), connFails.get(), localOk, unreachable.toList())
        if (unreachable.isNotEmpty()) AppLog.add("tester", "нет TCP-соединения ни с одним адресом: ${unreachable.joinToString()}")
        if (r.ipBlocked) AppLog.add("tester", ProbeDiagnostics.connectionFailureLog(r))
        r
    }

    /**
     * Только для лога, один раз после включения. Приложения на Android 7–9 могут ходить системным TLS 1.2, а наша
     * проверка — TLS 1.3: она проходит, а SmartTube стоит. На выбор варианта не влияет: в логах 2.4.1
     * TLS 1.2 до YouTube почти не проходил ни с одним вариантом, а подбор из-за него растягивался на минуту.
     */
    fun logTls12(socksPort: Int, ui: Map<String, List<InetAddress>>): Boolean {
        if (nativeTls13) return true
        // Превью — с тем же сертификатом *.google.com, что и сайт: если молчат оба, а API отвечает, дело в сертификате
        val hosts = UI_HOSTS.map { it to ui[it].orEmpty() } + listOfNotNull(localNode)
        val answers = hosts.map { (host, ips) -> host to tls12Any(host, ips, socksPort) }
        AppLog.add("tester", "TLS 1.2: ${answers.joinToString { (host, ok) -> "$host ${tls12Word(ok)}" }}")
        return answers.first().second != false
    }

    /** Проба TLS 1.2 до сайта через движок, который просит сервер отвечать мелкими кусками. Только для лога. */
    fun logTls12Trial(socksPort: Int, ui: Map<String, List<InetAddress>>, mss: Int) {
        val host = CORE.first()
        AppLog.add("tester", "проба TLS 1.2, ответ кусками по $mss байт: $host ${tls12Word(tls12Any(host, ui[host].orEmpty(), socksPort))}")
    }

    private fun tls12Word(ok: Boolean?) = when (ok) { true -> "да"; false -> "НЕТ"; null -> "нет соединения" }

    private fun tls12Any(host: String, ips: List<InetAddress>, socksPort: Int): Boolean? {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        var result: Boolean? = null
        for (ip in addressOrder(ips, deadIps).take(2)) {
            val ok = tls12(host, ip, proxy) ?: continue
            if (ok) return true
            result = false
        }
        return result
    }

    /** Рукопожатие системным TLS 1.2. null — не было TCP-соединения. */
    private fun tls12(host: String, ip: InetAddress, proxy: Proxy): Boolean? {
        var connected = false
        var relay: CountingRelay? = null
        return try {
            Socket(proxy).use { up ->
                up.connect(InetSocketAddress(ip, 443), TIMEOUT)
                connected = true
                CountingRelay(up).use {
                    relay = it
                    it.client.soTimeout = TIMEOUT
                    ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(it.client, host, 443, true) as SSLSocket).use { s ->
                        s.enabledProtocols = arrayOf("TLSv1.2")
                        s.startHandshake()
                    }
                }
            }
            true
        } catch (e: Exception) {
            // Сертификат дошёл, но не понравился (сбитые часы, старые корневые) — значит, связь есть
            if (generateSequence<Throwable>(e) { it.cause }.take(8).any { it is CertificateException }) return true
            AppLog.add("tester", "TLS 1.2 $host@${ip.hostAddress}: ${e.javaClass.simpleName} ${e.message}" +
                (relay?.let { ", от сервера пришло ${it.received} байт" } ?: ""))
            if (connected) false else null
        }
    }

    /**
     * Быстрый отсев: два видеосервера сразу, на разных живых адресах. Одного мало — бывает случайный сбой.
     * null — вариант стоит проверить полностью: видео отвечает или не было TCP-соединения (вариант ни при чём).
     */
    private suspend fun quickReject(alive: List<InetAddress>, proxy: Proxy): Result? = coroutineScope {
        if (alive.isEmpty()) return@coroutineScope null
        val connFails = AtomicInteger()
        val hosts = videoHosts.take(2)
        val answered = hosts.mapIndexed { i, h ->
            async(Dispatchers.IO) { probe(h, alive[i % alive.size], proxy) { connFails.incrementAndGet() } != null }
        }.awaitAll().count { it }
        if (!rejectQuickly(answered, connFails.get())) return@coroutineScope null
        AppLog.add("tester", "видео не отвечает, вариант отброшен быстро")
        val all = UI_HOSTS + videoHosts
        Result(0, all.size, all, 0, attempts = hosts.size, connFails = 0, quickRejected = true)
    }

    internal fun rejectQuickly(answered: Int, connFails: Int) = answered == 0 && connFails == 0

    /**
     * При массовом отказе соединений ждём и проверяем ещё раз, прежде чем менять вариант.
     * Это не устанавливает причину отказа и не доказывает блокировку со стороны провайдера.
     * wait(секунды) — показать человеку, что ждём; вернуть false, если ждать уже не нужно (отмена).
     */
    suspend fun checkPatient(
        socksPort: Int, ui: Map<String, List<InetAddress>>, waits: AtomicInteger,
        fast: Boolean = false, wait: suspend (Int) -> Boolean,
    ): Result {
        var r = check(socksPort, ui, fast)
        while (r.ipBlocked && waits.get() < MAX_WAITS) {
            waits.incrementAndGet()
            AppLog.add("tester", "жду ${BLOCK_WAIT_S} с и проверяю этот вариант ещё раз")
            if (!wait(BLOCK_WAIT_S)) return r
            r = check(socksPort, ui, fast)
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
