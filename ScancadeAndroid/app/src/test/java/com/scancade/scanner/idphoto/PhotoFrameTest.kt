package com.scancade.scanner.idphoto

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.min

class PhotoFrameTest {

    private val w = 3000
    private val h = 4000

    @Test
    fun framesTheHeadWhereItBelongs() {
        // Eyes 300 pixels apart: a head about 1095 pixels tall, with the eyes in its middle.
        val frame = PhotoFrame.around(Eyes(Spot(0.5f, 0.4f), 0.1f), w, h)
        val side = frame.side * w
        val headTop = 0.4f * h - 1095 / 2f
        assertEquals(PhotoFrame.HEAD_TOP, (headTop - frame.top(w, h) * h) / side, 0.01f)
        assertEquals(PhotoFrame.HEAD_BOTTOM - PhotoFrame.HEAD_TOP, 1095 / side, 0.01f)
        assertEquals(0.5f, frame.x, 0.001f)
    }

    @Test
    fun staysOnThePhotoWhateverTheFingersDo() {
        val random = Random(3)
        fun number(limit: Float) = (random.nextFloat() * 2 - 1) * limit
        for ((w, h) in listOf(3000 to 4000, 4000 to 3000, 1000 to 1000, 40 to 900, 120 to 90)) {
            var frame = PhotoFrame.around(null, w, h)
            repeat(5000) {
                frame = frame.moved(number(3f), number(3f), 1 + number(0.9f), number(0.5f), number(0.5f), w, h)
                val c = frame.corners(w, h)
                assertTrue("$frame on $w x $h", frame.side in 0.08f..1f && frame.left(w, h) >= -0.0001f && frame.top(w, h) >= -0.0001f)
                assertTrue("$c on $w x $h", c.list.all { it.x in 0f..1f && it.y in 0f..1f })
                assertEquals("still square", (c.topRight.x - c.topLeft.x) * w, (c.bottomLeft.y - c.topLeft.y) * h, 0.02f * min(w, h))
            }
        }
    }

    @Test
    fun whatIsUnderTheFingersStaysThere() {
        val before = PhotoFrame(0.5f, 0.5f, 0.5f)
        val after = before.moved(panX = 0.05f, panY = -0.02f, zoom = 1.2f, spotX = 0.2f, spotY = -0.1f, w, h)
        fun placeOf(frame: PhotoFrame, x: Float, y: Float) = (frame.x * w + x * frame.side * w) to (frame.y * h + y * frame.side * w)
        val (x, y) = placeOf(before, 0.2f, -0.1f)
        val (newX, newY) = placeOf(after, 0.25f, -0.12f)
        assertEquals(x, newX, 0.5f)
        assertEquals(y, newY, 0.5f)
    }

    @Test
    fun cutsATurnedPhotoOutOfTheOriginal() {
        // The whole of a square photo, turned: the same corners that a turned page has.
        for (turns in 0..3) assertEquals(Corners.WHOLE.turned(turns), PhotoFrame(0.5f, 0.5f, 1f, turns).corners(500, 500))
        // The top left of what is seen after one turn to the right was the bottom left of the original.
        val c = PhotoFrame(0.25f, 0.25f, 0.5f, turns = 1).corners(500, 500)
        assertEquals(Corners(Spot(0f, 1f), Spot(0f, 0.5f), Spot(0.5f, 0.5f), Spot(0.5f, 1f)), c)
    }

    @Test
    fun aFaceAtTheEdgeStillGivesAUsableFrame() {
        for (eyes in listOf(Eyes(Spot(0f, 0f), 0.3f), Eyes(Spot(1f, 1f), 0.01f), Eyes(Spot(0.5f, 0.02f), 0.9f), Eyes(Spot(0.5f, 0.5f), 0f))) {
            val frame = PhotoFrame.around(eyes, w, h)
            assertTrue("$frame", frame.corners(w, h).isUsable() || frame.side < 0.1f)
            assertEquals(frame, frame.inside(w, h))
        }
    }
}
