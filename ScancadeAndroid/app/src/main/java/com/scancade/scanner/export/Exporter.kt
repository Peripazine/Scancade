package com.scancade.scanner.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.scancade.scanner.data.DocumentEntity
import com.scancade.scanner.data.FileStore
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.shop
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.SensitiveDataDetector
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.smart.SensitiveWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

enum class ExportFormat(val label: String, val mime: String, val extension: String) {
    PDF("PDF", "application/pdf", "pdf"),
    JPEG("Images (JPG)", "image/jpeg", "jpg"),
    /** The pages exactly as they are saved, without squeezing them again; several times larger than JPG. */
    PNG("Images (PNG)", "image/png", "png"),
    TEXT("Text (TXT)", "text/plain", "txt"),
    ;

    /** One file for every page, instead of one for all of them. */
    val isPicture: Boolean get() = this == JPEG || this == PNG
}

enum class ExportQuality(val label: String, val maxDim: Int, val jpegQuality: Int) {
    FULL("Full quality", ImageProcessor.MAX_DIM, 90),
    /** Still sharp on paper: for email limits and long documents. */
    SMALL("Smaller file", 1800, 72),
}

data class ExportOptions(
    val format: ExportFormat = ExportFormat.PDF,
    val quality: ExportQuality = ExportQuality.FULL,
    /** For PDFs only, as are [layout] and [card]. */
    val paper: PaperSize = PaperSize.A4,
    val layout: PageLayout = PageLayout.FULL,
    /** How large the ID is, if the layout is for one. */
    val card: CardSize = CardSize.CARD,
    /** Adds an invisible OCR text layer so the PDF can be searched and copied from. */
    val searchablePdf: Boolean = true,
    /** Kinds of personal data to black out in the exported copy (the saved scan is untouched). */
    val redact: Set<SensitiveType> = emptySet(),
)

data class ExportResult(val files: List<File>, val mime: String, val redactedCount: Int) {
    /** What the pictures of one document are called together ("Letter" for "Letter_1.jpg", "Letter_2.jpg"), or null for one file. */
    val folder: String? get() = if (files.size > 1) files.first().nameWithoutExtension.removeSuffix("_1") else null

    /** For copies only this app needed, such as those sent to a computer. */
    fun delete() {
        files.firstOrNull()?.parentFile?.deleteRecursively()
    }
}

class Exporter(private val files: FileStore, private val ocr: TextReader) {

    /** [words] are placed in [bitmap]'s own pixels. */
    private class PreparedPage(val bitmap: Bitmap, val words: List<OcrWord>, val redacted: Int)

    suspend fun export(document: DocumentEntity, pages: List<PageEntity>, options: ExportOptions): ExportResult =
        withContext(Dispatchers.IO) {
            if (pages.isEmpty()) throw IOException("This document has no pages.")
            val folder = files.newExportFolder()
            val base = baseName(document.title, options.redact)
            try {
                when (options.format) {
                    ExportFormat.PDF -> if (options.layout.isId) exportCards(File(folder, "$base.pdf"), pages, options) else exportPdf(File(folder, "$base.pdf"), pages, options)
                    ExportFormat.JPEG, ExportFormat.PNG -> exportImages(folder, base, pages, options)
                    ExportFormat.TEXT -> exportText(File(folder, "$base.txt"), pages, options.redact)
                }
            } catch (e: Throwable) {
                folder.deleteRecursively()
                ImageProcessor.withMemory { throw e }
            }
        }

    private suspend fun exportPdf(file: File, pages: List<PageEntity>, options: ExportOptions): ExportResult {
        var redacted = 0
        file.outputStream().buffered().use { stream ->
            JpegPdfWriter(stream).use { pdf ->
                for (page in pages) {
                    val prepared = prepare(page, options, needWords = options.searchablePdf)
                    redacted += prepared.redacted
                    val bitmap = prepared.bitmap
                    val place = options.paper.place(bitmap.width, bitmap.height)
                    val runs = textRuns(prepared, place.x, place.y, place.width, place.height)
                    pdf.addPage(
                        jpeg = jpegBytes(bitmap, options.quality.jpegQuality),
                        imageWidthPx = bitmap.width,
                        imageHeightPx = bitmap.height,
                        pageWidth = place.pageWidth,
                        pageHeight = place.pageHeight,
                        imageX = place.x,
                        imageY = place.y,
                        imageWidth = place.width,
                        imageHeight = place.height,
                        text = runs,
                    )
                    bitmap.recycle()
                }
            }
        }
        return ExportResult(listOf(file), ExportFormat.PDF.mime, redacted)
    }

