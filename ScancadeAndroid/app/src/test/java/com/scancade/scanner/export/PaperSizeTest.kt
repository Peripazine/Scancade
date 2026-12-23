package com.scancade.scanner.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class PaperSizeTest {

    /** Millimetres, from the standards for these papers. A printer would scale or cut a page that is off. */
    private val real = mapOf(
        PaperSize.A4 to (210.0 to 297.0),
        PaperSize.LETTER to (8.5 * 25.4 to 11 * 25.4),
        PaperSize.LONG_BOND to (8.5 * 25.4 to 13 * 25.4),
        PaperSize.LEGAL to (8.5 * 25.4 to 14 * 25.4),
        PaperSize.A5 to (148.0 to 210.0),
    )

    @Test
    fun everyPaperHasItsRealSizeUprightAndOnItsSide() {
        assertEquals("only this one has no size of its own", setOf(PaperSize.FIT), PaperSize.entries.toSet() - real.keys)
        fun mm(points: Float) = points / 72 * 25.4
        for ((paper, size) in real) {
            val upright = paper.place(1000, 1500)
            assertEquals("$paper", size.first, mm(upright.pageWidth), 0.3)
            assertEquals("$paper", size.second, mm(upright.pageHeight), 0.3)
            val wide = paper.place(1500, 1000)
            assertEquals("$paper on its side", upright.pageHeight to upright.pageWidth, wide.pageWidth to wide.pageHeight)
        }
    }

    @Test
    fun thePictureIsWholeInTheMiddleAndAsLargeAsItGoes() {
        val pictures = listOf(1000 to 1414, 1414 to 1000, 800 to 800, 300 to 4000, 4000 to 300, 1 to 1, 1 to 5000, 3024 to 4032)
        for (paper in PaperSize.entries) for ((w, h) in pictures) {
            val name = "$paper, $w x $h"
            val place = paper.place(w, h)
            assertTrue(name, place.x >= 0 && place.y >= 0)
            assertEquals(name, place.pageWidth, place.width + 2 * place.x, 0.01f)
            assertEquals(name, place.pageHeight, place.height + 2 * place.y, 0.01f)
            assertTrue("$name touches two sides", min(place.x, place.y) < 0.01f)
            assertEquals("$name isn't stretched", w / h.toFloat(), place.width / place.height, w / h.toFloat() * 0.001f)
            assertEquals(name, place.width / w, place.scale, place.scale * 0.001f)
            if (paper == PaperSize.FIT) {
                assertEquals("$name has no white around it", 0f, max(place.x, place.y), 0f)
                assertTrue(name, max(place.pageWidth, place.pageHeight) <= 842.01f && abs(place.pageWidth - place.width) < 0.01f)
            }
        }
    }

    @Test
    fun isRememberedByName() {
        for (paper in PaperSize.entries) assertEquals(paper, PaperSize.of(paper.name))
        assertEquals("nothing chosen yet", PaperSize.A4, PaperSize.of(null))
        assertEquals("from a newer version", PaperSize.A4, PaperSize.of("B4"))
        // Saved in the settings of both apps, so they must stay as they are.
        assertEquals(listOf("A4", "LETTER", "LONG_BOND", "LEGAL", "A5", "FIT"), PaperSize.entries.map { it.name })
    }
}
