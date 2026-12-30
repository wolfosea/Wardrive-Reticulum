package net.reticulum.wardrive.data.model

import net.reticulum.wardrive.util.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStylesTest {
    private val base = "https://map.rns.moscow/basemap/rns-dark.json"

    @Suppress("UNCHECKED_CAST")
    private fun parse(json: String) = MiniJson.parse(json) as Map<String, Any?>
    private fun fix(json: String) = MapStyles.absolutize(parse(json), base)

    @Test
    fun relativeUrlsBecomeAbsoluteIncludingPmtiles() {
        val out = fix("""{"version":8,"glyphs":"/fonts/{fontstack}/{range}.pbf","sprite":"/sprite/dark-matter/sprite",
            "sources":{"openmaptiles":{"type":"vector","url":"pmtiles:///tiles/basemap.pmtiles?v=1"}}}""")
        assertEquals("https://map.rns.moscow/fonts/{fontstack}/{range}.pbf", out["glyphs"])
        assertEquals("https://map.rns.moscow/sprite/dark-matter/sprite", out["sprite"])
        val src = (out["sources"] as Map<*, *>)["openmaptiles"] as Map<*, *>
        assertEquals("pmtiles://https://map.rns.moscow/tiles/basemap.pmtiles?v=1", src["url"])
        assertEquals("vector", src["type"])
    }

    @Test
    fun absoluteUrlsAndOtherFieldsAreLeftAlone() {
        val json = """{"version":8,"name":"x","glyphs":"https://a.example/f/{fontstack}/{range}.pbf",
            "sources":{"v":{"type":"vector","url":"pmtiles://https://b.example/t.pmtiles"},"r":{"type":"raster","tiles":["https://c.example/{z}/{x}/{y}.png"],"tileSize":256}},
            "layers":[{"id":"bg","type":"background","paint":{"background-color":"#fff","background-opacity":0.5}}]}"""
        assertEquals(parse(json), fix(json))
    }

    @Test
    fun relativeTilesListsSpriteListsAndRelativePathsResolve() {
        val out = fix("""{"version":8,"sprite":[{"id":"a","url":"/sp/a"},{"id":"b","url":"https://x.example/b"}],
            "sources":{"r":{"type":"raster","tiles":["/t/{z}/{x}/{y}.png","rel/{z}.png"]}}}""")
        val sprite = out["sprite"] as List<*>
        assertEquals("https://map.rns.moscow/sp/a", (sprite[0] as Map<*, *>)["url"])
        assertEquals("https://x.example/b", (sprite[1] as Map<*, *>)["url"])
        val tiles = ((out["sources"] as Map<*, *>)["r"] as Map<*, *>)["tiles"] as List<*>
        assertEquals("https://map.rns.moscow/t/{z}/{x}/{y}.png", tiles[0])
        assertEquals("https://map.rns.moscow/basemap/rel/{z}.png", tiles[1])
    }

    @Test
    fun aRewrittenStyleSurvivesSerialisationAndReparsing() {
        val out = fix("""{"version":8,"layers":[{"id":"a","filter":["==","x",1],"paint":{"line-width":1.5,"text":"q\"\né"}}],"glyphs":"/f/{fontstack}/{range}.pbf"}""")
        assertEquals(out, MiniJson.parse(MiniJson.toJson(out)))
        assertTrue(MiniJson.toJson(out).contains("\"filter\":[\"==\",\"x\",1]"))
    }

    @Test
    fun presetsStartWithTheOpenFreeMapDefaultAndTheRestAreStyleFiles() {
        assertEquals(MapStyles.OPENFREEMAP_LIBERTY, MapStyles.PRESETS.first().url)
        assertEquals(5, MapStyles.PRESETS.size)
        assertEquals(5, MapStyles.PRESETS.map { it.url }.toSet().size)
        assertTrue(MapStyles.PRESETS.drop(1).all { MapStyles.needsResolving(it.url) })
        assertEquals(MapStyles.RNS_LIGHT, MapStyles.PRESETS[1].url)      // the follow-theme rns.moscow style is second
        assertFalse(MapStyles.needsResolving(MapStyles.OPENFREEMAP_LIBERTY))
        assertTrue(MapStyles.needsResolving("https://x.example/s.json?key=1"))
    }

    @Test
    fun aStoredUrlMatchesItsPresetOrIsCustom() {
        assertEquals("rns.moscow Green", MapStyles.presetFor("https://map.rns.moscow/basemap/rns-dark-xyz.json")?.label)
        assertNull(MapStyles.presetFor("https://my.example/style.json"))
        assertTrue(MapStyles.followsTheme(MapStyles.OPENFREEMAP_DARK))
        assertFalse(MapStyles.followsTheme("https://map.rns.moscow/basemap/rns-dark-xyz.json"))
    }

    @Test
    fun pmtilesSourcesAreDetectedSoSuchStylesAreNotDownloaded() {
        assertTrue(MapStyles.hasPmtilesSource(parse("""{"sources":{"a":{"type":"vector","url":"pmtiles://https://x.example/t.pmtiles"}}}""")))
        assertFalse(MapStyles.hasPmtilesSource(parse("""{"sources":{"a":{"type":"vector","tiles":["https://x.example/{z}/{x}/{y}.pbf"]}}}""")))
        assertFalse(MapStyles.hasPmtilesSource(parse("""{"layers":[]}""")))
    }

    @Test
    fun legacyRnsMoscowUrlsMapToTheirDownloadableReplacements() {
        val old = "https://map.rns.moscow/basemap/rns-dark.json"
        assertEquals("https://map.rns.moscow/basemap/rns-dark-xyz.json", MapStyles.canonical(old))
        assertEquals("rns.moscow Green", MapStyles.presetFor(old)?.label)
        assertEquals(MapStyles.RNS_DARK, MapStyles.canonical("https://map.rns.moscow/basemap/dark-matter.json"))
        assertEquals(MapStyles.RNS_LIGHT, MapStyles.forTheme("https://map.rns.moscow/basemap/dark-matter.json", dark = false))
        assertEquals("https://my.example/s.json", MapStyles.canonical("https://my.example/s.json"))
        // the presets themselves are already canonical
        assertTrue(MapStyles.PRESETS.all { MapStyles.canonical(it.url) == it.url })
    }

    @Test
    fun themeFollowingPresetsPickTheirLightOrDarkHalf() {
        assertEquals(MapStyles.OPENFREEMAP_DARK, MapStyles.forTheme(MapStyles.OPENFREEMAP_LIBERTY, dark = true))
        assertEquals(MapStyles.OPENFREEMAP_LIBERTY, MapStyles.forTheme(MapStyles.OPENFREEMAP_DARK, dark = false))
        assertEquals(MapStyles.RNS_DARK, MapStyles.forTheme(MapStyles.RNS_LIGHT, dark = true))
        assertEquals(MapStyles.RNS_LIGHT, MapStyles.forTheme(MapStyles.RNS_DARK, dark = false))
        // fixed styles and custom URLs are never swapped
        val green = "https://map.rns.moscow/basemap/rns-dark-xyz.json"
        assertEquals(green, MapStyles.forTheme(green, dark = false))
        assertEquals("https://my.example/s.json", MapStyles.forTheme("https://my.example/s.json", dark = true))
    }

    @Test
    fun aStoredDarkHalfStillShowsAsTheFollowThemePreset() {
        assertEquals(MapStyles.PRESETS[1], MapStyles.presetFor(MapStyles.RNS_DARK))
        assertEquals(MapStyles.PRESETS.first(), MapStyles.presetFor(MapStyles.OPENFREEMAP_DARK))
    }
}
