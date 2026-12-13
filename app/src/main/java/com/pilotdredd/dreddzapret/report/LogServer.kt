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

/**
 * Отдаёт лог на телефон по домашней Wi-Fi: на ТВ показываем QR с адресом, телефон открывает
 * страницу и копирует лог или скачивает файлом. Работает, только пока открыто окно «Отправить лог»,
 * и только внутри домашней сети. Никуда в интернет лог не уходит.
 */
object LogServer {
    @Volatile private var server: ServerSocket? = null

    /** Полный отчёт: устройство, версия, настройка и весь лог. */
    fun report(strategy: String, status: String): String = buildString {
        appendLine("DreddZapret TV ${BuildConfig.VERSION_NAME}")
        appendLine("Устройство: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("Статус: $status · Настройка: $strategy")
        AppState.problem.value.takeIf { it.isNotEmpty() }?.let { appendLine("Проблема: $it") }
        // Сколько прошло через туннель: 0 — YouTube вообще не идёт через обход
        runCatching { com.pilotdredd.dreddzapret.vpn.TunnelNative.TProxyGetStats() }.getOrNull()?.let {
            if (it.size >= 4) appendLine("Трафик YouTube через обход: отправлено ${it[1] / 1024} КБ, получено ${it[3] / 1024} КБ")
        }
        appendLine("Время: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
        appendLine()
        AppLog.snapshot().forEach { appendLine(it) }
    }

    /** Запускает сервер и возвращает адрес для QR, или null, если нет локальной сети. */
    @Synchronized
    fun start(report: () -> String): String? {
        stop()
        val ip = lanIp() ?: return null
        val ss = PORTS.firstNotNullOfOrNull { p -> runCatching { ServerSocket(p) }.getOrNull() }
            ?: runCatching { ServerSocket(0) }.getOrNull() ?: return null
        server = ss
        Thread({
            while (!ss.isClosed) {
                val c = try { ss.accept() } catch (_: SocketException) { break } catch (_: Exception) { continue }
                Thread({ serve(c, report) }, "log-http-client").apply { isDaemon = true }.start()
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

    private fun serve(c: Socket, report: () -> String) = c.use { s ->
        s.soTimeout = 10_000
        val path = try {
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val first = r.readLine().orEmpty()
            while (!r.readLine().isNullOrEmpty()) { /* заголовки не нужны */ }
            first.split(" ").getOrNull(1).orEmpty()
        } catch (_: Exception) { return@use }
        var code = "200 OK"
        var extra = ""
        val type = "text/${if (path == "/" || path.startsWith("/?")) "html" else "plain"}; charset=utf-8"
        val body = when {
            path.startsWith("/dreddzapret-log.txt") -> {
                extra = "Content-Disposition: attachment; filename=\"dreddzapret-log.txt\"\r\n"
                report()
            }
            path == "/" || path.startsWith("/?") -> page(report())
            else -> { code = "404 Not Found"; "Not found" }
        }.toByteArray(Charsets.UTF_8)
        try {
            val out = s.getOutputStream()
            out.write(
                ("HTTP/1.1 $code\r\nContent-Type: $type\r\n${extra}Content-Length: ${body.size}\r\n" +
                    "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
            )
            out.write(body)
            out.flush()
        } catch (_: Exception) {}
    }

    private fun page(text: String): String {
        val esc = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!DOCTYPE html><html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Лог DreddZapret TV</title>
<style>body{margin:0;font:15px system-ui,sans-serif;background:#0f1730;color:#e8ecf5}
header{position:sticky;top:0;background:#0f1730;padding:12px;display:flex;gap:8px;flex-wrap:wrap;border-bottom:1px solid #2a3560}
a,button{font:inherit;padding:10px 14px;border-radius:10px;border:0;background:#ff7a1a;color:#fff;text-decoration:none}
p{margin:6px 0 0;width:100%;font-size:13px;color:#aab4d4}
textarea{box-sizing:border-box;width:100%;height:calc(100vh - 120px);background:#0b1124;color:#e8ecf5;border:0;padding:10px;font:12px ui-monospace,monospace}</style>
</head><body><header><button id="c">Скопировать лог</button><a href="/dreddzapret-log.txt" download>Скачать файлом</a>
<p id="m">Скопируй или скачай и пришли нам в issue на GitHub или в личку.</p></header>
<textarea id="t" readonly>$esc</textarea>
<script>document.getElementById('c').onclick=function(){var t=document.getElementById('t');t.focus();t.select();t.setSelectionRange(0,t.value.length);
var ok=false;try{ok=document.execCommand('copy')}catch(e){}
document.getElementById('m').textContent=ok?'Скопировано ✅ Теперь вставь в сообщение.':'Не получилось скопировать само: выдели текст вручную или скачай файлом.'};</script>
</body></html>"""
    }

    /** Адрес приставки в домашней сети (Wi-Fi или кабель), не VPN. */
    private fun lanIp(): InetAddress? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    } catch (_: Exception) { null }

    private val PORTS = listOf(8095, 8096, 8097)
}
