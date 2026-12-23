package com.scancade.scanner.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class ImageProcessorTest {

    @get:Rule val folder = TemporaryFolder()

    /** White page, its top-left quarter red, so that turns and flips show. */
    private fun picture(w: Int, h: Int): File {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawRect(0f, 0f, w / 2f, h / 2f, Paint().apply { color = Color.RED })
        }
        return folder.newFile().also { ImageProcessor.save(bitmap, it) }
    }

    private fun isRed(c: Int) = Color.red(c) > 180 && Color.green(c) < 80

    @Test
    fun keepsEveryPixelOfAHighDefinitionPage() {
        val file = picture(2252, 3374)
        val page = ImageProcessor.decode(file.path)
        assertEquals(2252 to 3374, page.width to page.height)
        val turned = ImageProcessor.rotate(page, 90f)
        assertEquals(3374 to 2252, turned.width to turned.height)
        assertTrue("the corner goes to the top right", isRed(turned.getPixel(3300, 60)) && !isRed(turned.getPixel(60, 60)))
    }

    @Test
    fun everyFilterKeepsTheSize() {
        val page = ImageProcessor.decode(picture(700, 901).path)
        for (filter in PageFilter.entries) {
            val out = ImageProcessor.applyFilter(page, filter)
            assertEquals("$filter", 700 to 901, out.width to out.height)
            assertEquals("$filter", 255, Color.alpha(out.getPixel(699, 900)))
        }
    }

    @Test
    fun scalesOnlyWhatIsTooLarge() {
        val file = picture(1500, 1000)
        assertEquals(1500, ImageProcessor.decode(file.path, 1800).width)
        val small = ImageProcessor.decode(file.path, 600)
        assertEquals(600 to 400, small.width to small.height)
    }

    @Test
    fun cutsThePageOutOfAPhotoStoredSideways() {
        // Phones store portrait photos lying down, with a note to turn them. The red corner is top left
        // in the stored picture, and so top right once it is turned a quarter to the right.
        val file = picture(1200, 800)
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        assertEquals(800 to 1200, ImageProcessor.uprightSizeOf(file.path))
        val whole = Corners(Spot(0f, 0f), Spot(1f, 0f), Spot(1f, 1f), Spot(0f, 1f))
        val upright = ImageProcessor.flatten(file.path, whole)
        assertEquals(800 to 1200, upright.width to upright.height)
        assertTrue(isRed(upright.getPixel(700, 100)))
        assertFalse(isRed(upright.getPixel(100, 100)) || isRed(upright.getPixel(700, 1100)))

        val again = ImageProcessor.flatten(file.path, whole.turned())
        assertEquals(1200 to 800, again.width to again.height)
        assertTrue("turned once more, it is bottom right", isRed(again.getPixel(1100, 700)))

        val out = folder.newFile()
        ImageProcessor.cutOut(file.path, Corners(Spot(.5f, 0f), Spot(1f, 0f), Spot(1f, .5f), Spot(.5f, .5f)), out)
        assertEquals(400 to 600, ImageProcessor.sizeOf(out.path))
        assertTrue(isRed(ImageProcessor.decode(out.path).getPixel(200, 300)))
    }

    @Test
    fun seeThroughPngsLieOnWhite() {
        val drawing = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
        Canvas(drawing).apply {
            drawRect(100f, 100f, 200f, 200f, Paint().apply { color = Color.BLACK })
            drawRect(200f, 100f, 300f, 200f, Paint().apply { color = Color.argb(128, 0, 0, 0) })
        }
        val file = folder.newFile("drawing.png").also { ImageProcessor.save(drawing, it, kind = Bitmap.CompressFormat.PNG) }
        for (size in listOf(6000, 300)) {
            val read = ImageProcessor.decode(file.path, size)
            val k = read.width / 400f
            fun light(x: Int, y: Int) = Color.red(read.getPixel((x * k).toInt(), (y * k).toInt()))
            assertFalse(read.hasAlpha())
            assertEquals(255, light(20, 300))
            assertEquals(0, light(150, 150))
            assertTrue("half see-through is grey", light(250, 150) in 120..135)
        }
    }

    @Test
    fun reportsWhatIsNotAPicture() {
        val file = folder.newFile().apply { writeText("not a picture") }
        assertNull(ImageProcessor.sizeOf(file.path))
        assertTrue(runCatching { ImageProcessor.decode(file.path) }.exceptionOrNull() is IOException)
    }

    /** How far a usual line of text is from level on a page, as a share of its height. */
    private fun waviness(page: Bitmap): Float {
        val light = IntArray(page.width * page.height).also { page.getPixels(it, 0, page.width, 0, 0, page.width, page.height) }
        for (i in light.indices) light[i] = luminance(light[i])
        val lines = TextLines.find(light, page.width, page.height).filter { it.last().x - it.first().x > 0.5f }
        assertTrue("${lines.size} lines", lines.size > 20)
        return lines.map { line -> line.maxOf { it.y } - line.minOf { it.y } }.sorted()[lines.size / 2]
    }

    @Test
    fun flattensAPhotoOfABentPage() {
        val photo = Pictures.photoOf(BentPaper(), folder.newFile())
        val corners = ImageProcessor.findPage(photo.path)
        val shape = ImageProcessor.shapeOf(photo.path, corners)
        val before = waviness(ImageProcessor.flatten(photo.path, corners))
        val page = ImageProcessor.flatten(photo.path, shape)
        assertTrue("from $before to ${waviness(page)}", before > 0.015f && waviness(page) < 0.003f)
        assertEquals("A4 again", 1.4142f, page.height / page.width.toFloat(), 0.01f)
        assertTrue("no table in the corners", listOf(3 to 3, page.width - 4 to 3, 3 to page.height - 4, page.width - 4 to page.height - 4).all { (x, y) -> Color.red(page.getPixel(x, y)) > 190 })

        val flat = Pictures.photoOf(BentPaper(arch = 0.0), folder.newFile())
        assertNull("a flat page isn't touched", ImageProcessor.shapeOf(flat.path, ImageProcessor.findPage(flat.path)).bend)
    }

    @Test
    fun aPageSavedWithoutFlatteningCanBeFlattenedLater() {
        val papers = listOf(Triple(BentPaper(), 1500, 2000), Triple(BentPaper(arch = -50.0, pitch = 20.0, roll = -5.0), 1500, 2000), Triple(BentPaper(), 3000, 4000))
        for ((paper, w, h) in papers) {
            val photo = Pictures.photoOf(paper, folder.newFile(), w, h)
            val saved = folder.newFile().also { ImageProcessor.cutOut(photo.path, ImageProcessor.findPage(photo.path), it) }
            val shape = ImageProcessor.shapeOf(saved.path, Corners.WHOLE, earlier = true)
            assertTrue("bent", shape.bend != null)
            val before = ImageProcessor.decode(saved.path)
            val page = ImageProcessor.flatten(saved.path, shape)
            assertTrue("from ${waviness(before)} to ${waviness(page)}", waviness(page) < waviness(before) / 3)
            // Its proportions can't be found again without the photo, so they stay as saved.
            assertEquals("as saved, at $w x $h", before.height / before.width.toFloat(), page.height / page.width.toFloat(), 0.005f)
        }

        val photo = Pictures.photoOf(BentPaper(), folder.newFile())
        val flat = folder.newFile().also { ImageProcessor.cutOut(photo.path, ImageProcessor.shapeOf(photo.path, ImageProcessor.findPage(photo.path)), it) }
        assertNull("flattened before, so nothing more to do", ImageProcessor.shapeOf(flat.path, Corners.WHOLE, earlier = true).bend)
    }

    @Test
    fun whereNoPageCanBeSeenTheFrameLeansLikeTheText() {
        val text = Bitmap.createBitmap(1500, 2000, Bitmap.Config.ARGB_8888)
        Canvas(text).apply {
            drawColor(Color.WHITE)
            rotate(7f, 750f, 1000f)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f }
            for (i in 0 until 25) drawText("Nothing but text from edge to edge, line number ${i + 1}", 300f, 500f + i * 45, ink)
        }
        val file = folder.newFile().also { ImageProcessor.save(text, it) }
        val (a, b) = ImageProcessor.findPage(file.path)
        assertEquals(7.0, Math.toDegrees(Math.atan2((b.y - a.y) * 2000.0, (b.x - a.x) * 1500.0)), 0.6)
    }
}