package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MagicColorTest {

    private val w = 240
    private val h = 320

    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** Paper that fades from well lit (left) to shadow (right), with a thin dark line every 10 rows. */
    private fun shadowedPage() = IntArray(w * h) { i ->
        val paper = 220 - 90 * (i % w) / w
        grey(if (i / w % 10 == 0) paper / 4 else paper)
    }

    @Test
    fun evensOutShadowsAndKeepsInkDark() {
        val page = shadowedPage()
        MagicColor.apply(page, w, h)
        fun at(x: Int, y: Int) = luminance(page[y * w + x])

        assertTrue("lit paper ${at(20, 155)}", at(20, 155) > 235)
        assertTrue("shadowed paper ${at(220, 155)}", at(220, 155) > 215)
        assertTrue("lit ink ${at(20, 150)}", at(20, 150) < 40)
        assertTrue("shadowed ink ${at(220, 150)}", at(220, 150) < 40)
    }

    @Test
    fun handlesBlankAndTinyImages() {
        for ((width, height) in listOf(1 to 1, 5 to 300, 300 to 5)) {
            val page = IntArray(width * height) { grey(128) }
            MagicColor.apply(page, width, height)
            assertEquals(width * height, page.size)
            assertTrue(page.all { (it ushr 24) == 0xFF })
        }
    }

    @Test
    fun whitensPaperUnderAWarmLampAndKeepsTheStampRed() {
        // Cream-looking paper with a red block and black lines, in a light that fades to half.
        val page = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val light = 1f - 0.5f * x / w
            when {
                y in 200..215 && x in 20..60 -> colour(190 * light, 30 * light, 30 * light)
                y % 12 == 0 -> colour(30 * light, 26 * light, 20 * light)
                else -> colour(235 * light, 205 * light, 155 * light)
            }
        }
        MagicColor.apply(page, w, h)
        for (x in listOf(10, 120, 230)) {
            val c = page[150 * w + x]
            assertTrue("paper at $x is ${Integer.toHexString(c)}", (c and 0xFF) > 240 && ((c shr 16) and 0xFF) > 240)
        }
        val stamp = page[208 * w + 40]
        assertTrue("stamp ${Integer.toHexString(stamp)}", ((stamp shr 16) and 0xFF) > 150 && (stamp and 0xFF) < 70)
    }

    @Test
    fun aColouredCoverKeepsItsColour() {
        val cover = IntArray(w * h) { i -> if (i / w < 60) colour(225f, 220f, 210f) else colour(225f, 95f, 85f) }
        MagicColor.apply(cover, w, h)
        val c = cover[200 * w + 100]
        assertTrue("cover ${Integer.toHexString(c)}", ((c shr 16) and 0xFF) > 200 && (c and 0xFF) < 120)
    }

    /** Pages are filtered a strip at a time to save memory, which must not show. */
    @Test
    fun stripsGiveTheSameResultAsTheWholePage() {
        val page = shadowedPage()
        val read = RowReader { y, row -> page.copyInto(row, 0, y * w, (y + 1) * w) }
        val tones = PageTones.measure(w, h, read)
        val magic = MagicColor.measure(w, h, tones, 0f, read)
        val filters = mapOf(
            "magic" to magic,
            "black and white" to BlackWhite.measure(w, h, tones, 0f, read),
            "no shadows" to NoShadows(w, EvenLight.measure(w, h, tones, read)),
            "lighten" to Lighten(Histogram.of(w, h, read)),
            "sharpen" to Sharpen(w, h, 0f, read),
            "warm paper" to TwoTone.warmPaper(magic),
            "pixel art" to PixelArtFilter.measure(w, h, magic, read),
        )
        for ((name, filter) in filters) {
            val whole = page.copyOf().also { filter.cleanRows(it, 0, h) }
            val strips = IntArray(w * h)
            for (y in 0 until h step 37) {
                val rows = minOf(37, h - y)
                val strip = page.copyOfRange(y * w, (y + rows) * w)
                filter.cleanRows(strip, y, rows)
                strip.copyInto(strips, y * w)
            }
            assertTrue(name, whole.contentEquals(strips))
        }
    }
}
