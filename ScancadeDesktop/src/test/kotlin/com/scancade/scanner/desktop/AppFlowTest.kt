package com.scancade.scanner.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import com.scancade.scanner.data.DocCategory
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
    fun filesSentTogetherAreOneEntryThatUnfolds() = runSkikoComposeUiTest(Size(1024f, 1000f)) {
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
        onNodeWithText("4 files, newest first. Drag one to move it.").assertExists()
        onNodeWithText("Sample 2.pdf").assertDoesNotExist()
        onAllNodesWithContentDescription("Properties").assertCountEquals(1)
        onNodeWithText("Show files").performClick()
        for (name in names.take(2)) onNodeWithText(name).assertExists()
        // They may be further down.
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

    /** Takes the row that says [name] to where [goal] is, with the mouse. */
    private fun ComposeUiTest.drag(name: String, goal: Offset, before: () -> Unit = {}, after: () -> Unit = {}) {
        val from = onNodeWithText(name).fetchSemanticsNode().boundsInRoot.center
        // Near an edge the list goes on scrolling, so the clock must not wait for it to stop.
        mainClock.autoAdvance = false
        onAllNodes(isRoot())[0].performMouseInput { moveTo(from); press() }
        for (step in 1..6) {
            onAllNodes(isRoot())[0].performMouseInput { moveTo(from + (goal - from) * (step / 6f)) }
            mainClock.advanceTimeByFrame()
            waitForIdle()
        }
        before()
        onAllNodes(isRoot())[0].performMouseInput { release() }
        repeat(3) { mainClock.advanceTimeByFrame() }
        waitForIdle()
        // A message goes by itself after a while, and there is no while without this clock.
        after()
        mainClock.autoAdvance = true
        waitForIdle()
    }

    private fun ComposeUiTest.place(name: String) = onNodeWithText(name).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.shown(vararg names: String) = names.sortedBy { place(it).top }

    @Test
    fun sortingShowsTheStartOfTheHistory() = runComposeUiTest {
        for (i in 1..8) arrive("Page $i.pdf")
        setContent { ScancadeApp(model, null) }
        fun sort(way: String) {
            onNodeWithContentDescription("Sort").performClick()
            onNodeWithText(way).performClick()
        }
        onNodeWithText("Page 8.pdf").assertIsDisplayed()
        sort("Oldest first")
        onNodeWithText("Page 1.pdf").assertIsDisplayed()
        sort("Newest first")
        onNodeWithText("Page 8.pdf").assertIsDisplayed()
        sort("Your own order")
        // At the lower edge the list scrolls by itself: far enough for the last place.
        val from = place("Page 8.pdf").center
        mainClock.autoAdvance = false
        onAllNodes(isRoot())[0].performMouseInput { moveTo(from); press(); moveTo(from + Offset(0f, 40f)) }
        val bottom = onNode(hasScrollToNodeAction()).fetchSemanticsNode().boundsInRoot.bottom
        onAllNodes(isRoot())[0].performMouseInput { moveTo(Offset(from.x, bottom - 4f)) }
        // Longer than it takes for eight rows.
        repeat(240) { mainClock.advanceTimeByFrame() }
        onAllNodes(isRoot())[0].performMouseInput { release() }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals("Page 8.pdf", model.received.value.associateBy { it.entryId }.getValue(model.ownOrder.value.last()).name)
        assertEquals(8, model.ownOrder.value.distinct().size)
    }

    @Test
    fun theHistoryIsSortedAndDragged() = runSkikoComposeUiTest(Size(1100f, 1300f)) {
        arrive("Page 10.pdf")
        arrive("page 2.pdf")
        arrive("Letter.pdf")
        model.onHello("Sample Test Phone")
        for (name in listOf("Album 1.pdf", "Album 2.pdf")) {
            val path = Files.write(inbox.resolve(name), MadeUpScans.pdf("Made-up $name"))
            model.onFileSaved(ReceivedFile(name, path, Files.size(path), "application/pdf", "Sample Test Phone", Instant.now()))
        }
        setContent { ScancadeApp(model, null) }
        val album = "Album 1.pdf and 1 more"
        val all = arrayOf("Page 10.pdf", "page 2.pdf", "Letter.pdf", album)
        assertEquals(listOf(album, "Letter.pdf", "page 2.pdf", "Page 10.pdf"), shown(*all))
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithText("Newest first").assertIsSelected()
        onNodeWithText("Name, A to Z").performClick()
        onNodeWithText("5 files, by name. Drag one to move it.").assertExists()
        assertEquals(listOf(album, "Letter.pdf", "page 2.pdf", "Page 10.pdf"), shown(*all))
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithText("Oldest first").performClick()
        assertEquals(listOf("Page 10.pdf", "page 2.pdf", "Letter.pdf", album), shown(*all))

        // Shown one by one, the files of an entry go with it.
        onNodeWithText("Show files").performClick()
        onNodeWithText("Album 2.pdf").assertExists()
        drag(album, place("page 2.pdf").center, before = { onNodeWithText("Album 2.pdf").assertDoesNotExist() }) {
            onNodeWithText("5 files, in your own order. Drag one to move it.").assertExists()
            assertEquals(listOf("Page 10.pdf", album, "Album 2.pdf", "page 2.pdf", "Letter.pdf"), shown("Album 2.pdf", *all))
            onNodeWithText("own order now", substring = true).assertDoesNotExist()
        }
        onNodeWithText("Hide files").performClick()

        // Their own order begins as the one that is there.
        model.arrange(emptyList())
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithText("Oldest first").performClick()
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithText("Your own order").performClick()
        assertEquals(listOf("Page 10.pdf", "page 2.pdf", "Letter.pdf", album), shown(*all))
        drag("Page 10.pdf", place("Letter.pdf").center)
        assertEquals(listOf("page 2.pdf", "Letter.pdf", "Page 10.pdf", album), shown(*all))
        // A click on a button is no drag, not even a shaky one, and moves nothing.
        val trash = onAllNodesWithContentDescription("Delete")[0].fetchSemanticsNode().boundsInRoot.center
        onAllNodes(isRoot())[0].performMouseInput { moveTo(trash); press(); moveTo(trash + Offset(3f, 2f)); release() }
        onNodeWithText("Delete this file?").assertExists()
        onNodeWithText("Cancel").performClick()
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithText("Newest first").performClick()
        arrive("New.pdf")
        waitForIdle()
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithText("Your own order").performClick()
        assertEquals("what is new comes first", listOf("New.pdf", "page 2.pdf", "Letter.pdf", "Page 10.pdf", album), shown("New.pdf", *all))
        val saved = SettingsStore(home.resolve("settings.properties")).load().prefs
        assertEquals(HistoryOrder.OWN, saved.historyOrder)
        val again = HistoryStore(home.resolve("history.json"))
        assertEquals("also after a restart", listOf("New.pdf", "page 2.pdf", "Letter.pdf", "Page 10.pdf", album),
            HistoryOrder.OWN.sort(entriesOf(again.load()), again.loadOrder(), inbox).map { if (it.isGroup) it.title(inbox) else it.files.single().name })
    }

    /** A made-up file of a known type, as phones from 0.50 on send it. */
    private fun arrive(name: String, type: DocCategory): ReceivedFile {
        val path = Files.write(inbox.resolve(name), MadeUpScans.pdf("Made-up $name"))
        model.onHello("Sample Test Phone")
        model.onFileSaved(ReceivedFile(name, path, Files.size(path), "application/pdf", "Sample Test Phone", Instant.now(), type = type))
        return model.received.value.first()
    }

    private fun ComposeUiTest.press(chip: String) = onNode(hasText(chip) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performClick()

    @Test
    fun theHistoryShowsOneTypeOfDocument() = runSkikoComposeUiTest(Size(1100f, 1300f)) {
        arrive("Shop A.pdf", DocCategory.RECEIPT)
        arrive("Electricity.pdf", DocCategory.INVOICE)
        arrive("Shop B.pdf", DocCategory.RECEIPT)
        arrive("Riddle.pdf")
        arrive("Shop C.pdf", DocCategory.RECEIPT)
        setContent { ScancadeApp(model, null) }
        for (type in listOf("All") + DocCategory.entries.map { it.label }) onNode(hasText(type) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertExists()

        press("Receipt")
        onNodeWithText("3 of 5 files, newest first. Drag one to move it.").assertExists()
        onNodeWithText("Electricity.pdf").assertDoesNotExist()
        // The others stay where they are when these are moved.
        drag("Shop C.pdf", place("Shop A.pdf").center)
        assertEquals(listOf("Shop B.pdf", "Shop A.pdf", "Shop C.pdf"), shown("Shop A.pdf", "Shop B.pdf", "Shop C.pdf"))
        press("All")
        assertEquals(listOf("Shop B.pdf", "Riddle.pdf", "Shop A.pdf", "Electricity.pdf", "Shop C.pdf"),
            shown("Shop A.pdf", "Shop B.pdf", "Shop C.pdf", "Riddle.pdf", "Electricity.pdf"))

        // Nothing under a type yet: the user puts something there.
        press("Contract")
        onNodeWithText("Nothing under Contract").assertExists()
        onNodeWithText("Clear these").assertIsNotEnabled()
        press("Unrecognized")
        onNodeWithContentDescription("Unrecognized: change the type").performClick()
        onAllNodesWithText("Contract")[1].performClick()
        onNodeWithText("Riddle.pdf").assertDoesNotExist()
        onNodeWithText("Nothing under Unrecognized").assertExists()
        press("Contract")
        onNodeWithText("Riddle.pdf").assertExists()
        assertEquals("also after a restart", DocCategory.CONTRACT, HistoryStore(home.resolve("history.json")).load().first { it.name == "Riddle.pdf" }.type)

        // The picture of its type is a button, but an entry can be dragged by it as well.
        press("All")
        val grip = onNodeWithContentDescription("Contract: change the type").fetchSemanticsNode().boundsInRoot.center
        mainClock.autoAdvance = false
        for (y in listOf(0f, 0.3f, 0.6f, 1f)) {
            onAllNodes(isRoot())[0].performMouseInput { moveTo(grip + Offset(0f, (place("Shop B.pdf").center.y - grip.y) * y)); if (y == 0f) press() }
            mainClock.advanceTimeByFrame()
        }
        onAllNodes(isRoot())[0].performMouseInput { release() }
        repeat(3) { mainClock.advanceTimeByFrame() }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(listOf("Riddle.pdf", "Shop B.pdf"), shown("Shop B.pdf", "Riddle.pdf"))
        onAllNodesWithText("Notes").assertCountEquals(1)

        // Only what is shown leaves the list.
        press("Receipt")
        onNodeWithText("Clear these").performClick()
        onNodeWithText("3 files under Receipt leave the list. The other types stay on it.").assertExists()
        onAllNodesWithText("Clear these").onLast().performClick()
        assertEquals(setOf("Riddle.pdf", "Electricity.pdf"), model.received.value.map { it.name }.toSet())
        assertTrue("the files stay", Files.exists(inbox.resolve("Shop A.pdf")))

        // What has just come is never hidden by the choice of a type.
        press("Invoice")
        arrive("New letter.pdf", DocCategory.LETTER)
        waitForIdle()
        onNodeWithText("New letter.pdf").assertExists()
        onNodeWithText("3 files, in your own order. Drag one to move it.").assertExists()
        press("Letter")
        arrive("Another.pdf", DocCategory.LETTER)
        waitForIdle()
        onNodeWithText("2 of 4 files, in your own order. Drag one to move it.").assertExists()
        // Deleting the newest one doesn't change the choice.
        model.forget(listOf(model.received.value.first()))
        waitForIdle()
        onNodeWithText("1 of 3 files, in your own order. Drag one to move it.").assertExists()
    }

    /** In the smallest window there is no room for all the buttons: a menu takes their place. */
    @Test
    fun aLowWindowHasTheTypesInAMenu() = runSkikoComposeUiTest(Size(886f, 602f)) {
        arrive("Shop A.pdf", DocCategory.RECEIPT)
        arrive("Electricity.pdf", DocCategory.INVOICE)
        setContent { ScancadeApp(model, null) }
        onNodeWithText("Electricity.pdf").assertIsDisplayed()
        onNodeWithContentDescription("Show: All").performClick()
        onNodeWithText("Receipt").performClick()
        onNodeWithText("Shop A.pdf").assertIsDisplayed()
        onNodeWithText("Electricity.pdf").assertDoesNotExist()
        onNodeWithContentDescription("Clear these").performClick()
        onNodeWithText("1 file under Receipt leaves the list. The other types stay on it.").assertExists()
        onNodeWithText("Clear these").performClick()
        onNodeWithText("Nothing under Receipt").assertExists()
        onNodeWithContentDescription("Show: Receipt").performClick()
        onNodeWithText("All").performClick()
        onNodeWithText("Electricity.pdf").assertIsDisplayed()
    }

    @Test
    fun filesOfSeveralTypesThatCameTogether() = runSkikoComposeUiTest(Size(1100f, 1300f)) {
        model.onHello("Sample Test Phone")
        for ((name, type) in listOf("One.pdf" to DocCategory.RECEIPT, "Two.pdf" to DocCategory.NOTES, "Three.pdf" to DocCategory.NOTES)) {
            val path = Files.write(inbox.resolve(name), MadeUpScans.pdf("Made-up $name"))
            model.onFileSaved(ReceivedFile(name, path, Files.size(path), "application/pdf", "Sample Test Phone", Instant.now(), type = type))
        }
        setContent { ScancadeApp(model, null) }
        onNodeWithContentDescription("Several types: change the type").assertExists()
        press("Notes")
        onNodeWithText("Two.pdf and 1 more").assertExists()
        // What is pressed now is only for those that are shown.
        onNodeWithContentDescription("Delete all 2").assertExists()
        onNodeWithContentDescription("Notes: change the type").performClick()
        onAllNodesWithText("Letter")[1].performClick()
        assertEquals(listOf(DocCategory.RECEIPT, DocCategory.LETTER, DocCategory.LETTER), model.received.value.sortedBy { it.receivedAt }.map { it.type })
        press("Receipt")
        onNodeWithText("One.pdf").assertExists()
        onNodeWithText("Show files").assertDoesNotExist()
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
        // The message comes once the background work has reported back, which can be a few frames later.
        waitUntil(timeoutMillis = 5_000) {
            mainClock.advanceTimeByFrame()
            onAllNodesWithText("\"Sample B.pdf\" is in the Recycle Bin.").fetchSemanticsNodes().size == 1
        }
        assertEquals(listOf(newer.path), recycled)
        assertTrue("the other file is untouched", Files.exists(older.path))
        assertEquals(listOf("Sample A.pdf"), model.received.value.map { it.name })
        onAllNodesWithText("Sample B.pdf").fetchSemanticsNodes().let { assertTrue("$it", it.isEmpty()) }
    }

    @Test
    fun oneEntryCanBeClearedAndItsFilesStay() = runSkikoComposeUiTest(Size(1024f, 1000f)) {
        val files = listOf(arrive("Sample A.pdf"), arrive("Sample B.pdf"), arrive("Sample C.pdf"))
        // Not the real time: a busy computer can take longer between two clicks than a double click may.
        var time = 1_000_000_000L
        setContent { ScancadeApp(model, null, clock = { time }) }
        val clear = "Clear from history (the file stays)"
        onAllNodesWithContentDescription(clear).assertCountEquals(3)
        mainClock.autoAdvance = false
        onAllNodesWithContentDescription(clear)[0].performClick()
        mainClock.advanceTimeByFrame()
        // The other half of a double click finds the next entry in the same place.
        time += 200_000_000
        onAllNodesWithContentDescription(clear)[0].performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf("Sample B.pdf", "Sample A.pdf"), model.received.value.map { it.name })
        onNodeWithText("\"Sample C.pdf\" is off the list. The file stays in the folder.").assertExists()
        time += 550_000_000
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
    fun aFileDeletedInExplorerLeavesTheScreen() = runSkikoComposeUiTest(Size(1024f, 1000f)) {
        val gone = arrive("Deleted in Explorer.pdf")
        arrive("Stays.pdf")
        setContent { ScancadeApp(model, null) }
        onNodeWithText("Deleted in Explorer.pdf").assertExists()

        Files.delete(gone.path)
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Deleted in Explorer.pdf").fetchSemanticsNodes().isEmpty() }
        onNodeWithText("Stays.pdf").assertExists()
        onNodeWithText("1 file, newest first. Drag one to move it.").assertExists()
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
        onNodeWithText("Import").performClick()
        onNodeWithText("Import").performClick()
        val end = System.currentTimeMillis() + 1_500
        while (System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(1, asked)
    }
}
