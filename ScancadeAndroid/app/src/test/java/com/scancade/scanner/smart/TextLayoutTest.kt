package com.scancade.scanner.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextLayoutTest {

    /** A line of text starting at [x] on printed row [row]. */
    private fun line(text: String, x: Int, row: Int, sure: Float = 1f): OcrLine {
        var left = x.toFloat()
        return OcrLine(text.split(" ").map { word ->
            val box = Box(left, row * 40f, left + word.length * 10, row * 40f + 24)
            left = box.right + 10
            OcrWord(word, box, sure)
        })
    }

    @Test
    fun putsEachPriceBackOnItsRow() {
        // As text recognition reads a receipt: first the whole left column, then the right one.
        val lines = listOf(
            line("GOLDEN BAKERY", 100, 0), line("Pandesal x10", 20, 2), line("TOTAL", 20, 3), line("CASH", 20, 4),
            line("₱190.40", 400, 2), line("₱190.40", 400, 3), line("500.00", 400, 4),
        )
        assertEquals("GOLDEN BAKERY\nPandesal x10  ₱190.40\nTOTAL  ₱190.40\nCASH  500.00", TextLayout.readingOrder(lines))
        assertEquals(190.40, DocAnalyzer.analyze(TextLayout.readingOrder(lines)).total!!.amount, 0.001)
    }

    @Test
    fun knowsHowSureItWasOfEachWord() {
        val page = TextLayout.read(listOf(line("Golden Bakery", 100, 0, 0.42f), line("TOTAL", 20, 2, 0.99f), line("CASH", 20, 3, 1f), line("190.40", 400, 2, 0f)))
        assertEquals("Golden Bakery\nTOTAL  190.40\nCASH" to "44909", page.text to page.sure)
        assertEquals(listOf(listOf(0.45f, 0.45f), listOf(0.95f, 0.05f), listOf(0.95f)), page.lines().map { line -> line.map { it.sure } })
        assertEquals(listOf("TOTAL", "190.40"), page.lines()[1].map { it.text })
        assertTrue("doesn't fit the text", PageText(page.text, "44").lines().flatten().all { it.sure == null })
        assertEquals(emptyList<List<ReadWord>>(), PageText(" \n\n", "").lines())
    }

    @Test
    fun putsADateBesideItsLabel() {
        val text = TextLayout.readingOrder(listOf(line("Bill date", 20, 0), line("Due date", 20, 1), line("12/01/2026", 300, 0), line("01/05/2027", 300, 1)))
        assertEquals("Bill date  12/01/2026\nDue date  01/05/2027", text)
    }

    @Test
    fun leavesOrdinaryTextAlone() {
        val lines = listOf(line("First column of a story", 0, 0), line("goes on here", 0, 1), line("Second column", 400, 0))
        assertEquals(lines.joinToString("\n") { it.text }, TextLayout.readingOrder(lines))
    }

    @Test
    fun readsWhatIsPrintedAboveFirst() {
        // Text recognition returned the small block on the left before the shop's name at the top.
        val lines = listOf(
            line("Name:", 0, 3), line("Adress:", 0, 4), line("HARBOR BREAD CO.", 100, 0), line("BUYER'S INFORMATION", 0, 2), line("12 PIER ROAD", 120, 1),
        )
        assertEquals("HARBOR BREAD CO.\n12 PIER ROAD\nBUYER'S INFORMATION\nName:\nAdress:", TextLayout.readingOrder(lines))
        // Two columns under one heading stay two columns.
        val columns = listOf(line("Left one", 0, 1), line("Left two", 0, 2), line("Right one", 300, 1), line("Right two", 300, 2), line("A heading across both of the columns", 20, 0))
        assertEquals("A heading across both of the columns\nLeft one\nLeft two\nRight one\nRight two", TextLayout.readingOrder(columns))
    }
    @Test
    fun hidesACardNumberThatWasReadInPieces() {
        val lines = listOf(line("Card", 0, 0), line("4111 1111", 100, 0), line("1111 1111", 300, 0), line("Thank you", 0, 1))
        val found = SensitiveWords.find(lines, setOf(SensitiveType.CARD))
        assertEquals(1, found.count)
        assertEquals(setOf("4111", "1111"), found.hidden.map { it.text }.toSet())
        assertEquals(4, found.hidden.size)
    }

    @Test
    fun hidesOnlyTheSensitiveWords() {
        val found = SensitiveWords.find(listOf(line("Email juan@example.com for help", 0, 0)), SensitiveType.entries.toSet())
        assertEquals(listOf("juan@example.com"), found.hidden.map { it.text })
        assertTrue(SensitiveWords.find(listOf(line("juan@example.com", 0, 0)), emptySet()).hidden.isEmpty())
    }

    @Test
    fun knowsWhichWayUpAPageIs() {
        val name = "SAMPLE IDENTIFICATION CARD"
        assertEquals(0, TextLayout.quarterTurns(listOf(name to 1.5f)))
        assertEquals("lying on its right side", 3, TextLayout.quarterTurns(listOf(name to 89f, "JUAN" to 90f)))
        assertEquals("lying on its left side", 1, TextLayout.quarterTurns(listOf(name to -88f)))
        assertEquals("upside down", 2, TextLayout.quarterTurns(listOf(name to 179f, name to -178f)))
        assertEquals("one word printed sideways", 0, TextLayout.quarterTurns(listOf(name to 0f, "PHL" to 90f)))
        assertEquals("too little to tell", null, TextLayout.quarterTurns(listOf("AB 12" to 90f)))
        assertEquals("no agreement", null, TextLayout.quarterTurns(listOf(name to 90f, name to 180f)))
        assertEquals(null, TextLayout.quarterTurns(emptyList()))
    }
}
