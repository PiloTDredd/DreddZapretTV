package com.pilotdredd.dreddzapret.update

import org.junit.Assert.*
import org.junit.Test

class UpdaterTest {
    @Test fun v22IsOfferedToStableAndSberTestButNotToItselfOrNewer() {
        assertTrue(Updater.isNewer("v2.2", "2.1.1"))
        assertTrue(Updater.isNewer("v2.2", "2.1.1-sberbox-test1"))
        assertFalse(Updater.isNewer("v2.2", "2.2"))
        assertFalse(Updater.isNewer("v2.2", "2.3"))
        assertFalse(Updater.isNewer("v2.1.1", "2.2"))
    }

    @Test fun v23IsOfferedToPreviousReleases() {
        assertTrue(Updater.isNewer("v2.3", "2.2"))
        assertTrue(Updater.isNewer("v2.3", "0.1.5"))
        assertFalse(Updater.isNewer("v2.3", "2.3"))
    }

    @Test fun v24IsOfferedToPreviousReleases() {
        assertTrue(Updater.isNewer("v2.4", "2.3"))
        assertTrue(Updater.isNewer("v2.4", "2.1.1"))
        assertFalse(Updater.isNewer("v2.4", "2.4"))
    }

    @Test fun v241IsOfferedToV24ButNotToItselfOrNewer() {
        assertTrue(Updater.isNewer("v2.4.1", "2.4"))
        assertFalse(Updater.isNewer("v2.4.1", "2.4.1"))
        assertFalse(Updater.isNewer("v2.4.1", "2.5"))
        assertFalse(Updater.isNewer("v2.4", "2.4.1"))
    }

    @Test fun v242IsOfferedToV241() {
        assertTrue(Updater.isNewer("v2.4.2", "2.4.1"))
        assertFalse(Updater.isNewer("v2.4.2", "2.4.2"))
    }

    @Test fun publishedApkNameAndRepositoryMatchExistingUpdater() {
        assertEquals("DreddZapretTV.apk", Updater.ASSET)
        assertEquals("PiloTDredd/DreddZapretTV", Updater.REPO)
    }

    @Test fun updateKeepsWhatsNewVisibleOnceForExistingInstalls() {
        assertTrue(WhatsNewPolicy.shouldShow("2.1.1", "2.2", hasPreviousInstall = true))
        assertFalse(WhatsNewPolicy.shouldShow("2.2", "2.2", hasPreviousInstall = true))
    }
}
