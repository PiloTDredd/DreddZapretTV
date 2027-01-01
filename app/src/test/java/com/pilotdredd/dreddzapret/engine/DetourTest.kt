package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DetourTest {
    @Test fun liveAddressIsNeverSentToItselfAndClosedAreNotRepeated() {
        val d = ByeDpi.Detour(listOf("142.251.157.119"), listOf("142.251.157.4", "142.251.157.119", "172.217.115.4", "142.251.157.4"))
        assertEquals("142.251.157.119=142.251.157.4,172.217.115.4=", d.arg())
    }

    @Test fun standbyKeepsAddressesOpenUntilOneFails() {
        val d = ByeDpi.Detour(listOf("1.1.1.1", "2.2.2.2"), emptyList(), listOf("3.3.3.3", "4.4.4.4"))
        assertEquals("1.1.1.1,2.2.2.2==3.3.3.3,4.4.4.4", d.arg())
        val learned = d.learned("3.3.3.3", "2.2.2.2")
        assertEquals("2.2.2.2,1.1.1.1=3.3.3.3=4.4.4.4", learned.arg())
        assertEquals(learned, learned.learned("3.3.3.3", "2.2.2.2"))
        assertEquals(d, d.learned("3.3.3.3", "9.9.9.9"))
    }
}
