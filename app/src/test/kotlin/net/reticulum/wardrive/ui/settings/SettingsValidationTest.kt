package net.reticulum.wardrive.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsValidationTest {
    private val hash = "0123456789abcdef0123456789ABCDEF"

    @Test fun portRange() {
        assertEquals(Checked.Ok(37428), SettingsValidation.port(" 37428 "))
        assertTrue(SettingsValidation.port("0") is Checked.Bad)
        assertTrue(SettingsValidation.port("65536") is Checked.Bad)
        assertTrue(SettingsValidation.port("").let { it is Checked.Bad })
        assertTrue(SettingsValidation.port("12a") is Checked.Bad)
    }

    @Test fun intervalsHaveLimits() {
        assertTrue(SettingsValidation.beaconInterval("9") is Checked.Bad)
        assertEquals(Checked.Ok(10), SettingsValidation.beaconInterval("10"))
        assertTrue(SettingsValidation.probeInterval("1") is Checked.Bad)
        assertTrue(SettingsValidation.pingTimeout("0") is Checked.Bad)
    }

    @Test fun smartDistanceIsOneToAThousandMeters() {
        assertEquals(Checked.Ok(1), SettingsValidation.smartDistance("1"))
        assertEquals(Checked.Ok(1_000), SettingsValidation.smartDistance("1000"))
        assertTrue(SettingsValidation.smartDistance("0") is Checked.Bad)
        assertTrue(SettingsValidation.smartDistance("1001") is Checked.Bad)
    }

    @Test fun hashesAreChecked() {
        assertEquals(Checked.Ok(listOf(hash.lowercase())), SettingsValidation.botHashes("\n $hash \n\n"))
        assertEquals(Checked.Ok(emptyList<String>()), SettingsValidation.botHashes("  \n"))
        val short = SettingsValidation.botHashes("$hash\nabc") as Checked.Bad
        assertTrue(short.message.startsWith("Line 2"))
        assertTrue(SettingsValidation.botHashes("z".repeat(32)) is Checked.Bad)
    }

    @Test fun duplicateHashesCollapse() {
        assertEquals(Checked.Ok(listOf(hash.lowercase())), SettingsValidation.botHashes("$hash\n${hash.lowercase()}"))
    }

    @Test fun rpcKey() {
        assertEquals(Checked.Ok(""), SettingsValidation.rpcKey(""))
        assertEquals(Checked.Ok("abcd12"), SettingsValidation.rpcKey("abcd12"))
        assertTrue(SettingsValidation.rpcKey("abc") is Checked.Bad)
        assertTrue(SettingsValidation.rpcKey("xyz1") is Checked.Bad)
    }

    @Test fun urls() {
        assertEquals(Checked.Ok(""), SettingsValidation.httpUrl("  ", allowBlank = true))
        assertTrue(SettingsValidation.httpUrl("", allowBlank = false) is Checked.Bad)
        assertEquals(Checked.Ok("http://10.0.0.5:5000"), SettingsValidation.httpUrl("http://10.0.0.5:5000/", true))
        assertEquals(Checked.Ok("https://tiles.openfreemap.org/styles/liberty"), SettingsValidation.httpUrl("https://tiles.openfreemap.org/styles/liberty", false))
        assertTrue(SettingsValidation.httpUrl("ftp://x.org", true) is Checked.Bad)
        assertTrue(SettingsValidation.httpUrl("host:5000", true) is Checked.Bad)
        assertTrue(SettingsValidation.httpUrl("http://", true) is Checked.Bad)
        assertTrue(SettingsValidation.httpUrl("http://a b.org", true) is Checked.Bad)
    }
}
