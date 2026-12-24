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
            onNodeWithContentDescription("The corner, larger").assertExists()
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
            onNodeWithContentDescription("The corner, larger").assertDoesNotExist()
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
        assertTrue(onAllNodesWithContentDescription("The corner, larger").fetchSemanticsNodes().isEmpty())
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
