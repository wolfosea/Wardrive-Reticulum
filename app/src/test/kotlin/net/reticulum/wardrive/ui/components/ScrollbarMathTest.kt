package net.reticulum.wardrive.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollbarMathTest {
    // 100 rows of 100 px in a 1000 px viewport: content 10 000 px, the viewport shows a tenth of it
    private fun thumb(index: Int, offset: Int = 0, total: Int = 100) =
        ScrollbarMath.thumb(total, index, offset, avgItemSizePx = 100f, viewportPx = 1000f)

    @Test
    fun noScrollbarWhenEverythingFits() {
        assertNull(ScrollbarMath.thumb(totalItems = 8, firstVisibleIndex = 0, firstVisibleOffsetPx = 0, avgItemSizePx = 100f, viewportPx = 1000f))
        assertNull(ScrollbarMath.thumb(0, 0, 0, 100f, 1000f))
    }

    @Test
    fun thumbSizeIsTheVisibleShareOfTheContent() {
        assertEquals(0.1f, thumb(0)!!.sizeFraction, 0.001f)
    }

    @Test
    fun thumbStartsAtTheTopAndEndsAtTheBottom() {
        assertEquals(0f, thumb(0)!!.offsetFraction, 0.001f)
        val last = thumb(index = 90)!!                         // the last full screen: rows 90..99
        assertEquals(1f - last.sizeFraction, last.offsetFraction, 0.001f)
    }

    @Test
    fun thumbMovesSmoothlyWithinARow() {
        val a = thumb(10, offset = 0)!!.offsetFraction
        val b = thumb(10, offset = 50)!!.offsetFraction
        val c = thumb(11, offset = 0)!!.offsetFraction
        assertTrue(a < b && b < c)
    }

    @Test
    fun theThumbHasAMinimumSizeInAVeryLongList() {
        val t = ScrollbarMath.thumb(totalItems = 50_000, firstVisibleIndex = 0, firstVisibleOffsetPx = 0, avgItemSizePx = 100f, viewportPx = 1000f)
        assertNotNull(t)
        assertEquals(0.08f, t!!.sizeFraction, 0.0001f)
    }

    @Test
    fun overscrollOrAnOddEstimateNeverPutsTheThumbOutsideTheTrack() {
        val t = thumb(index = 99, offset = 400)!!
        assertTrue(t.offsetFraction in 0f..(1f - t.sizeFraction) + 0.0001f)
    }

    @Test
    fun draggingMapsTheTrackToTheListFromFirstToLastRow() {
        assertEquals(0, ScrollbarMath.indexForDrag(0f, 500))
        assertEquals(499, ScrollbarMath.indexForDrag(1f, 500))
        assertEquals(250, ScrollbarMath.indexForDrag(0.5f, 500))
        assertEquals(0, ScrollbarMath.indexForDrag(-0.3f, 500))      // dragging past the ends clamps
        assertEquals(499, ScrollbarMath.indexForDrag(1.7f, 500))
        assertEquals(0, ScrollbarMath.indexForDrag(0.5f, 0))
    }
}
