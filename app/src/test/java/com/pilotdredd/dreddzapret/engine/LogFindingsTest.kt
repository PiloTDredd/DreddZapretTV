package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Случаи из логов пользователей за 1–2 января 2027. */
class LogFindingsTest {
    private fun t(kb: Long, s: Long) = StrategySelectionPolicy.Traffic(kb * 1024, s)

    /** Sony: семь вариантов по кругу, быстрее всех качал шестой. */
    @Test fun roundEndsWithFastestVariant() {
        val seen = mapOf("a" to t(2283, 70), "b" to t(302, 104), "c" to t(6311, 69), "d" to t(8193, 54), "e" to t(6987, 76), "f" to t(16500, 42), "g" to t(8382, 110))
        assertEquals("f", StrategySelectionPolicy.bestByTraffic(seen))
    }

    @Test fun littleTrafficProvesNothing() {
        assertNull(StrategySelectionPolicy.bestByTraffic(mapOf("a" to t(998, 300), "b" to t(6, 1))))
        assertNull(StrategySelectionPolicy.bestByTraffic(emptyMap()))
        assertEquals("long", StrategySelectionPolicy.bestByTraffic(mapOf("burst" to t(1100, 1), "long" to t(9000, 60))))
    }

    @Test fun freshRouteIsReusedOnlyInTheSameNetwork() {
        assertTrue(Route.reusable(14_000, sameNetwork = true))
        assertFalse(Route.reusable(14_000, sameNetwork = false))
        assertFalse(Route.reusable(121_000, sameNetwork = true))
    }

    @Test fun defaultIsFirstAndListHasNoRepeats() {
        assertEquals(Strategies.DEFAULT, Strategies.list.first())
        assertEquals(36, Strategies.list.size)
        assertEquals(Strategies.list.size, Strategies.list.distinct().size)
        // Вариант МГТС должен попадать даже в короткий перебор
        assertTrue(Strategies.list.indexOf("-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1") < StrategySelectionPolicy.SHAKY_AUTO_TRIES)
    }
}
