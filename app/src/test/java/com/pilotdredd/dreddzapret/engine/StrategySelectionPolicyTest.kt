package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategySelectionPolicyTest {
    @Test
    fun localCacheFailureDoesNotContinueSearchAfterUsableProbe() {
        val result = Tester.Result(
            ok = 8,
            total = 9,
            failed = listOf("rr1---sn-u15hn5-5t.googlevideo.com"),
            videoOk = 4,
            localOk = false,
        )

        assertFalse(result.allOk)
        assertTrue(StrategySelectionPolicy.enoughForSearch(result))
        assertFalse(StrategySelectionPolicy.enoughForSearch(result.copy(failed = listOf("www.youtube.com"))))
        assertFalse(StrategySelectionPolicy.enoughForSearch(result.copy(failed = listOf("i.ytimg.com"))))
    }

    @Test
    fun failedCandidateDoesNotReplaceLastSavedStrategy() {
        val failed = Tester.Result(
            ok = 7,
            total = 8,
            failed = listOf("www.youtube.com"),
            videoOk = 4,
        )

        assertEquals("known-strategy", StrategySelectionPolicy.persistedStrategy("known-strategy", "failed-candidate", failed))
    }

    @Test
    fun usableCandidateCanBePersisted() {
        val usable = Tester.Result(
            ok = 7,
            total = 8,
            failed = listOf("i.ytimg.com"),
            videoOk = 4,
        )

        assertEquals("usable-candidate", StrategySelectionPolicy.persistedStrategy("known-strategy", "usable-candidate", usable))
    }

    @Test
    fun completedFailedSearchSkipsDuplicateAutomaticScan() {
        val failed = Tester.Result(ok = 0, total = 8, failed = Tester.UI_HOSTS, videoOk = 0)
        assertTrue(StrategySelectionPolicy.skipImmediateRetry(searchCompleted = true, result = failed))
        assertTrue(StrategySelectionPolicy.skipImmediateRetry(searchCompleted = true, result = null))
        assertFalse(StrategySelectionPolicy.skipImmediateRetry(searchCompleted = false, result = failed))
        assertFalse(StrategySelectionPolicy.skipImmediateRetry(searchCompleted = true, result = failed.copy(failed = listOf("i.ytimg.com"), videoOk = 4)))
    }
}
