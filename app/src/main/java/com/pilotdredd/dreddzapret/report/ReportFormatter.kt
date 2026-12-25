package com.pilotdredd.dreddzapret.report

/** Redacts local network details and removes the temporary download URL from shared diagnostics. */
internal object ReportFormatter {
    private val privateIpv4 = Regex("\\b(?:10\\.(?:\\d{1,3}\\.){2}\\d{1,3}|192\\.168\\.(?:\\d{1,3}\\.)\\d{1,3}|172\\.(?:1[6-9]|2\\d|3[01])\\.(?:\\d{1,3}\\.)\\d{1,3})\\b")
    private val strictDns = Regex("строгий: [^,;\\n]+", RegexOption.IGNORE_CASE)

    fun sanitize(lines: List<String>): List<String> = lines
        .filterNot { it.contains("report: лог доступен в домашней сети") }
        .map { it.replace(strictDns, "строгий режим включён").replace(privateIpv4, "[локальный адрес]") }

    fun full(summary: String, lines: List<String>): String = buildString {
        appendLine(summary.trimEnd())
        appendLine()
        appendLine("Подробный журнал")
        sanitize(lines).forEach(::appendLine)
    }
}