    /** IDs in their real size. */
    private suspend fun exportCards(file: File, pages: List<PageEntity>, options: ExportOptions): ExportResult {
        val sizes = pages.map { ImageProcessor.sizeOf(it.imagePath) ?: throw IOException("A page could not be read.") }
        val sheets = CardPages.of(sizes, options.card, options.layout, options.paper)
        var redacted = 0
        file.outputStream().buffered().use { stream ->
            JpegPdfWriter(stream).use { pdf ->
                for (sheet in sheets) {
                    val cards = sheet.sides.map { side ->
                        val prepared = prepare(pages[side.scan], options, needWords = options.searchablePdf, min(options.quality.maxDim, options.card.sharpEnough))
                        redacted += prepared.redacted
                        val bitmap = prepared.bitmap
                        val (w, h) = if (side.turned) side.height to side.width else side.width to side.height
                        val (wide, high) = CardPages.onCard(bitmap.width, bitmap.height, w, h)
                        val picture = pdf.addPicture(jpegBytes(bitmap, options.quality.jpegQuality), bitmap.width, bitmap.height)
                        JpegPdfWriter.Card(picture, side, wide, high, textRuns(prepared, (w - wide) / 2, (h - high) / 2, wide, high)).also { bitmap.recycle() }
                    }
                    pdf.addCards(sheet.width, sheet.height, cards)
                }
            }
        }
        return ExportResult(listOf(file), ExportFormat.PDF.mime, redacted)
    }

    /** The words of a page whose picture covers this place in a PDF, from the bottom left. */
    private fun textRuns(page: PreparedPage, x: Float, y: Float, width: Float, height: Float) =
        JpegPdfWriter.TextRun.of(page.words, page.bitmap.width, page.bitmap.height, x, y, width, height)

