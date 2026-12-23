package com.scancade.scanner.desktop

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.edit.SaveOptions
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.imaging.PictureFiles
import org.junit.After
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Opening files into the editor, changing pages, and saving them as new files. Made-up files only. */
class EditorTest {

    private val root: Path = Files.createTempDirectory("scancade-editor")
    private val inbox: Path = Files.createDirectories(root.resolve("inbox"))
    private val out: Path = root.resolve("saved")
    private val home: Path = Files.createDirectories(root.resolve("home"))

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private fun work() = Opening.newWorkFolder(home)

    private fun write(name: String, bytes: ByteArray): Path = inbox.resolve(name).also { Files.write(it, bytes) }

    /** A PDF as the phone makes them: one JPG per page. */
    private fun phonePdf(vararg seeds: Int): ByteArray = phonePdf(seeds.map { MadeUpScans.pageJpeg(it, 620, 877) }, 620, 877)

    // ------------------------------------------------------------------ PDFs

    @Test
    fun thePagesOfAPhonePdfComeOutExactlyAsStored() {
        val pdf = phonePdf(1, 2, 3)
        val pages = PdfPages.read(pdf)
        assertEquals(3, pages.size)
        pages.forEachIndexed { i, page ->
            assertContentEquals(MadeUpScans.pageJpeg(i + 1, 620, 877), page.jpeg)
            assertEquals(0, page.rotate)
        }
    }

    @Test
    fun aPdfMadeAnotherWayIsRefusedPolitely() {
        val typed = assertFailsWith<PdfPages.NotEditable> { PdfPages.read(MadeUpScans.pdf("Made-up typed letter")) }
        assertTrue(typed.message!!.contains("made another way"), typed.message)
        val notPdf = assertFailsWith<PdfPages.NotEditable> { PdfPages.read("hello".toByteArray()) }
        assertTrue(notPdf.message!!.contains("isn't a PDF"), notPdf.message)
        val cut = phonePdf(1).let { it.copyOfRange(0, it.size / 2) }
        assertFailsWith<PdfPages.NotEditable> { PdfPages.read(cut) }
    }

    // ------------------------------------------------------------------ opening

    @Test
    fun importedPicturesStayWholeAndBrokenOnesAreReported() {
        val photo = write("table photo.jpg", MadeUpPhotos.pageOnTable().jpeg())
        val broken = write("broken.jpg", "no picture here".toByteArray())
        val notes = write("notes.txt", "made-up notes".toByteArray())
        val opened = Opening.pictures(listOf(photo, broken, notes, inbox.resolve("gone.png")), work())
        assertEquals(1, opened.pages.size)
        val page = opened.pages.single()
        assertFalse(page.earlier)
        assertTrue(page.looked && page.corners == Corners.WHOLE && !page.flatten && !page.hideBackground, "nothing is cut off or bent straight by itself")
        assertEquals(PageFilter.MAGIC, page.filter, "as the phone starts imported photos")
        assertEquals(3, opened.problems.size)
        assertTrue(opened.problem!!.startsWith("3 files couldn't be opened."), opened.problem)
    }

    @Test
    fun aReceivedPdfOpensAsFinishedPagesAndItsCopiesGoAway() {
        val pdf = write("Receipt.pdf", phonePdf(4, 5))
        val work = work()
        val opened = Opening.finished(pdf, work)
        assertEquals(2, opened.pages.size)
        assertTrue(opened.pages.all { it.earlier && it.looked && it.filter == PageFilter.ORIGINAL && it.corners == Corners.WHOLE })
        assertEquals(listOf("Receipt.pdf, page 1", "Receipt.pdf, page 2"), opened.pages.map { it.from })
        assertTrue(Files.isDirectory(work))
        Editor("Edit Receipt.pdf", "Receipt edited", opened.pages, work).close()
        assertFalse(Files.exists(work), "the copies of the pages are removed")
    }

    @Test
    fun copiesLeftBehindByAnEarlierRunAreRemoved() {
        val old = Files.createDirectories(home.resolve("editing").resolve("old"))
        Files.write(old.resolve("page.jpg"), byteArrayOf(1))
        Files.setLastModifiedTime(old, FileTime.from(Instant.now().minusSeconds(3600)))
        val current = Files.createDirectories(home.resolve("editing").resolve("current"))
        Opening.cleanUp(home)
        assertFalse(Files.exists(old))
        assertTrue(Files.exists(current), "an editor open right now keeps its folder")
    }

