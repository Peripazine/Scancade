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
import com.scancade.scanner.smart.Box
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
import kotlin.math.max
import kotlin.math.min

enum class ExportFormat(val label: String, val mime: String) {
    PDF("PDF", "application/pdf"),
    JPEG("Images (JPG)", "image/jpeg"),
    /** The pages exactly as they are saved, without squeezing them again; several times larger than JPG. */
    PNG("Images (PNG)", "image/png"),
    TEXT("Text (TXT)", "text/plain"),
}

enum class ExportQuality(val label: String, val maxDim: Int, val jpegQuality: Int) {
    FULL("Full quality", ImageProcessor.MAX_DIM, 90),
    /** Still sharp on paper: for email limits and long documents. */
    SMALL("Smaller file", 1800, 72),
}

data class ExportOptions(
    val format: ExportFormat = ExportFormat.PDF,
    val quality: ExportQuality = ExportQuality.FULL,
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
            val base = safeFileName(withoutPersonalInfo(document.title, options.redact))
            try {
                when (options.format) {
                    ExportFormat.PDF -> exportPdf(File(folder, "$base.pdf"), pages, options)
                    ExportFormat.JPEG -> exportImages(folder, base, "jpg", pages, options)
                    ExportFormat.PNG -> exportImages(folder, base, "png", pages, options)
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
                    val landscape = bitmap.width > bitmap.height
                    val pageW = if (landscape) A4_LONG else A4_SHORT
                    val pageH = if (landscape) A4_SHORT else A4_LONG
                    val scale = min(pageW / bitmap.width, pageH / bitmap.height)
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val x0 = (pageW - drawW) / 2f
                    val y0 = (pageH - drawH) / 2f
                    val runs = prepared.words.map { word ->
                        val h = word.box.height * scale
                        JpegPdfWriter.TextRun(
                            text = word.text,
                            x = x0 + word.box.left * scale,
                            baselineY = y0 + drawH - word.box.bottom * scale + h * 0.2f,
                            fontSize = max(1f, h * 0.85f),
                            width = (word.box.right - word.box.left) * scale,
                        )
                    }
                    pdf.addPage(
                        jpeg = jpegBytes(bitmap, options.quality.jpegQuality),
                        imageWidthPx = bitmap.width,
                        imageHeightPx = bitmap.height,
                        pageWidth = pageW,
                        pageHeight = pageH,
                        imageX = x0,
                        imageY = y0,
                        imageWidth = drawW,
                        imageHeight = drawH,
                        text = runs,
                    )
                    bitmap.recycle()
                }
            }
        }
        return ExportResult(listOf(file), ExportFormat.PDF.mime, redacted)
    }

    private suspend fun exportImages(folder: File, base: String, extension: String, pages: List<PageEntity>, options: ExportOptions): ExportResult {
        var redacted = 0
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
        var redacted = 0
        val text = pages.mapIndexed { i, page ->
            // Shared straight after scanning, the text may not have been read yet.
            val raw = page.ocrText ?: ocr.recognizeFile(page.originalPath)
            val clean = if (redact.isEmpty()) raw else {
                val matches = SensitiveDataDetector.find(raw, redact)
                redacted += matches.size
                maskText(raw, matches.map { it.range })
            }
            if (pages.size > 1) "--- Page ${i + 1} ---\n$clean" else clean
        }.joinToString("\n\n")
        file.writeText(text)
        return ExportResult(listOf(file), ExportFormat.TEXT.mime, redacted)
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
    private suspend fun prepare(page: PageEntity, options: ExportOptions, needWords: Boolean): PreparedPage {
        val bitmap = ImageProcessor.decode(page.imagePath, options.quality.maxDim)
        if (options.redact.isEmpty() && !needWords) return PreparedPage(bitmap, emptyList(), 0)

        // Read the unfiltered page (better recognition), then place the words on the filtered one.
        val source = ImageProcessor.decode(page.originalPath, TextReader.READ_DIM)
        val sx = bitmap.width.toFloat() / source.width
        val sy = bitmap.height.toFloat() / source.height
        val lines = try {
            ocr.recognize(source)
        } finally {
            source.recycle()
        }
        val sensitive = SensitiveWords.find(lines, options.redact)
        // Hidden words are left out of the text layer too, so they can't be copied.
        val words = lines.flatMap { it.words }.filter { it !in sensitive.hidden }.map { it.scaled(sx, sy) }
        if (sensitive.hidden.isEmpty()) return PreparedPage(bitmap, words, 0)

        val covered = if (bitmap.isMutable) bitmap else ImageProcessor.editableCopy(bitmap).also { bitmap.recycle() }
        val canvas = Canvas(covered)
        val ink = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        for (word in sensitive.hidden) {
            val box = word.scaled(sx, sy).box
            val pad = box.height * 0.15f
            canvas.drawRect(box.left - pad, box.top - pad, box.right + pad, box.bottom + pad, ink)
        }
        return PreparedPage(covered, words, sensitive.count)
    }

    private fun OcrWord.scaled(sx: Float, sy: Float) =
        OcrWord(text, Box(box.left * sx, box.top * sy, box.right * sx, box.bottom * sy), sure)

    private fun jpegBytes(bitmap: Bitmap, quality: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) throw IOException("A page could not be added to the PDF.")
        return bytes.toByteArray()
    }

    companion object {
        private const val A4_SHORT = 595f
        private const val A4_LONG = 842f

        fun safeFileName(title: String): String =
            title.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "_").replace(" · ", " - ").trim().take(80).ifBlank { "Scancade scan" }

        /** The name of a copy must not give away what is blacked out in it. */
        internal fun withoutPersonalInfo(title: String, types: Set<SensitiveType>): String =
            SensitiveDataDetector.find(title, types).asReversed().fold(title) { text, found -> text.replaceRange(found.range, "hidden") }

        fun maskText(text: String, ranges: List<IntRange>): String {
            val chars = text.toCharArray()
            for (r in ranges) for (i in r) if (i in chars.indices && !chars[i].isWhitespace()) chars[i] = '█'
            return String(chars)
        }

        internal fun csv(value: String): String {
            // A name that starts like a formula would be run by Excel; the apostrophe makes it plain text.
            val safe = if (value.firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
            return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    }
}
