package com.scancade.scanner.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CardPagesTest {

    private val lying = 1600 to 1000
    private val upright = 1000 to 1600

    private fun mm(points: Float) = points * 25.4f / 72

    @Test
    fun everyIdHasItsRealSizeOnEveryPaper() {
        for (card in CardSize.entries) for (layout in PageLayout.entries.filter { it.isId }) for (paper in PaperSize.entries) {
            for (scans in listOf(listOf(lying), listOf(lying, lying), listOf(upright, upright), listOf(lying, upright), listOf(upright, lying), listOf(lying, lying, upright))) {
                val name = "$card, $layout, $paper, $scans"
                val pages = CardPages.of(scans, card, layout, paper)
                assertEquals(name, scans.indices.toList(), pages.flatMap { it.sides }.map { it.scan })
                for (page in pages) {
                    if (paper != PaperSize.FIT) assertEquals(name, setOf(paper.short, paper.long), setOf(page.width, page.height))
                    for (side in page.sides) {
                        val sides = listOf(mm(side.width), mm(side.height)).sorted()
                        assertEquals(name, card.height, sides[0], 0.01f)
                        assertEquals(name, card.width, sides[1], 0.01f)
                        assertTrue("$name on the page", side.x >= -0.01f && side.y >= -0.01f && side.x + side.width <= page.width + 0.01f && side.y + side.height <= page.height + 0.01f)
                        // Printers can't print at the very edge.
                        if (paper != PaperSize.FIT) assertTrue("$name edge", mm(minOf(side.x, side.y, page.width - side.x - side.width, page.height - side.y - side.height)) >= 5.9f)
                    }
                    for (a in page.sides) for (b in page.sides) if (a !== b) {
                        assertFalse("$name overlap", a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height)
                    }
                }
            }
        }
    }

    @Test
    fun bothSidesAreOnOnePageWithRoomToSign() {
        for (paper in PaperSize.entries - PaperSize.FIT - PaperSize.A5) for (scans in listOf(listOf(lying, lying), listOf(upright, upright), listOf(lying, upright))) {
            val page = CardPages.of(scans, CardSize.CARD, PageLayout.ID_ONE_PAGE, paper).single()
            assertEquals(2, page.sides.size)
            assertTrue("upright paper", page.width < page.height)
            assertTrue("$paper $scans", mm(page.height - page.sides.maxOf { it.y + it.height }) > 90)
        }
        val (front, back) = CardPages.of(listOf(lying, lying), CardSize.CARD, PageLayout.ID_ONE_PAGE, PaperSize.A4).single().sides
        assertTrue("the front is above", front.y + front.height < back.y)
        val (left, right) = CardPages.of(listOf(upright, upright), CardSize.CARD, PageLayout.ID_ONE_PAGE, PaperSize.A4).single().sides
        assertTrue("upright cards stand side by side", left.x + left.width < right.x && left.y == right.y)
    }

    /** Turned over at either edge, the outline of the back must fall on that of the front. */
    @Test
    fun backToBackSidesLineUp() {
        for (card in CardSize.entries) for (paper in PaperSize.entries) for (scans in listOf(listOf(lying, lying), listOf(upright, upright), listOf(lying, upright), listOf(upright, lying))) {
            val (front, back) = CardPages.of(scans, card, PageLayout.ID_BACK_TO_BACK, paper).also { assertEquals(2, it.size) }
            assertEquals(front.width, back.width, 0f)
            assertEquals(front.height, back.height, 0f)
            val (f, b) = front.sides.single() to back.sides.single()
            for ((x, y) in listOf(front.width - b.x - b.width to b.y, b.x to front.height - b.y - b.height)) {
                assertEquals("$card $paper $scans", f.x, x, 0.01f)
                assertEquals("$card $paper $scans", f.y, y, 0.01f)
            }
            assertEquals(f.width, b.width, 0f)
            assertEquals("the back is turned if it was scanned the other way round", scans[0] != scans[1], b.turned)
            assertFalse(f.turned)
        }
    }

    @Test
    fun aCardPrinterGetsPagesOfTheCardsSize() {
        val pages = CardPages.of(listOf(lying, lying), CardSize.CARD, PageLayout.ID_BACK_TO_BACK, PaperSize.FIT)
        for (page in pages) {
            assertEquals(85.6f, mm(page.width), 0.01f)
            assertEquals(54f, mm(page.height), 0.01f)
        }
    }

    @Test
    fun aScanSeenAtAnAngleFillsTheCardButNothingElseIsStretched() {
        val (w, h) = 85.6f to 54f
        assertEquals("a little too tall", w to h, CardPages.onCard(1500, 1000, w, h))
        val (wide, high) = CardPages.onCard(1000, 1000, w, h)
        assertEquals("a square stays one", wide, high, 0.01f)
        assertTrue(abs(high - h) < 0.01f)
    }
}
