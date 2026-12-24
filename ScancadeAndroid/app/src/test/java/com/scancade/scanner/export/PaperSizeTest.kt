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

    // ------------------------------------------------------------------ typed by hand

    @Test
    fun aSizeOfOnesOwnIsExactInCmAndInInches() {
        val photo = PaperSize.own(1000, 1500, PaperUnit.CM)!!
        assertEquals("10 × 15 cm", photo.label)
        assertEquals("Your own size, the same as 3.94 × 5.91 inches.", photo.about)
        assertEquals(10 / 2.54f * 72, photo.short, 0.001f)
        assertEquals(15 / 2.54f * 72, photo.long, 0.001f)
        val folio = PaperSize.own(1300, 850, PaperUnit.INCH)!!
        assertEquals("whichever side is longer", "8.5 × 13 in", folio.label)
        assertEquals(PaperSize.LONG_BOND.short to PaperSize.LONG_BOND.long, folio.short to folio.long)
        assertEquals("the same paper", PaperSize.own(850, 1300, PaperUnit.INCH), folio)
        assertTrue(folio.isOwn && folio != PaperSize.LONG_BOND && !PaperSize.A4.isOwn)
    }

    @Test
    fun aSizeOfOnesOwnIsRemembered() {
        for (unit in PaperUnit.entries) for ((w, h) in listOf(850 to 1300, 2159 to 3302, unit.smallest to unit.largest, 333 to 333)) {
            val own = PaperSize.own(w, h, unit)!!
            val again = PaperSize.of(own.name)
            assertEquals(own, again)
            assertEquals(own.short to own.long, again.short to again.long)
            assertEquals(own.label to unit, again.label to again.typedIn)
            assertEquals(w to h, again.sides)
        }
        assertEquals("OWN_CM_1000_1500", PaperSize.own(1500, 1000, PaperUnit.CM)!!.name)
        for (damaged in listOf("OWN", "OWN_CM", "OWN_CM_1000", "OWN_MM_100_200", "OWN_CM_a_b", "OWN_CM_0_0", "OWN_CM_-5_100", "OWN_CM_1000_99999999999", "MY_CM_1000_1500", "")) {
            assertEquals(damaged, PaperSize.A4, PaperSize.of(damaged))
        }
    }

    @Test
    fun whatIsTypedIsReadOrRefused() {
        val good = mapOf("21.5" to 2150, "21,5" to 2150, " 8 " to 800, "8." to 800, ".5" to 50, "8.255" to 826, "007" to 700)
        for ((text, want) in good) assertEquals(text, want, PaperUnit.read(text))
        for (text in listOf("", " ", ".", ",", "abc", "1.2.3", "1,2,3", "0", "0.00", "-4", "9999999")) assertEquals(text, null, PaperUnit.read(text))
        assertEquals("too small", null, PaperSize.own(249, 1000, PaperUnit.CM))
        assertEquals("too large", null, PaperSize.own(1000, 12001, PaperUnit.CM))
        assertEquals("from 2.5 to 120 cm", PaperUnit.CM.range)
        assertEquals("from 1 to 47 inches", PaperUnit.INCH.range)
        assertEquals(2159, PaperUnit.CM.from(850, PaperUnit.INCH))
        assertEquals(850, PaperUnit.INCH.from(2159, PaperUnit.CM))
        assertEquals(listOf("21.5", "8", "8.25", "10", "0.05"), listOf(2150, 800, 825, 1000, 5).map(PaperUnit::text))
    }

    @Test
    fun theOwnSizeIsOfferedAfterTheUsualOnes() {
        val own = PaperSize.own(1000, 1500, PaperUnit.CM)
        assertEquals(PaperSize.entries, PaperSize.choices(null, byHand = false))
        assertEquals(PaperSize.entries + own, PaperSize.choices(own, byHand = false))
        assertEquals(PaperSize.entries - PaperSize.FIT + own, PaperSize.choices(own, byHand = true))
        assertEquals("a usual one isn't there twice", PaperSize.entries, PaperSize.choices(PaperSize.A5, byHand = false))
        assertTrue(PaperSize.A5.holds(CardSize.LARGE) && PaperSize.FIT.holds(CardSize.LARGE) && own!!.holds(CardSize.CARD))
        assertTrue(!PaperSize.own(500, 2000, PaperUnit.CM)!!.holds(CardSize.CARD))
    }
}