    // ------------------------------------------------------------------ editing and saving

    @Test
    fun aWholePictureKeepsItsShapeAndCanStillBeCropped() {
        val photo = MadeUpPhotos.pageOnTable(seed = 9)
        val path = write("table photo.jpg", photo.jpeg())
        val editor = Editor("Imported pictures", "table photo", Opening.pictures(listOf(path), work()).pages)
        val page = editor.pages.single()
        assertEquals(listOf(1600 to 1200), editor.shapes())
        assertEquals(1600 to 1200, editor.render(page, 1600).let { it.width to it.height })
        // Find page, in the crop screen.
        editor.change(page.id) { it.copy(looked = false, hideBackground = true) }
        editor.found(page.id, editor.findCorners(editor.pages.single()))
        val (w, h) = editor.shapes().single()
        assertTrue(abs(h / w.toFloat() - 1.4142f) < 0.05f, "an A4 page, got $w x $h")
        val whole = editor.render(editor.pages.single(), 6000)
        assertEquals(w to h, whole.width to whole.height, "the shape is worked out as the page is made")
    }

    /** As when a card was scanned by another app: the portrait on it must not be taken for the page. */
    @Test
    fun aCardWithAPortraitIsNotCutDownToThePortrait() {
        val card = BufferedImage(1011, 638, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().run {
                color = java.awt.Color(0xE9EDF2); fillRect(0, 0, 1011, 638)
                color = java.awt.Color(0x334455); fillRect(60, 170, 270, 350)
                for (row in 0 until 6) fillRect(400, 190 + row * 55, 420, 14)
                dispose()
            }
        }
        val path = inbox.resolve("card.png").also { ImageIO.write(card, "png", it.toFile()) }
        val editor = Editor("Imported pictures", "card", Opening.pictures(listOf(path), work()).pages)
        assertEquals(listOf(1011 to 638), editor.shapes())
        val saved = editor.save(out, "card", SaveFormat.PNG).single()
        assertEquals(1011 to 638, PictureFiles.sizeOf(saved))
    }

    @Test
    fun aPhotoFromTheCameraIsFoundCutOutAndSavedAsAPdf() {
        val photo = MadeUpPhotos.pageOnTable(seed = 9)
        val path = write("table photo.jpg", photo.jpeg())
        val before = Files.readAllBytes(path)
        val editor = Editor("Camera", "table photo", Opening.taken(listOf(path), work()).pages)
        val page = editor.pages.single()
        assertTrue(!page.looked && page.hideBackground && !page.flatten)
        val corners = editor.findCorners(page)
        photo.corners.list.zip(corners.list).forEach { (want, got) ->
            assertTrue(hypot((want.x - got.x) * 1600, (want.y - got.y) * 1200) < 25, "corner $got should be near $want")
        }
        editor.found(page.id, corners)
        assertFalse(editor.changed, "finding the page is not a change")

        val saved = editor.save(out, "table photo", SaveFormat.PDF)
        assertEquals(listOf("table photo.pdf"), saved.map { it.fileName.toString() })
        val inside = PdfPages.read(Files.readAllBytes(saved.single())).single()
        val (w, h) = PictureFiles.read(inside.jpeg, "page").let { it.width to it.height }
        assertTrue(abs(h / w.toFloat() - 1.4142f) < 0.05f, "an A4 page, got $w x $h")
        assertContentEquals(before, Files.readAllBytes(path), "the photo is untouched")
    }

    @Test
    fun editingAReceivedPdfMakesANewFileAndKeepsUntouchedPagesAsTheyWere() {
        val original = phonePdf(11, 12)
        val pdf = write("Receipt.pdf", original)
        val opened = Opening.finished(pdf, work())
        val editor = Editor("Edit Receipt.pdf", Opening.suggestedName(listOf(pdf), edited = true), opened.pages, opened.pages.first().source.parent)
        assertEquals("Receipt edited", editor.suggestedName)
        val second = editor.pages[1]
        editor.change(second.id) { it.copy(turns = 1, filter = PageFilter.GRAYSCALE) }
        assertTrue(editor.changed)

        val saved = editor.save(inbox, editor.suggestedName, SaveFormat.PDF).single()
        assertEquals("Receipt edited.pdf", saved.fileName.toString())
        assertContentEquals(original, Files.readAllBytes(pdf), "the received PDF is not changed")
        val pages = PdfPages.read(Files.readAllBytes(saved))
        assertEquals(2, pages.size)
        assertContentEquals(MadeUpScans.pageJpeg(11, 620, 877), pages[0].jpeg, "an untouched page keeps its own bytes")
        val turned = PictureFiles.read(pages[1].jpeg, "page 2")
        assertEquals(877 to 620, turned.width to turned.height, "page 2 lies on its side now")
        editor.close()
    }

