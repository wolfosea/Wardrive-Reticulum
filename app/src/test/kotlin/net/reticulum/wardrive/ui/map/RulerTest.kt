package net.reticulum.wardrive.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class RulerTest {
    @Test fun oneDegreeOfLatitudeIsAbout111Km() {
        val d = Ruler.distanceMeters(RulerPoint(55.0, 37.0), RulerPoint(56.0, 37.0))
        assertEquals(111_195.0, d, 100.0)
    }

    @Test fun samePointIsZero() {
        assertEquals(0.0, Ruler.distanceMeters(RulerPoint(55.75, 37.62), RulerPoint(55.75, 37.62)), 0.001)
    }

    @Test fun longitudeShrinksWithLatitude() {
        val equator = Ruler.distanceMeters(RulerPoint(0.0, 0.0), RulerPoint(0.0, 1.0))
        val moscow = Ruler.distanceMeters(RulerPoint(55.75, 37.0), RulerPoint(55.75, 38.0))
        assertEquals(111_195.0, equator, 100.0)
        assertEquals(62_800.0, moscow, 300.0)
    }

    @Test fun formatsMetresAndKilometres() {
        assertEquals("850 m", Ruler.format(850.4))
        assertEquals("1.25 km", Ruler.format(1_250.0))
        assertEquals("12.3 km", Ruler.format(12_345.0))
    }

    @Test fun thirdTapStartsOver() {
        val a = RulerPoint(1.0, 1.0); val b = RulerPoint(2.0, 2.0); val c = RulerPoint(3.0, 3.0)
        assertEquals(listOf(a), Ruler.withTap(emptyList(), a))
        assertEquals(listOf(a, b), Ruler.withTap(listOf(a), b))
        assertEquals(listOf(c), Ruler.withTap(listOf(a, b), c))
    }

    @Test fun labelIsAboveTheMiddleOfAHorizontalLine() {
        val l = Ruler.labelPlacement(0f, 100f, 200f, 100f, lift = 14f)
        assertEquals(100f, l.x, 0.01f)
        assertEquals(86f, l.y, 0.01f)
        assertEquals(0f, l.angleDeg, 0.01f)
    }

    @Test fun textIsNeverUpsideDown() {
        // Drawn right to left, the text still reads left to right.
        assertEquals(0f, Ruler.labelPlacement(200f, 100f, 0f, 100f, 0f).angleDeg, 0.01f)
        // A line going down and to the left turns the text the shorter way round.
        val l = Ruler.labelPlacement(100f, 0f, 0f, 100f, 0f)
        assertEquals(-45f, l.angleDeg, 0.01f)
    }

    @Test fun liftIsPerpendicularOnASlopedLine() {
        val l = Ruler.labelPlacement(0f, 0f, 100f, 100f, lift = 10f)   // runs down and to the right, 45 degrees
        assertEquals(50f + 7.07f, l.x, 0.05f)
        assertEquals(50f - 7.07f, l.y, 0.05f)
    }
}
