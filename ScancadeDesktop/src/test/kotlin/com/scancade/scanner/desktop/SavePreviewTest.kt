package com.scancade.scanner.desktop

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.edit.SaveOptions
import com.scancade.scanner.desktop.ui.SavePreview
import com.scancade.scanner.desktop.ui.sheetsOf
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What is shown before saving is what will be in the file. Everything on the pages is made up. */
@OptIn(ExperimentalTestApi::class)
class SavePreviewTest {

    private val root: Path = Files.createTempDirectory("scancade-preview")

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private fun editor(pages: Int, reader: PageReader? = null) = Editor(
        "Test", "Made-up name",
        (1..pages).flatMap { seed ->
            val file = root.resolve("page$seed.jpg").also { Files.write(it, MadeUpScans.pageJpeg(seed, 620, 877)) }
            Opening.finished(file, root.resolve("work")).pages
        },
        reader = reader,
    )

    /** One line at the top of the page, with an address in it. */
    private val reader = PageReader { picture: Raster ->
        val k = picture.width / 1000f
        listOf(OcrLine("Contact sample@example.com today".split(" ").mapIndexed { i, word -> OcrWord(word, Box((100 + i * 120) * k, 200 * k, (200 + i * 120) * k, 240 * k)) }))
    }

    private fun ComposeUiTest.show(editor: Editor, format: SaveFormat, options: SaveOptions = SaveOptions(), hide: () -> Set<SensitiveType> = { emptySet() }) {
        val sheets = sheetsOf(editor.shapes(), format, options)
        setContent { ScancadeTheme { SavePreview(editor, sheets, format == SaveFormat.TEXT, hide(), Modifier.size(300.dp, 560.dp)) } }
    }

    private fun ComposeUiTest.waitFor(what: String, matcher: androidx.compose.ui.test.SemanticsMatcher = hasContentDescription(what)) =
        waitUntil(what, 10_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aSheetForEveryPageOfTheFile() {
        val shapes = listOf(620 to 877, 877 to 620, 620 to 877)
        val full = sheetsOf(shapes, SaveFormat.PDF, SaveOptions(PaperSize.LONG_BOND))
        assertEquals(3, full.size)
        assertEquals(listOf(612f to 936f, 936f to 612f, 612f to 936f), full.map { it.width to it.height })
        assertEquals(2, sheetsOf(shapes, SaveFormat.PDF, SaveOptions(layout = PageLayout.TWO_PER_PAGE)).size)
        // A picture is only the page itself, whatever was chosen for PDFs.
        for (format in listOf(SaveFormat.JPG, SaveFormat.PNG, SaveFormat.TEXT)) {
            val pictures = sheetsOf(shapes, format, SaveOptions(PaperSize.LONG_BOND, PageLayout.TWO_PER_PAGE))
            assertEquals(shapes, pictures.map { it.width.toInt() to it.height.toInt() })
            assertTrue(pictures.all { it.scans.single().let { at -> at.x == 0f && at.y == 0f && at.width > 0 } })
        }
    }

    @Test
    fun pagesAreTurnedAndShownLarge() = runComposeUiTest {
        val editor = editor(3)
        // It starts with the page that is open.
        editor.select(editor.pages[1].id)
        show(editor, SaveFormat.PDF)
        waitFor("Preview of page 2 of 3")
        onNodeWithContentDescription("Next page").performClick()
        waitFor("Preview of page 3 of 3")
        onNodeWithContentDescription("Next page").assertIsNotEnabled()
        onNodeWithContentDescription("Previous page").performClick()
        onNodeWithContentDescription("Preview of page 2 of 3").performClick()
        waitFor("Page 2, large")
        onNodeWithContentDescription("Back").performClick()
        waitUntil("it is closed", 10_000) { onAllNodes(hasContentDescription("Page 2, large")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aSinglePageHasNothingToTurn() = runComposeUiTest {
        show(editor(1), SaveFormat.JPG)
        waitFor("Preview of page 1 of 1")
        onNodeWithContentDescription("Next page").assertDoesNotExist()
    }

    @Test
    fun whatWillBeHiddenIsHiddenHere() {
        val editor = editor(1, reader)
        val page = editor.pages.single()
        val open = editor.preview(page, Editor.PREVIEW_DIM)
        val hidden = editor.preview(page, Editor.PREVIEW_DIM, setOf(SensitiveType.EMAIL))
        fun Raster.at(x: Int, y: Int) = pixels[(y * width / 1000) * width + x * width / 1000] and 0xFFFFFF
        for (x in listOf(230, 270, 310)) assertTrue(hidden.at(x, 220) and 0xFF < 40, "covered at $x")
        for (x in listOf(150, 350)) assertEquals(open.at(x, 220), hidden.at(x, 220))
        // The picture that the editor shows is another one, and stays as it was.
        assertContentEquals(open.pixels, editor.preview(page, Editor.PREVIEW_DIM).pixels)
        assertEquals(1, editor.writtenOn(page, setOf(SensitiveType.EMAIL)).second)
        assertTrue("sample@" !in editor.writtenOn(page, setOf(SensitiveType.EMAIL)).first)
        assertTrue("sample@example.com" in editor.writtenOn(page, emptySet()).first)
    }

    @Test
    fun textIsShownAsText() = runComposeUiTest {
        var hide by mutableStateOf(emptySet<SensitiveType>())
        show(editor(1, reader), SaveFormat.TEXT) { hide }
        waitFor("the text", hasText("sample@example.com", substring = true))
        hide = setOf(SensitiveType.EMAIL)
        waitUntil("it is hidden", 10_000) { onAllNodes(hasText("sample@example.com", substring = true)).fetchSemanticsNodes().isEmpty() }
        waitFor("the rest", hasText("Contact", substring = true))
    }

    @Test
    fun itSaysWhenNothingCanBeHidden() = runComposeUiTest {
        show(editor(1, PageReader { throw IOException("made-up problem") }), SaveFormat.PDF) { setOf(SensitiveType.EMAIL) }
        waitFor("the problem", hasText("nothing in it can be hidden", substring = true))
    }
}
