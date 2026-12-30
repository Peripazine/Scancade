package com.scancade.scanner.ui

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScanOrder
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.Settings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/** Sorting the scans on the home screen, and dragging them to where the user wants them. */
@RunWith(AndroidJUnit4::class)
class ScanSortingTest : ScreenTest() {

    private val settings get() = app.container.settings

    /** Saved in this order, so that the last one is shown first. */
    private fun save(vararg names: String, type: DocCategory = DocCategory.NOTES) = runBlocking {
        for (name in names) {
            app.reader.lines = listOf("Bring the blue folder")
            val id = repository.createFromScan(listOf(ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 300, 400)), PageFilter.ORIGINAL)))
            repository.processing.first { it.isEmpty() }
            repository.setCategory(listOf(id), type)
            repository.rename(id, name)
        }
    }

    /** All scans as they are sorted now, whatever is shown of them. */
    private fun sorted(): List<String> = runBlocking { settings.scanSorting.value.sort(repository.observeLibrary("").first()).map { it.document.title } }

    /** The new order is written down a moment after the finger is gone. */
    private fun becomes(names: List<String>) = waitUntil("the order is $names, not ${sorted()}") { sorted() == names }

    private val upAndDown = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun scan(name: String) = ui.onAllNodes(hasText(name) and hasClickAction()).onFirst()

    private fun scrollable() = ui.onAllNodes(hasScrollAction() and upAndDown).onFirst()

    /** Waits for the scan, and scrolls to the end of the list. */
    private fun show(name: String) {
        waitUntil("\"$name\" is listed") { runCatching { scrollable().performScrollToNode(hasText(name) and hasClickAction()) }.isSuccess }
        scrollable().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 9_000f) }
        ui.waitForIdle()
    }

    private fun hold(at: Offset) {
        ui.onRoot().performTouchInput { down(at) }
        ui.mainClock.advanceTimeBy(1_000)
        ui.waitForIdle()
    }

    private fun place(name: String): Rect = scan(name).fetchSemanticsNode().boundsInRoot

    /** The names on the screen, as they are read. */
    private fun shown(vararg names: String): List<String> {
        ui.waitForIdle()
        return names.sortedWith(compareBy({ place(it).top }, { place(it).left }))
    }

    /** Holds [name], and takes it to where [goal] is, a little at a time like a finger. [before] is called before it is let go. */
    private fun drag(name: String, goal: Offset, before: () -> Unit = {}) {
        val from = place(name).center
        hold(from)
        // Near an edge the list goes on scrolling, so the clock must not wait for it to stop.
        ui.mainClock.autoAdvance = false
        for (step in 1..12) {
            ui.onRoot().performTouchInput { moveTo(from + (goal - from) * (step / 12f)) }
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
        }
        before()
        ui.onRoot().performTouchInput { up() }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
    }

    /** Presses the button that shows only one type, and waits until [other] is gone. */
    private fun only(type: String, other: String) {
        scrollable().performScrollToNode(hasText("Your scans"))
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).onFirst().performScrollToNode(hasText(type))
        ui.waitForIdle()
        ui.onAllNodes(hasText(type) and hasClickAction()).onFirst().performTouchInput { down(center); up() }
        waitUntil("only $type") { ui.onAllNodes(hasText(other)).fetchSemanticsNodes().isEmpty() }
    }

    /** The message about the new order can lie over the last scans. */
    private fun messageGoes() {
        waitFor("Undo")
        ui.mainClock.advanceTimeBy(15_000)
        waitUntilGone("Undo")
    }

    private fun sort(way: String) {
        tap("Sort")
        tap(way)
        ui.waitForIdle()
    }

    @Test
    fun scansAreSortedByNameAndDateAndTheUsualWay() {
        save("Page 10", "page 2", "Ñandu", "Nap")
        show("Page 10")
        runBlocking {
            val ids = repository.observeLibrary("").first().associate { it.document.title to it.document.id }
            repository.setCategory(listOf(ids.getValue("Page 10"), ids.getValue("Ñandu")), DocCategory.CONTRACT)
            for ((name, day) in listOf("Page 10" to 3L, "page 2" to 1L, "Ñandu" to 2L, "Nap" to 4L)) app.container.database.dao().setDocDate(ids.getValue(name), day * 86_400_000L * 300)
        }
        val usual = sorted()
        ui.onNodeWithText("Last changed first. Hold one to select or drag it.").assertExists()
        tap("Sort")
        ui.onNodeWithText("Last changed first").assertIsSelected()
        shot("y-1-menu")
        tap("Name, A to Z")
        waitFor("Name, A to Z. Hold one to select or drag it.")
        becomes(listOf("Ñandu", "Nap", "page 2", "Page 10").sortedWith(com.scancade.scanner.data.byName))
        assertEquals(ScanOrder.NAME, Settings(app).scanSorting.value.order)
        sort("Date, newest first")
        waitFor("Date, newest first. Hold one to select or drag it.")
        becomes(listOf("Nap", "Page 10", "Ñandu", "page 2"))
        sort("Date, oldest first")
        waitFor("Date, oldest first. Hold one to select or drag it.")
        becomes(listOf("page 2", "Ñandu", "Page 10", "Nap"))
        only("Contract", other = "Nap")
        show("Page 10")
        assertEquals("in every type, too", listOf("Ñandu", "Page 10"), shown("Page 10", "Ñandu"))
        sort("Date, newest first")
        waitUntil("the newest is first") { listOf("Page 10", "Ñandu") == shown("Page 10", "Ñandu") }
        sort("Last changed first")
        becomes(usual)
    }

    @Test
    fun aScanIsDraggedToItsPlaceAndThatCanBeUndone() {
        save("Delta", "Charlie", "Bravo", "Alpha")
        show("Delta")
        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Delta"), shown("Alpha", "Bravo", "Charlie", "Delta"))
        drag("Alpha", place("Delta").center) {
            shot("y-2-dragging")
            assertTrue("nothing is selected while it is moved", ui.onAllNodes(hasText("1 selected")).fetchSemanticsNodes().isEmpty())
            assertEquals("not before it is let go", ScanOrder.CHANGED, settings.scanSorting.value.order)
        }
        waitFor("Your scans are in your own order now.")
        becomes(listOf("Bravo", "Charlie", "Delta", "Alpha"))
        assertEquals(sorted(), shown("Alpha", "Bravo", "Charlie", "Delta"))
        waitFor("Your own order. Hold one to select or drag it.")
        shot("y-3-moved")
        assertEquals("also after a restart", settings.scanSorting.value, Settings(app).scanSorting.value)
        tap("Undo")
        waitFor("Last changed first. Hold one to select or drag it.")
        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Delta"), shown("Alpha", "Bravo", "Charlie", "Delta"))
        assertTrue("as if nothing had been moved", settings.scanSorting.value.own.isEmpty())
    }

    @Test
    fun theUsersOrderStaysWhateverElseIsChosenAndNewScansAreFirst() {
        save("Delta", "Charlie", "Bravo", "Alpha")
        show("Delta")
        drag("Delta", place("Alpha").center)
        waitFor("Your own order. Hold one to select or drag it.")
        becomes(listOf("Delta", "Alpha", "Bravo", "Charlie"))
        sort("Name, A to Z")
        becomes(listOf("Alpha", "Bravo", "Charlie", "Delta"))
        save("New one")
        sort("Your own order")
        waitFor("Your own order. Hold one to select or drag it.")
        becomes(listOf("New one", "Delta", "Alpha", "Bravo", "Charlie"))
        // Changing a scan doesn't bring it to the top any more.
        runBlocking { repository.rename(repository.observeLibrary("").first().first { it.document.title == "Bravo" }.document.id, "Bravo 2") }
        becomes(listOf("New one", "Delta", "Alpha", "Bravo 2", "Charlie"))
    }

    @Test
    fun aTypeOrAListIsSortedByHandToo() {
        save("Oslo", "Lima", "Rome")
        save("Bill B", "Bill A", type = DocCategory.INVOICE)
        save("Kyiv")
        save("Bill C", type = DocCategory.INVOICE)
        becomes(listOf("Bill C", "Kyiv", "Bill A", "Bill B", "Rome", "Lima", "Oslo"))
        tap("Show as list")
        only("Invoice", other = "Kyiv")
        show("Bill B")
        drag("Bill C", place("Bill B").center) { shot("y-4-list") }
        becomes(listOf("Bill A", "Kyiv", "Bill B", "Bill C", "Rome", "Lima", "Oslo"))
        assertEquals(listOf("Bill A", "Bill B", "Bill C"), shown("Bill A", "Bill B", "Bill C"))
        messageGoes()
        drag("Bill C", place("Bill A").center + Offset(0f, -10f))
        becomes(listOf("Bill C", "Kyiv", "Bill A", "Bill B", "Rome", "Lima", "Oslo"))
        // A small shake of the finger still selects.
        drag("Bill A", place("Bill A").center + Offset(3f, 3f))
        waitFor("1 selected")
        // Moving one while others are selected leaves the selection as it was.
        drag("Bill B", place("Bill A").center)
        waitFor("1 selected")
        becomes(listOf("Bill C", "Kyiv", "Bill B", "Bill A", "Rome", "Lima", "Oslo"))
        ui.onNodeWithText("Rename").performTouchInput { down(center); up() }
        waitUntil("the selected one is Bill A") { ui.onAllNodes(hasText("Bill A")).fetchSemanticsNodes().size > 1 }
    }

    @Test
    fun theListScrollsWhileAScanIsHeldAtItsEdge() {
        RuntimeEnvironment.setQualifiers("+w360dp-h640dp-port")
        save(*Array(14) { "Scan ${14 - it}" })
        settings.setScansAsList(true)
        ui.activityRule.scenario.recreate()
        waitUntil("the scans are listed") { runCatching { scrollable().performScrollToNode(hasText("Scan 1") and hasClickAction()) }.isSuccess }
        val edge = scrollable().fetchSemanticsNode().boundsInRoot
        /** Holds a scan and keeps it at [y] for a few seconds. */
        fun takeTo(name: String, y: Float, picture: String) {
            val from = place(name).center
            hold(from)
            ui.mainClock.autoAdvance = false
            for (step in 1..12) ui.onRoot().performTouchInput { moveTo(from + (Offset(from.x, y) - from) * (step / 12f)) }
            repeat(400) {
                ui.mainClock.advanceTimeByFrame()
                ui.waitForIdle()
            }
            shot(picture)
            ui.onRoot().performTouchInput { up() }
            ui.mainClock.autoAdvance = true
            ui.waitForIdle()
        }
        takeTo("Scan 1", edge.bottom - 8f, "y-5-edge")
        becomes((2..14).map { "Scan $it" } + "Scan 1")
        messageGoes()
        takeTo("Scan 1", edge.top + 8f, "y-6-top")
        becomes((1..14).map { "Scan $it" })
    }

    @Test
    fun screenReadersCanMoveAScanWithoutDragging() {
        save("Charlie", "Bravo", "Alpha")
        show("Charlie")
        fun move(name: String, way: String): Boolean {
            val action = scan(name).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == way }
            return ui.runOnIdle { action.action() }.also { ui.waitForIdle() }
        }
        assertTrue(move("Alpha", "Move later"))
        becomes(listOf("Bravo", "Alpha", "Charlie"))
        assertTrue(move("Charlie", "Move earlier"))
        becomes(listOf("Bravo", "Charlie", "Alpha"))
        assertEquals("nothing is before the first", false, move("Bravo", "Move earlier"))
    }
}
