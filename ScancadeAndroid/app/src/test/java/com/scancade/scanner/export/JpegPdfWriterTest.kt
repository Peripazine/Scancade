package com.scancade.scanner.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class JpegPdfWriterTest {

    // Not a real JPEG; the writer embeds bytes as-is, which is all this test checks.
    private val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())

    @Test
    fun writesAStructurallyValidPdf() {
        val out = ByteArrayOutputStream()
        JpegPdfWriter(out).use { pdf ->
            repeat(2) {
                pdf.addPage(
                    jpeg = fakeJpeg, imageWidthPx = 100, imageHeightPx = 140,
                    pageWidth = 595f, pageHeight = 842f,
                    imageX = 0f, imageY = 0f, imageWidth = 595f, imageHeight = 842f,
                    text = listOf(JpegPdfWriter.TextRun("Total (PHP) 190.40", 10f, 20f, 12f, 120f)),
                )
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
            pdf.addPage(
                jpeg = fakeJpeg, imageWidthPx = 100, imageHeightPx = 140,
                pageWidth = 595f, pageHeight = 842f,
                imageX = 0f, imageY = 0f, imageWidth = 595f, imageHeight = 842f,
                text = listOf("Don\u2019t", "acc\u0119ss", "\u20B1190", "caf\u00E9").map { JpegPdfWriter.TextRun(it, 10f, 20f, 12f, 60f) },
            )
        }
        val shown = Regex("\\((.*?)\\) Tj").findAll(String(out.toByteArray(), Charsets.ISO_8859_1)).joinToString("") { it.groupValues[1] }
        assertEquals("Don't access P190 caf\u00E9 ", shown)
    }
}
