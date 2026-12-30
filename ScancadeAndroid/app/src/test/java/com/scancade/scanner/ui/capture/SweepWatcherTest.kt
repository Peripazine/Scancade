package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.MadeUpSheet
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.ui.capture.SweepWatcher.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class SweepWatcherTest {

    private val sheet = MadeUpSheet()
    private val watcher = SweepWatcher()
    private var now = 0L
    private var frame = 0
    private var first: Pair<Double, Double>? = null

    private fun picture(x: Double, y: Double, of: MadeUpSheet = sheet): Pixels = of.Shot(x, y, WIDE, w = 240, h = 320).take(++frame)

    /** The camera sees the place ([x], [y]) of the sheet, [after] milliseconds. */
    private fun see(x: Double, y: Double, after: Long = 120, of: MadeUpSheet = sheet): Boolean {
        now += after
        return picture(x, y, of).let { watcher.look(it.argb, it.w, it.h, now) }
    }

    private fun start(x: Double = 0.27, y: Double = 0.27) {
        assertFalse(see(x, y))
        assertEquals(Step.START, watcher.seen.step)
        watcher.hasTaken("a")
        first = x to y
    }

    /** How far off it is about where the phone is, in widths of the picture. */
    private fun off(x: Double, y: Double): Double {
        val here = watcher.seen.here!!
        return hypot(here.x - (x - first!!.first) / WIDE, here.y - (y - first!!.second) * sheet.h / sheet.w / WIDE)
    }

    @Test
    fun asksForAPhotoOnceHalfIsNew() {
        start()
        var x = 0.27
        while (x < 0.75) {
            x += 0.01
            if (see(x, 0.27)) break
            assertTrue("${watcher.seen.step} at $x", watcher.seen.step in listOf(Step.MOVE, Step.HOLD))
            assertTrue(off(x, 0.27) < 0.03)
            // Held still as soon as it says so.
            if (watcher.seen.step == Step.HOLD) {
                assertFalse(see(x, 0.27))
                assertTrue(see(x, 0.27) || see(x, 0.27) || see(x, 0.27))
                break
            }
        }
        val moved = (x - 0.27) / WIDE
        assertTrue("$moved", moved in 0.48..0.62)
        watcher.hasTaken("b")
        assertEquals(listOf("a", "b"), watcher.seen.photos.map { it.name })
        assertEquals(moved, watcher.seen.photos[1].place.x.toDouble(), 0.03)
        // Not a second one of the same place.
        repeat(5) { assertFalse(see(x, 0.27)) }
        assertEquals(Step.MOVE, watcher.seen.step)
    }

    @Test
    fun saysWhenItIsTooFast() {
        start()
        see(0.27, 0.27)
        see(0.31, 0.27)
        see(0.36, 0.27)
        assertEquals(Step.FAST, watcher.seen.step)
        repeat(4) { see(0.36, 0.27) }
        assertEquals(Step.MOVE, watcher.seen.step)
    }

    @Test
    fun takesNoPhotoTooFarFromTheOthers() {
        start()
        // Past the place for a photo without a stop, too fast for one.
        var x = 0.27
        while (x < 0.7) {
            x += 0.045
            assertFalse(see(x, 0.27))
        }
        assertTrue("${watcher.seen.step}", watcher.seen.step == Step.FAR)
        repeat(6) { assertFalse(see(x, 0.27)) }
        assertEquals(Step.FAR, watcher.seen.step)
        while (x > 0.5) {
            x -= 0.012
            if (see(x, 0.27)) break
        }
        assertTrue("back where enough is shared: $x", x in 0.45..0.62)
    }

    @Test
    fun findsTheWayAgain() {
        start()
        val other = MadeUpSheet(seed = 9)
        repeat(3) { assertFalse(see(0.6, 0.6, of = other)) }
        assertEquals(Step.LOST, watcher.seen.step)
        assertNull(watcher.seen.here)
        see(0.33, 0.33)
        see(0.33, 0.33)
        assertNotNull(watcher.seen.here)
        assertTrue("${off(0.33, 0.33)}", off(0.33, 0.33) < 0.03)
    }

    @Test
    fun saysWhereNothingIsPrinted() {
        start()
        now += 120
        val bare = Pixels(240, 320, IntArray(240 * 320) { 0xFFF4F2EC.toInt() })
        assertFalse(watcher.look(bare.argb, bare.w, bare.h, now))
        assertEquals(Step.EMPTY, watcher.seen.step)
    }

    @Test
    fun goesOnFromEarlierPhotos() {
        first = 0.27 to 0.27
        val far = ((0.5 - 0.27) / WIDE).toFloat()
        watcher.startFrom(listOf(
            SweepWatcher.Earlier("a", picture(0.27, 0.27), SweepWatcher.Place(0f, 0f)),
            SweepWatcher.Earlier("b", picture(0.5, 0.27), SweepWatcher.Place(far, 0f)),
        ))
        assertEquals(Step.LOST, watcher.seen.step)
        see(0.52, 0.3)
        see(0.52, 0.3)
        assertTrue("${off(0.52, 0.3)}", off(0.52, 0.3) < 0.03)
        // One of another shape can't be compared: it starts anew.
        now += 120
        val turned = MadeUpSheet().Shot(0.3, 0.3, WIDE, w = 320, h = 240).take()
        assertFalse(watcher.look(turned.argb, turned.w, turned.h, now))
        assertEquals(Step.START, watcher.seen.step)
        assertEquals(0, watcher.seen.photos.size)
    }

    @Test
    fun forgetsAPhoto() {
        start()
        var x = 0.27
        while (!see(x, 0.27)) x += 0.006
        watcher.hasTaken("b")
        watcher.forget("b")
        assertEquals(listOf("a"), watcher.seen.photos.map { it.name })
        // The place is bare again, so a photo of it is due.
        assertTrue((1..6).any { see(x, 0.27) })
        watcher.forget("a")
        assertEquals(Step.START, watcher.seen.step)
        assertFalse(see(x, 0.27))
        assertEquals(Step.START, watcher.seen.step)
    }

    @Test
    fun takesWhatDoesNotFitOnceMore() {
        start()
        var x = 0.27
        while (!see(x, 0.27)) x += 0.006
        watcher.hasTaken("b")
        repeat(4) { assertFalse(see(x, 0.27)) }
        watcher.misfits = setOf("b")
        assertTrue((1..6).any { see(x, 0.27) })
        assertEquals(setOf("b"), watcher.seen.missing)
        watcher.hasTaken("c")
        repeat(4) { assertFalse(see(x, 0.27)) }
        // The new one has taken its place.
        assertEquals(listOf("a", "c"), watcher.seen.photos.map { it.name })
        assertEquals(emptySet<String>(), watcher.seen.missing)
    }

    private companion object {
        const val WIDE = 0.5
    }
}
