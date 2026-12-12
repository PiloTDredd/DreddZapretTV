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
data class Route(val dns: List<String>, val fakeTtl: Int?) {

    companion object {
        /** Если провайдер их режет — берём DNS самой сети. */
        private val PUBLIC_DNS = listOf("8.8.8.8", "1.1.1.1")
        /** Яндекс DNS — последний в очереди: нужен, когда остальные подменяют. */
        private val RESERVE_DNS = listOf("77.88.8.8")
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
            val servers = (PUBLIC_DNS + system + RESERVE_DNS).distinct()
            for (ttl in FAKE_TTLS) {
                if (!dpi.start(strategy, allowUdp = true, dnsFakeTtl = ttl, onCrash = onCrash)) error("движок не запустился")
                val bad = ConcurrentHashMap<String, String>()
                parallel(servers) { s ->
                    try { DnsProbe.check(dpi.port, s)?.let { bad[s] = it } } catch (e: Exception) { bad[s] = "${e.message}" }
                }
                for (s in servers) AppLog.add("dns", "$s${if (ttl != null) " (фейк $ttl)" else ""}: ${bad[s] ?: "ок"}")
                val good = servers.filter { !bad.containsKey(it) }
                if (good.isNotEmpty()) return Route(byAliveAddresses(dpi.port, good).take(2), ttl)
            }
            return null
        }

        /** Честный DNS может выдать адреса, которые провайдер закрыл целиком. Вперёд — те, у кого адреса живые. */
        private fun byAliveAddresses(port: Int, servers: List<String>): List<String> {
            if (servers.size < 2) return servers
            val share = ConcurrentHashMap<String, Int>()
            parallel(servers) { s ->
                val ips: List<InetAddress> = Tester.UI_HOSTS.flatMap { DnsProbe.query(port, s, it).take(2) }.distinct()
                val alive = ConcurrentHashMap.newKeySet<InetAddress>()
                parallel(ips) { if (Tester.alive(it)) alive += it }
                share[s] = if (ips.isEmpty()) 0 else alive.size * 100 / ips.size
                AppLog.add("dns", "$s: живых адресов ${alive.size} из ${ips.size}")
            }
            return servers.sortedByDescending { share[it] ?: 0 }
        }

        private fun <T> parallel(items: List<T>, f: (T) -> Unit) =
            items.map { Thread { f(it) }.apply { start() } }.forEach { it.join() }
    }
}
