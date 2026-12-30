package com.scancade.scanner.ui.pixel

import android.graphics.Bitmap
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.ui.ScreenTest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CadeTest : ScreenTest() {

    private val spot get() = ui.onNode(hasContentDescription("Cade, Scancade's robot"))

    /** All of the screen that he can reach. */
    private fun look(): List<Int> {
        ui.waitForIdle()
        val at = spot.fetchSemanticsNode().boundsInRoot
        val all = picture()
        val (x, y) = at.left.toInt() to (at.top - at.height * 0.6f).toInt().coerceAtLeast(0)
        val part = Bitmap.createBitmap(all, x, y, minOf(at.width.toInt(), all.width - x), at.bottom.toInt() - y)
        return IntArray(part.width * part.height).also { part.getPixels(it, 0, part.width, 0, 0, part.width, part.height) }.toList()
    }

    @Test
    fun movesWhenHeIsTouchedAndStandsStillAgain() {
        waitFor("No scans yet")
        spot.performScrollTo()
        ui.mainClock.autoAdvance = false
        val still = look()
        repeat(3) { round ->
            spot.performClick()
            var moved = 0
            repeat(20) {
                ui.mainClock.advanceTimeBy(100)
                if (look() != still) moved++
                if (it in listOf(0, 3, 6, 10, 11)) shot("cade-$round-$it")
            }
            assertTrue("move $round: $moved", moved in 4..18)
            assertEquals("he stands still again", still, look())
        }
    }

    @Test
    fun aTouchWhileHeMovesChangesNothing() = runBlocking {
        val cade = Cade()
        val first = launch { cade.touch() }
        while (cade.pose === Cade.REST) yield()
        val now = cade.pose
        cade.touch()
        assertSame("comes back at once", now, cade.pose)
        first.cancel()
        first.join()
        assertSame("he never stays in the air", Cade.REST, cade.pose)
    }

    @Test
    fun hisMovesFitTheBanner() {
        for (move in Cade.MOVES) {
            assertEquals("he ends on the ground", 0, move.last().up)
            assertTrue("a minor one", move.sumOf { it.millis } in 500..1_700)
            for (pose in move) {
                assertEquals(PixelArt.Robot.width to PixelArt.Robot.height, pose.look.width to pose.look.height)
                assertTrue(pose.up + (pose.over?.let { it.height + 2 + pose.overUp } ?: 0) <= 24)
            }
        }
    }
}
