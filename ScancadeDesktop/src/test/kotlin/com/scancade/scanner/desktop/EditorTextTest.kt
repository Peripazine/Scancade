package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.edit.SaveOptions
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.SensitiveType
import org.junit.After
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the text on the pages is good for: searching, names, a text file and hiding personal info. All of it made up. */
class EditorTextTest {

    private val root: Path = Files.createTempDirectory("scancade-text")
    private val out: Path = root.resolve("saved")
    private val reads = AtomicInteger()

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    /** Lines of words, each word 100 wide and 40 tall in a page that is 1000 wide, whatever its size. */
    private fun reading(vararg lines: String) = PageReader { picture: Raster ->
        reads.incrementAndGet()
        val k = picture.width / 1000f
        lines.mapIndexed { row, line ->
            OcrLine(line.split(" ").mapIndexed { i, word -> OcrWord(word, Box((100 + i * 120) * k, (200 + row * 100) * k, (200 + i * 120) * k, (240 + row * 100) * k)) })
        }
    }

    private fun jpg(seed: Int, w: Int = 620, h: Int = 877): Path =
        root.resolve("page$seed.jpg").also { Files.write(it, MadeUpScans.pageJpeg(seed, w, h)) }

    private fun editor(reader: PageReader?, vararg pages: Path, isId: Boolean = false) =
        Editor("Test", "Made-up name", pages.flatMap { Opening.finished(it, root.resolve("work")).pages }, isId = isId, isUnnamed = true, reader = reader)

    private fun textOf(pdf: Path) = Files.readString(pdf, Charsets.ISO_8859_1)

    @Test
    fun aPdfCanBeSearchedAndThePageIsStillTheOriginal() {
        val page = jpg(1)
        val editor = editor(reading("Sample Store", "Total 120.00"), page)
        val saved = editor.save(out, "Sample", SaveFormat.PDF)
        val pdf = textOf(saved.single())
        for (word in listOf("Sample", "Store", "Total", "120.00")) assertTrue("($word" in pdf, "$word can be found")
        assertTrue("3 Tr" in pdf, "invisible")
        assertContentEquals(Files.readAllBytes(page), PdfPages.read(Files.readAllBytes(saved.single())).single().jpeg, "the picture isn't pressed again")
        assertEquals(0, saved.hidden)
        editor.save(out, "Sample", SaveFormat.TEXT)
        assertEquals(1, reads.get(), "a page is read only once")
    }

    @Test
    fun withoutAReaderEverythingButTextStillWorks() {
        val editor = editor(null, jpg(1))
        assertFalse(editor.canRead)
        assertNull(editor.readFirstPages()?.name)
        assertEquals(1, editor.save(out, "Plain", SaveFormat.PDF).size)
        assertFailsWith<IOException> { editor.save(out, "Plain", SaveFormat.TEXT) }
        assertFailsWith<IOException> { editor.save(out, "Plain", SaveFormat.PDF, SaveOptions(redact = SensitiveType.entries.toSet())) }
        assertEquals(1, Files.list(out).use { it.count() }, "what failed left nothing behind")
        // A reader that gives up only costs the text.
        val broken = editor(PageReader { throw IOException("made-up problem") }, jpg(1))
        assertEquals(1, broken.save(out, "Plain", SaveFormat.PDF).size)
    }

    @Test
    fun aTextFileHasThePagesInOrder() {
        val editor = editor(reading("First line", "Second line"), jpg(1), jpg(2))
        val file = editor.save(out, "Words", SaveFormat.TEXT).single()
        assertEquals("Words.txt", file.fileName.toString())
        assertEquals("--- Page 1 ---\nFirst line\nSecond line\n\n--- Page 2 ---\nFirst line\nSecond line", Files.readString(file).trim())
        val empty = assertFailsWith<IOException> { editor(PageReader { emptyList() }, jpg(1)).save(out, "None", SaveFormat.TEXT) }
        assertEquals("No text was found on this page.", empty.message)
    }