    @Test
    fun thePagesOfAPdfHaveTheChosenPaper() {
        val editor = Editor("Edit", "Pages", Opening.finished(write("two.pdf", phonePdf(13, 14)), work()).pages)
        editor.change(editor.pages[1].id) { it.copy(turns = 1) }
        fun pageSizes(paper: PaperSize): List<Pair<Float, Float>> {
            val pdf = Files.readAllBytes(editor.save(out, "Pages", SaveFormat.PDF, SaveOptions(paper)).single())
            assertEquals(2, PdfPages.read(pdf).size, "$paper can be opened again")
            return Regex("""/MediaBox \[0 0 ([\d.]+) ([\d.]+)]""").findAll(pdf.toString(Charsets.ISO_8859_1))
                .map { it.groupValues[1].toFloat() to it.groupValues[2].toFloat() }.toList()
        }
        assertEquals(listOf(595f to 842f, 842f to 595f), pageSizes(PaperSize.A4))
        assertEquals(listOf(612f to 792f, 792f to 612f), pageSizes(PaperSize.LETTER))
        assertEquals(listOf(612f to 936f, 936f to 612f), pageSizes(PaperSize.LONG_BOND))
        assertEquals(listOf(612f to 1008f, 1008f to 612f), pageSizes(PaperSize.LEGAL))
        assertEquals(listOf(420f to 595f, 595f to 420f), pageSizes(PaperSize.A5))
        val (upright, wide) = pageSizes(PaperSize.FIT)
        assertEquals(620 / 877f, upright.first / upright.second, 0.001f, "the shape of the scan")
        assertEquals(877 / 620f, wide.first / wide.second, 0.001f)
    }

    @Test
    fun jpgsAreOnePerPageAndNeverOverwrite() {
        val a = write("a.jpg", MadeUpScans.pageJpeg(21, 620, 877))
        val b = write("b.jpg", MadeUpScans.pageJpeg(22, 620, 877))
        val two = Editor("Edit", "Pages", Opening.finished(a, work()).pages + Opening.finished(b, work()).pages)
        fun Editor.saved() = save(out, "Pages", SaveFormat.JPG).map { out.relativize(it).toString().replace('\\', '/') }
        assertEquals(listOf("Pages/Pages_1.jpg", "Pages/Pages_2.jpg"), two.saved(), "several pictures get their own folder")
        assertEquals(listOf("Pages (1)/Pages_1.jpg", "Pages (1)/Pages_2.jpg"), two.saved())
        val broken = Editor("Edit", "Pages", two.pages + two.pages[0].copy(id = EditPage.newId(), source = inbox.resolve("gone.jpg")))
        assertFailsWith<IOException> { broken.save(out, "Broken", SaveFormat.JPG) }
        assertFalse(Files.exists(out.resolve("Broken")), "nothing is left half done")
        val one = Editor("Edit", "Pages", Opening.finished(a, work()).pages)
        assertEquals(listOf("Pages.jpg"), one.save(out, "Pages", SaveFormat.JPG).map { it.fileName.toString() })
        assertEquals(listOf("Pages (1).jpg"), one.save(out, "Pages", SaveFormat.JPG).map { it.fileName.toString() })
        assertContentEquals(Files.readAllBytes(a), Files.readAllBytes(out.resolve("Pages.jpg")), "an untouched page is copied as it is")
        assertFalse(Files.list(out).use { s -> s.anyMatch { it.fileName.toString().endsWith(".part") } })
        val long = two.save(out, "x".repeat(400), SaveFormat.JPG)
        assertEquals(listOf("x".repeat(80) + "_1.jpg", "x".repeat(80) + "_2.jpg"), long.map { it.fileName.toString() }, "short enough for other programs")
        assertEquals("x".repeat(80), long.first().parent.fileName.toString())
    }

