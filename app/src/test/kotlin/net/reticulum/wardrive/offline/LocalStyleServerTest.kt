package net.reticulum.wardrive.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class LocalStyleServerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun servesASavedStyleOnLoopbackAndNothingElse() {
        val dir = tmp.newFolder("styles")
        File(dir, "abc.json").writeText("""{"version":8}""")
        File(tmp.root, "secret.json").writeText("nope")
        val server = LocalStyleServer(dir)
        val base = "http://127.0.0.1:${server.start()}"

        val ok = URL("$base/abc.json").openConnection() as HttpURLConnection
        assertEquals(200, ok.responseCode)
        assertEquals("""{"version":8}""", ok.inputStream.bufferedReader().readText())

        assertEquals(404, (URL("$base/missing.json").openConnection() as HttpURLConnection).responseCode)
        // a path that tries to leave the folder is refused (the client may normalise it; either way it is not served)
        val sneaky = (URL("$base/..%2Fsecret.json").openConnection() as HttpURLConnection)
        assertEquals(404, sneaky.responseCode)
        assertEquals(404, (URL("$base/").openConnection() as HttpURLConnection).responseCode)
    }

    @Test
    fun onlyPlainJsonNamesAreServable() {
        assertTrue(LocalStyleServer.isServable("a1b2.json"))
        assertFalse(LocalStyleServer.isServable(""))
        assertFalse(LocalStyleServer.isServable("../x.json"))
        assertFalse(LocalStyleServer.isServable("a/b.json"))
        assertFalse(LocalStyleServer.isServable("a.txt"))
        assertFalse(LocalStyleServer.isServable("..json"))
    }
}
