package com.pilotdredd.dreddzapret.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Local profiles are keyed only by transport class; no SSID or network identifier is read or stored. */
internal object NetworkProfiles {
    fun profileKey(transport: String): String? = when (transport) {
        "wifi" -> "profile_wifi"
        "cellular" -> "profile_cellular"
        "ethernet" -> "profile_ethernet"
        else -> null
    }

    fun transport(ctx: Context): String {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork
        val activeCaps = active?.let(cm::getNetworkCapabilities)
        if (activeCaps != null && !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            classify(activeCaps)?.let { return it }
        }
        // A VPN can be the default network from inside its own service. Prefer the last working
        // physical transport if it is still available, then use a stable transport priority.
        val transports = cm.allNetworks.asSequence()
            .mapNotNull { n -> cm.getNetworkCapabilities(n)?.let(::classify) }
            .distinct().toList()
        val last = ctx.getSharedPreferences("dz", Context.MODE_PRIVATE).getString("last_transport", null)
        return last?.takeIf { it in transports } ?: transports.minByOrNull(::priority) ?: "other"
    }

    fun strategy(ctx: Context, transport: String): String? = profileKey(transport)?.let {
        ctx.getSharedPreferences("dz", Context.MODE_PRIVATE).getString(it, null)
    }

    fun remember(ctx: Context, transport: String, strategy: String) {
        profileKey(transport)?.let { key ->
            ctx.getSharedPreferences("dz", Context.MODE_PRIVATE).edit()
                .putString(key, strategy).putString("last_transport", transport).apply()
        }
    }

    /**
     * Вариант, лучше которого в этой сети уже искали и не нашли (или его выбрал сам человек).
     * Без этой отметки приложение искало бы заново при каждом включении. Ставим её только на вариант,
     * с которым открылось не всё: если испортится полностью рабочий, замену нужно искать.
     */
    fun searchedFor(ctx: Context, transport: String): String? =
        ctx.getSharedPreferences("dz", Context.MODE_PRIVATE).getString("searched_$transport", null)

    fun markSearched(ctx: Context, transport: String, strategy: String, result: Tester.Result) =
        ctx.getSharedPreferences("dz", Context.MODE_PRIVATE).edit()
            .putString("searched_$transport", strategy.takeIf { StrategySelectionPolicy.needsSearchMark(result) }).apply()

    fun classify(caps: NetworkCapabilities): String? {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> null
        }
    }

    fun priority(transport: String): Int = when (transport) {
        "ethernet" -> 0
        "wifi" -> 1
        "cellular" -> 2
        else -> 3
    }

}
