package com.scancade.scanner.imaging

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.sign.PlacedMark
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BookWorkTest {

    private val book = MadeUpBook(5)

    private fun file(photo: Pixels) = File.createTempFile("book", ".jpg").also {
        ImageProcessor.save(Bitmap.createBitmap(photo.argb, photo.w, photo.h, Bitmap.Config.ARGB_8888), it)
    }

    private fun open(photo: File, turns: Int? = 0, split: Boolean? = null, before: Int? = null) = runBlocking {
        BookWork.open(photo.path, null, split, before, { turns }, { File.createTempFile("page", ".jpg") })
    }

    /** How much of the ink of the made-up page there is on the one that was cut out, at the same places. */
    private fun fits(page: BookPage, book: MadeUpBook, side: Int): Float {
        val cut = ImageProcessor.decode(page.path)
        val photo = book.photo()
        var right = 0
        var all = 0
        for (v in 3..97) for (u in 5..95) {
            val from = book.at(side, u / 100f, v / 100f)
            val real = photo.argb[(from.y * photo.h).toInt() * photo.w + (from.x * photo.w).toInt()] and 255
            if (real > 90) continue
            all++
            if ((-2..2).any { d -> Color.blue(cut.getPixel(u * cut.width / 100 + d, v * cut.height / 100)) < 110 }) right++
        }
        cut.recycle()
        return right / all.toFloat()
    }

    @Test
    fun cutsAPhotoIntoTheLeftAndTheRightPage() {
        val shot = open(file(book.photo()))
        assertTrue(shot.isSplit)
        shot.pages.forEachIndexed { side, page ->
            val (w, h) = ImageProcessor.sizeOf(page.path)!!
            assertTrue("$w x $h", h > w && w > 500)
            val fits = fits(page, book, side)
            val other = fits(page, book, 1 - side)
            assertTrue("page $side: $fits, the other one $other", fits > 0.75f && fits > other + 0.25f)
        }
    }

    @Test
    fun theLeftPageStaysTheFirstWhateverTheWayItWasPhotographed() {
        val sideways = open(file(book.photo().turnedRight()), turns = 3)
        assertEquals(2, sideways.pages.size)
        assertTrue(fits(sideways.pages[0], book, 0) > 0.75f)
        assertTrue(fits(sideways.pages[1], book, 1) > 0.75f)
        val upsideDown = open(file(book.photo().turnedRight().turnedRight()), turns = 2)
        assertTrue(fits(upsideDown.pages[0], book, 0) > 0.75f)
        // Without any text to go by, it is taken to lie like the pages before.
        val pictures = open(file(book.photo().turnedRight()), turns = null, before = 3)
        assertEquals(3, pictures.turns)
        assertTrue(fits(pictures.pages[0], book, 0) > 0.75f)
    }

    /** A cover: one page, taller than wide. */
    private fun cover(): Pixels {
        val photo = Pixels(1200, 1600)
        for (y in 0 until photo.h) for (x in 0 until photo.w) {
            val inside = x in 220 until 980 && y in 250 until 1350
            val print = inside && (y / 40) % 3 == 0 && x in 300 until 900 && (x / 9) % 4 != 0
            photo.argb[y * photo.w + x] = if (print) 0xFF222222.toInt() else if (inside) 0xFFE8E0D0.toInt() else 0xFF3A5A40.toInt()
        }
        return photo
    }

    @Test
    fun aCoverIsOnePageUnlessToldOtherwise() {
        val photo = file(cover())
        val shot = open(photo)
        assertFalse(shot.isSplit)
        assertNull(shot.pages[0].foldAt)
        val (w, h) = ImageProcessor.sizeOf(shot.pages[0].path)!!
        assertEquals(1100 / 760f, h / w.toFloat(), 0.06f)
        // Bound at the top, like a notepad: the upper half comes first.
        val pad = open(photo, split = true)
        assertEquals(2, pad.pages.size)
        assertTrue(pad.pages[0].corners.list.all { it.y < 0.55f })
        assertTrue(pad.pages[1].corners.list.all { it.y > 0.45f })
        assertTrue(pad.pages[0].corners.topLeft.y < pad.pages[0].corners.bottomLeft.y)
        // And a book that is to stay in one piece does.
        assertEquals(1, open(file(book.photo()), split = false).pages.size)
    }

    @Test
    fun aPhotoOfAnythingStillGivesPages() {
        val shot = open(file(Pixels(800, 600, IntArray(800 * 600) { 0xFFF0F0F0.toInt() })), turns = null)
        assertEquals(2, shot.pages.size)
        for (page in shot.pages) assertNotNull(ImageProcessor.sizeOf(page.path))
    }

    @Test
    fun whatWasFoundCanBeNotedAndReadAgain() {
        val shot = open(file(book.photo()), turns = null)
        val old = shot.pages[1]
        val marks = listOf(PlacedMark("/data/a file.png", 0.5f, 0.25f, 0.3f, 0.4f, 15f), PlacedMark("/data/b.png", 0.1f, 0.2f, 0.3f, 1f))
        val changed = BookShot(listOf(shot.pages[0], BookPage(old.path, old.corners, old.foldAt, PageEdges.of(List(4) { FloatArray(PageEdges.SAMPLES) { 0.01f } }), true, PageFilter.INVERT, marks)), null)
        val read = BookShot.parse(changed.asText())!!
        assertEquals(changed.asText(), read.asText())
        assertEquals(PageFilter.INVERT, read.pages[1].filter)
        assertTrue(read.pages[1].isBlurry)
        assertEquals(marks, read.pages[1].marks)
        assertEquals(emptyList<PlacedMark>(), read.pages[0].marks)
        assertNull(read.turns)
        for (broken in listOf("", "0", "0\nx", "0\n" + changed.asText().lines()[1].dropLast(4).replace("|", "")))
            assertNull(broken, BookShot.parse(broken))
        File(old.path).delete()
        assertNull("a page is gone", BookShot.parse(changed.asText()))
    }
}
