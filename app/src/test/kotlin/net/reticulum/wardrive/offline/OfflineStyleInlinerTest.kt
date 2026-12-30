package net.reticulum.wardrive.offline

import net.reticulum.wardrive.util.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineStyleInlinerTest {
    @Suppress("UNCHECKED_CAST")
    private fun style(json: String) = MiniJson.parse(json) as Map<String, Any?>

    private val tileJson = """{"tiles":["https://tiles.example/planet/20261001/{z}/{x}/{y}.pbf"],"minzoom":0,"maxzoom":14,"attribution":"OSM","name":"ignored"}"""

    @Test
    fun aTileJsonSourceBecomesInline() {
        val s = style("""{"version":8,"sources":{"openmaptiles":{"type":"vector","url":"https://tiles.example/planet"}},"layers":[]}""")
        val out = OfflineStyleInliner.inline(s) { url -> if (url == "https://tiles.example/planet") tileJson else null }!!
        val src = (out["sources"] as Map<*, *>)["openmaptiles"] as Map<*, *>
        assertNull(src["url"])
        assertEquals("vector", src["type"])
        assertEquals(listOf("https://tiles.example/planet/20261001/{z}/{x}/{y}.pbf"), src["tiles"])
        assertEquals(14.0, src["maxzoom"]); assertEquals("OSM", src["attribution"])
        assertNull(src["name"])
        assertEquals(s["layers"], out["layers"])
    }

    @Test
    fun pmtilesAndAlreadyInlineSourcesNeedNoFetching() {
        val s = style("""{"version":8,"sources":{"a":{"type":"vector","url":"pmtiles://https://x.example/t.pmtiles"},"b":{"type":"raster","tiles":["https://x.example/{z}/{x}/{y}.png"]}}}""")
        val out = OfflineStyleInliner.inline(s) { error("must not fetch") }!!
        assertEquals(s, out)
    }

    @Test
    fun aFailedOrEmptyTileJsonMakesTheWholeInliningFail() {
        val s = style("""{"version":8,"sources":{"a":{"type":"vector","url":"https://tiles.example/planet"}}}""")
        assertNull(OfflineStyleInliner.inline(s) { null })
        assertNull(OfflineStyleInliner.inline(s) { "not json" })
        assertNull(OfflineStyleInliner.inline(s) { """{"tiles":[]}""" })
    }

    @Test
    fun aStyleWithoutSourcesIsReturnedAsIs() {
        val s = style("""{"version":8,"layers":[]}""")
        assertTrue(OfflineStyleInliner.inline(s) { null } == s)
    }
}
