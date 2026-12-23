package com.scancade.scanner.imaging

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.sqrt

/** IDs keep their colours, and photos of a screen can be read, whatever the filter. */
@RunWith(AndroidJUnit4::class)
class TrueColoursTest {

    private fun reader(bitmap: Bitmap) = RowReader { y, row -> bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1) }

    private fun levels(bitmap: Bitmap, left: Int, top: Int, w: Int, h: Int) =
        IntArray(w * h).also { bitmap.getPixels(it, 0, w, left, top, w, h) }.map(::luminance)

    private fun spread(levels: List<Int>) = levels.average().let { mean -> sqrt(levels.sumOf { (it - mean) * (it - mean) } / levels.size) }

    private fun off(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

    @Test
    fun anIdKeepsItsColoursUnderAYellowLamp() {
        val card = Pictures.card()
        val photo = Pictures.underALamp(card)
        for (filter in listOf(PageFilter.MAGIC, PageFilter.NO_SHADOWS)) {
            val out = ImageProcessor.applyFilter(photo, filter)
            for ((what, at) in mapOf("pale blue" to (12 to 550), "cream" to (960 to 550), "white" to (70 to 160), "face" to (175 to 290), "red" to (870 to 50), "blue" to (870 to 90))) {
                val (x, y) = at
                val (real, now) = card.getPixel(x, y) to out.getPixel(x, y)
                assertTrue("$filter, $what: ${Integer.toHexString(real)} became ${Integer.toHexString(now)}", off(real, now) <= 32)
            }
        }
    }

    @Test
    fun aWhiteReceiptShapedLikeACardStillTurnsWhite() {
        val receipt = Bitmap.createBitmap(631, 1000, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 1000) for (x in 0 until 631) setPixel(x, y, if (y % 40 in 10..14 && x in 60..500 && x % 12 < 8) Color.rgb(40, 38, 36) else Color.rgb(246, 246, 244))
        }
        val out = ImageProcessor.applyFilter(Pictures.underALamp(receipt), PageFilter.MAGIC)
        assertEquals("paper", Color.WHITE, out.getPixel(560, 700))
        assertTrue("ink", luminance(out.getPixel(62, 692)) < 40)
    }

    @Test
    fun theStripesOfAScreenGoAway() {
        val photo = Pictures.photoOfAScreen(dark = false)
        val smoother = ScreenSmoother.measure(photo.width, photo.height, reader(photo))
        assertNotNull("seen as a screen", smoother)
        // Right of the writing, where the screen is empty.
        fun dirt(bitmap: Bitmap) = spread(levels(bitmap, 900, 300, 180, 600))
        val before = dirt(photo)
        assertTrue("stripes in the photo: $before", before > 8)
        for (filter in listOf(PageFilter.MAGIC, PageFilter.BLACK_WHITE)) {
            val out = ImageProcessor.applyFilter(photo, filter)
            assertTrue("$filter: from $before to ${dirt(out)}", dirt(out) < 2.5)
            val text = levels(out, 100, 300, 500, 600)
            assertTrue("$filter: the writing is dark on white", text.min() < 60 && text.sorted()[text.size / 2] > 245)
        }
        for (filter in listOf(PageFilter.NO_SHADOWS, PageFilter.LIGHTEN, PageFilter.SHARPEN, PageFilter.GRAYSCALE)) {
            assertTrue("$filter doesn't make them worse", dirt(ImageProcessor.applyFilter(photo, filter)) < before * 0.7)
        }
    }

    @Test
    fun lightWritingOnADarkScreenStaysReadable() {
        val photo = Pictures.photoOfAScreen(dark = true)
        fun middle(levels: List<Int>) = levels.sorted()[levels.size / 2]
        for (filter in listOf(PageFilter.MAGIC, PageFilter.NO_SHADOWS, PageFilter.LIGHTEN, PageFilter.SHARPEN, PageFilter.GRAYSCALE)) {
            val text = levels(ImageProcessor.applyFilter(photo, filter), 100, 300, 500, 600)
            assertTrue("$filter: ground ${middle(text)}, writing ${text.max()}", middle(text) < 90 && text.max() > middle(text) + 110)
        }
        for (filter in listOf(PageFilter.BLACK_WHITE, PageFilter.INVERT)) {
            val text = levels(ImageProcessor.applyFilter(photo, filter), 100, 300, 500, 600)
            assertTrue("$filter: like print, ground ${middle(text)}, writing ${text.min()}", middle(text) > 200 && text.min() < 60)
        }
    }

    @Test
    fun paperAndCardsAreNotSmoothed() {
        for (page in listOf(Pictures.underALamp(Pictures.card()), Pictures.card())) assertNull(ScreenSmoother.measure(page.width, page.height, reader(page)))
    }
}