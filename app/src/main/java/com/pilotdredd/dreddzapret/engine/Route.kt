package com.pilotdredd.dreddzapret.engine

import android.content.Context
import android.net.ConnectivityManager
import com.pilotdredd.dreddzapret.AppLog
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * DNS, с которым пойдёт YouTube внутри VPN: до двух серверов и TTL фейка (null — без фейка).
 * Один и тот же и для автоподбора, и для включения: иначе подбор проверяет одни адреса,
 * а YouTube получает другие, и «рабочая» настройка не работает (так было в 0.1.1).
 */
data class Route(
    val dns: List<String>, val fakeTtl: Int?,
    /** Доля адресов YouTube, принимающих соединение, в процентах. null — не измеряли. */
    val aliveShare: Int? = null,
    /** Живые адреса Google, через которые идут сайт, API и превью, если свои адреса YouTube закрыты. */
    val detour: List<InetAddress> = emptyList(),
) {

    companion object {
        /** Если провайдер их режет — берём DNS самой сети. */
        private val PUBLIC_DNS = listOf("8.8.8.8", "1.1.1.1")
        /** Яндекс DNS — последний в очереди: нужен, когда остальные подменяют. */
        private val RESERVE_DNS = listOf("77.88.8.8")
        private const val MAX_DETOUR_TRIES = 12
        /** Столько живых адресов держим про запас. */
        private const val MAX_LIVE = 3
        private const val SAFE_ADDRESS = "8.8.8.8"
        /** null — без фейков; дальше TTL фейкового DNS-запроса (8 проверен на МГТС). */
        private val FAKE_TTLS = listOf(null, 8, 6, 4, 10)

        /**
         * Ищет DNS, который честно отвечает на имена YouTube. Провайдеры подменяют ответ
         * («такого сайта нет»), и YouTube пишет «нет сети». Сначала ищем сервер без подмены,
         * потом прячем запрос за фейковым пакетом с разным TTL.
         * Движок dpi остаётся запущенным со стратегией strategy. null — честного DNS нет.
         */
        fun find(ctx: Context, dpi: ByeDpi, strategy: String, onCrash: () -> Unit = {}): Route? {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val system = cm.getLinkProperties(cm.activeNetwork)?.dnsServers.orEmpty()
                .filter { it is Inet4Address }.mapNotNull { it.hostAddress }
            dpi.dnsPort = null
            dpi.detour = null
            val servers = (PUBLIC_DNS + system + RESERVE_DNS).distinct()
            for (ttl in FAKE_TTLS) {
                if (!dpi.start(strategy, allowUdp = true, dnsFakeTtl = ttl, onCrash = onCrash)) error("движок не запустился")
                val bad = ConcurrentHashMap<String, String>()
                parallel(servers) { s ->
                    try { DnsProbe.check(dpi.port, s)?.let { bad[s] = it } } catch (e: Exception) { bad[s] = "${e.message}" }
                }
                for (s in servers) AppLog.add("dns", "$s${if (ttl != null) " (фейк $ttl)" else ""}: ${bad[s] ?: "ок"}")
                val good = servers.filter { !bad.containsKey(it) }
                if (good.isNotEmpty()) {
                    val (sorted, share) = byAliveAddresses(dpi.port, good)
                    val route = Route(sorted.take(2), ttl, share)
                    return withDetour(route, dpi, strategy, onCrash)
                }
            }
            // Подменяют всех: спрашиваем по зашифрованному каналу. Адрес сервера для приложений условный,
            // настоящие запросы движок переправляет в SafeDns
            AppLog.add("dns", "обычные DNS подменяются или молчат, пробую защищённый")
            dpi.dnsPort = SafeDns.start() ?: return null
            if (!dpi.start(strategy, allowUdp = true, onCrash = onCrash)) error("движок не запустился")
            val bad = DnsProbe.check(dpi.port, SAFE_ADDRESS)
            AppLog.add("dns", "защищённый DNS через движок: ${bad ?: "ок"}")
            if (bad != null) { dpi.dnsPort = null; return null }
            val route = Route(listOf(SAFE_ADDRESS), null, byAliveAddresses(dpi.port, listOf(SAFE_ADDRESS)).second)
            return withDetour(route, dpi, strategy, onCrash)
        }

        private fun uiAddresses(route: Route, dpi: ByeDpi, hosts: List<String>): List<String> =
            hosts.flatMap { h -> route.dns.flatMap { DnsProbe.query(dpi.port, it, h) } }.mapNotNull { it.hostAddress }.distinct()

        /**
         * Адреса пока отвечают, но по логам могут замолчать посреди просмотра или подбора. Даём движку запасные:
         * он уйдёт на них, только если адрес сайта, API или превью не примет соединение.
         */
        private fun withStandby(route: Route, dpi: ByeDpi, strategy: String, onCrash: () -> Unit): Route {
            val candidates = route.dns.flatMap { DnsProbe.query(dpi.port, it, "www.google.com") }.distinct().take(MAX_LIVE)
            val ok = ConcurrentHashMap.newKeySet<InetAddress>()
            parallel(candidates) { if (Tester.alive(it)) ok += it }
            val live = candidates.filter { it in ok }.mapNotNull { it.hostAddress }
            if (live.isEmpty()) return route
            dpi.detour = ByeDpi.Detour(live, emptyList(), uiAddresses(route, dpi, Tester.UI_HOSTS))
            if (!dpi.start(strategy, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) error("движок не запустился")
            return route
        }

        /** Часть адресов YouTube закрыта: если другие адреса Google живы, пускаем сайт, API и превью через них. */
        private fun withDetour(route: Route, dpi: ByeDpi, strategy: String, onCrash: () -> Unit): Route {
            if (!StrategySelectionPolicy.addressesShaky(route.aliveShare)) return withStandby(route, dpi, strategy, onCrash)
            val candidates = route.dns.flatMap { DnsProbe.query(dpi.port, it, "www.google.com") }.distinct().take(MAX_DETOUR_TRIES)
            var live = candidates
            // Дважды: адрес, который отвечает через раз, для объезда не годится
            repeat(2) {
                val ok = ConcurrentHashMap.newKeySet<InetAddress>()
                parallel(live) { if (Tester.alive(it)) ok += it }
                live = live.filter { it in ok }
            }
            if (live.isEmpty()) {
                AppLog.add("dns", "объезд: живых адресов Google нет (${candidates.size} проверено)")
                return route
            }
            // На нейтральное имя отвечают многие адреса, на имя YouTube — единицы. Не пустил никто — виноват может
            // быть вариант обхода: оставляем все живые, дальше разберётся подбор
            val open = ConcurrentHashMap.newKeySet<InetAddress>()
            parallel(live) { if (Tester.opensYouTube(dpi.port, it)) open += it }
            val chosen = live.filter { it in open }.ifEmpty { live }
            val closed = uiAddresses(route, dpi, Tester.UI_HOSTS + "redirector.googlevideo.com")
            AppLog.add("dns", "отвечает ${route.aliveShare}% адресов YouTube: сайт и превью веду через ${chosen.first().hostAddress}" +
                if (open.isEmpty()) " (с этим вариантом пока не открылся)" else " (пустили ${open.size} из ${live.size})")
            dpi.detour = ByeDpi.Detour(chosen.take(MAX_LIVE).mapNotNull { it.hostAddress }, closed)
            if (!dpi.start(strategy, allowUdp = true, dnsFakeTtl = route.fakeTtl, onCrash = onCrash)) error("движок не запустился")
            return route.copy(detour = chosen)
        }

        /** Честный DNS может выдать адреса, которые провайдер закрыл целиком. Вперёд — те, у кого адреса живые. */
        private fun byAliveAddresses(port: Int, servers: List<String>): Pair<List<String>, Int?> {
            val share = ConcurrentHashMap<String, Int>()
            val seen = ConcurrentHashMap.newKeySet<InetAddress>()
            val seenAlive = ConcurrentHashMap.newKeySet<InetAddress>()
            parallel(servers) { s ->
                val ips: List<InetAddress> = Tester.UI_HOSTS.flatMap { DnsProbe.query(port, s, it).take(2) }.distinct()
                val alive = ConcurrentHashMap.newKeySet<InetAddress>()
                parallel(ips) { if (Tester.alive(it)) alive += it }
                seen += ips; seenAlive += alive
                share[s] = if (ips.isEmpty()) 0 else alive.size * 100 / ips.size
                AppLog.add("dns", "$s: живых адресов ${alive.size} из ${ips.size}")
            }
            return servers.sortedByDescending { share[it] ?: 0 } to
                (if (seen.isEmpty()) null else seenAlive.size * 100 / seen.size)
        }

        private fun <T> parallel(items: List<T>, f: (T) -> Unit) =
            items.map { Thread { f(it) }.apply { start() } }.forEach { it.join() }
    }
}
