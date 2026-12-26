package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.*
import org.junit.Test

class ProbeDiagnosticsTest {
    private val healthy = Tester.Result(ok = 9, total = 9, failed = emptyList(), videoOk = 4, localOk = true)

    @Test fun localFailureWarnsWithoutRepeatingSuccessfulSearch() {
        val partial = healthy.copy(ok = 8, failed = listOf("local.googlevideo.com"), localOk = false)
        assertTrue(StrategySelectionPolicy.enoughForSearch(partial))
        assertEquals(ProbeDiagnostics.LOCAL_CACHE_FAILURE, ProbeDiagnostics.warning(partial))
        assertEquals(ProbeDiagnostics.LOCAL_CACHE_FAILURE, ProbeDiagnostics.warning(partial.copy(failed = listOf("i.ytimg.com"))))
    }

    @Test fun healthyAndUndiscoveredLocalCacheDoNotWarn() {
        assertEquals("", ProbeDiagnostics.warning(healthy))
        assertEquals("", ProbeDiagnostics.warning(healthy.copy(localOk = null)))
    }

    @Test fun coreOrVideoFailureIsNotReportedAsSuccessfulCoreChecks() {
        assertEquals("", ProbeDiagnostics.warning(healthy.copy(failed = listOf("www.youtube.com"), localOk = false)))
        assertEquals("", ProbeDiagnostics.warning(healthy.copy(videoOk = 0, localOk = false)))
    }

    @Test fun connectionFailureKeepsRetryHeuristicButDoesNotAssignBlame() {
        val failure = healthy.copy(ok = 0, failed = Tester.UI_HOSTS, videoOk = 0, attempts = 24, connFails = 20, localOk = false)
        assertTrue(failure.ipBlocked)
        assertEquals(ProbeDiagnostics.CONNECTION_FAILURE, ProbeDiagnostics.warning(failure))
        assertTrue(ProbeDiagnostics.connectionFailureLog(failure).contains("20 из 24"))
        assertTrue(ProbeDiagnostics.connectionFailureLog(failure).contains("причина не установлена"))
        listOf(ProbeDiagnostics.warning(failure), ProbeDiagnostics.connectionFailureLog(failure), ProbeDiagnostics.retryMessage(30)).forEach {
            assertFalse(it.lowercase().contains("провайдер"))
        }
        assertTrue(ProbeDiagnostics.retryMessage(30).contains("30 с"))
        assertFalse(failure.copy(connFails = 11).ipBlocked)
        assertFalse(failure.copy(attempts = 0, connFails = 0).ipBlocked)
        assertFalse(failure.copy(ok = 1).ipBlocked)
    }
}
