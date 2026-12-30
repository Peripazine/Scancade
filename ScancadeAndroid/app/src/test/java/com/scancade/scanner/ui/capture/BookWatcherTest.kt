package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.MadeUpBook
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.ui.capture.BookWatcher.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// This file is the same in both apps.

/** Plays a made-up film to the watcher, about seven pictures a second. */
class BookWatcherTest {

    private val watcher = BookWatcher()
    private val random = Random(4)
    private var time = 1000L
    private val photos = ArrayList<Long>()
    private val spreads = HashMap<Int, Pixels>()
    private fun spread(n: Int, light: Float = 1f) = if (light == 1f) spreads.getOrPut(n) { MadeUpBook(7, n).photo(W, H) } else MadeUpBook(7, n).photo(W, H, light = light)

    private fun show(picture: Pixels, seesBook: Boolean = true) {
        time += 130 + random.nextInt(30)
        if (watcher.look(picture.argb, picture.w, picture.h, time, MadeUpBook(7).corners.takeIf { seesBook })) {
            photos += time
            watcher.hasTaken()
        }
    }

    private fun still(n: Int, times: Int = 14, light: Float = 1f, seesBook: Boolean = true) = repeat(times) { show(spread(n, light), seesBook) }

    /** With a hand at this place, and what is right of [edge] from the next pages. */
    private fun with(n: Int, handX: Float?, handY: Float = 0.6f, edge: Float = 2f): Pixels {
        val now = spread(n)
        val next = spread(n + 1)
        return Pixels(W, H, IntArray(W * H) { i ->
            val (x, y) = i % W / W.toFloat() to i / W / H.toFloat()
            when {
                handX != null && abs(x - handX) < 0.09f && y > handY -> 0xFFC48F76.toInt()
                // The page that is turned, seen from its side.
                abs(x - edge) < 0.05f && y in 0.08f..0.95f -> 0xFFB0ACA2.toInt()
                x > edge -> next.argb[i]
                else -> now.argb[i]
            }
        })
    }

    private fun turn(n: Int) {
        for (step in 0..6) {
            val edge = 0.92f - step * 0.13f
            show(with(n, edge, 0.7f, edge))
        }
    }

    @Test
    fun takesEachPairOfPagesOnce() {
        for (n in 0..3) {
            still(n)
            assertEquals("photos after spread $n", n + 1, photos.size)
            assertEquals(Step.TURN, watcher.step)
            turn(n)
        }
        assertTrue("waits until they lie still", photos.zipWithNext().all { (a, b) -> b - a > 1800 })
    }

    @Test
    fun aHandThatOnlyPassesByIsNoNewPage() {
        still(0)
        assertEquals(1, photos.size)
        for (step in 0..8) show(with(0, 1.1f - abs(4 - step) * -0.05f - 0.3f, 0.5f))
        assertEquals(Step.MOVING, watcher.step)
        still(0, 20)
        assertEquals(1, photos.size)
        assertEquals(Step.TURN, watcher.step)
    }

    /** The same from a hand that isn't steady: moved, turned a little, and closer or further away. */
    private fun Pixels.from(dx: Float, dy: Float, turn: Float, size: Float): Pixels {
        val (c, s) = cos(turn) / size to sin(turn) / size
        return Pixels(w, h, IntArray(w * h) { i ->
            val (x, y) = i % w - w / 2f - dx to i / w - h / 2f - dy
            val u = (x * c + y * s + w / 2f).roundToInt().coerceIn(0, w - 1)
            val v = (y * c - x * s + h / 2f).roundToInt().coerceIn(0, h - 1)
            argb[v * w + u]
        })
    }

    private var way = FloatArray(4)

    private fun shaky(n: Int, times: Int) = repeat(times) {
        // It drifts to and fro, never far, and each time a little differently.
        for (k in way.indices) way[k] = way[k] * 0.93f + random.nextGaussian().toFloat() * 0.37f
        show(spread(n).from(way[0] * 9 + random.nextFloat() * 2, way[1] * 9 + random.nextFloat() * 2, way[2] * 0.02f, 1 + way[3] * 0.02f))
    }

    @Test
    fun aHandThatShakesIsNoNewPage() {
        for (n in 0..2) {
            shaky(n, 45)
            assertEquals("photos after spread $n", n + 1, photos.size)
            turn(n)
        }
    }

    @Test
    fun noPhotoOfAPageThatIsOnlyLifted() {
        still(0)
        // Half lifted and held like that, then let go again.
        for (edge in listOf(0.92f, 0.84f, 0.76f)) show(with(0, edge, 0.7f, edge))
        repeat(16) { show(with(0, 0.76f, 0.7f, 0.76f)) }
        assertEquals("while it is lifted", 1, photos.size)
        still(0, 16)
        assertEquals("when it has fallen back", 1, photos.size)
        turn(0)
        still(1)
        assertEquals("when it has been turned", 2, photos.size)
    }

    @Test
    fun noPhotoWhileAHandLiesOnTheBook() {
        still(0)
        turn(0)
        // It trembles a little, as hands do.
        repeat(20) { show(with(1, 0.8f + 0.03f * (it % 2), 0.5f)) }
        assertEquals(1, photos.size)
        still(1)
        assertEquals(2, photos.size)
    }

    @Test
    fun otherLightIsNoNewPage() {
        still(0)
        still(0, 14, light = 0.85f)
        still(0, 14, light = 1.03f)
        assertEquals(1, photos.size)
    }

    @Test
    fun waitsForABookAtFirst() {
        still(0, 20, seesBook = false)
        assertTrue(photos.isEmpty())
        assertEquals(Step.LOOKING, watcher.step)
        still(0, 3)
        assertEquals(1, photos.size)
        // Later its outline is no longer needed.
        turn(0)
        still(1, seesBook = false)
        assertEquals(2, photos.size)
    }

    @Test
    fun aPhotoTakenByHandCountsToo() {
        repeat(3) { show(spread(0)) }
        watcher.hasTaken()
        still(0, 20)
        assertTrue(photos.isEmpty())
        turn(0)
        still(1)
        assertEquals(1, photos.size)
    }

    @Test
    fun startsOverWhenTheCameraIsTurned() {
        still(0)
        val tall = Pixels(H, W, IntArray(W * H) { i -> spread(0).argb[(i % H) * W + (W - 1 - i / H)] })
        repeat(14) { show(tall) }
        assertEquals("the pages look different to it now", 2, photos.size)
        watcher.startOver()
        assertFalse(watcher.look(tall.argb, tall.w, tall.h, time + 100, null))
        assertEquals(Step.LOOKING, watcher.step)
    }

    private companion object {
        const val W = 640
        const val H = 480
    }
}
