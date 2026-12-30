package com.scancade.scanner.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.capture.CornerEditor
import com.scancade.scanner.ui.capture.enlargedAt
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage

/** What is shown while a corner is dragged: the very place it is at, larger. */
class CornerZoomTest {

    private val names = listOf(Color(0xE04040), Color(0x40B040), Color(0x4060E0), Color(0xE0A020))

    /** Four colours that meet in one point, at ([x], [y]) of the picture. */
    private fun fourColours(w: Int, h: Int, x: Float, y: Float) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        for (py in 0 until h) for (px in 0 until w) setRGB(px, py, names[(if (px < x * w) 0 else 1) + (if (py < y * h) 0 else 2)].rgb)
    }

    private fun near(a: Int, b: Int) = listOf(16, 8, 0).all { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) < 24 }

    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    @Test
    fun showsThePlaceTheCornerIsAt() {
        val (w, h) = 1000 to 700
        // Where each corner is dragged to, and which way it came.
        val places = listOf(Spot(0.23f, 0.31f) to Offset(-60f, -40f), Spot(0.8f, 0.2f) to Offset(50f, -30f), Spot(0.77f, 0.81f) to Offset(40f, 60f), Spot(0.15f, 0.9f) to Offset(-70f, 30f))
        for (sharp in listOf(false, true)) for ((corner, place) in places.withIndex()) runDesktopComposeUiTest(w, h) {
            val (spot, away) = place
            val photo = fourColours(800, 600, spot.x, spot.y).toComposeImageBitmap()
            val more = if (sharp) fourColours(2400, 1800, spot.x, spot.y).toComposeImageBitmap() else null
            // The photo is 4:3 in a window of 10:7, so it fills the height.
            val (pw, ph) = h * 4 / 3f to h.toFloat()
            val at = Offset((w - pw) / 2 + spot.x * pw, spot.y * ph)
            val start = Spot(spot.x + away.x / pw, spot.y + away.y / ph)
            var corners by mutableStateOf(Corners.DEFAULT.moved(corner, start))
            setContent { ScancadeTheme { CornerEditor(photo, "Photo", corners, { corners = it }, Modifier.fillMaxSize(), sharp = more, byMouse = true) } }
            // Not exactly on it: the corner moves with the mouse and not to it.
            val grip = Offset(6f, -5f)
            onAllNodes(isRoot())[0].performMouseInput {
                moveTo(at + away + grip)
                press()
                for (i in 1..10) moveTo(at + away * (1 - i / 10f) + grip)
            }
            waitForIdle()
            assertEquals(spot.x, corners.list[corner].x, 0.002f)
            assertEquals(spot.y, corners.list[corner].y, 0.002f)
            onNodeWithContentDescription("What is moved, larger").assertExists()
            val screen = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
            if (corner == 0) ScreenRender.save(screen, "70-zoom-colours-$sharp")
            val view = enlargedAt(at, 148f, Size(w.toFloat(), h.toFloat()), byMouse = true, gap = 30f)
            // Close around the middle of the larger view, between the arms of the cross, the four colours meet.
            for ((i, way) in listOf(Offset(-5f, -5f), Offset(5f, -5f), Offset(-5f, 5f), Offset(5f, 5f)).withIndex()) {
                val seen = screen.getRGB((view.center.x + way.x).toInt(), (view.center.y + way.y).toInt())
                assertTrue("corner $corner, sharp $sharp, colour $i: ${Integer.toHexString(seen)}", near(seen, names[i].rgb))
            }
            onAllNodes(isRoot())[0].performMouseInput { release() }
            waitForIdle()
            onNodeWithContentDescription("What is moved, larger").assertDoesNotExist()
        }
    }

    /** Which of the four colours is towards ([x], [y]) from where they meet, on a photo that is shown turned. */
    private fun colourAt(x: Float, y: Float, turns: Int): Int =
        Spot(0.5f + x / 100, 0.5f + y / 100).onTurned(-turns).let { names[(if (it.x < 0.5f) 0 else 1) + (if (it.y < 0.5f) 0 else 2)].rgb }

    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    @Test
    fun aTurnedPhotoIsDraggedAsItIsSeen() {
        val (w, h) = 1000 to 700
        val meets = Spot(0.25f, 0.625f) // Exactly between two pixels.
        val photo = fourColours(800, 600, meets.x, meets.y).toComposeImageBitmap()
        // Every corner, and then every side, comes to where the colours meet.
        for (turns in 0..3) for (grip in 0..7) if ((turns + grip) % 2 == 0) runDesktopComposeUiTest(w, h) {
            val (pw, ph) = if (turns % 2 == 0) h * 4 / 3f to h.toFloat() else h * 3 / 4f to h.toFloat()
            fun at(spot: Spot) = Offset((w - pw) / 2 + spot.x * pw, spot.y * ph)
            // All as it is seen on the screen.
            val seen = meets.onTurned(turns)
            val before = Corners(Spot(0.1f, 0.1f), Spot(0.9f, 0.1f), Spot(0.9f, 0.9f), Spot(0.1f, 0.9f))
            var corners by mutableStateOf(before.onTurned(-turns))
            setContent { ScancadeTheme { CornerEditor(photo, "Photo", corners, { corners = it }, Modifier.fillMaxSize(), turns, byMouse = true) } }
            val side = grip - 4
            val from = if (side < 0) at(before.list[grip]) else (at(before.list[side]) + at(before.list[(side + 1) % 4])) / 2f
            // A side goes only up and down, or only to the left and right, however the mouse moves.
            val to = if (side < 0) at(seen) else if (side % 2 == 0) Offset(from.x, at(seen).y) else Offset(at(seen).x, from.y)
            onAllNodes(isRoot())[0].performMouseInput {
                moveTo(from)
                press()
                for (i in 1..10) moveTo(from + (to - from) * (i / 10f) + if (side < 0) Offset.Zero else if (side % 2 == 0) Offset(4f * i, 0f) else Offset(0f, 4f * i))
            }
            waitForIdle()
            val name = "turned $turns times, grip $grip"
            val now = corners.onTurned(turns)
            val moved = if (side < 0) listOf(grip) else listOf(side, (side + 1) % 4)
            for (i in 0..3) {
                val want = when {
                    i !in moved -> before.list[i]
                    side < 0 -> seen
                    side % 2 == 0 -> Spot(before.list[i].x, seen.y)
                    else -> Spot(seen.x, before.list[i].y)
                }
                assertEquals("$name, corner $i across", want.x, now.list[i].x, 0.002f)
                assertEquals("$name, corner $i down", want.y, now.list[i].y, 0.002f)
            }
            val screen = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
            if (turns == 1 && grip in listOf(1, 7)) ScreenRender.save(screen, "70-zoom-turned-$grip")
            val view = enlargedAt(to, 148f, Size(w.toFloat(), h.toFloat()), byMouse = true, gap = 30f)
            for (way in listOf(Offset(-5f, -5f), Offset(5f, -5f), Offset(-5f, 5f), Offset(5f, 5f))) {
                // Along the side the colours meet somewhere else; across it they are the ones there.
                val off = to - at(seen)
                val expected = colourAt(if (kotlin.math.abs(off.x) > 1) off.x.coerceIn(-9f, 9f) else way.x, if (kotlin.math.abs(off.y) > 1) off.y.coerceIn(-9f, 9f) else way.y, turns)
                val there = screen.getRGB((view.center.x + way.x).toInt(), (view.center.y + way.y).toInt())
                assertTrue("$name, $way: ${Integer.toHexString(there)}", near(there, expected))
                // The photo itself is turned the same way, a little beside the frame.
                val place = to + way * 4f
                val plain = screen.getRGB(place.x.toInt(), place.y.toInt())
                val onFrame = (0..3).any { i ->
                    val (a, b) = at(now.list[i]) to at(now.list[(i + 1) % 4])
                    val along = b - a
                    kotlin.math.abs(along.x * (place.y - a.y) - along.y * (place.x - a.x)) / along.getDistance() < 5
                }
                if (!onFrame && !view.inflate(6f).contains(place)) assertTrue("$name, photo at $way: ${Integer.toHexString(plain)}", near(plain, expected))
            }
            onAllNodes(isRoot())[0].performMouseInput { release() }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun canBeLeftOut() = runDesktopComposeUiTest(800, 600) {
        var corners by mutableStateOf(Corners.DEFAULT)
        val photo = fourColours(400, 300, 0.5f, 0.5f).toComposeImageBitmap()
        setContent { ScancadeTheme { CornerEditor(photo, "Photo", corners, { corners = it }, Modifier.fillMaxSize(), zoom = false, byMouse = true) } }
        onAllNodes(isRoot())[0].performMouseInput {
            moveTo(Offset(60f, 60f))
            press()
            moveTo(Offset(160f, 160f))
        }
        waitForIdle()
        assertTrue(onAllNodesWithContentDescription("What is moved, larger").fetchSemanticsNodes().isEmpty())
        assertTrue(corners.list[0].x > Corners.DEFAULT.list[0].x + 0.05f)
        onAllNodes(isRoot())[0].performMouseInput { release() }
    }

    /** Wherever the corner is, and on any size of screen. */
    @Test
    fun neverCoversTheCornerNorLeavesTheScreen() {
        for ((w, h) in listOf(264 to 180, 264 to 420, 304 to 380, 355 to 700, 560 to 120, 744 to 1000, 900 to 500, 1600 to 900)) for (byMouse in listOf(false, true)) {
            if (byMouse && w < 400) continue // The desktop's window is never that narrow.
            val stage = Size(w.toFloat(), h.toFloat())
            for (i in 0..40) for (j in 0..40) {
                val corner = Offset(w * i / 40f, h * j / 40f)
                val view = enlargedAt(corner, 148f, stage, byMouse, 30f)
                val name = "$w × $h, mouse $byMouse, corner $corner: $view"
                assertTrue(name, view.left >= 0f && view.top >= 0f && view.right <= w + 0.01f && view.bottom <= h + 0.01f)
                assertTrue(name, view.width >= 100f)
                assertTrue(name, !view.inflate(5f).contains(corner))
            }
        }
    }
}