    @Test
    fun personalInfoIsBlackInThePictureAndGoneFromTheText() {
        val editor = editor(reading("Contact juan@example.com today"), jpg(1))
        val all = SaveOptions(redact = SensitiveType.entries.toSet())
        val pdf = editor.save(out, "Letter to juan@example.com", SaveFormat.PDF, all)
        assertEquals(1, pdf.hidden)
        assertFalse("juan" in pdf.single().fileName.toString(), "${pdf.single().fileName}")
        val text = textOf(pdf.single())
        assertFalse("juan@example" in text)
        assertTrue("(Contact" in text && "(today" in text)
        fun check(bytes: ByteArray) {
            val picture = ImageIO.read(ByteArrayInputStream(bytes))
            val k = picture.width / 1000.0
            for ((x, y) in listOf(225 to 205, 270 to 220, 315 to 235)) assertTrue((picture.getRGB((x * k).toInt(), (y * k).toInt()) and 0xFF) < 40, "covered at $x, $y")
        }
        check(PdfPages.read(Files.readAllBytes(pdf.single())).single().jpeg)
        for (format in listOf(SaveFormat.JPG, SaveFormat.PNG)) check(Files.readAllBytes(editor.save(out, "Picture", format, all).single()))
        val words = Files.readString(editor.save(out, "Words", SaveFormat.TEXT, all).single())
        assertFalse("juan" in words, words)
        assertTrue("Contact" in words && "today" in words)
        // The page on the screen isn't touched, and saving it without hiding shows everything again.
        val open = editor.save(out, "Open", SaveFormat.JPG)
        assertContentEquals(Files.readAllBytes(jpg(1)), Files.readAllBytes(open.single()))
        // Only the kinds that were chosen.
        assertEquals(0, editor.save(out, "Numbers", SaveFormat.PDF, SaveOptions(redact = setOf(SensitiveType.CARD))).hidden)
    }

    @Test
    fun nothingIsSavedIfWhatToHideCannotBeRead() {
        val editor = editor(PageReader { throw IOException("made-up problem") }, jpg(1))
        val e = assertFailsWith<IOException> { editor.save(out, "Letter", SaveFormat.JPG, SaveOptions(redact = setOf(SensitiveType.EMAIL))) }
        assertTrue("couldn't be read" in e.message!!, e.message)
        assertTrue(!Files.exists(out) || Files.list(out).use { it.count() } == 0L)
    }

    @Test
    fun bothSidesOfAnIdAreOnOnePageInTheirRealSize() {
        val editor = editor(reading("Sample Card"), jpg(1, 1011, 638), jpg(2, 1011, 638), isId = true)
        val one = textOf(editor.save(out, "Card", SaveFormat.PDF, SaveOptions(PaperSize.A4, PageLayout.ID_STACKED, CardSize.CARD)).single())
        assertEquals(1, Regex("/MediaBox").findAll(one).count())
        assertEquals(2, Regex("/Subtype /Image").findAll(one).count())
        // 85.6 mm are 242.65 points.
        assertEquals(2, Regex("""242\.6\d 0 0 """).findAll(one).count(), one.lines().filter { " Do" in it || " cm" in it }.toString())
        val two = textOf(editor.save(out, "Card", SaveFormat.PDF, SaveOptions(PaperSize.A4, PageLayout.ID_BACK_TO_BACK, CardSize.CARD)).single())
        assertEquals(2, Regex("/MediaBox").findAll(two).count())
    }

    @Test
    fun aNameComesFromThePages() {
        val receipt = editor(reading("SAMPLE CORNER STORE", "Official Receipt", "Date 03/14/2026", "Total 120.00"), jpg(1)).readFirstPages()!!
        assertTrue(receipt.name != null && "·" !in receipt.name!! && "/" !in receipt.name!! && !receipt.isId, "${receipt.name}")
        val id = editor(reading("REPUBLIC OF SAMPLE", "Name JUAN SAMPLE"), jpg(1), isId = true).readFirstPages()!!
        assertTrue(id.isId && (id.name == null || "/" !in id.name!!), "${id.name}")
        assertTrue(editor(reading("Republic of Sample", "Driver's License", "License No. N01-23-456789", "Date of Birth 1990/01/02"), jpg(1)).readFirstPages()!!.isId, "seen from the text")
        assertNull(editor(PageReader { emptyList() }, jpg(1)).readFirstPages())
    }

    @Test
    fun namesThatACameraGaveSayNothing() {
        fun says(name: String) = !Opening.saysNothing(Path.of(name))
        for (name in listOf("IMG_20260314_101112.jpg", "DSC01234.JPG", "PXL_20260314.jpg", "20260314_101112.jpg", "Screenshot (12).png", "WhatsApp Image 2026-03-14 at 10.11.12.jpeg", "image.png", "Photo 1.jpg", "scan0001.jpg"))
            assertFalse(says(name), name)
        for (name in listOf("Electric bill.jpg", "Imagine.png", "Photography class notes.jpg", "Scandal.png", "Lola's recipe.jpg")) assertTrue(says(name), name)
    }
}
