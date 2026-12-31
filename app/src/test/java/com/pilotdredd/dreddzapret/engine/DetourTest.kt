package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DetourTest {
    @Test fun liveAddressIsNeverSentToItselfAndClosedAreNotRepeated() {
        val d = ByeDpi.Detour("142.251.157.119", listOf("142.251.157.4", "142.251.157.119", "172.217.115.4", "142.251.157.4"))
        assertEquals("142.251.157.119=142.251.157.4,172.217.115.4", d.arg())
    }
}