    private suspend fun exportImages(folder: File, base: String, pages: List<PageEntity>, options: ExportOptions): ExportResult {
        var redacted = 0
        val extension = options.format.extension
        val out = pages.mapIndexed { i, page ->
            val prepared = prepare(page, options, needWords = false)
            redacted += prepared.redacted
            val file = File(folder, if (pages.size == 1) "$base.$extension" else "${base}_${i + 1}.$extension")
            val kind = if (options.format == ExportFormat.PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            ImageProcessor.save(prepared.bitmap, file, options.quality.jpegQuality, kind)
            prepared.bitmap.recycle()
            file
        }
        return ExportResult(out, options.format.mime, redacted)
    }

    private suspend fun exportText(file: File, pages: List<PageEntity>, redact: Set<SensitiveType>): ExportResult {
        val (text, redacted) = text(pages, redact)
        file.writeText(text)
        return ExportResult(listOf(file), ExportFormat.TEXT.mime, redacted)
    }

    /** What is written in a text file, and how many pieces of personal info are masked in it. */
    suspend fun text(pages: List<PageEntity>, redact: Set<SensitiveType>): Pair<String, Int> = withContext(Dispatchers.IO) {
        var redacted = 0
        val text = pages.mapIndexed { i, page ->
            // Shared straight after scanning, the text may not have been read yet.
            val raw = page.ocrText ?: ocr.recognizeFile(page.originalPath)
            val clean = if (redact.isEmpty()) raw else {
                val matches = SensitiveDataDetector.find(raw, redact)
                redacted += matches.size
                SensitiveDataDetector.masked(raw, matches.map { it.range })
            }
            if (pages.size > 1) "--- Page ${i + 1} ---\n$clean" else clean
        }.joinToString("\n\n")
        text to redacted
    }

    /** Receipts and invoices as a spreadsheet-ready CSV. */
    suspend fun exportExpensesCsv(documents: List<DocumentEntity>): File = withContext(Dispatchers.IO) {
        val file = File(files.newExportFolder(), "scancade-expenses-${LocalDate.now()}.csv")
        val iso = DateTimeFormatter.ISO_LOCAL_DATE
        val rows = buildString {
            append("Date,Merchant,Total,Currency,Type,Document\n")
            for (d in documents) {
                val date = Instant.ofEpochMilli(d.docDate ?: d.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                append(
                    listOf(
                        date.format(iso),
                        d.shop.orEmpty(),
                        d.totalAmount?.let { String.format(Locale.US, "%.2f", it) }.orEmpty(),
                        d.currency.orEmpty(),
                        d.categoryEnum.label,
                        d.title,
                    ).joinToString(",") { csv(it) }
                )
                append('\n')
            }
        }
        // BOM so Excel opens UTF-8 (₱, €) correctly.
        file.writeText("\uFEFF" + rows)
        file
    }

    // ------------------------------------------------------------------ helpers

    /** Loads the page image; blacks out sensitive words; collects word boxes for the text layer. */
    private suspend fun prepare(page: PageEntity, options: ExportOptions, needWords: Boolean, maxDim: Int = options.quality.maxDim): PreparedPage {
        val bitmap = ImageProcessor.decode(page.imagePath, maxDim)
        if (options.redact.isEmpty() && !needWords) return PreparedPage(bitmap, emptyList(), 0)

        val read = read(page)
        val sx = bitmap.width.toFloat() / read.width
        val sy = bitmap.height.toFloat() / read.height
        val lines = read.lines
        val sensitive = SensitiveWords.find(lines, options.redact)
        // Hidden words are left out of the text layer too, so they can't be copied.
        val words = lines.flatMap { it.words }.filter { it !in sensitive.hidden }.map { it.scaled(sx, sy) }
        return PreparedPage(blackOut(bitmap, sensitive.hidden, sx, sy), words, sensitive.count)
    }

    /** The words of a page, with their places in a picture of it that has [width] x [height] pixels. */
    class ReadPage(val width: Int, val height: Int, val lines: List<OcrLine>)

    /** Reads the unfiltered page, which is recognized better; the words are then placed on the filtered one. */
    suspend fun read(page: PageEntity): ReadPage = withContext(Dispatchers.IO) {
        val source = ImageProcessor.decode(page.originalPath, TextReader.READ_DIM)
        try {
            ReadPage(source.width, source.height, ocr.recognize(source))
        } finally {
            source.recycle()
        }
    }

    /** A small picture of a page as it is exported; [read] is only needed if something is to be hidden. */
    suspend fun preview(page: PageEntity, maxDim: Int, redact: Set<SensitiveType>, read: ReadPage?): Bitmap = withContext(Dispatchers.IO) {
        val bitmap = ImageProcessor.decode(page.imagePath, maxDim)
        if (redact.isEmpty()) return@withContext bitmap
        // Never show as hidden what isn't.
        requireNotNull(read) { "The page has to be read first." }
        blackOut(bitmap, SensitiveWords.find(read.lines, redact).hidden, bitmap.width.toFloat() / read.width, bitmap.height.toFloat() / read.height)
    }

    /** The same picture, or a copy of it with these words covered. */
    private fun blackOut(bitmap: Bitmap, hidden: Set<OcrWord>, sx: Float, sy: Float): Bitmap {
        if (hidden.isEmpty()) return bitmap
        val covered = if (bitmap.isMutable) bitmap else ImageProcessor.editableCopy(bitmap).also { bitmap.recycle() }
        val canvas = Canvas(covered)
        val ink = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        for (word in hidden) {
            val box = word.scaled(sx, sy).box
            val pad = box.height * 0.15f
            canvas.drawRect(box.left - pad, box.top - pad, box.right + pad, box.bottom + pad, ink)
        }
        return covered
    }

    private fun jpegBytes(bitmap: Bitmap, quality: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) throw IOException("A page could not be added to the PDF.")
        return bytes.toByteArray()
    }

    companion object {
        /** What the file is called, without its ending. */
        fun baseName(title: String, redact: Set<SensitiveType>): String = safeFileName(SensitiveDataDetector.withoutPersonalInfo(title, redact))

        fun safeFileName(title: String): String =
            title.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "_").replace(" · ", " - ").trim().take(80).ifBlank { "Scancade scan" }

        internal fun csv(value: String): String {
            // A name that starts like a formula would be run by Excel; the apostrophe makes it plain text.
            val safe = if (value.firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
            return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    }
}
