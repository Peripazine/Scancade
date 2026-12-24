package com.scancade.scanner.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.ui.ScancadeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Clicks through the real app screen (no window): Delete asks first and Cancel keeps the file,
 * Clear history asks first and keeps the files, and a file deleted in Explorer leaves the list.
 * Made-up files only; [recycled] stands in for the Recycle Bin.
 */
@OptIn(ExperimentalTestApi::class)
class AppFlowTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel
    private val recycled = CopyOnWriteArrayList<Path>()

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-flow-home")
        inbox = Files.createTempDirectory("scancade-flow-inbox")
        SettingsStore(home.resolve("settings.properties")).save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = ReceiverModel(
            SettingsStore(home.resolve("settings.properties")),
            HistoryStore(home.resolve("history.json")),
            scope,
            loopbackOnly = true,
            quietMs = 200,
            recycle = { recycled.add(it); Files.deleteIfExists(it) },
            checkMs = 100,
        )
        model.start()
    }

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        listOf(home, inbox).forEach { it.toFile().deleteRecursively() }
    }

    private fun arrive(name: String): ReceivedFile {
        val path = inbox.resolve(name)
        val bytes = MadeUpScans.pdf("Made-up $name")
        Files.write(path, bytes)
        // Said hello again: sent on its own, not together with the one before.
        model.onHello("Sample Test Phone")
        model.onFileSaved(ReceivedFile(name, path, bytes.size.toLong(), "application/pdf", "Sample Test Phone", Instant.now()))
        return model.received.value.first()
    }

    @Test
    fun filesSentTogetherAreOneEntryThatUnfolds() = runComposeUiTest {
        arrive("Alone.pdf")
        model.onHello("Sample Test Phone")
        val names = listOf("Sample 1.pdf", "Sample 2.pdf", "Sample 3.pdf")
        val paths = names.map { inbox.resolve(it) }
        for ((name, path) in names.zip(paths)) {
            Files.write(path, MadeUpScans.pdf("Made-up $name"))
            model.onFileSaved(ReceivedFile(name, path, Files.size(path), "application/pdf", "Sample Test Phone", Instant.now()))
        }
        setContent { ScancadeApp(model, null) }

        onNodeWithText("Sample 1.pdf and 2 more").assertExists()
        onNodeWithText("4 files, newest first").assertExists()
        onNodeWithText("Sample 2.pdf").assertDoesNotExist()
        onAllNodesWithContentDescription("Properties").assertCountEquals(1)
        onNodeWithText("Show files").performClick()
        for (name in names.take(2)) onNodeWithText(name).assertExists()
        // The last one is further down.
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Sample 3.pdf"))
        onNodeWithText("Sample 3.pdf").assertExists()
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Sample 1.pdf and 2 more"))
        // Each has its own buttons: here, those of the second.
        onAllNodesWithContentDescription("Delete")[1].performClick()
        onNodeWithText("Delete this file?").assertExists()
        onAllNodesWithText("Sample 2.pdf").assertCountEquals(2)
        onNodeWithText("Cancel").performClick()

        // Still unfolded after a look at the settings.
        onNodeWithContentDescription("Settings").performClick()
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("Sample 2.pdf").assertExists()
        onNodeWithText("Hide files").performClick()
        onNodeWithText("Sample 2.pdf").assertDoesNotExist()

        onNodeWithContentDescription("Delete all 3").performClick()
        onNodeWithText("Delete these 3 files?").assertExists()
        for (name in names) onNodeWithText(name).assertExists()
        mainClock.autoAdvance = false
        onNodeWithText("Delete").performClick()
        waitUntil(timeoutMillis = 5_000) { model.received.value.size == 1 }
        waitUntil(timeoutMillis = 5_000) { mainClock.advanceTimeByFrame(); onAllNodesWithText("3 files are in the Recycle Bin.").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(paths, recycled)
        assertEquals(listOf("Alone.pdf"), model.received.value.map { it.name })
    }

    @Test
    fun theCodeIsHiddenUntilItIsAskedFor() = runComposeUiTest {
        setContent { ScancadeApp(model, null) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Scan to send").fetchSemanticsNodes().isNotEmpty() }
        val code = onNodeWithContentDescription("QR code", substring = true)
        code.assertDoesNotExist()
        onNodeWithContentDescription("Show the code").performClick()
        code.assertExists()
        onNodeWithContentDescription("Hide the code").performClick()
        code.assertDoesNotExist()
        // The place where it will be works as well.
        onNodeWithText("The code is hidden. Click to show it.").performClick()
        code.assertExists()
    }

    @Test
    fun deleteAsksFirstAndCancelKeepsTheFile() = runComposeUiTest {
        val older = arrive("Sample A.pdf")
        val newer = arrive("Sample B.pdf")
        setContent { ScancadeApp(model, null) }

        // Newest first, so the first Delete button belongs to Sample B.
        onAllNodesWithContentDescription("Delete")[0].performClick()
        onNodeWithText("Delete this file?").assertExists()
        // Its name is in the list and in the question.
        onAllNodesWithText("Sample B.pdf").assertCountEquals(2)
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Delete this file?").assertDoesNotExist()
        assertTrue(Files.exists(newer.path))
        assertTrue(recycled.isEmpty())

        onAllNodesWithContentDescription("Delete")[0].performClick()
        // The test tool stalls while it plays out the message's 4-second timer frame by frame,
        // so from here on the clock only moves when told to.
        mainClock.autoAdvance = false
        onNodeWithText("Delete").performClick()
        waitUntil(timeoutMillis = 5_000) { !Files.exists(newer.path) && model.received.value.size == 1 }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        onNodeWithText("\"Sample B.pdf\" is in the Recycle Bin.").assertExists()
        assertEquals(listOf(newer.path), recycled)
        assertTrue("the other file is untouched", Files.exists(older.path))
        assertEquals(listOf("Sample A.pdf"), model.received.value.map { it.name })
        onAllNodesWithText("Sample B.pdf").fetchSemanticsNodes().let { assertTrue("$it", it.isEmpty()) }
    }

    @Test
    fun oneEntryCanBeClearedAndItsFilesStay() = runComposeUiTest {
        val files = listOf(arrive("Sample A.pdf"), arrive("Sample B.pdf"), arrive("Sample C.pdf"))
        setContent { ScancadeApp(model, null) }
        val clear = "Clear from history (the file stays)"
        onAllNodesWithContentDescription(clear).assertCountEquals(3)
        mainClock.autoAdvance = false
        onAllNodesWithContentDescription(clear)[0].performClick()
        mainClock.advanceTimeByFrame()
        // The other half of a double click finds the next entry in the same place.
        onAllNodesWithContentDescription(clear)[0].performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf("Sample B.pdf", "Sample A.pdf"), model.received.value.map { it.name })
        onNodeWithText("\"Sample C.pdf\" is off the list. The file stays in the folder.").assertExists()
        Thread.sleep(550)
        onAllNodesWithContentDescription(clear)[0].performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf("Sample A.pdf"), model.received.value.map { it.name })
        assertTrue(files.all { Files.exists(it.path) })
        assertTrue(recycled.isEmpty())
        assertEquals("also after a restart", listOf("Sample A.pdf"), HistoryStore(home.resolve("history.json")).load().map { it.name })
    }

    @Test
    fun propertiesTellAboutAFileAndCloseWhenItIsGone() = runComposeUiTest {
        arrive("Sample A.pdf")
        val newer = arrive("Sample B.pdf")
        setContent { ScancadeApp(model, null) }

        onAllNodesWithContentDescription("Properties")[0].performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Letter (21.6 × 27.9 cm)").fetchSemanticsNodes().isNotEmpty() }
        for (line in listOf("PDF document", "Sample Test Phone", inbox.toString())) assertTrue(line, onAllNodesWithText(line).fetchSemanticsNodes().isNotEmpty())
        onAllNodesWithText("Sample B.pdf").assertCountEquals(2)
        onNodeWithText("Close").performClick()
        onNodeWithText("PDF document").assertDoesNotExist()

        onAllNodesWithContentDescription("Properties")[0].performClick()
        onNodeWithText("PDF document").assertExists()
        // Deleted in Explorer meanwhile: nothing is left to tell about.
        Files.delete(newer.path)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("PDF document").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("Sample A.pdf"), model.received.value.map { it.name })
    }

    @Test
    fun clearHistoryAsksFirstAndKeepsTheFiles() = runComposeUiTest {
        val a = arrive("Sample A.pdf")
        val b = arrive("Sample B.pdf")
        setContent { ScancadeApp(model, null) }

        onNodeWithText("Clear history").performClick()
        onNodeWithText("Clear the history?").assertExists()
        onNodeWithText("The list of 2 files is emptied.").assertExists()
        onNodeWithText("Cancel").performClick()
        assertEquals(2, model.received.value.size)

        onNodeWithText("Clear history").performClick()
        onAllNodesWithText("Clear history").onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { model.received.value.isEmpty() }
        onNodeWithText("Nothing received yet").assertExists()
        onAllNodesWithText("Clear history").fetchSemanticsNodes().let { assertTrue("no button on an empty list", it.isEmpty()) }
        assertTrue(Files.exists(a.path) && Files.exists(b.path))
        assertTrue(recycled.isEmpty())
    }

    @Test
    fun settingsCanClearTheHistoryToo() = runComposeUiTest {
        arrive("Sample A.pdf")
        arrive("Sample B.pdf")
        setContent { ScancadeApp(model, null) }

        onNodeWithContentDescription("Settings").performClick()
        onNodeWithText("2 files in the history.").assertExists()
        onNodeWithText("Clear history").performClick()
        onAllNodesWithText("Clear history").onLast().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("The history is empty.").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Clear history").assertIsNotEnabled()
    }

    @Test
    fun aFileDeletedInExplorerLeavesTheScreen() = runComposeUiTest {
        val gone = arrive("Deleted in Explorer.pdf")
        arrive("Stays.pdf")
        setContent { ScancadeApp(model, null) }
        onNodeWithText("Deleted in Explorer.pdf").assertExists()

        Files.delete(gone.path)
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Deleted in Explorer.pdf").fetchSemanticsNodes().isEmpty() }
        onNodeWithText("Stays.pdf").assertExists()
        onNodeWithText("1 file, newest first").assertExists()
    }

    @Test
    fun aNameStillBeingTypedIsKeptWhenGoingBack() = runComposeUiTest {
        setContent { ScancadeApp(model, null) }
        onNodeWithContentDescription("Settings").performClick()
        onNode(hasSetTextAction()).performTextReplacement("Kitchen PC")
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        assertEquals("Kitchen PC", model.prefs.value.name)
    }

    @Test
    fun twoQuickClicksOnEditOpenOneEditor() = runComposeUiTest {
        val path = inbox.resolve("Page.jpg")
        Files.write(path, MadeUpScans.pageJpeg(3, 620, 877))
        model.onFileSaved(ReceivedFile("Page.jpg", path, Files.size(path), "image/jpeg", "Sample Test Phone", Instant.now()))
        var folders = 0
        setContent { ScancadeApp(model, null, newWorkFolder = { home.resolve("editing").resolve("${++folders}") }) }
        val edit = onAllNodesWithContentDescription("Edit (saved as a new file)")[0]
        mainClock.autoAdvance = false
        edit.performClick()
        edit.performClick()
        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Edit Page.jpg").fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Page 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, folders)
    }

    @Test
    fun twoQuickClicksOnImportAskOnce() = runComposeUiTest {
        var asked = 0
        setContent {
            ScancadeApp(model, null, choosePictures = {
                asked++
                // Like Windows' picker: the window goes on hearing clicks until it is closed.
                val open = java.awt.Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
                javax.swing.Timer(400) { open.exit() }.apply { isRepeats = false }.start()
                open.enter()
                emptyList()
            })
        }
        mainClock.autoAdvance = false
        onNodeWithText("Import pictures").performClick()
        onNodeWithText("Import pictures").performClick()
        val end = System.currentTimeMillis() + 1_500
        while (System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(1, asked)
    }
}
