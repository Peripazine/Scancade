package com.scancade.scanner.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.toSize
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.ui.DropHint
import com.scancade.scanner.desktop.ui.EditorActions
import com.scancade.scanner.desktop.ui.EditorDialog
import com.scancade.scanner.desktop.ui.EditorScreen
import com.scancade.scanner.desktop.ui.ReceiveActions
import com.scancade.scanner.desktop.ui.ReceiveScreen
import com.scancade.scanner.desktop.ui.Saving
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.ui.sign.MarkPictures
import com.scancade.scanner.ui.theme.ReportLetters
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalDateTime
import java.time.ZoneId
import javax.imageio.ImageIO

/** Draws the editor's screens into build/screens/, with made-up photos and pages only. */
class EditorScreensTest {

    private val root: Path = Files.createTempDirectory("scancade-editor-screens")
    private val shown: Path = Paths.get("C:\\Users\\Sample\\Downloads\\Scancade")
    private val editors = mutableListOf<Editor>()

    @After
    fun tearDown() {
        editors.forEach { it.close() }
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private fun write(name: String, bytes: ByteArray): Path = root.resolve(name).also { Files.write(it, bytes) }

    private fun imported(fromCamera: Boolean = true): Editor {
        val photos = listOf(
            write("Sample receipt photo.jpg", MadeUpPhotos.pageOnTable(seed = 2, degrees = 7.0).jpeg()),
            write("Sample letter photo.jpg", MadeUpPhotos.pageOnTable(seed = 4, degrees = -5.0).jpeg()),
            write("Sample note.png", ByteArrayOutputStream().also { ImageIO.write(MadeUpPhotos.flatPage(6), "png", it) }.toByteArray()),
        )
        val opened = if (fromCamera) Opening.taken(photos, root.resolve("work")) else Opening.pictures(photos, root.resolve("work"))
        return ready(Editor("Imported pictures", Opening.suggestedName(photos, edited = false), opened.pages))
    }

    private fun receivedPdf(): Editor {
        val pdf = phonePdf(listOf(31, 32).map { MadeUpScans.pageJpeg(it, 620, 877) }, 620, 877)
        val path = write("Receipt - Sample Store.pdf", pdf)
        val work = Opening.newWorkFolder(root)
        val editor = Editor("Edit Receipt - Sample Store.pdf", Opening.suggestedName(listOf(path), edited = true), Opening.finished(path, work).pages, work)
        editor.change(editor.pages[1].id) { it.copy(filter = PageFilter.BLACK_WHITE) }
        editor.select(editor.pages[1].id)
        return ready(editor)
    }

    /** Does the slow work first, so that the screen has every picture on its first frame. */
    private fun ready(editor: Editor): Editor {
        editors += editor
        editor.pages.toList().forEach { page -> if (!page.looked) editor.found(page.id, editor.findCorners(page)) }
        editor.pages.forEach { page ->
            editor.look(page)
            editor.render(page, Editor.THUMB_DIM)
        }
        editor.selected?.let { editor.render(it, Editor.PREVIEW_DIM) }
        return editor
    }

    private fun shoot(name: String, content: @Composable () -> Unit): BufferedImage {
        val big = ScreenRender.render(1.5f, settled = { false }, settleMs = 1_500) { ScancadeTheme(content) }
        ScreenRender.save(big, "$name@150")
        val small = ScreenRender.render(1f, settled = { false }, settleMs = 1_500) { ScancadeTheme(content) }
        ScreenRender.save(small, "$name@100")
        val seen = HashSet<Int>()
        for (y in 0 until big.height step 7) for (x in 0 until big.width step 7) seen += big.getRGB(x, y)
        assertTrue("$name is drawn", seen.size > 8)
        return big
    }

    @Test
    fun importedPhotos() {
        val editor = imported()
        val signatures = MarkPictures(MarkShelf(File(shown.toFile(), "signatures")), { ReportLetters }, SignWork::read)
        shoot("13-editor-photos") { EditorScreen(editor, shown, null, null, EditorActions(), signatures = signatures) }
        ScreenRender.save(ScreenRender.render(1f, 1588, 1100, settled = { false }, settleMs = 1_500) {
            ScancadeTheme { EditorScreen(editor, shown, null, null, EditorActions()) }
        }, "13d-editor-large-window")
        val whole = imported(fromCamera = false)
        shoot("13b-editor-whole-pictures") { EditorScreen(whole, shown, null, null, EditorActions()) }
        shoot("13c-editor-whole-crop") { EditorScreen(whole, shown, null, null, EditorActions(), startTool = com.scancade.scanner.desktop.ui.EditorTool.CROP) }
    }

    @Test
    fun movingTheCorners() {
        val editor = imported()
        shoot("14-editor-crop") { EditorScreen(editor, shown, null, null, EditorActions(), startTool = com.scancade.scanner.desktop.ui.EditorTool.CROP) }
    }

    @Test
    fun savingAsk() {
        val editor = imported()
        shoot("15-editor-save") { EditorScreen(editor, shown, null, null, EditorActions(), startDialog = EditorDialog.SAVE) }
        shoot("15b-editor-saving") { EditorScreen(editor, shown, Saving(1, 3), null, EditorActions(), startDialog = EditorDialog.SAVE) }
    }

    /** No empty space beside the filters: each row reaches from one edge to the other, in any window. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theFiltersFillTheirPanel() {
        val editor = imported()
        for ((width, height, letters) in listOf(Triple(900, 640, 1f), Triple(1080, 780, 1f), Triple(1920, 1080, 1f), Triple(1080, 780, 1.5f))) {
            runDesktopComposeUiTest(width, height) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f, letters)) { ScancadeTheme { EditorScreen(editor, shown, null, null, EditorActions()) } }
                }
                mainClock.advanceTimeBy(1_000)
                // Also where it has to be scrolled to.
                fun place(label: String) = onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }
                val at = PageFilter.entries.map { filter -> filter to place(filter.label) }
                val rows = at.groupBy { (_, bounds) -> bounds.top }.values
                val name = "$width × $height, text × $letters"
                assertTrue("$name: ${rows.size} rows", rows.size in 2..5)
                val panel = place("Use on every page")
                for (row in rows) {
                    val bounds = row.map { it.second }
                    assertEquals("$name: ${row.map { it.first }}, left", panel.left, bounds.first().left, 1f)
                    assertEquals("$name: ${row.map { it.first }}, right", panel.right, bounds.last().right, 1f)
                    bounds.zipWithNext { one, next -> assertEquals("$name: between two", 8f, next.left - one.right, 1f) }
                }
            }
        }
    }

    /** In the smallest window the save window scrolls: how far it is, or what went wrong, must not be below the edge. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun savingIsSeenInTheSmallestWindow() {
        val editor = imported()
        for ((saving, problem, text) in listOf(
            Triple(Saving(1, 3), null, "Saving page 2 of 3…"),
            Triple(null, "The folder can't be written to.", "The folder can't be written to."),
        )) {
            ScreenRender.save(ScreenRender.render(1f, 900, 640, settled = { false }, settleMs = 2_000) {
                ScancadeTheme { EditorScreen(editor, shown, saving, problem, EditorActions(), startDialog = EditorDialog.SAVE) }
            }, "15c-smallest-${if (saving != null) "saving" else "problem"}")
            runDesktopComposeUiTest(width = 900, height = 640) {
                setContent { ScancadeTheme { EditorScreen(editor, shown, saving, problem, EditorActions(), startDialog = EditorDialog.SAVE) } }
                mainClock.advanceTimeBy(1_000)
                onNodeWithText(text).assertIsDisplayed()
                onNodeWithText("Cancel").assertIsDisplayed()
            }
        }
    }

    @Test
    fun editingAReceivedPdf() {
        val editor = receivedPdf()
        shoot("16-editor-received-pdf") { EditorScreen(editor, shown, null, null, EditorActions()) }
        shoot("17-editor-leave") { EditorScreen(editor, shown, null, null, EditorActions(), startDialog = EditorDialog.LEAVE) }
    }

    @Test
    fun homeWithImportAndEdit() {
        val now = LocalDateTime.of(2026, 12, 21, 20, 15)
        fun file(name: String, size: Long, mime: String, device: String, minutes: Long) =
            ReceivedFile(name, shown.resolve(name), size, mime, device, now.minusMinutes(minutes).atZone(ZoneId.systemDefault()).toInstant())
        val files = listOf(
            file("Receipt - Sample Store edited.pdf", 201_000, "application/pdf", ReceiverModel.THIS_COMPUTER, 1),
            file("Receipt - Sample Store.pdf", 184_320, "application/pdf", "Sample Phone", 11),
            file("Sample letter - page 1.jpg", 1_385_000, "image/jpeg", "Sample Phone", 90),
            file("Study notes.txt", 4_200, "text/plain", "Sample Phone", 300),
        )
        val prefs = Prefs("SAMPLE-PC", shown, remember = false)
        val status = Status.Ready(Pairing.random().qrPayload("SAMPLE-PC", listOf("192.168.1.20"), 48613), listOf("192.168.1.20"), 48613)
        shoot("18-home-edit") {
            ReceiveScreen(status, Activity.Waiting, files, prefs, ReceiveActions(canEdit = { Opening.isEditable(it.path) }), now, exists = { true })
        }
        shoot("19-drop") {
            ReceiveScreen(status, Activity.Waiting, files, prefs, ReceiveActions(canEdit = { Opening.isEditable(it.path) }), now, exists = { true })
            DropHint("Drop to edit these pictures")
        }
    }
}
