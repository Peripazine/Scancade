package com.scancade.scanner.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageFilter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random
import kotlin.math.min
import kotlin.math.sqrt

/** A photo that is a little out of focus gets crisper, and everything else stays as it is. */
@RunWith(AndroidJUnit4::class)
class FocusFixerTest {

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }

    private fun fixerFor(bitmap: Bitmap) = FocusFixer.measure(bitmap.width, bitmap.height) { y, row -> bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1) }

    private fun off(a: IntArray, b: IntArray) = sqrt(a.indices.sumOf { i -> (luminance(a[i]) - luminance(b[i])).let { (it * it).toDouble() } } / a.size)

    /** Lines of dark text on pale paper. */
    private fun letter(): Bitmap = Bitmap.createBitmap(900, 700, Bitmap.Config.ARGB_8888).also { page ->
        Canvas(page).apply {
            drawColor(PAPER)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 30, 34); textSize = 34f }
            for (i in 0 until 12) drawText("Pandesal and ensaymada, box ${i + 1}", 60f, 80f + i * 52, ink)
        }
    }

    @Test
    fun sharpPagesAreLeftAlone() {
        for (page in listOf(letter(), Pictures.card(), Pictures.underALamp(Pictures.card()))) {
            assertNull(fixerFor(page))
            assertFalse(ImageProcessor.isBlurry(page))
        }
    }

    @Test
    fun aBlurryPageGetsCloserToTheRealOne() {
        for ((name, page) in listOf("letter" to letter(), "card" to Pictures.card())) for (radius in listOf(2f, 3f, 4.5f)) {
            val blurry = Pictures.outOfFocus(page, radius)
            assertTrue("$name, $radius: seen as blurry", ImageProcessor.isBlurry(blurry))
            val fixer = fixerFor(blurry)
            assertNotNull("$name, $radius", fixer)
            val fixed = pixels(blurry).also { fixer!!.cleanRows(it, 0, page.height) }
            val (before, after) = off(pixels(blurry), pixels(page)) to off(fixed, pixels(page))
            assertTrue("$name, $radius: off by $before, then by $after", after < before * 0.92)
        }
    }

    @Test
    fun everyFilterButTheOriginalMakesItCrisper() {
        val blurry = Pictures.outOfFocus(letter(), 3f)
        assertSame("the original stays as it was taken", blurry, ImageProcessor.applyFilter(blurry, PageFilter.ORIGINAL))
        fun blurOf(page: Bitmap) = FocusFixer.blurOf(page.width, page.height) { y, row -> page.getPixels(row, 0, page.width, 0, y, page.width, 1) }
        for (filter in listOf(PageFilter.GRAYSCALE, PageFilter.NO_SHADOWS, PageFilter.LIGHTEN)) {
            val after = blurOf(ImageProcessor.applyFilter(blurry, filter))
            assertTrue("$filter: from ${blurOf(blurry)} to $after", after < blurOf(blurry) * 0.85f)
        }
    }

    @Test
    fun thePaperGetsNoBrightRimsAroundTheLetters() {
        val blurry = Pictures.outOfFocus(letter(), 3f)
        val fixed = pixels(blurry).also { fixerFor(blurry)!!.cleanRows(it, 0, blurry.height) }
        assertTrue("brightest ${fixed.maxOf(::luminance)}", fixed.maxOf(::luminance) <= luminance(PAPER) + 6)
    }

    @Test
    fun grainAloneIsNotTakenForBlur() {
        val random = Random(4)
        val page = Bitmap.createBitmap(IntArray(600 * 800) { (190 + random.nextGaussian() * 6).toInt().let { Color.rgb(it, it, it) } }, 600, 800, Bitmap.Config.ARGB_8888)
        assertNull(fixerFor(page))
    }

    @Test
    fun stripsGiveTheSameResultAsTheWholePage() {
        val blurry = Pictures.outOfFocus(letter(), 4.5f)
        val (w, h) = blurry.width to blurry.height
        val fixer = fixerFor(blurry)!!
        val whole = pixels(blurry).also { fixer.cleanRows(it, 0, h) }
        val strips = pixels(blurry)
        for (y in 0 until h step 64) {
            val rows = min(64, h - y)
            val strip = strips.copyOfRange(y * w, (y + rows) * w)
            fixer.cleanRows(strip, y, rows)
            strip.copyInto(strips, y * w)
        }
        assertArrayEquals(whole, strips)
        assertEquals(w * h, whole.size)
    }

    private companion object {
        val PAPER = Color.rgb(226, 224, 216)
    }
}
