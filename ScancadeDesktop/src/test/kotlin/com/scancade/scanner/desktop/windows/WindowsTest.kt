package com.scancade.scanner.desktop.windows

import com.scancade.scanner.desktop.MadeUpPerson
import com.scancade.scanner.desktop.camera.CameraInfo
import com.scancade.scanner.desktop.camera.CameraProblem
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrWord
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What Scancade asks of Windows itself, tried on the Windows that the tests run on. */
class WindowsTest {

    private fun picture(w: Int, h: Int, draw: java.awt.Graphics2D.() -> Unit) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().run {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            color = Color.WHITE
            fillRect(0, 0, w, h)
            draw()
            dispose()
        }
    }

    private fun BufferedImage.raster() = Raster(width, height, getRGB(0, 0, width, height, null, 0, width))

    @Test
    fun readsTextWithItsPlace() {
        val reader = WindowsRecognition.text
        assumeTrue("this Windows has no text recognition", reader != null)
        val page = picture(1600, 1000) {
            color = Color.BLACK
            font = Font("Arial", Font.PLAIN, 48)
            drawString("CITY LIBRARY", 100, 150)
            drawString("Contact juan@example.com", 100, 400)
        }.raster()
        val lines = reader!!.read(page)
        assertEquals(listOf("CITY LIBRARY", "Contact juan@example.com"), lines.map { it.text })
        val word = lines[0].words[0].box
        assertTrue(abs(word.left - 100) < 12 && abs(word.bottom - 150) < 12 && word.height in 25f..60f, "$word")
        assertEquals(emptyList(), reader.read(Raster.filled(900, 700, -1)), "an empty page")
        assertEquals(emptyList(), reader.read(Raster.filled(1, 1, -1)), "hardly a picture")
        // Larger than what Windows takes: the places still belong to the picture given.
        val large = picture(6000, 3000) { color = Color.BLACK; font = Font("Arial", Font.PLAIN, 200); drawString("LARGE", 3000, 2000) }.raster()
        assertTrue(abs(reader.read(large).single().box.left - 3000) < 60)
    }

    @Test
    fun aNumberSplitAfterItsOneIsPutTogether() {
        /** Each text with how far it is from the one before, in heights of a letter. */
        fun read(vararg words: Pair<Float, String>): String {
            var x = 0f
            return WindowsRecognition.joined(words.map { (gap, text) ->
                val left = x + gap * 30
                x = left + text.length * 20
                OcrWord(text, Box(left, 0f, x, 30f))
            }).joinToString(" ") { it.text }
        }
        assertEquals("12/18/2026", read(0f to "1", 0.3f to "2/18/2026"))
        assertEquals("PHP 1,245.50", read(0f to "PHP", 0.6f to "I", 0.4f to ",245.50"))
        assertEquals("1,245.50 12.50", read(0f to "l,245.50", 0.6f to "|2.50"))
        // Real spaces, and letters that are letters.
        assertEquals("1 2 3 5678", read(0f to "1", 0.6f to "2", 0.6f to "3", 0.5f to "5678"))
        assertEquals("I 5 Il I5 A1 2", read(0f to "I", 0.6f to "5", 0.6f to "Il", 0.6f to "I5", 0.6f to "A1", 0.3f to "2"))
    }

    @Test
    fun findsTheEyesOfAPerson() {
        assumeTrue("this Windows finds no faces", isWindows)
        for ((w, h, x, y, head) in listOf(listOf(1280, 720, 640, 302, 360), listOf(1920, 1080, 700, 500, 420), listOf(1200, 1600, 600, 640, 700), listOf(640, 480, 330, 200, 210))) {
            val eyes = WindowsRecognition.faces.find(MadeUpPerson.portrait(w, h, x.toDouble(), y.toDouble(), head.toDouble()).raster())
            assertNotNull(eyes, "a face in $w x $h")
            assertTrue(abs(eyes.middle.x * w - x) < 0.05 * head && abs(eyes.middle.y * h - y) < 0.05 * head, "between the eyes, in heads: ${(eyes.middle.x * w - x) / head}, ${(eyes.middle.y * h - y) / head}")
            assertTrue(abs(eyes.distance * w / head - 0.27) < 0.05, "heads apart: ${eyes.distance * w / head}")
        }
    }

    @Test
    fun noFaceIsFoundWhereThereIsNone() {
        assertNull(WindowsRecognition.faces.find(Raster.filled(600, 400, -1)))
        assertNull(WindowsRecognition.faces.find(Raster.filled(3, 3, -1)))
    }

    @Test
    fun listsTheCamerasOfThisComputer() {
        val cameras = WindowsCameras.list()
        assertTrue(cameras.all { it.id.isNotBlank() && it.name.isNotBlank() })
        assertFailsWith<CameraProblem.Unplugged> { WindowsCameras.open(CameraInfo("a camera that was unplugged", "Gone")) }
    }

    /** The rest of the way that pictures of a camera take, with a film in the ways that webcams send them. */
    @Test
    fun picturesArriveTheRightWayUpInTheirColours() {
        val shown = List(5) { i ->
            picture(642, 362) {
                color = Color(200, 30, 30); fillRect(0, 0, 321, 181)
                color = Color(30, 160, 40); fillRect(321, 0, 321, 181)
                color = Color(30, 50, 190); fillRect(0, 181, 321, 181)
                color = Color(40 * i, 40 * i, 40 * i); fillRect(321, 181, 321, 181)
            }
        }
        for (kind in MadeUpFilm.Kind.entries) {
            val file = Files.createTempFile("scancade-film", ".avi")
            try {
                Files.write(file, MadeUpFilm.of(shown, kind))
                WindowsCameras.openFilm(file).use { frames ->
                    assertEquals(642 to 362, frames.width to frames.height, "$kind")
                    val pixels = IntArray(642 * 362)
                    var seen = 0
                    while (frames.next(pixels)) {
                        for ((x, y, colour) in listOf(Triple(100, 60, 0xC81E1E), Triple(500, 60, 0x1EA028), Triple(100, 300, 0x1E32BE), Triple(500, 300, 0x282828 * seen))) {
                            val got = pixels[y * 642 + x]
                            assertEquals(0xFF, got ushr 24, "not see-through")
                            for (shift in listOf(0, 8, 16)) assertTrue(abs(((got shr shift) and 0xFF) - ((colour shr shift) and 0xFF)) < 16, "$kind frame $seen at $x,$y: %06X instead of %06X".format(got and 0xFFFFFF, colour))
                        }
                        seen++
                    }
                    assertEquals(5, seen, "$kind")
                    assertFalse(frames.next(pixels))
                }
            } finally {
                assertTrue(Files.deleteIfExists(file), "Windows has let go of it")
            }
        }
    }

    @Test
    fun choosesTheSharpestPicturesThatStillMove() {
        fun offer(w: Int, h: Int, perSecond: Float) = WindowsCameras.Offer(0, w, h, perSecond)
        assertEquals(offer(1920, 1080, 30f), WindowsCameras.best(listOf(offer(640, 480, 30f), offer(1920, 1080, 30f), offer(1920, 1080, 60f), offer(1920, 1080, 5f), offer(1280, 720, 60f))))
        assertEquals(offer(3264, 2448, 15f), WindowsCameras.best(listOf(offer(1920, 1080, 30f), offer(3264, 2448, 15f), offer(8000, 6000, 30f))))
        assertEquals(offer(640, 480, 5f), WindowsCameras.best(listOf(offer(640, 480, 5f), offer(320, 240, 5f))))
        assertNull(WindowsCameras.best(emptyList()))
    }
}
