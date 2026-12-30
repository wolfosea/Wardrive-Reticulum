package net.reticulum.wardrive.offline

import net.reticulum.wardrive.util.MiniJson

/**
 * OpenFreeMap-style sources point at a TileJSON document (`"url": ".../planet"`) whose tile URLs carry
 * a date version and which the server lets caches keep for only a day. Offline, that document cannot
 * be fetched again, so the map would stop finding its tiles. This copies what the TileJSON says
 * (`tiles`, zoom range, bounds, attribution) into the source itself, so the saved style needs no
 * network. PMTiles sources and sources that already list `tiles` are left alone.
 */
object OfflineStyleInliner {
    private val COPIED = listOf("tiles", "minzoom", "maxzoom", "bounds", "attribution", "scheme", "tileSize")

    /**
     * @param fetch returns the body of a URL, or null when it cannot be fetched.
     * @return the style with its sources inlined, or null when a source that needs inlining could not be.
     */
    fun inline(style: Map<String, Any?>, fetch: (String) -> String?): Map<String, Any?>? {
        val sources = style["sources"] as? Map<*, *> ?: return style
        val out = LinkedHashMap<Any?, Any?>()
        for ((name, src) in sources) {
            val m = src as? Map<*, *>
            val url = m?.get("url") as? String
            if (m == null || url == null || url.startsWith("pmtiles://") || m["tiles"] != null) {
                out[name] = src
                continue
            }
            val tileJson = fetch(url)?.let { runCatching { MiniJson.parse(it) as? Map<*, *> }.getOrNull() } ?: return null
            if ((tileJson["tiles"] as? List<*>).isNullOrEmpty()) return null
            val merged = LinkedHashMap<Any?, Any?>(m)
            merged.remove("url")
            for (k in COPIED) tileJson[k]?.let { merged[k] = it }
            out[name] = merged
        }
        return LinkedHashMap(style).also { it["sources"] = out }
    }
}
