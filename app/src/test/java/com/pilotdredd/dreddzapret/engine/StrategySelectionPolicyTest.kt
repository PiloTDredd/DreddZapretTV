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

    @Test
    fun localCacheFailureAllowsOnlyFewExtraTries() {
        val r = Tester.Result(ok = 8, total = 9, failed = listOf("rr1---sn-x.googlevideo.com"), videoOk = 4, localOk = false)
        assertFalse(StrategySelectionPolicy.stopSearch(r, extraTries = 0))
        assertTrue(StrategySelectionPolicy.stopSearch(r, extraTries = StrategySelectionPolicy.LOCAL_CACHE_TRIES))
        assertTrue(StrategySelectionPolicy.stopSearch(r.copy(localOk = true), extraTries = 0))
        assertTrue(StrategySelectionPolicy.stopSearch(r.copy(localOk = null), extraTries = 0))
        assertFalse(StrategySelectionPolicy.stopSearch(r.copy(failed = Tester.UI_HOSTS), extraTries = 9))
    }

    @Test
    fun noVideoButtonGoesRoundTheListWithoutRejected() {
        val all = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "d", "a"), StrategySelectionPolicy.nextCandidates(all, "b", setOf("b")))
        assertEquals(listOf("d", "a"), StrategySelectionPolicy.nextCandidates(all, "c", setOf("b", "c")))
        assertEquals(all, StrategySelectionPolicy.nextCandidates(all, "старый вариант", emptySet()))
        assertEquals(emptyList<String>(), StrategySelectionPolicy.nextCandidates(all, "a", all.toSet()))
    }

    @Test
    fun closedAddressesStopSearchOnlyAfterWaiting() {
        assertFalse(StrategySelectionPolicy.addressesClosed(blockedInRow = 3, waits = 0))
        assertFalse(StrategySelectionPolicy.addressesClosed(blockedInRow = 2, waits = Tester.MAX_WAITS))
        assertTrue(StrategySelectionPolicy.addressesClosed(blockedInRow = 3, waits = Tester.MAX_WAITS))
    }
}
