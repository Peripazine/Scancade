package com.scancade.scanner.export

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.TestApp
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentEntity
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.SensitiveType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class ExporterTest {

    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val repository = app.container.repository
    private var exported = 0L

    private fun export(options: ExportOptions, w: Int = 2000, h: Int = 3000): ExportResult = runBlocking {
        app.reader.lines = listOf("Contact juan@example.com", "Card 4111 1111 1111 1111")
        val page = ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), w, h)), PageFilter.ORIGINAL)
        val id = repository.createFromScan(listOf(page, page.copy(uri = Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), w, h)))))
        repository.processing.first { it.isEmpty() }
        exported = id
        app.container.exporter.export(repository.getDocument(id)!!, repository.getPages(id), options)
    }

    private fun pdfImageSizes(result: ExportResult) =
        Regex("""/Width (\d+)\s*/Height (\d+)""").findAll(result.files.single().readText(Charsets.ISO_8859_1))
            .map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.toList()

    @Test
    fun pdfKeepsFullResolutionUnlessASmallFileIsWanted() {
        val full = export(ExportOptions())
        assertEquals(List(2) { 2000 to 3000 }, pdfImageSizes(full))
        val small = export(ExportOptions(quality = ExportQuality.SMALL))
        assertEquals(List(2) { 1200 to 1800 }, pdfImageSizes(small))
        assertTrue(small.files.single().length() < full.files.single().length())
        assertTrue("an earlier export may still be uploading", full.files.single().exists())
        full.delete()
        assertFalse(full.files.single().parentFile!!.exists())
    }

    /** On every paper, the hidden text must lie on the words in the picture, or searching would mark the wrong place. */
    @Test
    fun thePagesOfAPdfHaveTheChosenPaper() {
        val number = """(-?[\d.]+)"""
        for ((w, h) in listOf(400 to 600, 600 to 400)) for (paper in PaperSize.entries) {
            val pdf = export(ExportOptions(paper = paper), w, h).files.single().readText(Charsets.ISO_8859_1)
            val name = "$paper, $w x $h"
            val place = paper.place(w, h)
            val boxes = Regex("""/MediaBox \[0 0 $number $number]""").findAll(pdf).map { it.groupValues.drop(1).map(String::toFloat) }.toList()
            assertEquals(name, 2, boxes.size)
            for ((pageW, pageH) in boxes) {
                assertEquals(name, place.pageWidth, pageW, 0.01f)
                assertEquals(name, place.pageHeight, pageH, 0.01f)
            }
            val (imageW, imageH, x, y) = Regex("""q $number 0 0 $number $number $number cm""").find(pdf)!!.groupValues.drop(1).map(String::toFloat)
            assertEquals(name, listOf(place.width, place.height, place.x, place.y).map { it.toInt() }, listOf(imageW, imageH, x, y).map { it.toInt() })
            // The first word starts one row in and stands on the second of 20 rows, as FakeReader puts it.
            val (wordX, wordY) = Regex("""1 0 0 1 $number $number Tm \(Contact""").find(pdf)!!.groupValues.drop(1).map(String::toFloat)
            assertEquals(name, h / 20f / w, (wordX - x) / imageW, 0.01f)
            assertEquals(name, 1 - 1.7f / 20, (wordY - y) / imageH, 0.02f)
        }
    }

    @Test
    fun blacksOutOnlyWhatWasAsked() {
        val result = export(ExportOptions(format = ExportFormat.JPEG, redact = setOf(SensitiveType.EMAIL)))
        assertEquals(2, result.redactedCount)
        val page = ImageProcessor.decode(result.files[0].path)
        // FakeReader puts line n on row n of 20, starting one row in; the address is the second word.
        val row = 3000 / 20f
        fun at(x: Float, line: Int) = Color.luminance(page.getPixel(x.toInt(), (row * (line + 0.35f)).toInt()))
        assertTrue("address", at(row * 7, 1) < 0.02f)
        assertTrue("card left alone", (0..20).any { at(row * 3 + it * 40, 2) > 0.5f })
    }

    @Test
    fun hiddenTextIsNotInThePdfOrTheTextFile() {
        val pdf = export(ExportOptions(redact = SensitiveType.entries.toSet()))
        assertEquals(4, pdf.redactedCount)
        val text = export(ExportOptions(format = ExportFormat.TEXT, redact = SensitiveType.entries.toSet())).files.single().readText()
        assertTrue(text, "Contact" in text && "juan" !in text && "4111" !in text)
    }

    @Test
    fun pngKeepsThePagesExactlyAsTheyAreSaved() = runBlocking<Unit> {
        val result = export(ExportOptions(format = ExportFormat.PNG), 1000, 1500)
        assertEquals("image/png", result.mime)
        assertEquals(listOf("Contact juan@example.com_1.png", "Contact juan@example.com_2.png"), result.files.map { it.name })
        repository.getPages(exported).zip(result.files).forEach { (page, file) ->
            assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), file.readBytes().take(4).map { it.toInt() and 0xFF })
            assertTrue("same pixels", ImageProcessor.decode(page.imagePath).sameAs(ImageProcessor.decode(file.path)))
        }
        val hidden = export(ExportOptions(format = ExportFormat.PNG, quality = ExportQuality.SMALL, redact = SensitiveType.entries.toSet()))
        assertEquals(4, hidden.redactedCount)
        assertEquals(1200 to 1800, ImageProcessor.sizeOf(hidden.files.first().path))
    }

    /** The first line of these pages, with the address, is also what Smart naming calls them. */
    @Test
    fun theNameOfACopyGivesNothingAway() {
        assertEquals("Contact juan@example.com.pdf", export(ExportOptions()).files.single().name)
        assertEquals("Contact hidden.pdf", export(ExportOptions(redact = SensitiveType.entries.toSet())).files.single().name)
        val pictures = export(ExportOptions(format = ExportFormat.JPEG, redact = setOf(SensitiveType.EMAIL)), 200, 300)
        assertEquals("Contact hidden" to listOf("Contact hidden_1.jpg", "Contact hidden_2.jpg"), pictures.folder to pictures.files.map { it.name })
        assertEquals("one file needs no folder", null, export(ExportOptions(), 200, 300).folder)
        assertEquals("Call hidden or hidden", Exporter.withoutPersonalInfo("Call 0917 555 0123 or juan@example.com", SensitiveType.entries.toSet()))
    }

    @Test
    fun runningOutOfMemoryIsToldInPlainWords() = runBlocking<Unit> {
        val id = repository.createFromScan(listOf(ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 400, 600)), PageFilter.ORIGINAL)))
        repository.processing.first { it.isEmpty() }
        val full = object : TextReader {
            override suspend fun recognize(bitmap: Bitmap): List<OcrLine> = throw OutOfMemoryError()
            override suspend fun quarterTurns(bitmap: Bitmap) = 0
        }
        val problem = runCatching { Exporter(app.container.files, full).export(repository.getDocument(id)!!, repository.getPages(id), ExportOptions()) }.exceptionOrNull()
        assertTrue("$problem", problem is IOException && "memory" in problem.message!!)
    }

    @Test
    fun expensesAreSafeToOpenInASpreadsheet() = runBlocking<Unit> {
        val docs = listOf(DocumentEntity(title = "Lunch, \"big\"", category = DocCategory.RECEIPT.name, merchant = "=HYPERLINK(1)", totalAmount = 1234.5, currency = "PHP"))
        val csv = app.container.exporter.exportExpensesCsv(docs).readText()
        assertTrue(csv, csv.startsWith("\uFEFFDate,Merchant,Total"))
        assertTrue(csv, "'=HYPERLINK(1),1234.50,PHP,Receipt,\"Lunch, \"\"big\"\"\"" in csv)
    }

    @Test
    fun expensesUseTheShopAsTheUserCorrectedIt() = runBlocking<Unit> {
        val read = DocumentEntity(title = "Receipt · Comer Shcp · 3 Dec 2026", category = DocCategory.RECEIPT.name, merchant = "Comer Shcp", totalAmount = 5.0)
        val renamed = read.copy(title = "Receipt · Corner Shop · 3 Dec 2026", autoNamed = false)
        val rows = app.container.exporter.exportExpensesCsv(listOf(read, renamed)).readLines()
        assertTrue(rows[1], ",Comer Shcp,5.00" in rows[1])
        assertTrue(rows[2], ",Corner Shop,5.00" in rows[2])
    }
}
