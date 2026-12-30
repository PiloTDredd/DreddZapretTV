package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ByeDpiHostsTest {
    @Test
    fun everythingYouTubeNeedsIsCovered() {
        (Tester.UI_HOSTS + "redirector.googlevideo.com" + "rr1---sn-gvnuxaxjvh-c356.googlevideo.com" + "lh3.googleusercontent.com")
            .forEach { assertTrue(it, ByeDpi.covers(it)) }
    }

    @Test
    fun foreignSitesGoDirectly() {
        listOf("github.com", "raw.githubusercontent.com", "sponsor.ajay.app", "translate.yandex.net", "notyoutube.com")
            .forEach { assertFalse(it, ByeDpi.covers(it)) }
    }
}
