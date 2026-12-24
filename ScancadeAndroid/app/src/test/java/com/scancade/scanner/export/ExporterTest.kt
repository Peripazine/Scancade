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
import com.scancade.scanner.smart.SensitiveDataDetector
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

    /** What is shown before sending must be what is then sent. */
    @Test
    fun thePreviewIsLaidOutLikeTheFile() {
        val number = """(-?[\d.]+)"""
        val sizes = listOf(600 to 400, 600 to 400)
        for (layout in PageLayout.entries) for (paper in PaperSize.entries) {
            // By hand: the second one smaller, on the first page and near a corner.
            val custom = Placement.of(sizes, PageLayout.MARGINS, paper, CardSize.CARD).moved(1, 0).let { it.with(it.find(1)!!.scaled(0.5f).copy(x = 20f, y = 30f)) }
            val options = ExportOptions(paper = paper, layout = layout, custom = custom.takeIf { layout == PageLayout.CUSTOM }, searchablePdf = false)
            val name = "$layout, $paper"
            val pdf = export(options, 600, 400).files.single().readText(Charsets.ISO_8859_1)
            val preview = PreviewPages.of(sizes, options)
            val boxes = Regex("""/MediaBox \[0 0 $number $number]""").findAll(pdf).map { it.groupValues.drop(1).map(String::toFloat) }.toList()
            assertEquals(name, boxes.size, preview.size)
            preview.zip(boxes).forEach { (page, box) ->
                assertEquals(name, box[0], page.width, 0.01f)
                assertEquals(name, box[1], page.height, 0.01f)
            }
            assertEquals(name, listOf(0, 1), preview.flatMap { it.scans }.map { it.scan })
            val places = preview.flatMap { page -> page.scans.map { if (layout.isForId) listOf(1f, 1f, it.x, page.height - it.bottom) else listOf(it.width, it.height, it.x, page.height - it.bottom) } }
            val real = Regex("""q $number 0 0 $number $number $number cm""").findAll(pdf).map { it.groupValues.drop(1).map(String::toFloat) }.toList()
            assertEquals(name, 2, real.size)
            places.zip(real).forEach { (a, b) -> for (i in a.indices) assertEquals("$name: $places, $real", b[i], a[i], 0.02f) }
            if (layout == PageLayout.CUSTOM) assertEquals(name, 1 to 20f, preview.size to preview[0].scans[1].x)
        }
        assertEquals("pictures have no paper around them", listOf(600f to 400f, 600f to 400f), PreviewPages.of(sizes, ExportOptions(ExportFormat.JPEG)).map { it.width to it.height })
        assertTrue(PreviewPages.of(sizes, ExportOptions(ExportFormat.TEXT)).isEmpty())
    }

    @Test
    fun thePreviewCoversWhatTheFileHides() = runBlocking {
        val redact = SensitiveType.entries.toSet()
        val sent = ImageProcessor.decode(export(ExportOptions(ExportFormat.PNG, redact = redact)).files.first().path, 700)
        val page = repository.getPages(exported).first()
        val exporter = app.container.exporter
        val shown = exporter.preview(page, 700, redact, exporter.read(page))
        val open = exporter.preview(page, 700, emptySet(), null)
        assertEquals(sent.width to sent.height, shown.width to shown.height)
        fun black(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }.count { Color.red(it) + Color.green(it) + Color.blue(it) < 60 }
        assertTrue("something is covered", black(shown) > black(open) + 500)
        assertEquals("as much as in the file", black(sent).toFloat(), black(shown).toFloat(), black(sent) * 0.05f)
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

    /** An ID's text must lie on the words too, also on a side that had to be turned. */
    @Test
    fun idsArePrintedInTheirRealSize() {
        val number = """(-?[\d.]+)"""
        for (layout in PageLayout.entries.filter { it.isForId }) {
            val made = export(ExportOptions(layout = layout), 1600, 1000).files.single()
            System.getenv("SCANCADE_SHOTS")?.let { made.copyTo(java.io.File(it, "id-$layout.pdf"), overwrite = true) }
            val pdf = made.readText(Charsets.ISO_8859_1)
            val pages = PageLayouts.of(List(2) { 1600 to 1000 }, layout, PaperSize.A4)
            val boxes = Regex("""/MediaBox \[0 0 $number $number]""").findAll(pdf).map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()
            assertEquals(pages.map { it.width to it.height }, boxes)
            val places = Regex("""q 1 0 0 1 $number $number cm""").findAll(pdf).map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()
            assertEquals(2, places.size)
            pages.flatMap { page -> page.scans.map { page to it } }.zip(places).forEach { (at, place) ->
                assertEquals(at.second.x, place.first, 0.01f)
                assertEquals(at.first.height - at.second.bottom, place.second, 0.01f)
            }
            val sizes = Regex("""$number 0 0 $number $number $number cm /Im""").findAll(pdf).map { it.groupValues.drop(1).map(String::toFloat) }.toList()
            for ((w, h, x, y) in sizes) assertEquals(listOf(242.65f, 153.07f, 0f, 0f), listOf(w, h, x, y))
            assertEquals("no more detail than a printer shows", List(2) { 1600 to 1000 }, pdfImageSizes(ExportResult(listOf(made), "", 0)))
            val (wordX, wordY) = Regex("""1 0 0 1 $number $number Tm \(Contact""").find(pdf)!!.groupValues.drop(1).map(String::toFloat)
            assertEquals(1000 / 20f / 1600, wordX / 242.65f, 0.01f)
            assertEquals(1 - 1.7f / 20, wordY / 153.07f, 0.02f)
        }
        val hidden = export(ExportOptions(layout = PageLayout.ID_STACKED, redact = setOf(SensitiveType.EMAIL)), 1600, 1000)
        assertEquals(2, hidden.redactedCount)
        assertFalse("juan" in hidden.files.single().readText(Charsets.ISO_8859_1))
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
        assertEquals("Call hidden or hidden", SensitiveDataDetector.withoutPersonalInfo("Call 0917 555 0123 or juan@example.com", SensitiveType.entries.toSet()))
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

    @Test
    fun aNameIsNeverRunAsAFormula() {
        for (start in listOf("=", "+", "-", "@", "\t=", "\r=")) {
            val cell = Exporter.csv(start + "HYPERLINK(1)")
            assertTrue(cell, cell.startsWith("'") || cell.startsWith("\"'"))
        }
        assertEquals("Corner Shop", Exporter.csv("Corner Shop"))
        assertEquals("\"Rice, \"\"5 kg\"\"\"", Exporter.csv("Rice, \"5 kg\""))
    }
}
