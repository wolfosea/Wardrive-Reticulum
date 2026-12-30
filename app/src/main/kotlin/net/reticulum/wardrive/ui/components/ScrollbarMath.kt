package net.reticulum.wardrive.ui.components

import kotlin.math.roundToInt

/** Pure geometry for a list scrollbar, so it can be unit-tested without Compose. */
object ScrollbarMath {
    /** Thumb position and size as fractions (0..1) of the track height. */
    data class Thumb(val offsetFraction: Float, val sizeFraction: Float)

    /**
     * The thumb for a list of [totalItems] rows of roughly [avgItemSizePx] each (rows differ in height, so
     * this is an estimate from the rows currently on screen), scrolled to [firstVisibleIndex] plus
     * [firstVisibleOffsetPx] pixels into that row, in a viewport [viewportPx] tall.
     * Returns null when everything fits, so no scrollbar is drawn. The thumb never gets smaller than
     * [minSizeFraction] so it stays easy to see and grab in a very long list.
     */
    fun thumb(
        totalItems: Int,
        firstVisibleIndex: Int,
        firstVisibleOffsetPx: Int,
        avgItemSizePx: Float,
        viewportPx: Float,
        minSizeFraction: Float = 0.08f,
    ): Thumb? {
        if (totalItems <= 0 || avgItemSizePx <= 0f || viewportPx <= 0f) return null
        val contentPx = avgItemSizePx * totalItems
        if (contentPx <= viewportPx) return null
        val scrolledPx = firstVisibleIndex * avgItemSizePx + firstVisibleOffsetPx
        val progress = (scrolledPx / (contentPx - viewportPx)).coerceIn(0f, 1f)
        val size = (viewportPx / contentPx).coerceAtLeast(minSizeFraction).coerceAtMost(1f)
        return Thumb(offsetFraction = progress * (1f - size), sizeFraction = size)
    }

    /** The row to jump to when the thumb is dragged to [fraction] (0 = top of the track, 1 = bottom). */
    fun indexForDrag(fraction: Float, totalItems: Int): Int =
        if (totalItems <= 0) 0 else (fraction.coerceIn(0f, 1f) * (totalItems - 1)).roundToInt()
}
