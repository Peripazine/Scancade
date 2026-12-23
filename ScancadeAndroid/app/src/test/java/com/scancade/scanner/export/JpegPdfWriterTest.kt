package com.scancade.scanner.export

import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class JpegPdfWriterTest {

    // Not a real JPEG; the writer embeds bytes as-is, which is all this test checks.
    private val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())

    /** With words of 20 x 10 pixels one below the other, the first one 10 from the left and 20 from the top. */
    private fun scan(pdf: JpegPdfWriter, at: PlacedScan, vararg words: String) = JpegPdfWriter.Scan(
        at, pdf.addPicture(fakeJpeg, 100, 140), 100, 140, words.mapIndexed { i, word -> OcrWord(word, Box(10f, 20f + 15 * i, 30f, 30f + 15 * i)) },
    )

    /** However a scan is turned, its picture must cover its place, and its words must lie on the picture. */
    @Test
    fun turnedScansAndTheirWordsAreWhereTheyBelong() {
        val number = """(-?[\d.]+)"""
        for (turns in 0..3) for (round in listOf(0f, 9f)) {
            val name = "$turns turns, round $round"
            val at = if (turns % 2 == 0) PlacedScan(0, 50f, 60f, 100f, 140f, turns, round) else PlacedScan(0, 50f, 60f, 140f, 100f, turns, round)
            val out = ByteArrayOutputStream()
            JpegPdfWriter(out).use { it.addPage(595f, 842f, listOf(scan(it, at, "Word"))) }
            val text = String(out.toByteArray(), Charsets.ISO_8859_1)
            val all = Regex("$number $number $number $number $number $number cm").findAll(text).map { m -> m.groupValues.drop(1).map(String::toFloat) }.toList()
            val outer = if (all.size == 2) all[0] else listOf(1f, 0f, 0f, 1f, 0f, 0f)
            /** To the page, counted from its top left. */
            fun onPage(x: Float, y: Float) = outer[0] * x + outer[2] * y + outer[4] to 842f - (outer[1] * x + outer[3] * y + outer[5])
            val (w, _, _, h, left, low) = all.last().let { it }
            /** A point of the picture, in shares from its top left, on the page when it is turned like this. */
            fun wanted(x: Float, y: Float): Pair<Float, Float> {
                val (sx, sy) = when (turns) { 0 -> x to y; 1 -> 1 - y to x; 2 -> 1 - x to 1 - y; else -> y to 1 - x }
                return at.x + sx * at.width to at.y + sy * at.height
            }
            for (x in listOf(0f, 1f)) for (y in listOf(0f, 1f)) {
                val (gotX, gotY) = onPage(left + x * w, low + (1 - y) * h)
                val (wantX, wantY) = wanted(x, y)
                assertEquals("$name, $x, $y", wantX, gotX, 0.05f)
                assertEquals("$name, $x, $y", wantY, gotY, 0.05f)
            }
            val (tx, ty) = Regex("1 0 0 1 $number $number Tm").find(text)!!.groupValues.drop(1).map(String::toFloat)
            val (gotX, gotY) = onPage(tx, ty)
            val (wantX, wantY) = wanted(0.1f, 28 / 140f)
            assertEquals("$name, word", wantX, gotX, 0.05f)
            assertEquals("$name, word", wantY, gotY, 0.05f)
        }
    }

    private operator fun <T> List<T>.component6() = this[5]

    @Test
    fun writesAStructurallyValidPdf() {
        val out = ByteArrayOutputStream()
        JpegPdfWriter(out).use { pdf ->
            repeat(2) {
                pdf.addPage(595f, 842f, listOf(scan(pdf, PlacedScan(0, 0f, 0f, 595f, 842f), "Total (PHP) 190.40")))
            }
        }
        val bytes = out.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)

        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("/Count 2"))
        assertTrue("parentheses escaped", text.contains("(Total \\(PHP\\) 190.40 ) Tj"))

        // startxref must point at the xref table, and every xref entry at its object.
        val startXref = Regex("startxref\n(\\d+)\n").find(text)!!.groupValues[1].toInt()
        assertTrue(text.startsWith("xref", startXref))
        val entries = Regex("(\\d{10}) 00000 n ").findAll(text).map { it.groupValues[1].toInt() }.toList()
        assertEquals(9, entries.size) // catalog, pages, font + 3 objects per page
        entries.forEachIndexed { index, offset ->
            assertTrue("object ${index + 1}", text.startsWith("${index + 1} 0 obj", offset))
        }
    }

    @Test
    fun aSheetHoldsEachPictureOnlyOnce() {
        val out = ByteArrayOutputStream()
        JpegPdfWriter(out).use { pdf ->
            val a = pdf.addPicture(fakeJpeg, 100, 100)
            val b = pdf.addPicture(fakeJpeg, 70, 90)
            repeat(2) { pdf.addSheet(288f, 432f, List(6) { JpegPdfWriter.Placed(if (it < 4) a else b, it * 10f, 20f, 72f, 72f) }) }
        }
        val text = String(out.toByteArray(), Charsets.ISO_8859_1)
        assertEquals(2, Regex("/Subtype /Image").findAll(text).count())
        assertEquals("every photo is drawn, and has its line", 12 to 12, Regex(" Do Q").findAll(text).count() to Regex(" re S").findAll(text).count())
        assertTrue(text.contains("/MediaBox [0 0 288.00 432.00]") && text.contains("/Count 2"))
        Regex("(\\d{10}) 00000 n ").findAll(text).forEachIndexed { index, entry ->
            assertTrue("object ${index + 1}", text.startsWith("${index + 1} 0 obj", entry.groupValues[1].toInt()))
        }
    }

    @Test
    fun textLayerKeepsWordsApartAndReadable() {
        val out = ByteArrayOutputStream()
        JpegPdfWriter(out).use { pdf ->
            pdf.addPage(595f, 842f, listOf(scan(pdf, PlacedScan(0, 0f, 0f, 595f, 842f), "Don\u2019t", "acc\u0119ss", "\u20B1190", "caf\u00E9")))
        }
        val shown = Regex("\\((.*?)\\) Tj").findAll(String(out.toByteArray(), Charsets.ISO_8859_1)).joinToString("") { it.groupValues[1] }
        assertEquals("Don't access P190 caf\u00E9 ", shown)
    }
}
