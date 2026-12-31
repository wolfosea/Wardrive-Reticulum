package net.reticulum.wardrive.ui.map

import net.reticulum.wardrive.data.model.WardriveSample

/** Which of the overlay's map layers are visible. */
data class OverlayLayerVisibility(
    val uplinkHeatmap: Boolean,
    val downlinkHeatmap: Boolean,
    val downlinkDots: Boolean,
) {
    /** Heatmap layers drawn at once. Must never exceed one (see [overlayLayers]). */
    val heatmapCount: Int get() = listOf(uplinkHeatmap, downlinkHeatmap).count { it }
}

/**
 * Decides what the signal overlay draws for a mode, given whether each direction has any data.
 *
 * Two heatmap layers visible at the same time crash MapLibre's native renderer (SIGSEGV on the render
 * thread, seen on a OnePlus 6T with MapLibre 12.3.1 as soon as both layers had points). So "Both" draws
 * the uplink as a heatmap and the downlink as coloured dots, and the downlink heatmap is only used when it
 * is the single direction shown.
 */
fun overlayLayers(mode: OverlayMode, hasUplink: Boolean, hasDownlink: Boolean): OverlayLayerVisibility = when (mode) {
    OverlayMode.OFF -> OverlayLayerVisibility(false, false, false)
    OverlayMode.UL -> OverlayLayerVisibility(hasUplink, false, false)
    OverlayMode.DL -> OverlayLayerVisibility(false, hasDownlink, false)
    OverlayMode.BOTH -> OverlayLayerVisibility(uplinkHeatmap = hasUplink, downlinkHeatmap = false, downlinkDots = hasDownlink)
}

/**
 * The overlay to turn on after an import. A few link tests with an uplink reading must not hide a file
 * that is mostly downlink, so both are shown (each in its own colours) when some rows have only a downlink.
 */
fun overlayForImport(samples: List<WardriveSample>): OverlayMode = when {
    samples.none { it.dlRssiDbm != null } -> OverlayMode.UL
    samples.none { it.ulRssiDbm != null || it.lost } -> OverlayMode.DL
    samples.any { it.dlRssiDbm != null && it.ulRssiDbm == null } -> OverlayMode.BOTH
    else -> OverlayMode.UL
}
