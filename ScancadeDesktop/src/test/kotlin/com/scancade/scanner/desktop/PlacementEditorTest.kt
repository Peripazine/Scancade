package com.scancade.scanner.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.MM
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.PlacedScan
import com.scancade.scanner.export.Placement
import com.scancade.scanner.export.hasRealSize
import com.scancade.scanner.ui.layout.Placing
import com.scancade.scanner.ui.layout.PlacementEditor
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Test
import kotlin.math.min
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Placing scans by hand with the mouse, fingers and keys, on the real screen without a window. */
@OptIn(ExperimentalTestApi::class)
class PlacementEditorTest {

    private val lying = 1600 to 1000

    private fun stacked(paper: PaperSize = PaperSize.A4) = Placement.of(listOf(lying, lying), PageLayout.ID_STACKED, paper, CardSize.CARD)

    private fun open(state: Placing, width: Int = 1080, height: Int = 780, card: CardSize? = CardSize.CARD, letters: Float = 1f, test: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = width, height = height) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, letters)) {
                    ScancadeTheme { PlacementEditor(state, { stacked(it) }, card, "How to do it.", { null }, {}) }
                }
            }
            waitForIdle()
            test()
        }

    private val paper = hasContentDescription("with the scans to place", substring = true)

    /** Where a place on the paper is on the screen, and how large it is shown. */
    private fun ComposeUiTest.view(state: Placing): Pair<Float, (Float, Float) -> Offset> {
        val size = onNode(paper).fetchSemanticsNode().size
        val room = with(density) { 36.dp.toPx() }
        val scale = min((size.width - room) / state.sheet.width, (size.height - room) / state.sheet.height)
        val left = (size.width - state.sheet.width * scale) / 2
        val top = (size.height - state.sheet.height * scale) / 2
        return scale to { x, y -> Offset(left + x * scale, top + y * scale) }
    }

    private fun ComposeUiTest.drag(from: Offset, to: Offset) {
        onNode(paper).performMouseInput {
            moveTo(from)
            press()
            for (step in 1..8) moveTo(from + (to - from) * (step / 8f))
            release()
        }
        waitForIdle()
    }

    private fun near(want: Float, got: Float, what: String = "") = assertEquals(want, got, 1.5f, what)

    @Test
    fun aCardIsDraggedSnapsAndIsPutBack() {
        val state = Placing(stacked())
        val before = state.placement
        open(state) {
            onNodeWithText("Undo").assertIsNotEnabled()
            val at = state.placement.find(1)!!
            val (_, place) = view(state)
            drag(place(at.centerX, at.centerY), place(at.centerX + 60, at.centerY + 90))
            val moved = state.placement.find(1)!!
            assertEquals(1, state.selected, "what is dragged is chosen")
            near(at.x + 60, moved.x)
            near(at.y + 90, moved.y)
            assertEquals(before.find(0), state.placement.find(0), "the other one stays")
            assertNull(state.lines)
            // Nearly back in the middle: it goes there by itself.
            drag(place(moved.centerX, moved.centerY), place(at.centerX + 4, moved.centerY + 30))
            assertEquals(state.sheet.width / 2, state.placement.find(1)!!.centerX, 0.01f)
            // Far over the edge, it stays on the page.
            drag(place(state.placement.find(1)!!.centerX, state.placement.find(1)!!.centerY), Offset(5f, 5f))
            val corner = state.placement.find(1)!!
            assertTrue(corner.x >= 0 && corner.y >= 0, "$corner")
            onNodeWithText("Undo").assertIsEnabled()
            repeat(3) { onNodeWithText("Undo").performClick() }
            waitForIdle()
            assertEquals(before, state.placement, "each drag is one step back")
            onNodeWithText("Undo").assertIsNotEnabled()
        }
    }

    @Test
    fun aCornerResizesAndTheRealSizeIsEasyToHit() {
        val state = Placing(stacked())
        open(state) {
            val at = state.chosen!!
            val (_, place) = view(state)
            drag(place(at.right, at.bottom), place(at.x + at.width * 0.7f, at.y + at.height * 0.7f))
            val small = state.chosen!!
            near(at.width * 0.7f, small.width)
            near(at.x, small.x)
            near(at.y, small.y)
            onNodeWithText("real size", substring = true).assertDoesNotExist()
            drag(place(small.right, small.bottom), place(at.right + 3, at.bottom + 2))
            assertTrue(state.chosen!!.hasRealSize(CardSize.CARD), "${state.chosen}")
            onNodeWithText("8.6 × 5.4 cm\nreal size").assertExists()
        }
    }

    @Test
    fun theWheelAndTheKeysAreForSmallSteps() {
        val state = Placing(stacked())
        open(state) {
            val at = state.chosen!!
            onRoot().performKeyInput {
                repeat(3) { pressKey(Key.DirectionRight) }
                withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionDown) }
            }
            waitForIdle()
            near(at.x + 3 * MM, state.chosen!!.x)
            near(at.y + 5 * MM, state.chosen!!.y)
            onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
            waitForIdle()
            assertEquals(at, state.chosen, "a row of keys is one step back")
            onNode(paper).performMouseInput { moveTo(center); scroll(-2f, ScrollWheel.Vertical) }
            waitForIdle()
            assertTrue(state.chosen!!.width > at.width, "the wheel makes it larger")
            onNodeWithContentDescription("Smaller").performClick()
            onNodeWithText("Turn").performClick()
            waitForIdle()
            assertEquals(1, state.chosen!!.turns)
            assertTrue(state.chosen!!.height > state.chosen!!.width)
        }
    }

    @Test
    fun twoFingersMoveAndResizeAtOnce() {
        val state = Placing(stacked())
        open(state) {
            val at = state.chosen!!
            val (_, place) = view(state)
            val middle = place(at.centerX, at.centerY)
            onNode(paper).performTouchInput {
                down(0, middle - Offset(40f, 0f))
                down(1, middle + Offset(40f, 0f))
                for (step in 1..6) {
                    updatePointerTo(0, middle - Offset(40f - step * 4, -step * 2f))
                    updatePointerTo(1, middle + Offset(40f - step * 4, step * 2f))
                    move()
                }
                up(0)
                up(1)
            }
            waitForIdle()
            val now = state.chosen!!
            assertEquals(16 / 40f, now.width / at.width, 0.03f, "as far as the fingers came together")
            assertTrue(now.centerY > at.centerY + 5, "$now")
        }
    }

    @Test
    fun scansGoToOtherPagesAndBack() {
        val state = Placing(stacked())
        open(state) {
            onNodeWithText("To a new page").performClick()
            waitForIdle()
            assertEquals(2, state.placement.pages.size)
            onNodeWithText("Page 2 of 2").assertExists()
            assertEquals(0, state.selected, "it goes along")
            onNodeWithContentDescription("Previous page").performClick()
            waitForIdle()
            onNodeWithText("Page 1 of 2").assertExists()
            assertEquals(1, state.selected)
            onNodeWithText("To page 2").performClick()
            waitForIdle()
            assertEquals(1, state.placement.pages.size, "the empty page is gone")
            onNodeWithText("Two scans cover each other.").assertDoesNotExist()
            onNodeWithText("Turn paper").performClick()
            waitForIdle()
            assertTrue(state.sheet.width > state.sheet.height)
            onNodeWithText("Start over").performClick()
            waitForIdle()
            assertEquals(stacked(), state.placement)
            onNodeWithText("Undo").performClick()
            waitForIdle()
            assertTrue(state.sheet.width > state.sheet.height)
        }
    }

    @Test
    fun coveringScansAreToldAndTheOneBelowCanBeReached() {
        val on = stacked().let { it.with(it.find(1)!!.copy(x = it.find(0)!!.x + 30, y = it.find(0)!!.y + 30)) }
        val state = Placing(on)
        open(state) {
            onNodeWithText("Two scans cover each other.").assertExists()
            val (_, place) = view(state)
            val below = state.placement.find(0)!!
            onNode(paper).performMouseInput { click(place(below.x + 15, below.y + below.height / 2)) }
            waitForIdle()
            assertEquals(0, state.selected)
            // Beside everything: nothing is chosen, and then there is nothing to resize.
            onNode(paper).performMouseInput { click(place(20f, state.sheet.height - 20)) }
            waitForIdle()
            assertNull(state.selected)
            onNodeWithContentDescription("Larger").assertIsNotEnabled()
            onNodeWithText("Tap a scan to choose it.").assertExists()
        }
    }

    /** Everything must be within reach in the smallest window, with the tools beside the page, and on a narrow screen. */
    @Test
    fun thePaperIsChosenHere() {
        val state = Placing(stacked())
        val before = state.placement
        fun fromMiddle(scan: Int) = state.placement.find(scan)!!.let { it.centerX - state.sheet.width / 2 to it.centerY - state.sheet.height / 2 }
        open(state) {
            val where = listOf(fromMiddle(0), fromMiddle(1))
            onNodeWithText("Paper: A4").performClick()
            onNodeWithText("Fit to scan").assertDoesNotExist()
            for (paper in PaperSize.entries - PaperSize.FIT) onNodeWithText(paper.about).assertExists()
            onNodeWithText("Legal").performClick()
            waitForIdle()
            onNodeWithText("Paper: Legal").assertExists()
            onNodeWithText(PaperSize.A5.about).assertDoesNotExist()
            assertEquals(PaperSize.LEGAL, state.placement.paper)
            assertEquals(612f to 1008f, state.sheet.width to state.sheet.height)
            for (scan in 0..1) {
                near(where[scan].first, fromMiddle(scan).first)
                near(where[scan].second, fromMiddle(scan).second)
                assertTrue(state.placement.find(scan)!!.hasRealSize(CardSize.CARD))
            }
            onNodeWithText("Undo").performClick()
            waitForIdle()
            assertEquals(before, state.placement)
            // Much smaller: both are still on it, in their real size. Starting over stays on this paper.
            onNodeWithText("Paper: A4").performClick()
            onNodeWithText("A5").performClick()
            waitForIdle()
            assertTrue(state.sheet.scans.all { it.x >= 0 && it.y >= 0 && it.right <= state.sheet.width && it.bottom <= state.sheet.height })
            assertTrue(state.sheet.scans.all { it.hasRealSize(CardSize.CARD) })
            onNodeWithText("Turn").performClick()
            onNodeWithText("Start over").performClick()
            waitForIdle()
            assertEquals(stacked(PaperSize.A5), state.placement)
        }
    }

    @Test
    fun aPaperOfOnesOwnIsTypedWithTheKeyboard() {
        val state = Placing(stacked())
        open(state) {
            onNodeWithText("Paper: A4").performClick()
            waitForIdle()
            // The blinking cursor would be waited for without end: the clock moves only when told.
            mainClock.autoAdvance = false
            fun frames() = repeat(20) { mainClock.advanceTimeByFrame() }
            onNodeWithText("Custom size…").performClick()
            frames()
            onNodeWithText("Use it").assertIsNotEnabled()
            onNodeWithContentDescription("Width in cm").assertIsFocused().performTextInput("20")
            frames()
            onNodeWithContentDescription("Width in cm").performImeAction()
            frames()
            onNodeWithContentDescription("Height in cm").assertIsFocused().performTextInput("10.5")
            frames()
            onNodeWithContentDescription("Height in cm").performImeAction()
            frames()
            mainClock.autoAdvance = true
            waitForIdle()
            onNodeWithText("Custom paper size").assertDoesNotExist()
            onNodeWithText("Paper: 10.5 × 20 cm").assertExists()
            assertTrue(state.sheet.width > state.sheet.height, "as it was typed")
            assertTrue(state.sheet.scans.all { it.x >= 0 && it.y >= 0 && it.right <= state.sheet.width && it.bottom <= state.sheet.height })
            onNodeWithText("Undo").performClick()
            waitForIdle()
            assertEquals(stacked(), state.placement)
            // It is still offered.
            onNodeWithText("Paper: A4").performClick()
            onNodeWithText("10.5 × 20 cm").performClick()
            waitForIdle()
            assertTrue(state.sheet.width < state.sheet.height, "chosen from the list, a page stays as it lies")
        }
    }

    @Test
    fun everythingIsWithinReachOnSmallScreens() {
        for ((w, h, letters) in listOf(Triple(900, 640, 1f), Triple(380, 700, 1f), Triple(640, 360, 1f), Triple(900, 640, 1.5f), Triple(320, 533, 1.5f))) {
            val many = Placement.of(List(5) { lying }, PageLayout.MARGINS, PaperSize.LONG_BOND, CardSize.CARD).moved(1, 0)
            val state = Placing(many)
            open(state, w, h, card = null, letters) {
                val size = onNode(paper).fetchSemanticsNode().size
                assertTrue(size.width > 200 && size.height > 150, "$w x $h: the page has $size")
                for (text in listOf("Undo", "Center", "Same size", "Turn paper", "To page 2", "Start over", "How to do it.")) onNodeWithText(text).performScrollTo().assertExists()
                onNodeWithText("Real size").assertDoesNotExist()
                onNodeWithText("Same size").performScrollTo().performClick()
                onNodeWithText("Done").assertExists()
            }
        }
    }

    /** Off the screen or on it, a page stays what it was when the state is saved and read again. */
    @Test
    fun theStateSurvivesBeingSaved() {
        val state = Placing(stacked().moved(1, 1), page = 1)
        state.change { it.with(PlacedScan(1, 10f, 20f, 100f, 62.5f, round = 4f)) }
        val saved = with(Placing.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(state)!! }
        val again = Placing.Saver.restore(saved)!!
        assertEquals(state.placement, again.placement)
        assertEquals(1 to 1, again.selected to again.page, "the page the chosen scan is on")
    }
}
