package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.random.Random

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
    fun aSideMovesAsAWhole() {
        // Straight: its corners go as far as the finger does away from the side, and not along with it.
        val up = Corners.DEFAULT.sideMoved(2, 30f, -60f, 300f, 400f)
        assertEquals(Corners.DEFAULT.topLeft to Corners.DEFAULT.topRight, up.topLeft to up.topRight)
        for ((corner, x) in listOf(up.bottomRight to 0.94f, up.bottomLeft to 0.06f)) {
            assertEquals(x, corner.x, 1e-4f)
            assertEquals(0.94f - 0.15f, corner.y, 1e-4f)
        }
        val left = Corners.DEFAULT.sideMoved(3, 45f, 200f, 300f, 400f)
        assertEquals(0.06f + 0.15f, left.topLeft.x, 1e-4f)
        assertEquals(0.06f, left.topLeft.y, 1e-4f)
        // As far as the photo goes, and never past the other side.
        assertEquals(listOf(1f, 1f), Corners.DEFAULT.sideMoved(2, 0f, 900f, 300f, 400f).let { listOf(it.bottomLeft.y, it.bottomRight.y) })
        assertEquals(0.06f + 0.05f, Corners.DEFAULT.sideMoved(2, 0f, -900f, 300f, 400f).bottomLeft.y, 0.002f)
    }

    @Test
    fun theSidesBesideItStayWhereTheyAre() {
        // A page seen at an angle.
        val page = Corners(Spot(0.3f, 0.2f), Spot(0.7f, 0.24f), Spot(0.86f, 0.8f), Spot(0.12f, 0.76f))
        for (side in 0..3) for ((dx, dy) in listOf(12f to 9f, -14f to -6f)) {
            val moved = page.sideMoved(side, dx, dy, 300f, 400f)
            assertTrue("$side", moved != page)
            for ((corner, beside) in listOf(side to (side + 3) % 4, (side + 1) % 4 to (side + 2) % 4)) {
                val (a, b, to) = Triple(page.list[beside], page.list[corner], moved.list[corner])
                assertEquals(a, moved.list[beside])
                val off = ((b.x - a.x) * 300 * (to.y - a.y) * 400 - (b.y - a.y) * 400 * (to.x - a.x) * 300) / hypot((b.x - a.x) * 300, (b.y - a.y) * 400)
                assertEquals("side $side, corner $corner", 0f, off, 0.05f)
            }
        }
    }

    @Test
    fun whateverIsDraggedLeavesAPage() {
        val random = Random(7)
        var tried = 0
        while (tried < 4000) {
            val page = Corners.of(List(4) { i -> Spot((if (i == 0 || i == 3) 0f else 0.5f) + random.nextFloat() / 2, (if (i < 2) 0f else 0.5f) + random.nextFloat() / 2) })
            if (!page.isUsable()) continue
            tried++
            val (side, dx, dy) = Triple(random.nextInt(4), (random.nextFloat() - 0.5f) * 900, (random.nextFloat() - 0.5f) * 900)
            val moved = page.sideMoved(side, dx, dy, 300f, 400f)
            val name = "$page, side $side by $dx, $dy: $moved"
            assertTrue(name, moved.isUsable())
            assertTrue(name, moved.list.all { it.x in 0f..1f && it.y in 0f..1f })
            for (i in listOf((side + 2) % 4, (side + 3) % 4)) assertEquals(name, page.list[i], moved.list[i])
            // The same on a photo that is shown turned.
            val turned = page.onTurned(1).sideMoved(side, -dy, dx, 400f, 300f).onTurned(-1)
            for (i in 0..3) assertTrue("$name but $turned", abs(turned.list[i].x - moved.list[i].x) < 0.003f && abs(turned.list[i].y - moved.list[i].y) < 0.003f)
        }
        // Crossed sides can still be sorted out.
        val crossed = Corners.DEFAULT.moved(0, Spot(0.06f, 0.99f))
        assertTrue(crossed.sideMoved(2, 0f, 10f, 300f, 400f).list.all { it.x.isFinite() && it.y.isFinite() })
        val point = Corners.of(List(4) { Spot(0.5f, 0.5f) })
        assertEquals(point, point.sideMoved(1, 20f, 20f, 300f, 400f))
    }

    @Test
    fun turnsCorners() {
        val c = Corners.DEFAULT
        assertEquals(c, c.turned().turned().turned().turned())
        assertEquals(c.turned().turned().turned(), c.turned(3))
        assertEquals(c, c.turned(0))
        assertTrue(c.turned().isUsable())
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
