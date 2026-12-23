package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.IntBuffer
import java.util.Random
import kotlin.math.abs

class PageWatcherTest {

    private fun box(x: Float, y: Float) = Corners(Spot(x, y), Spot(x + .5f, y), Spot(x + .5f, y + .6f), Spot(x, y + .6f))
    private val page = box(.2f, .2f)
    private var next: Corners? = null
    private val watcher = PageWatcher { _, _, _, _ -> next }

    private fun see(corners: Corners?): Corners? {
        next = corners
        return watcher.look(IntArray(0), 0, 0)
    }

    @Test
    fun aShapeSeenOnlyOnceIsNoPage() {
        repeat(5) {
            assertNull(see(page))
            assertNull(see(null))
        }
        assertNull(see(page))
        assertNotNull(see(page))
    }

    @Test
    fun staysCalmInAnUnsteadyHand() {
        val random = Random(1)
        fun shaken() = Corners.of(page.list.map { Spot(it.x + random.nextFloat() * .02f - .01f, it.y + random.nextFloat() * .02f - .01f) })
        see(page)
        see(page)
        for (n in 1..50) {
            val shown = see(shaken())!!
            for ((a, b) in shown.list.zip(page.list)) assertTrue("$n", abs(a.x - b.x) < .01f && abs(a.y - b.y) < .01f)
        }
    }

    @Test
    fun followsAPageThatMoves() {
        see(page)
        see(page)
        var shown: Corners? = null
        for (n in 1..10) shown = see(box(.2f + n * .02f, .2f))
        assertEquals("only a little behind", .4f, shown!!.topLeft.x, .02f)
    }

    @Test
    fun onePictureElsewhereChangesNothingButTwoDo() {
        see(page)
        see(page)
        val elsewhere = box(.4f, .3f)
        assertEquals(page, see(elsewhere))
        assertEquals("back where it was", page, see(page))
        see(elsewhere)
        assertEquals(elsewhere, see(elsewhere))
    }

    @Test
    fun aPageMissedForAMomentIsStillThere() {
        see(page)
        see(page)
        repeat(3) { assertNotNull(see(null)) }
        assertNotNull(see(page))
        repeat(3) { assertNotNull(see(null)) }
        assertNull(see(null))
    }

    @Test
    fun aPageLyingAtAnAngleMayBeginWithAnotherCorner() {
        see(page)
        see(page)
        for (quarters in 1..3) assertEquals(page, see(page.turned(quarters)))
    }

    /** What the camera stores as red, green, blue comes out as Android's colours, the right way up. */
    @Test
    fun turnsTheCamerasPictureUpright() {
        // a b c     with one more pixel at the end of each row
        // d e f
        fun stored(n: Int) = (0xFF shl 24) or (n + 2 shl 16) or (n + 1 shl 8) or n
        fun colour(n: Int) = (0xFF shl 24) or (n shl 16) or (n + 1 shl 8) or n + 2
        val (a, b, c) = listOf(10, 20, 30)
        val (d, e, f) = listOf(40, 50, 60)
        val picture = IntBuffer.wrap(listOf(a, b, c, 0, d, e, f, 0).map(::stored).toIntArray())
        for ((turns, expected) in listOf(listOf(a, b, c, d, e, f), listOf(d, a, e, b, f, c), listOf(f, e, d, c, b, a), listOf(c, f, b, e, a, d)).withIndex()) {
            val out = IntArray(6)
            copyUpright(picture, 4, 3, 2, turns, out)
            assertArrayEquals("$turns turns", expected.map(::colour).toIntArray(), out)
        }
    }
}
