package com.pilotdredd.dreddzapret.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewPolicyTest {
    @Test fun cleanInstallDoesNotClaimItWasUpdated() {
        assertFalse(WhatsNewPolicy.shouldShow(null, "2.1", hasPreviousInstall = false))
    }

    @Test fun updateFromAnOlderInstallShowsNotes() {
        assertTrue(WhatsNewPolicy.shouldShow(null, "2.1", hasPreviousInstall = true))
    }

    @Test fun eachVersionIsShownOnlyUntilAcknowledged() {
        assertTrue(WhatsNewPolicy.shouldShow("2.0.1", "2.1", hasPreviousInstall = true))
        assertFalse(WhatsNewPolicy.shouldShow("2.1", "2.1", hasPreviousInstall = true))
    }
}
