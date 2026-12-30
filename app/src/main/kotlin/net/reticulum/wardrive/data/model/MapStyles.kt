package net.reticulum.wardrive.data.model

import java.net.URI

/** A ready-made basemap the user can pick instead of typing a style URL. */
data class MapStylePreset(val label: String, val url: String)

object MapStyles {
    const val OPENFREEMAP_LIBERTY = "https://tiles.openfreemap.org/styles/liberty"
    const val OPENFREEMAP_DARK = "https://tiles.openfreemap.org/styles/dark"
    private const val RNS = "https://map.rns.moscow/basemap"
    // The "-xyz" styles read plain per-tile URLs (served by pmtiles serve behind nginx), which MapLibre's
    // offline downloader can fetch; the original styles use pmtiles:// and cannot be downloaded.
    const val RNS_LIGHT = "$RNS/positron-xyz.json"
    const val RNS_DARK = "$RNS/dark-matter-xyz.json"

    /** Styles an earlier version stored, mapped to the preset URL that replaces them. */
    private val LEGACY_URLS = mapOf(
        "$RNS/rns-dark.json" to "$RNS/rns-dark-xyz.json",
        "$RNS/voyager.json" to "$RNS/voyager-xyz.json",
        "$RNS/positron.json" to RNS_LIGHT,
        "$RNS/osm-bright.json" to "$RNS/osm-bright-xyz.json",
        "$RNS/dark-matter.json" to RNS_DARK,
    )

    /** The URL to use for a stored one: a legacy rns.moscow style becomes its downloadable replacement. */
    fun canonical(url: String): String = LEGACY_URLS[url.trim()] ?: url

    /** Light style to dark style, for the presets that follow the app theme. */
    private val THEME_PAIRS = mapOf(
        OPENFREEMAP_LIBERTY to OPENFREEMAP_DARK,
        RNS_LIGHT to RNS_DARK,
    )

    /** The default (first) is OpenFreeMap Liberty; it switches to its dark twin with the app theme. */
    val PRESETS = listOf(
        MapStylePreset("OpenFreeMap Liberty (follows theme)", OPENFREEMAP_LIBERTY),
        MapStylePreset("rns.moscow Light / Dark (follows theme)", RNS_LIGHT),
        MapStylePreset("rns.moscow Green", "$RNS/rns-dark-xyz.json"),
        MapStylePreset("rns.moscow Voyager", "$RNS/voyager-xyz.json"),
        MapStylePreset("rns.moscow OSM", "$RNS/osm-bright-xyz.json"),
    )

    /** The preset for a stored URL; a theme-following preset also matches its dark twin. */
    fun presetFor(url: String): MapStylePreset? {
        val u = canonical(url).trim()
        return PRESETS.firstOrNull { it.url == u || THEME_PAIRS[it.url] == u }
    }

    /**
     * Raw style files (`….json`) may use URLs relative to where they are hosted (`/fonts/…`,
     * `pmtiles:///tiles/…`), which the browser resolves but the native map does not, so those are
     * downloaded and made absolute first. Hosted style services (OpenFreeMap) need nothing.
     */
    fun needsResolving(url: String): Boolean = url.substringBefore('?').endsWith(".json", ignoreCase = true)

    /**
     * True when a style's JSON has a source that points at a PMTiles archive. MapLibre's offline
     * downloader fetches over plain HTTP and cannot read `pmtiles://` sources (seen on a OnePlus 6T:
     * "Unable to parse resourceUrl pmtiles://..." and the download stalls at half), so such a style
     * cannot be downloaded.
     */
    fun hasPmtilesSource(style: Map<String, Any?>): Boolean =
        (style["sources"] as? Map<*, *>)?.values?.any { (it as? Map<*, *>)?.get("url")?.toString()?.startsWith("pmtiles://") == true } == true

    /** True when the style is one half of a light/dark pair that follows the app theme. */
    fun followsTheme(url: String): Boolean = canonical(url).let { THEME_PAIRS.containsKey(it) || THEME_PAIRS.containsValue(it) }

    /** The styles to download so an offline map works in both themes: both halves of a pair, else just [url]. */
    fun themeVariants(url: String): List<String> {
        val u = canonical(url)
        val light = THEME_PAIRS.entries.firstOrNull { it.key == u || it.value == u }?.key ?: return listOf(u)
        return listOf(light, THEME_PAIRS.getValue(light))
    }

    /** The style to show for [url] in the current theme: the light or dark half of its pair, or [url] itself. */
    fun forTheme(url: String, dark: Boolean): String {
        val u = canonical(url)
        val light = THEME_PAIRS.entries.firstOrNull { it.key == u || it.value == u }?.key ?: return u
        return if (dark) THEME_PAIRS.getValue(light) else light
    }

    /**
     * Makes every URL in a style JSON absolute against [baseUrl]: `glyphs`, `sprite` (plain or list),
     * and each source's `url`, `tiles` and string `data`, including the `pmtiles://` form. Absolute
     * URLs are left alone. Returns the rewritten JSON.
     */
    fun absolutize(styleJson: Map<String, Any?>, baseUrl: String): Map<String, Any?> {
        val base = URI(baseUrl)
        fun abs(ref: String): String = when {
            ref.startsWith("pmtiles://") -> {
                val inner = ref.removePrefix("pmtiles://")
                if (inner.startsWith("http://") || inner.startsWith("https://")) ref else "pmtiles://" + resolve(base, inner)
            }
            // style specs use {z}/{x}/{y} placeholders, which URI would reject, so resolve by hand
            else -> resolve(base, ref)
        }
        val out = LinkedHashMap(styleJson)
        (out["glyphs"] as? String)?.let { out["glyphs"] = abs(it) }
        when (val sprite = out["sprite"]) {
            is String -> out["sprite"] = abs(sprite)
            is List<*> -> out["sprite"] = sprite.map { e ->
                if (e is Map<*, *> && e["url"] is String) e.toMutableMap().also { m -> m["url"] = abs(e["url"] as String) } else e
            }
        }
        (out["sources"] as? Map<*, *>)?.let { sources ->
            out["sources"] = sources.mapValues { (_, src) ->
                if (src !is Map<*, *>) src else {
                    val m = LinkedHashMap<Any?, Any?>(src)
                    (m["url"] as? String)?.let { m["url"] = abs(it) }
                    (m["tiles"] as? List<*>)?.let { t -> m["tiles"] = t.map { if (it is String) abs(it) else it } }
                    (m["data"] as? String)?.let { m["data"] = abs(it) }
                    m
                }
            }
        }
        return out
    }

    private fun resolve(base: URI, ref: String): String {
        if (ref.contains("://") || ref.startsWith("data:")) return ref
        val origin = "${base.scheme}://${base.authority}"
        return when {
            ref.startsWith("//") -> "${base.scheme}:$ref"
            ref.startsWith("/") -> origin + ref
            else -> origin + base.path.substringBeforeLast('/', "") + "/" + ref
        }
    }
}
