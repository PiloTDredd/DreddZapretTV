package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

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

    /** Яндекс ТВ: вариант без аватарок, но с видео, проигрывал варианту с аватарками и молчащим видеосервером. */
    @Test
    fun workingVideoServerBeatsAvatars() {
        val noAvatars = Tester.Result(ok = 8, total = 9, failed = listOf("yt3.ggpht.com"), videoOk = 4, localOk = true)
        val noVideoServer = Tester.Result(ok = 8, total = 9, failed = listOf("rr1---sn-q0cedn7s.googlevideo.com"), videoOk = 4, localOk = false)
        assertTrue(noAvatars.score > noVideoServer.score)
    }

    /** Xiaomi: 185.221.46.44 не принимал TCP ни с одним вариантом. */
    @Test
    fun closedVideoServerIsNotBlamedOnStrategy() {
        val node = "rr1---sn-nx5pm-3ggl.googlevideo.com"
        val r = Tester.Result(ok = 8, total = 9, failed = listOf(node), videoOk = 4, localOk = false, unreachable = listOf(node))
        assertTrue(r.localUnreachable)
        assertFalse(r.copy(unreachable = emptyList()).localUnreachable)
        assertFalse(r.copy(localOk = null).localUnreachable)
    }

    @Test
    fun tinyTrafficMeansAppGoesPastTunnel() {
        assertTrue(StrategySelectionPolicy.appBypassesTunnel(12 * 1024, 240))
        assertFalse(StrategySelectionPolicy.appBypassesTunnel(12 * 1024, 30))
        assertFalse(StrategySelectionPolicy.appBypassesTunnel(394 * 1024, 60))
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

    /** Билайн, Тула: видео 4/4, а адреса www.youtube.com не принимают TCP. */
    private val beeline = Tester.Result(
        ok = 7, total = 8, failed = listOf("www.youtube.com"), videoOk = 4, unreachable = listOf("www.youtube.com"),
    )

    @Test
    fun deadAddressesDoNotDiscardWorkingStrategy() {
        assertFalse(beeline.usable)
        assertTrue(beeline.addressLimited)
        assertTrue(StrategySelectionPolicy.stopSearch(beeline))
        assertEquals("new", StrategySelectionPolicy.persistedStrategy("old", "new", beeline))
        assertEquals(ProbeDiagnostics.ADDRESS_FAILURE, ProbeDiagnostics.warning(beeline))
    }

    @Test
    fun filteredHostOrDeadVideoIsNotBlamedOnAddresses() {
        assertFalse(beeline.copy(unreachable = emptyList()).addressLimited)
        assertFalse(beeline.copy(videoOk = 0).addressLimited)
        assertFalse(beeline.copy(failed = listOf("www.youtube.com", "i.ytimg.com")).addressLimited)
        val core = listOf("www.youtube.com", "youtubei.googleapis.com")
        assertFalse(beeline.copy(failed = core, unreachable = core).addressLimited)
    }

    @Test
    fun quickRejectOnlyWhenStrategyIsToBlame() {
        assertTrue(Tester.rejectQuickly(answered = 0, connFails = 0))
        assertFalse(Tester.rejectQuickly(answered = 1, connFails = 0))
        assertFalse(Tester.rejectQuickly(answered = 0, connFails = 1))
    }

    /** Google W2 и Р-лайн: видео 4/4, а к сайту и API нет TCP-соединения. */
    @Test
    fun deadCoreAddressesAreNotBlamedOnStrategy() {
        val core = listOf("www.youtube.com", "youtubei.googleapis.com")
        val r = Tester.Result(ok = 6, total = 8, failed = core, videoOk = 4, unreachable = core)
        assertTrue(r.addressesToBlame)
        assertEquals(ProbeDiagnostics.ADDRESSES_BUSY, ProbeDiagnostics.warning(r))
        assertFalse(StrategySelectionPolicy.worthKeeping(r))
        // Соединение было, а ответа нет — это фильтр, вариант искать нужно
        assertFalse(r.copy(unreachable = core.take(1)).addressesToBlame)
        assertFalse(r.copy(videoOk = 0).addressesToBlame)
        assertFalse(r.copy(failed = listOf("i.ytimg.com")).addressesToBlame)
    }

    @Test
    fun strategyListHasNoDuplicatesAndStartsWithDefault() {
        assertEquals(36, Strategies.list.distinct().size)
        assertEquals(36, Strategies.list.size)
        assertEquals(Strategies.DEFAULT, Strategies.list.first())
    }

    @Test
    fun answeringAddressesGoFirst() {
        val ips = (150..157).map { InetAddress.getByName("142.251.$it.4") }
        assertEquals(ips, Tester.addressOrder(ips, emptySet()))
        assertEquals(ips[3], Tester.addressOrder(ips, ips.take(3).toSet()).first())
        assertEquals(8, Tester.addressOrder(ips, ips.take(3).toSet()).size)
        assertEquals(ips.take(3), Tester.addressOrder(ips, ips.toSet()))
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
