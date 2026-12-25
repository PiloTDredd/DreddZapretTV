package com.pilotdredd.dreddzapret.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkProfilesTest {
    @Test fun profilesExistOnlyForSupportedPhysicalTransportClasses() {
        assertEquals("profile_wifi", NetworkProfiles.profileKey("wifi"))
        assertEquals("profile_cellular", NetworkProfiles.profileKey("cellular"))
        assertEquals("profile_ethernet", NetworkProfiles.profileKey("ethernet"))
        assertNull(NetworkProfiles.profileKey("other"))
        assertNull(NetworkProfiles.profileKey("vpn"))
    }
}
