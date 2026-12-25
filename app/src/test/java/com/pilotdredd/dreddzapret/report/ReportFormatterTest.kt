package com.pilotdredd.dreddzapret.report

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportFormatterTest {
    @Test fun sanitizationKeepsUsefulDiagnosticsAndHidesLocalNetworkDetails() {
        val result = ReportFormatter.sanitize(listOf(
            "dns: 192.168.1.1: ок",
            "dns: 8.8.8.8: отказ",
            "сеть: wlan0, Частный DNS: строгий: private.example",
            "report: лог доступен в домашней сети: http://192.168.1.20:8095/",
        )).joinToString("\n")
        assertTrue(result.contains("8.8.8.8"))
        assertTrue(result.contains("[локальный адрес]"))
        assertTrue(result.contains("строгий режим включён"))
        assertFalse(result.contains("private.example"))
        assertFalse(result.contains("192.168.1.20"))
        assertFalse(result.contains("8095"))
    }
}