    @Test
    fun pngKeepsEveryPixel() {
        val jpg = write("a.jpg", MadeUpScans.pageJpeg(21, 620, 877))
        val saved = Editor("Edit", "Pages", Opening.finished(jpg, work()).pages).save(out, "Pages", SaveFormat.PNG).single()
        assertEquals("Pages.png", saved.fileName.toString())
        assertTrue(PictureFiles.isPng(Files.readAllBytes(saved)))
        assertContentEquals(PictureFiles.read(jpg).pixels, PictureFiles.read(saved).pixels)

        val again = Editor("Edit", "Pages", Opening.finished(saved, work()).pages + Opening.finished(jpg, work()).pages)
        val both = again.save(out, "Both", SaveFormat.PNG)
        assertEquals(listOf("Both/Both_1.png", "Both/Both_2.png"), both.map { out.relativize(it).toString().replace('\\', '/') })
        assertContentEquals(Files.readAllBytes(saved), Files.readAllBytes(both[0]), "an untouched page is copied as it is")
        // A PNG page in a PDF or a JPG has to become a JPG first.
        assertEquals(2, PdfPages.read(Files.readAllBytes(again.save(out, "Both", SaveFormat.PDF).single())).size)
        assertEquals(3, PictureFiles.jpegChannels(Files.readAllBytes(again.save(out, "Jpg", SaveFormat.JPG).first())))
    }

    @Test
    fun pagesMoveGoAndAllTakeOneFilter() {
        val pages = (1..3).map { i ->
            EditPage(EditPage.newId(), write("p$i.jpg", MadeUpScans.pageJpeg(i, 200, 280)), "p$i.jpg", true, Corners.WHOLE, filter = PageFilter.ORIGINAL, hideBackground = false, looked = true)
        }
        val editor = Editor("Edit", "p", pages)
        editor.move(pages[2].id, -1)
        assertEquals(listOf("p1.jpg", "p3.jpg", "p2.jpg"), editor.pages.map { it.from })
        editor.move(pages[0].id, -1)
        assertEquals(listOf("p1.jpg", "p3.jpg", "p2.jpg"), editor.pages.map { it.from }, "the first page can't go earlier")
        editor.select(pages[2].id)
        editor.delete(pages[2].id)
        assertEquals(listOf("p1.jpg", "p2.jpg"), editor.pages.map { it.from })
        assertEquals(pages[1].id, editor.selected?.id, "the next page is shown")
        editor.filterAll(PageFilter.BLACK_WHITE)
        assertTrue(editor.pages.all { it.filter == PageFilter.BLACK_WHITE })
    }

    @Test
    fun aFolderThatCantBeUsedIsExplainedAndNothingIsLeft() {
        val page = write("a.jpg", MadeUpScans.pageJpeg(31, 200, 280))
        val editor = Editor("Edit", "a", Opening.finished(page, work()).pages)
        val blocked = root.resolve("a file, not a folder").also { Files.write(it, byteArrayOf(1)) }
        val e = assertFailsWith<IOException> { editor.save(blocked.resolve("inside"), "a", SaveFormat.PDF) }
        assertTrue(e.message!!.startsWith("Scancade couldn't save in"), e.message)
        val gone = assertFailsWith<IOException> {
            Editor("Edit", "a", listOf(editor.pages.single().copy(source = inbox.resolve("moved away.jpg"), filter = PageFilter.MAGIC))).save(out, "a", SaveFormat.PDF)
        }
        assertTrue(gone.message!!.contains("isn't there any more"), gone.message)
        assertFalse(Files.exists(out.resolve("a.pdf")))
    }

    @Test
    fun runningOutOfMemoryWhileSavingIsExplainedAndNothingIsLeft() {
        val reader = PageReader { listOf(OcrLine(listOf(OcrWord("Sample", Box(10f, 10f, 60f, 30f))))) }
        val editor = Editor("Edit", "a", Opening.finished(write("a.jpg", MadeUpScans.pageJpeg(32, 200, 280)), work()).pages, reader = reader)
        for (format in SaveFormat.entries) for (at in 0..1) {
            val e = assertFailsWith<IOException>("$format, $at") { editor.save(out, "a", format) { done, _ -> if (done == at) throw OutOfMemoryError() } }
            assertTrue(e.message!!.contains("free memory"), e.message)
            assertEquals(emptyList(), Files.list(out).use { files -> files.map { it.fileName.toString() }.toList() }, "$format, $at")
        }
    }
}
