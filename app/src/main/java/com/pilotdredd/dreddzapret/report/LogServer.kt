package com.pilotdredd.dreddzapret.report

import android.os.Build
import com.pilotdredd.dreddzapret.AppLog
import com.pilotdredd.dreddzapret.AppState
import com.pilotdredd.dreddzapret.BuildConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local, temporary HTTP server used only while the user has the transfer dialog open. */
object LogServer {
    @Volatile private var server: ServerSocket? = null

    fun summary(strategy: String, status: String): String = buildString {
        appendLine("DreddZapret TV ${BuildConfig.VERSION_NAME}")
        appendLine("Устройство: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
        appendLine("Статус: $status · Настройка: $strategy")
        AppState.problem.value.takeIf { it.isNotEmpty() }?.let { appendLine("Проблема: $it") }
        runCatching { com.pilotdredd.dreddzapret.vpn.TunnelNative.TProxyGetStats() }.getOrNull()?.let {
            if (it.size >= 4) appendLine("Трафик YouTube через обход: отправлено ${it[1] / 1024} КБ, получено ${it[3] / 1024} КБ")
        }
        appendLine("Время: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
    }

    /** Generated on demand in memory; no report is saved by this server. */
    fun report(strategy: String, status: String): String =
        ReportFormatter.full(summary(strategy, status), AppLog.snapshot())

    @Synchronized
    fun start(summary: () -> String, report: () -> String): String? {
        stop()
        val ip = lanIp() ?: return null
        val ss = PORTS.firstNotNullOfOrNull { p -> runCatching { ServerSocket(p) }.getOrNull() }
            ?: runCatching { ServerSocket(0) }.getOrNull() ?: return null
        server = ss
        Thread({
            while (!ss.isClosed) {
                val c = try { ss.accept() } catch (_: SocketException) { break } catch (_: Exception) { continue }
                Thread({ serve(c, summary, report) }, "log-http-client").apply { isDaemon = true }.start()
            }
        }, "log-http").apply { isDaemon = true }.start()
        val url = "http://${ip.hostAddress}:${ss.localPort}/"
        AppLog.add("report", "лог доступен в домашней сети: $url")
        return url
    }

    @Synchronized
    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        server = null
    }

    private fun serve(c: Socket, summary: () -> String, report: () -> String) = c.use { s ->
        s.soTimeout = 10_000
        val path = try {
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val first = r.readLine().orEmpty()
            while (!r.readLine().isNullOrEmpty()) { /* drain headers */ }
            first.split(" ").getOrNull(1).orEmpty()
        } catch (_: Exception) { return@use }
        var code = "200 OK"
        var extra = ""
        val type = if (path == "/" || path.startsWith("/?")) "text/html; charset=utf-8" else "text/plain; charset=utf-8"
        val body = when {
            path.startsWith("/dreddzapret-log.txt") -> {
                extra = "Content-Disposition: attachment; filename=\"dreddzapret-log.txt\"\r\n"
                report()
            }
            path == "/" || path.startsWith("/?") -> page(summary(), report())
            else -> { code = "404 Not Found"; "Not found" }
        }.toByteArray(Charsets.UTF_8)
        try {
            val out = s.getOutputStream()
            out.write(("HTTP/1.1 $code\r\nContent-Type: $type\r\n${extra}Content-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()
        } catch (_: Exception) {}
    }

    private fun page(summary: String, fullReport: String): String {
        fun esc(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val safe = esc(fullReport)
        val short = esc(summary)
        return """<!doctype html><html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Лог DreddZapret TV</title>
<style>body{margin:0;font:15px system-ui,sans-serif;background:#0f1730;color:#e8ecf5}header{position:sticky;top:0;background:#0f1730;padding:14px;border-bottom:1px solid #2a3560}main{padding:16px;max-width:900px;margin:auto}a{display:inline-block;font:inherit;padding:12px 16px;border-radius:10px;background:#ff8a1f;color:#10182f;text-decoration:none;font-weight:650}pre,textarea{box-sizing:border-box;width:100%;background:#0b1124;color:#e8ecf5;border:0;border-radius:10px;padding:12px;font:13px ui-monospace,monospace;white-space:pre-wrap}details{margin-top:20px}summary{cursor:pointer;padding:12px;background:#16244a;border-radius:10px}textarea{height:55vh;margin-top:12px}</style></head>
<body><header><a href="/dreddzapret-log.txt" download="dreddzapret-log.txt">Скачать лог (.txt)</a></header>
<main><h2>Краткая диагностика</h2><pre>$short</pre><details><summary>Подробный журнал</summary><textarea readonly>$safe</textarea></details></main></body></html>"""
    }

    /** LAN address only; do not expose it in the downloaded report. */
    private fun lanIp(): InetAddress? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    } catch (_: Exception) { null }

    private val PORTS = listOf(8095, 8096, 8097)
}
