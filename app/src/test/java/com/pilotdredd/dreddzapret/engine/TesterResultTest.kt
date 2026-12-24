package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TesterResultTest {
    @Test
    fun localCacheFailureDoesNotRejectWorkingYouTube() {
        val result = Tester.Result(
            ok = 8,
            total = 9,
            failed = listOf("rr1---sn-u15hn5-5t.googlevideo.com"),
            videoOk = 4,
            localOk = false,
        )

        assertTrue(result.usable)
    }

    @Test
    fun missingCoreEndpointStillRejectsStrategy() {
        val result = Tester.Result(
            ok = 8,
            total = 9,
            failed = listOf("www.youtube.com"),
            videoOk = 4,
            localOk = true,
        )

        assertFalse(result.usable)
    }

    @Test
    fun missingVideoEndpointStillRejectsStrategy() {
        val result = Tester.Result(
            ok = 8,
            total = 9,
            failed = listOf("rr1---sn-u15hn5-5t.googlevideo.com"),
            videoOk = 0,
            localOk = false,
        )

        assertFalse(result.usable)
    }
}
