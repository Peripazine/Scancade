package com.scancade.scanner.desktop

import com.scancade.scanner.export.JpegPdfWriter
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PageLayouts
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.smart.OcrWord
import java.io.ByteArrayOutputStream

/** A PDF as the phone makes it: one full A4 page for each of these pictures, all [w] x [h] pixels. */
fun phonePdf(pages: List<ByteArray>, w: Int, h: Int, words: List<OcrWord> = emptyList()): ByteArray = ByteArrayOutputStream().also { bytes ->
    JpegPdfWriter(bytes).use { pdf ->
        PageLayouts.of(pages.map { w to h }, PageLayout.FULL, PaperSize.A4).forEachIndexed { i, page ->
            pdf.addPage(page.width, page.height, listOf(JpegPdfWriter.Scan(page.scans.single(), pdf.addPicture(pages[i], w, h), w, h, words)))
        }
    }
}.toByteArray()
