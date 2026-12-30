package net.reticulum.wardrive.ui.settings

import net.reticulum.wardrive.community.MeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionReportTest {
    private val url = "https://map.rns.moscow"

    @Test fun nothingToReportUntilACheckHasFinished() {
        assertNull(ConnectionReportText.of(ConnectionCheck.Idle, url))
        assertNull(ConnectionReportText.of(ConnectionCheck.Checking, url))
    }

    @Test fun successNamesTheUserAndWhatIsLeft() {
        val r = ConnectionReportText.of(ConnectionCheck.Ok(MeInfo("Nickie", 19880, 7, 3, 20000)), url)!!
        assertTrue(r.success)
        assertEquals("Success", r.headline)
        assertTrue(r.lines.contains("Signed in as Nickie"))
        assertTrue(r.lines.contains("Server: $url"))
        assertTrue(r.lines.any { it.contains("19880 entries") && it.contains("7 uploads") })
    }

    @Test fun failureSaysWhy() {
        val r = ConnectionReportText.of(ConnectionCheck.Failed("The server does not accept this token."), url)!!
        assertFalse(r.success)
        assertEquals("Failure", r.headline)
        assertTrue(r.lines.contains("The server does not accept this token."))
    }

    @Test fun anEmptyAddressIsShownAsNotSet() {
        val r = ConnectionReportText.of(ConnectionCheck.Failed("Enter the server address first"), "")!!
        assertTrue(r.lines.contains("Server: (not set)"))
    }
}
