package com.scancade.scanner.idphoto

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.TestApp
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.withResolution
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Spot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class SheetMakerTest {

    private val app: TestApp = ApplicationProvider.getApplicationContext()
    private val maker get() = app.container.sheetMaker

    private fun file(picture: Bitmap, orientation: Int = ExifInterface.ORIENTATION_NORMAL): String {
        val file = File.createTempFile("photo", ".jpg")
        ImageProcessor.save(picture, file, 97)
        if (orientation != ExifInterface.ORIENTATION_NORMAL) {
            ExifInterface(file.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation"); saveAttributes() }
        }
        return file.path
    }

    /** Red, green, blue and yellow, clockwise from the top left. */
    private fun quarters(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).forEachIndexed { i, colour ->
            val (left, top) = (if (i == 1 || i == 2) w / 2f else 0f) to (if (i >= 2) h / 2f else 0f)
            canvas.drawRect(left, top, left + w / 2f, top + h / 2f, Paint().apply { color = colour })
        }
    }

    private fun colourAt(picture: Bitmap, x: Float, y: Float): String {
        val c = picture.getPixel((x * picture.width).toInt(), (y * picture.height).toInt())
        val near = mapOf("red" to Color.RED, "green" to Color.GREEN, "blue" to Color.BLUE, "yellow" to Color.YELLOW, "white" to Color.WHITE)
        return near.minBy { (_, of) -> abs(Color.red(c) - Color.red(of)) + abs(Color.green(c) - Color.green(of)) + abs(Color.blue(c) - Color.blue(of)) }.key
    }

    private fun corners(picture: Bitmap) = listOf(0.2f to 0.2f, 0.8f to 0.2f, 0.8f to 0.8f, 0.2f to 0.8f).map { (x, y) -> colourAt(picture, x, y) }

    private fun make(plan: SheetPlan, format: ExportFormat, photo: String = file(Pictures.portrait()), frame: PhotoFrame = PhotoFrame(0.5f, 0.4f, 0.7f)): ExportResult =
        runBlocking { maker.make(photo, frame, plan, format) }

    @Test
    fun aPdfHasTheRealSizeAndHoldsThePhotoOncePerSize() {
        val made = make(SheetPlan(PhotoPaper.LETTER, false, mapOf(PhotoSize.TWO to 6, PhotoSize.PASSPORT to 3)), ExportFormat.PDF)
        assertEquals(listOf("ID photos Letter.pdf"), made.files.map { it.name })
        val text = made.files.single().readText(Charsets.ISO_8859_1)
        assertTrue(text.contains("/MediaBox [0 0 612.00 792.00]") && text.contains("/Count 1"))
        assertEquals(2, Regex("/Subtype /Image").findAll(text).count())
        // Two inches are 144 points, 3.5 x 4.5 cm are 99.21 x 127.56.
        assertEquals(6, Regex("q 144\\.00 0 0 144\\.00 ").findAll(text).count())
        assertEquals(3, Regex("q 99\\.21 0 0 127\\.56 ").findAll(text).count())
        // The first photo starts at the border: 6 mm from the left and from the top.
        assertTrue(text.contains("q 144.00 0 0 144.00 17.01 630.99 cm"))
        assertTrue("small enough to send", made.files.single().length() < 1_500_000)
    }

    @Test
    fun aJpgHasThePixelsAndSaysHowManyGoToAnInch() {
        val made = make(SheetPlan(PhotoPaper.R4, true, mapOf(PhotoSize.TWO to 8)), ExportFormat.JPEG)
        assertEquals(listOf("ID photos 4R_1.jpg", "ID photos 4R_2.jpg"), made.files.map { it.name })
        assertEquals("ID photos 4R", made.folder)
        for (file in made.files) {
            assertEquals(1200 to 1800, ImageProcessor.sizeOf(file.path))
            val bytes = file.readBytes()
            assertEquals("JFIF", String(bytes, 6, 4, Charsets.US_ASCII))
            assertArrayEquals("300 to an inch, both ways", byteArrayOf(1, 1, 44, 1, 44), bytes.copyOfRange(13, 18))
            // Written once, not twice.
            assertEquals(1, Regex("JFIF").findAll(String(bytes, 0, 400, Charsets.ISO_8859_1)).count())
        }
        val second = BitmapFactory.decodeFile(made.files[1].path)
        assertEquals("nothing below the last two photos", "white", colourAt(second, 0.5f, 0.7f))
    }

    @Test
    fun cutsOutWhatIsInTheFrameHoweverThePhotoWasStoredOrTurned() {
        val usual = listOf("red", "green", "blue", "yellow")
        val whole = PhotoFrame(0.5f, 0.5f, 1f)
        assertEquals(usual, corners(SheetMaker.cutOut(file(quarters(900, 900)), whole)))
        // Stored lying on its side, as phones do, with a note to turn it to the right.
        assertEquals(listOf("yellow", "red", "green", "blue"), corners(SheetMaker.cutOut(file(quarters(900, 1200), ExifInterface.ORIENTATION_ROTATE_90), whole)))
        // Turned once by hand, and only the top left quarter of what is seen then.
        val turned = SheetMaker.cutOut(file(quarters(900, 1200)), PhotoFrame(0.25f, 0.25f, 0.4f, turns = 1))
        assertEquals(List(4) { "yellow" }, corners(turned))
        assertEquals("square", turned.width.toFloat(), turned.height.toFloat(), 1f)
    }

    @Test
    fun narrowPhotosAreTheMiddleOfTheFrame() {
        val head = quarters(1200, 1200)
        val passport = SheetMaker.sized(head, PhotoSize.PASSPORT, 300)
        assertEquals(413 to 531, passport.width to passport.height)
        assertEquals(listOf("red", "green", "blue", "yellow"), corners(passport))
        assertEquals("never larger than the photo is", 1200, SheetMaker.sized(head, PhotoSize.WALLET, 600).height)
        assertFalse("the photo itself stays usable", head.isRecycled)
    }

    @Test
    fun aSeeThroughPhotoGetsAWhiteBackground() {
        val file = File.createTempFile("photo", ".png")
        val clear = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).also { Canvas(it).drawCircle(300f, 300f, 100f, Paint().apply { color = Color.RED }) }
        ImageProcessor.save(clear, file, kind = Bitmap.CompressFormat.PNG)
        val head = SheetMaker.cutOut(file.path, PhotoFrame(0.5f, 0.5f, 1f))
        assertEquals("white" to "red", colourAt(head, 0.05f, 0.05f) to colourAt(head, 0.5f, 0.5f))
    }

    @Test
    fun oddlyShapedPhotosWorkToo() {
        for ((w, h) in listOf(6000 to 160, 160 to 6000, 150 to 150)) {
            val made = make(SheetPlan(counts = PhotoSize.entries.associateWith { 1 }), ExportFormat.PDF, file(quarters(w, h)), PhotoFrame.around(null, w, h))
            assertTrue("$w x $h", made.files.single().length() > 5_000)
        }
    }

    @Test
    fun aFileWithoutTheNoteGetsOne() {
        val plain = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDB.toByte(), 0, 4, 1, 2)
        val noted = withResolution(plain, 300)
        assertEquals(plain.size + 18, noted.size)
        assertArrayEquals(noted, withResolution(noted, 300))
    }

    @Test
    fun saysWhatIsWrongAndLeavesNothingBehind() {
        fun problem(work: () -> Unit) = try { work(); "" } catch (e: IOException) { e.message }
        assertEquals("Choose at least one photo to print.", problem { make(SheetPlan(counts = emptyMap()), ExportFormat.PDF) })
        val gone = File.createTempFile("photo", ".jpg").also { it.delete() }.path
        assertTrue(problem { make(SheetPlan(), ExportFormat.PDF, photo = gone)  }!!.contains("could not be read"))
        assertEquals(0, File(app.cacheDir, "exports").walk().count { it.isFile })
    }

    @Test
    fun framesTheDrawnPerson() {
        // The eyes of the made-up person, whose head should fill the oval.
        val frame = PhotoFrame.around(Eyes(Spot(0.5f, 0.36f), 0.16f), 1500, 2000)
        val head = SheetMaker.cutOut(file(Pictures.portrait()), frame)
        System.getenv("SCANCADE_SHOTS")?.let { ImageProcessor.save(head, File(it, "id-head.png"), kind = Bitmap.CompressFormat.PNG) }
        assertTrue("$frame", frame.side in 0.6f..1f)
        System.getenv("SCANCADE_SHOTS")?.let { folder ->
            val plan = SheetPlan(PhotoPaper.A4, false, mapOf(PhotoSize.TWO to 4, PhotoSize.ONE to 8, PhotoSize.PASSPORT to 5, PhotoSize.WALLET to 2, PhotoSize.ONE_AND_HALF to 3))
            for (format in listOf(ExportFormat.PDF, ExportFormat.JPEG)) make(plan, format, frame = frame).files.forEach { it.copyTo(File(folder, "id-sheet.${it.extension}"), overwrite = true) }
        }
    }
}
