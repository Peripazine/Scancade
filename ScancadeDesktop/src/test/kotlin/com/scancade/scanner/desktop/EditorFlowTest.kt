package com.scancade.scanner.desktop

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.PaperUnit
import com.scancade.scanner.imaging.ImageProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * Clicks through the editor in the real app screen (no window): import a made-up photo, choose a filter,
 * save, and find the new file in the history; edit a received PDF and leave without saving.
 */
@OptIn(ExperimentalTestApi::class)
class EditorFlowTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-editflow-home")
        inbox = Files.createTempDirectory("scancade-editflow-inbox")
        SettingsStore(home.resolve("settings.properties")).save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = ReceiverModel(
            SettingsStore(home.resolve("settings.properties")),
            HistoryStore(home.resolve("history.json")),
            scope,
            loopbackOnly = true,
            quietMs = 200,
            recycle = { Files.deleteIfExists(it) },
            checkMs = 100,
        )
        model.start()
    }

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        ImageProcessor.forget()
        listOf(home, inbox).forEach { it.toFile().deleteRecursively() }
    }

    private fun ComposeUiTest.waitFor(text: String, seconds: Long = 20) =
        waitUntil(timeoutMillis = seconds * 1000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun anImportedPhotoIsEditedAndSavedIntoTheHistory() = runComposeUiTest {
        val photo = inbox.resolve("Made-up photo.jpg").also { Files.write(it, MadeUpPhotos.pageOnTable(seed = 12).jpeg()) }
        val before = Files.readAllBytes(photo)
        val work = home.resolve("editing").resolve("flow")
        setContent { ScancadeApp(model, null, choosePictures = { listOf(photo) }, newWorkFolder = { work }) }

        onNodeWithText("Import pictures").performClick()
        waitFor("Imported pictures")
        waitFor("Page 1 of 1")
        // The whole picture, as it was chosen.
        waitUntil(timeoutMillis = 30_000) {
            onAllNodesWithContentDescription("Page with Magic color").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("Grayscale").performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithContentDescription("Page with Grayscale").fetchSemanticsNodes().isNotEmpty() }

        onNodeWithText("Save").performClick()
        waitFor("Save 1 page")
        onNodeWithText("21 × 29.7 cm, the usual size in most countries.").assertExists()
        onNodeWithText("PNG").performClick()
        onNodeWithText("Paper size").assertDoesNotExist()
        onNodeWithText("PDF").performClick()
        onNodeWithText("Long bond").performClick()
        onNodeWithText("8.5 × 13 inches, also called folio.").assertExists()
        // The blinking cursor would be waited for without end: the clock moves only when told.
        mainClock.autoAdvance = false
        fun click(text: String) {
            onNodeWithText(text).performClick()
            repeat(20) { mainClock.advanceTimeByFrame() }
        }
        click("Custom size…")
        click("inches")
        onNodeWithContentDescription("Width in inches").performTextInput("4")
        onNodeWithContentDescription("Height in inches").performTextInput("6")
        repeat(20) { mainClock.advanceTimeByFrame() }
        click("Use it")
        mainClock.autoAdvance = true
        waitFor("Your own size, the same as 10.16 × 15.24 cm.")
        // Reading the screen first plays out the "Saved" message's 4-second timer frame by frame, so
        // the message would be gone before it is looked for: from here on the clock moves only when told.
        mainClock.autoAdvance = false
        onAllNodesWithText("Save").onLast().performClick()
        waitUntil(timeoutMillis = 60_000) { model.received.value.isNotEmpty() }
        repeat(3) { mainClock.advanceTimeByFrame() }

        val saved = model.received.value.single()
        assertEquals("Made-up photo.pdf", saved.name)
        assertEquals(ReceiverModel.THIS_COMPUTER, saved.device)
        assertEquals(1, PdfPages.read(Files.readAllBytes(saved.path)).size)
        assertTrue("the whole picture, which lies on its side", "/MediaBox [0 0 432.00 288.00]" in Files.readAllBytes(saved.path).toString(Charsets.ISO_8859_1))
        val prefs = SettingsStore(home.resolve("settings.properties")).load().prefs
        assertEquals("offered again next time", PaperSize.own(400, 600, PaperUnit.INCH) to "Test PC", prefs.paper to prefs.name)
        assertEquals(prefs.paper, prefs.ownPaper)
        assertArrayEquals("the photo itself is not changed", before, Files.readAllBytes(photo))
        onNodeWithText("History").assertExists()
        onNodeWithText("Saved \"Made-up photo.pdf\".").assertExists()
    }

    @Test
    fun aReceivedPdfOpensForEditingAndLeavingAsksFirst() = runComposeUiTest {
        val pdf = inbox.resolve("Receipt.pdf")
        Files.write(pdf, phonePdf(listOf(MadeUpScans.pageJpeg(41, 620, 877)), 620, 877))
        model.onFileSaved(ReceivedFile("Receipt.pdf", pdf, Files.size(pdf), "application/pdf", "Sample Test Phone", Instant.now()))
        val work = home.resolve("editing").resolve("received")
        setContent { ScancadeApp(model, null, choosePictures = { emptyList() }, newWorkFolder = { work }) }

        onAllNodesWithContentDescription("Edit (saved as a new file)")[0].performClick()
        waitFor("Edit Receipt.pdf")
        assertTrue("the page was taken out to edit", Files.list(work).use { it.count() } == 1L)
        onNodeWithText("Rotate").performClick()
        onAllNodesWithContentDescription("Back")[0].performClick()
        waitFor("Leave without saving?")
        onNodeWithText("Keep editing").performClick()
        onAllNodesWithContentDescription("Back")[0].performClick()
        onNodeWithText("Leave").performClick()
        waitFor("History")
        assertFalse("the copy of the page is removed", Files.exists(work))
        assertEquals(listOf("Receipt.pdf"), model.received.value.map { it.name })
    }
}
