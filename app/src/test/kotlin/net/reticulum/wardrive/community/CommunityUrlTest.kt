package net.reticulum.wardrive.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityUrlTest {
    @Test fun acceptsHttpsHostsAndTidiesThem() {
        assertEquals("https://map.rns.moscow", CommunityUrl.normalize("https://map.rns.moscow"))
        assertEquals("https://map.rns.moscow", CommunityUrl.normalize("  HTTPS://Map.RNS.moscow/  "))
        assertEquals("https://map.rns.moscow", CommunityUrl.normalize("https://map.rns.moscow:443"))
        assertEquals("https://map.rns.moscow:8443", CommunityUrl.normalize("https://map.rns.moscow:8443/"))
    }

    @Test fun refusesAnythingThatCouldLeakTheToken() {
        for (bad in listOf(
            "", "map.rns.moscow", "http://map.rns.moscow", "ftp://map.rns.moscow", "https://", "https:///x",
            "https://user:pw@map.rns.moscow", "https://map.rns.moscow/path", "https://map.rns.moscow?x=1",
            "https://map.rns.moscow#frag", "https://map.rns.moscow\nHost: evil", "https://map rns.moscow",
        )) assertNull("should refuse: $bad", CommunityUrl.normalize(bad))
    }

    @Test fun tokenShape() {
        assertTrue(CommunityToken.isWellFormed("wd_AbC-123_xyzXYZ0123456789"))
        assertFalse(CommunityToken.isWellFormed(""))
        assertFalse(CommunityToken.isWellFormed("short"))
        assertFalse(CommunityToken.isWellFormed("has space inside 12345"))
        assertFalse(CommunityToken.isWellFormed("line\r\nbreak-12345678"))
        assertFalse(CommunityToken.isWellFormed("x".repeat(201)))
        assertFalse(CommunityToken.isWellFormed("tökén-with-non-ascii"))
    }

    @Test fun shareNeedsBothAndTheTokenStaysOutOfToString() {
        assertFalse(CommunitySettings(serverUrl = "https://map.rns.moscow").canShare)
        assertFalse(CommunitySettings(token = "wd_AbC-123_xyzXYZ0123456789").canShare)
        assertFalse(CommunitySettings(serverUrl = "http://map.rns.moscow", token = "wd_AbC-123_xyzXYZ0123456789").canShare)
        val ok = CommunitySettings(serverUrl = "https://map.rns.moscow", token = "wd_AbC-123_xyzXYZ0123456789")
        assertTrue(ok.canShare)
        assertFalse(ok.toString().contains("wd_AbC"))
    }
}
