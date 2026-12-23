package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2

class CornersTest {

    private val w = 180
    private val h = 240

    /** A straight page on a table; [inside] and [outside] give each pixel's colour. */
    private fun photo(inside: (Int, Int) -> Int, outside: (Int, Int) -> Int) =
        IntArray(w * h) { i -> if (i % w in 30..149 && i / w in 40..209) inside(i % w, i / w) else outside(i % w, i / w) }

    private fun assertFound(photo: IntArray) {
        val found = PageFinder.find(photo, w, h)
        assertNotNull(found)
        val expected = listOf(30 to 40, 150 to 40, 150 to 210, 30 to 210)
        found!!.list.zip(expected).forEach { (spot, at) ->
            assertTrue("$spot is not $at", abs(spot.x * w - at.first) <= 4 && abs(spot.y * h - at.second) <= 4)
        }
    }

    private fun grey(v: Int) = colour(v.toFloat(), v.toFloat(), v.toFloat())

    @Test
    fun findsWhitePaperOnADarkTable() = assertFound(photo({ _, _ -> grey(210) }, { _, _ -> grey(70) }))

    @Test
    fun findsThePageWhenAShadowFallsAcrossIt() =
        assertFound(photo({ _, y -> grey(if (y > 130) 105 else 210) }, { _, y -> grey(if (y > 130) 35 else 70) }))

    @Test
    fun findsARedCoverOnAnEquallyBrightTable() =
        assertFound(photo({ _, _ -> colour(230f, 90f, 80f) }, { _, _ -> grey(130) }))

    @Test
    fun findsNothingInAnEvenPhoto() {
        assertNull(PageFinder.find(IntArray(w * h) { grey(200) }, w, h))
        assertNull(PageFinder.find(IntArray(w * h) { i -> grey(80 + 120 * (i / w) / h) }, w, h))
    }

    @Test
    fun knowsWhichShapesMakeAPage() {
        assertTrue(Corners.DEFAULT.isUsable())
        assertFalse("crossed", Corners.DEFAULT.moved(0, Spot(0.99f, 0.5f)).moved(1, Spot(0.05f, 0.5f)).isUsable())
        assertFalse("flat", Corners(Spot(.1f, .5f), Spot(.9f, .5f), Spot(.9f, .5f), Spot(.1f, .5f)).isUsable())
    }

    @Test
    fun turnsAndPicksCorners() {
        val c = Corners.DEFAULT
        assertEquals(c, c.turned().turned().turned().turned())
        assertEquals(c.turned().turned().turned(), c.turned(3))
        assertEquals(c, c.turned(0))
        assertTrue(c.turned().isUsable())
        assertEquals(2, c.nearest(Spot(0.8f, 0.7f), 300f, 400f))
        assertEquals(1000 to 500, Corners.WHOLE.flatSize(1000, 500))
        assertEquals("a straight piece of a photo is never made to fit a paper size", 3000 to 2000, Corners.WHOLE.flatSize(3000, 2000, focal = 2500f))
        assertEquals(2000 to 3000, Corners.WHOLE.turned().flatSize(3000, 2000, focal = 2500f))
    }

    @Test
    fun aLeaningFrameStaysInThePhoto() {
        for (degrees in listOf(-20f, 3f, 12f)) {
            val frame = Corners.DEFAULT.leaning(degrees, 300, 400)
            assertTrue("$frame", frame.isUsable() && frame.list.all { it.x in 0f..1f && it.y in 0f..1f })
            val (a, b) = frame.topLeft to frame.topRight
            assertEquals(degrees.toDouble(), Math.toDegrees(atan2((b.y - a.y) * 400.0, (b.x - a.x) * 300.0)), 0.01)
        }
    }

    @Test
    fun followsTheNoteOnHowToTurnAPhoto() {
        // The top left of the upright picture, as a place in the stored one, for each EXIF value.
        val expected = mapOf(1 to (0f to 0f), 2 to (1f to 0f), 3 to (1f to 1f), 4 to (0f to 1f), 5 to (0f to 0f), 6 to (0f to 1f), 7 to (1f to 1f), 8 to (1f to 0f))
        for ((orientation, at) in expected) assertEquals("$orientation", Spot(at.first, at.second), storedSpot(Spot(0f, 0f), orientation))
    }
}
