package com.pilotdredd.dreddzapret.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStartPolicyTest {
    @Test fun bootStartsOnlyAfterExplicitOptInAndVpnAuthorization() {
        assertFalse(AutoStartPolicy.shouldStart(false, true, true))
        assertFalse(AutoStartPolicy.shouldStart(true, false, true))
        assertFalse(AutoStartPolicy.shouldStart(true, true, false))
        assertTrue(AutoStartPolicy.shouldStart(true, true, true))
    }
}
