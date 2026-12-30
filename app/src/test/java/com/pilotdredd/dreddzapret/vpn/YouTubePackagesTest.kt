package com.pilotdredd.dreddzapret.vpn

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class YouTubePackagesTest {
    @Test fun existingAndSberBoxClientsRemainExplicitTargets() {
        val expected = listOf(
            "com.google.android.youtube", "com.google.android.youtube.tv",
            "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta",
            "com.liskovsoft.smarttubetv", "org.smarttube.stable", "org.smarttube.beta",
            "app.smarttube", "app.smarttube.fdroid",
            "ru.sberdevices.startube", "io.gh.reisxd.tizentube.cobalt", "lite.tube",
            "org.cygnusx1.electriceel.stable",
        )
        expected.forEach { assertTrue(it, it in DzVpnService.YOUTUBE_APPS) }
        assertEquals(21, DzVpnService.YOUTUBE_APPS.distinct().size)
        assertFalse("Browser must not enter release VPN", "com.android.chrome" in DzVpnService.YOUTUBE_APPS)
    }

    @Test fun everyExplicitTargetIsVisibleWithoutQueryAllPackages() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val manifest = factory.newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val android = "http://schemas.android.com/apk/res/android"
        val packages = manifest.getElementsByTagName("queries").item(0).childNodes
        val visible = (0 until packages.length).mapNotNull { index ->
            packages.item(index).takeIf { it.nodeName == "package" }
                ?.attributes?.getNamedItemNS(android, "name")?.nodeValue
        }
        DzVpnService.YOUTUBE_APPS.forEach { assertTrue(it, it in visible) }
        val permissions = manifest.getElementsByTagName("uses-permission")
        assertFalse((0 until permissions.length).any {
            permissions.item(it).attributes.getNamedItemNS(android, "name").nodeValue ==
                "android.permission.QUERY_ALL_PACKAGES"
        })
    }
}
