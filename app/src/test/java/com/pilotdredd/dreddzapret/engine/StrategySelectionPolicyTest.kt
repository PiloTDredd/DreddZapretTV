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

    private val full = Tester.Result(ok = 9, total = 9, failed = emptyList(), videoOk = 4, localOk = true)
    private val silentCache = full.copy(ok = 8, failed = listOf("rr1---sn-x.googlevideo.com"), localOk = false)
    private val quick = Tester.Result(ok = 0, total = 8, failed = Tester.UI_HOSTS, videoOk = 0, quickRejected = true)

    @Test
    fun silentCacheOrTls12KeepsSearching() {
        assertTrue(StrategySelectionPolicy.stopSearch(full))
        assertTrue(StrategySelectionPolicy.stopSearch(full.copy(localOk = null)))
        assertTrue(StrategySelectionPolicy.stopSearch(full.copy(tls12Ok = true)))
        assertFalse(StrategySelectionPolicy.stopSearch(silentCache))
        assertFalse(StrategySelectionPolicy.stopSearch(full.copy(tls12Ok = false)))
        assertFalse(StrategySelectionPolicy.stopSearch(quick))
    }

    @Test
    fun tls12FailureStillLeavesStrategyUsable() {
        val r = full.copy(tls12Ok = false)
        assertTrue(StrategySelectionPolicy.enoughForSearch(r))
        assertTrue(StrategySelectionPolicy.worthKeeping(r))
        assertTrue(full.copy(tls12Ok = true).score > r.score)
    }

    /** Дюна, 2.4: подходящий вариант, пять отброшенных сразу, ещё один похуже и только потом 9/9. */
    @Test
    fun quickRejectsDoNotUseUpFullTries() {
        val tries = StrategySelectionPolicy.ExtraTries()
        assertFalse(tries.spend(silentCache))
        repeat(6) { assertFalse(tries.spend(quick)) }
        assertFalse(tries.spend(silentCache))
    }

    @Test
    fun extraTriesAreLimited() {
        val a = StrategySelectionPolicy.ExtraTries()
        repeat(StrategySelectionPolicy.LOCAL_CACHE_TRIES) { assertFalse(a.spend(silentCache)) }
        assertTrue(a.spend(silentCache))
        val b = StrategySelectionPolicy.ExtraTries()
        repeat(StrategySelectionPolicy.QUICK_REJECT_TRIES - 1) { assertFalse(b.spend(quick)) }
        assertTrue(b.spend(quick))
    }

    @Test
    fun goodVariantIsNotReplacedByWorse() {
        assertTrue(StrategySelectionPolicy.worseThanCurrent(full, silentCache))
        assertFalse(StrategySelectionPolicy.worseThanCurrent(full, full))
        assertFalse(StrategySelectionPolicy.worseThanCurrent(silentCache, silentCache))
    }

    /** Киселёвск, 2.4: утром 9/9, вечером видеосервер замолчал — замену искать нужно. */
    @Test
    fun onlyIncompleteVariantIsMarkedAsSearched() {
        assertFalse(StrategySelectionPolicy.needsSearchMark(full))
        assertTrue(StrategySelectionPolicy.needsSearchMark(silentCache))
        assertFalse(StrategySelectionPolicy.needsSearchMark(quick))
    }

    @Test
    fun repeatedPickTriesOtherVariantsFirst() {
        val all = listOf("a", "b", "c")
        assertEquals(all, StrategySelectionPolicy.pickOrder(all, emptySet()))
        assertEquals(listOf("a", "c", "b"), StrategySelectionPolicy.pickOrder(all, setOf("b")))
        assertEquals(all, StrategySelectionPolicy.pickOrder(all, all.toSet()))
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
