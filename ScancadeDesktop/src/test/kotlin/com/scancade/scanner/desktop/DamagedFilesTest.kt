package com.scancade.scanner.desktop

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.export.JpegPdfWriter
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Exif
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PictureFiles
import org.junit.After
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.DeflaterOutputStream
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Files that are broken, or made in a way the phone never makes them. Made-up files only. */
class DamagedFilesTest {

    private val root: Path = Files.createTempDirectory("scancade-damaged")
    private val out: Path = root.resolve("saved")

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private fun write(name: String, bytes: ByteArray): Path = root.resolve(name).also { Files.write(it, bytes) }

    private fun phonePdf(vararg pages: ByteArray, text: List<JpegPdfWriter.TextRun> = emptyList()): ByteArray {
        val bytes = ByteArrayOutputStream()
        JpegPdfWriter(bytes).use { pdf ->
            for (jpeg in pages) pdf.addPage(jpeg, 200, 280, 595f, 842f, 0f, 0f, 595f, 842f, text)
        }
        return bytes.toByteArray()
    }

    /** A PDF with one picture on its page, drawn as [drawing] says. */
    private fun pdfWithPicture(drawing: String, packed: Boolean = false, kids: String = "[3 0 R]"): ByteArray {
        val jpeg = MadeUpScans.pageJpeg(3, 200, 280)
        val plain = drawing.toByteArray(Charsets.ISO_8859_1)
        val content = if (packed) ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(plain) } }.toByteArray() else plain
        val pdf = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun say(text: String) = pdf.write(text.toByteArray(Charsets.ISO_8859_1))
        fun thing(dictionary: String, stream: ByteArray? = null) {
            offsets += pdf.size()
            say("${offsets.size} 0 obj\n$dictionary\n")
            if (stream != null) {
                say("stream\n")
                pdf.write(stream)
                say("\nendstream\n")
            }
            say("endobj\n")
        }
        say("%PDF-1.4\n")
        thing("<< /Type /Catalog /Pages 2 0 R >>")
        thing("<< /Type /Pages /Kids $kids /Count 1 >>")
        thing("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents [4 0 R] /Resources << /XObject << /Im0 5 0 R >> /Font << /F1 6 0 R >> >> >>")
        thing("<< /Length ${content.size}${if (packed) " /Filter /FlateDecode" else ""} >>", content)
        thing("<< /Type /XObject /Subtype /Image /Width 200 /Height 280 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>", jpeg)
        thing("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        val xref = pdf.size()
        say("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { say("%010d 00000 n \n".format(it)) }
        say("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return pdf.toByteArray()
    }

    // ------------------------------------------------------------------ PDFs

    @Test
    fun aDamagedPdfIsRefusedAndNeverCrashes() {
        val good = phonePdf(MadeUpScans.pageJpeg(1, 200, 280), MadeUpScans.pageJpeg(2, 200, 280))
        // Mostly the parts that say where things are, at both ends of the file.
        val random = Random(7)
        var refused = 0
        repeat(4_000) { n ->
            val bad = good.copyOf()
            repeat(1 + random.nextInt(4)) {
                val at = if (n % 2 == 0) good.size - 1 - random.nextInt(900) else random.nextInt(good.size)
                bad[at] = (if (random.nextBoolean()) '0'.code + random.nextInt(10) else random.nextInt(256)).toByte()
            }
            try {
                PdfPages.read(bad).forEach { it.jpeg }
            } catch (e: PdfPages.NotEditable) {
                refused++
            }
        }
        assertTrue(refused in 100..3_999, "$refused of 4000 were refused")
        repeat(300) { runCatching { PdfPages.read(good.copyOf(random.nextInt(good.size))) }.exceptionOrNull()?.let { assertTrue(it is PdfPages.NotEditable, "$it") } }
    }

    @Test(timeout = 20_000)
    fun aPdfThatGoesRoundInCirclesIsRefused() {
        assertFailsWith<PdfPages.NotEditable> { PdfPages.read(pdfWithPicture("/Im0 Do", kids = "[2 0 R 2 0 R 3 0 R]")) }
        assertFailsWith<PdfPages.NotEditable> { PdfPages.read(pdfWithPicture("/Im0 Do", kids = "[".repeat(200_000))) }
    }

    @Test
    fun aDamagedPdfAmongOthersIsReported() {
        val bad = write("bad.pdf", phonePdf(MadeUpScans.pageJpeg(1, 200, 280)).let { it.copyOf(it.size - 40) })
        val good = write("good.pdf", phonePdf(MadeUpScans.pageJpeg(2, 200, 280)))
        val opened = Opening.pictures(listOf(bad, good), root.resolve("work"))
        assertEquals(listOf("good.pdf"), opened.pages.map { it.from })
        assertTrue(opened.problem!!.startsWith("\"bad.pdf\" can't be edited."), opened.problem)
    }

    @Test
    fun aLetterWithOnePictureIsNotTakenForAScannedPage() {
        val place = "q 100 0 0 140 40 680 cm /Im0 Do Q"
        for (packed in listOf(false, true)) {
            assertFailsWith<PdfPages.NotEditable>("typed words would be lost") {
                PdfPages.read(pdfWithPicture("$place\nBT /F1 12 Tf 72 600 Td (Dear made-up reader) Tj ET", packed))
            }
            // Invisible words, as scanner apps add for searching, are fine: the picture is the page.
            assertEquals(1, PdfPages.read(pdfWithPicture("$place\nBT 3 Tr /F1 12 Tf (Dear) Tj [(made-up) -20 (reader)] TJ ET", packed)).size)
        }
        // The mode is put back by Q, so these words show again.
        assertFailsWith<PdfPages.NotEditable> { PdfPages.read(pdfWithPicture("$place q 3 Tr Q BT /F1 12 Tf (Shown) Tj ET")) }
        val words = listOf(JpegPdfWriter.TextRun("made-up words (in brackets)", 40f, 700f, 12f, 200f))
        assertEquals(1, PdfPages.read(phonePdf(MadeUpScans.pageJpeg(5, 200, 280), text = words)).size, "the phone's own searchable PDFs")
    }

    @Test
    fun aCameraNoteInsideAPdfDoesNotTurnThePageTwice() {
        val stored = withExif(MadeUpScans.pageJpeg(6, 200, 280), orientation = 6, film35 = 26)
        assertEquals(280 to 200, PictureFiles.read(stored, "alone").let { it.width to it.height }, "as a file, the note counts")
        val opened = Opening.finished(write("Camera.pdf", phonePdf(stored)), root.resolve("work"))
        assertEquals(200 to 280, PictureFiles.sizeOf(opened.pages.single().source), "in a PDF, it doesn't")
        val saved = Editor("Edit", "Camera", opened.pages).save(out, "Camera", SaveFormat.PDF).single()
        val page = PdfPages.read(Files.readAllBytes(saved)).single()
        assertEquals(200 to 280, PictureFiles.read(page.jpeg, "saved").let { it.width to it.height })
        assertEquals(stored.size, page.jpeg.size, "nothing but the note was changed")
        assertEquals(1, Exif.read(page.jpeg).orientation)
    }

    // ------------------------------------------------------------------ pictures

    @Test
    fun aGreyJpgIsSavedInColoursThatPdfReadersExpect() {
        val image = BufferedImage(120, 160, BufferedImage.TYPE_BYTE_GRAY)
        image.createGraphics().run { color = Color(200, 200, 200); fillRect(0, 0, 120, 160); dispose() }
        val grey = ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
        assertEquals(1, PictureFiles.jpegChannels(grey))
        val editor = Editor("Edit", "Grey", Opening.finished(write("Grey.jpg", grey), root.resolve("work")).pages)
        val page = PdfPages.read(Files.readAllBytes(editor.save(out, "Grey", SaveFormat.PDF).single())).single()
        assertEquals(3, PictureFiles.jpegChannels(page.jpeg))
        val c = PictureFiles.read(page.jpeg, "page").let { it.pixels[it.width * 80 + 60] }
        assertTrue((c and 0xFF) in 195..205 && (c shr 16 and 0xFF) in 195..205, Integer.toHexString(c))
    }

    @Test
    fun jpegChannelsAreReadWithoutTrippingOverDamage() {
        val colour = MadeUpScans.pageJpeg(8, 200, 280)
        assertEquals(3, PictureFiles.jpegChannels(colour))
        assertEquals(3, PictureFiles.jpegChannels(withExif(colour, orientation = 1, film35 = 26)))
        assertEquals(0, PictureFiles.jpegChannels("not a picture".toByteArray()))
        val random = Random(3)
        repeat(2_000) {
            val bad = colour.copyOf(4 + random.nextInt(900))
            repeat(3) { bad[2 + random.nextInt(bad.size - 2)] = random.nextInt(256).toByte() }
            PictureFiles.jpegChannels(bad)
            Exif.withoutTurn(bad)
        }
    }

    // ------------------------------------------------------------------ saving

    @Test
    fun aPdfThatFailsHalfwayLeavesNothingBehind() {
        val pages = Opening.finished(write("Two.pdf", phonePdf(MadeUpScans.pageJpeg(1, 200, 280))), root.resolve("work")).pages
        val gone = EditPage(EditPage.newId(), root.resolve("moved away.jpg"), "gone", true, Corners.WHOLE, filter = PageFilter.MAGIC, hideBackground = false, looked = true)
        val e = assertFailsWith<IOException> { Editor("Edit", "Two", pages + gone).save(out, "Two", SaveFormat.PDF) }
        assertTrue(e.message!!.contains("isn't there any more"), "it says what went wrong with the page: ${e.message}")
        assertEquals(emptyList(), Files.list(out).use { s -> s.map { it.fileName.toString() }.toList() })
    }

    @Test
    fun aSavedPdfIsNotHidden() {
        val pages = Opening.finished(write("One.jpg", MadeUpScans.pageJpeg(1, 200, 280)), root.resolve("work")).pages
        val saved = Editor("Edit", "One", pages).save(out, "One", SaveFormat.PDF).single()
        assertEquals(false, Files.isHidden(saved))
        assertContentEquals(MadeUpScans.pageJpeg(1, 200, 280), PdfPages.read(Files.readAllBytes(saved)).single().jpeg)
    }
}
