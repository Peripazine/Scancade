package com.scancade.scanner.ui

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScanOrder
import com.scancade.scanner.data.ScanSorting
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.Settings
import com.scancade.scanner.data.categoryEnum
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import java.io.File

/** The scans on the home screen: as a grid or as a list, and doing something with several at once. */
@RunWith(AndroidJUnit4::class)
class ScanListTest : ScreenTest() {

    private fun save(vararg lines: String, pages: Int = 1): Long = runBlocking {
        app.reader.lines = lines.toList()
        val id = repository.createFromScan(List(pages) { ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 600, 850)), PageFilter.ORIGINAL) })
        repository.processing.first { it.isEmpty() }
        id
    }

    private val bill = "Invoice · City Power Co. · 10 Dec 2026"
    private val receipt = "Receipt · Sample Mart · 18 Dec 2026"

    private fun saveBill() = save("CITY POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 12/10/2026", "Due date: January 5, 2099", "Amount due: PHP 2,345.67", pages = 3)
    private fun saveReceipt() = save("SAMPLE MART", "OFFICIAL RECEIPT", "Date: December 18, 2026", "TOTAL PHP 24.80", "Thank you, come again!")
    private fun saveFolder(): Long = save("Bring the blue folder").also { runBlocking { repository.rename(it, "Folder") } }

    private val upAndDown = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    /** Scrolls to a scan, which only exists on the screen while it can be seen. */
    private fun scan(title: String): SemanticsNodeInteraction {
        waitUntil("\"$title\" is listed") {
            runCatching { ui.onAllNodes(hasScrollAction() and upAndDown).onFirst().performScrollToNode(hasText(title) and hasClickAction()) }.isSuccess
        }
        ui.waitForIdle()
        return ui.onAllNodes(hasText(title) and hasClickAction()).onFirst()
    }

    private fun hold(title: String) {
        scan(title).performTouchInput { longClick() }
        ui.waitForIdle()
    }

    private fun ticks(state: ToggleableState) = ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, state)).fetchSemanticsNodes().size

    private fun ticked(title: String) = scan(title).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState)

    private fun titles() = runBlocking { repository.observeLibrary("").first().map { it.document.title } }

    private fun drawn(text: String): TextLayoutResult {
        val laidOut = mutableListOf<TextLayoutResult>()
        ui.onAllNodes(hasText(text), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
        return laidOut.single()
    }

    private fun readable(text: String, where: String) {
        val name = drawn(text)
        assertTrue("$text is cut off on $where", name.size.width >= name.multiParagraph.maxIntrinsicWidth)
    }

    @Test
    fun theListIsRememberedAndShowsWhatIsKnown() {
        saveBill()
        saveReceipt()
        scan(receipt)
        assertFalse("the grid, unless the user wants the list", app.container.settings.scansAsList.value)
        shot("v-1-grid")
        scan(bill)
        tap("Show as list")
        waitFor("Show as grid")
        for (detail in listOf("10 Dec 2026", "3 pages", "PHP 2,345.67")) scan(bill).assertIsDisplayed().let { waitFor(detail) }
        shot("v-2-list")
        assertTrue("also the next time", Settings(app).scansAsList.value)
        scan(bill).performClick()
        waitFor("Smart insights")
        tap("Back")
        waitFor("Show as grid")
        tap("Show as grid")
        waitFor("Show as list")
        assertFalse(Settings(app).scansAsList.value)
    }

    @Test
    fun severalScansGetTheSameType() {
        saveBill()
        val folder = saveFolder()
        saveReceipt()
        hold("Folder")
        waitFor("1 selected")
        assertEquals("the others can be ticked", listOf(ToggleableState.On, ToggleableState.Off, ToggleableState.Off), listOf("Folder", bill, receipt).map(::ticked))
        ui.onNodeWithText("Rename").assertIsEnabled()
        shot("v-3-one")
        scan(receipt).performClick()
        waitFor("2 selected")
        ui.onNodeWithText("Rename").assertIsNotEnabled()
        ui.onNodeWithText("Properties").assertIsNotEnabled()
        shot("v-4-two")
        scan(receipt).performClick()
        waitFor("1 selected")
        hold(bill) // Holding works like tapping once there is a selection.
        waitFor("2 selected")
        val before = titles().filter { it != receipt }
        tap("Set type")
        waitFor("Document type")
        shot("v-5-type")
        tap("Contract")
        waitFor("2 scans now have the type Contract.")
        ui.onNodeWithText("Scan").assertIsDisplayed()
        assertEquals("nothing is selected any more", 0, ticks(ToggleableState.On) + ticks(ToggleableState.Off))
        val now = runBlocking { repository.observeLibrary("").first().map { it.document } }
        assertEquals(2, now.count { it.categoryEnum == DocCategory.CONTRACT })
        assertEquals("on top, in the order they were in", listOf(folder) to 3, now.filter { it.title == "Folder" }.map { it.id } to now.size)
        assertEquals(before.indexOf("Folder"), now.indexOfFirst { it.id == folder })
    }

    @Test
    fun severalScansAreDeletedOnlyAfterAsking() {
        saveBill()
        saveReceipt()
        val folder = saveFolder()
        hold(bill)
        scan(receipt).performClick()
        waitFor("2 selected")
        // Turning the phone keeps the selection.
        ui.activityRule.scenario.recreate()
        waitFor("2 selected")
        tap("Delete")
        waitFor("Delete 2 scans?")
        waitFor("The 2 scans you selected, with 4 pages, will be removed")
        shot("v-6-delete")
        tap("Cancel")
        waitUntilGone("Delete 2 scans?")
        assertEquals(3, titles().size)
        waitFor("2 selected")
        tap("Delete")
        waitFor("Delete 2 scans?")
        tap("Delete")
        waitFor("Deleted 2 scans.")
        assertEquals(listOf("Folder"), titles())
        waitUntil("only its files are left") { File(app.filesDir, "docs").list().orEmpty().toList() == listOf("$folder") }
    }

    /** Whatever is selected can be seen: another chip, Back and the cross end it, and a search only selects what it found. */
    @Test
    fun nothingHiddenIsSelected() {
        saveBill()
        saveReceipt()
        saveFolder()
        hold(bill)
        tap("Select all")
        waitFor("3 selected")
        ui.onNodeWithText("Select all").assertIsNotEnabled()
        ui.onAllNodes(button("Receipt")).onFirst().performClick()
        waitUntilGone("selected")
        waitUntilGone(bill)
        hold(receipt)
        waitFor("1 selected")
        tap("Stop selecting")
        waitUntilGone("1 selected")
        ui.onAllNodes(button("All")).onFirst().performClick()
        hold(bill)
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitUntilGone("1 selected")
        ui.onNodeWithText("Scan").assertIsDisplayed()

        tap("Search")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("power")
        waitFor("Search")
        waitUntil("only the bill is found") { ui.onAllNodes(hasText("Folder") and hasClickAction()).fetchSemanticsNodes().isEmpty() && ui.onAllNodes(hasText("1 page")).fetchSemanticsNodes().isEmpty() }
        hold(bill)
        waitFor("1 selected")
        ui.onNodeWithText("Select all").assertIsNotEnabled()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitUntilGone("1 selected")
        ui.onAllNodes(hasSetTextAction() and hasText("power")).assertCountEquals(1)
        tap("Close search")
        scan("Folder")
        assertEquals(3, titles().size)
    }

    /** A scan that goes away while it is selected, and one that is still being read. */
    @Test
    fun theSelectionFollowsTheList() {
        val id = saveBill()
        saveReceipt()
        hold(bill)
        tap("Delete")
        waitFor("Delete this scan?")
        runBlocking { repository.deleteDocument(id) }
        waitUntilGone("Delete this scan?")
        waitUntilGone("1 selected")
        hold(receipt)
        waitFor("1 selected")
        ui.onNodeWithText("Delete this scan?").assertDoesNotExist()
        assertEquals(listOf(receipt), titles())
    }

    @Test
    fun bothLooksFitEveryScreen() {
        saveBill()
        saveReceipt()
        saveFolder()
        for ((screen, letters) in listOf(
            "w360dp-h780dp-port" to 1f, "w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 2f, "w360dp-h640dp-port" to 1.5f,
            "w411dp-h891dp-port" to 1.3f, "w740dp-h360dp-land" to 1f, "w568dp-h320dp-land" to 1.5f, "w800dp-h1280dp-port" to 1f,
        )) {
            val where = "$screen-$letters"
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            for (asList in listOf(true, false)) {
                app.container.settings.setScansAsList(asList)
                ui.activityRule.scenario.recreate()
                waitFor("Settings")
                val look = if (asList) "list" else "grid"
                hold(bill)
                waitFor("1 selected")
                scan("Folder")
                shot("w-$where-$look")
                for (name in listOf("Set type", "Rename", "Properties", "Delete")) {
                    ui.onNodeWithText(name).assertIsDisplayed()
                    readable(name, where)
                }
                readable("1 selected", where)
                if (asList) {
                    scan(bill)
                    readable("PHP 2,345.67", where)
                }
                tap("Stop selecting")
                waitUntilGone("1 selected")
                readable("Scancade", where)
                readable("Scan", where)
                shot("w-$where-$look-end")
                ui.onAllNodes(hasScrollAction() and upAndDown).onFirst().performScrollToNode(hasText("Your scans"))
                ui.waitForIdle()
                readable("Your scans", where)
                shot("w-$where-$look-head")
                if (!asList) {
                    ui.onAllNodes(hasScrollAction() and upAndDown).onFirst().performScrollToNode(hasText("Sort") or hasContentDescription("Sort"))
                    ui.waitForIdle()
                    tap("Sort")
                    for (way in ScanOrder.entries.filter { it != ScanOrder.CHANGED }) {
                        ui.onNodeWithText(way.label).assertIsDisplayed()
                        // It may take two lines, but no word is broken.
                        val lines = drawn(way.label).run { (0 until lineCount).map { way.label.substring(getLineStart(it), getLineEnd(it)) } }
                        assertTrue("$lines on $where", lines.size <= 2 && lines.dropLast(1).all { it.endsWith(" ") })
                    }
                    shot("w-$where-sort")
                    tap("Name, A to Z")
                    waitFor("Name, A to Z. Hold one to select or drag it.")
                    app.container.settings.setScanSorting(ScanSorting())
                }
            }
        }
    }
}
