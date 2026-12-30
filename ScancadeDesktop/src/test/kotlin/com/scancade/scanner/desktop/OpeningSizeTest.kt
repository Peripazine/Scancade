package com.scancade.scanner.desktop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.ui.ReceiveActions
import com.scancade.scanner.desktop.ui.ReceiveScreen
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Dimension
import java.nio.file.Paths
import java.time.LocalDateTime

class OpeningSizeTest {

    @Test
    fun opensInItsUsualSizeUnlessTheScreenIsSmaller() {
        val usual = DpSize(1195.dp, 938.dp)
        assertEquals("a large screen", usual, OpeningSize.within(Dimension(2560, 1392)))
        assertEquals("full HD at 100%", usual, OpeningSize.within(Dimension(1920, 1032)))
        assertEquals("a screen nobody can measure", usual, OpeningSize.within(null))
        assertEquals("a laptop with 1366 × 768", DpSize(1195.dp, 720.dp), OpeningSize.within(Dimension(1366, 720)))
        assertEquals("full HD at 150%", DpSize(1195.dp, 672.dp), OpeningSize.within(Dimension(1280, 672)))
        assertEquals("never smaller than the window can be", DpSize(900.dp, 640.dp), OpeningSize.within(Dimension(800, 552)))
    }

    /** The code takes more room while it shows. Nothing below it may ever be cut off or pushed out of the window. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun whatIsBelowTheCodeMakesRoomForIt() {
        val hosts = listOf("192.168.1.20")
        val ready = Status.Ready(Pairing.random().qrPayload("SAMPLE-PC", hosts, 48613), hosts, 48613)
        val prefs = Prefs("SAMPLE-PC", Paths.get("C:\\Users\\Sample\\Downloads\\Scancade"), remember = true)
        val drop = "Drop pictures or PDFs here"
        for (height in listOf(602, 640, 682, 720, 773, 820, 860, ScreenRender.HEIGHT_DP, 1000, 1400)) runDesktopComposeUiTest(ScreenRender.WIDTH_DP, height) {
            var chosen = 0
            setContent {
                ScancadeTheme { ReceiveScreen(ready, Activity.Waiting, emptyList(), prefs, ReceiveActions(importPictures = { chosen++ }), LocalDateTime.of(2026, 12, 24, 9, 21)) }
            }
            for (showing in listOf(false, true, false)) {
                mainClock.advanceTimeBy(500)
                val deck = onNodeWithText("Open folder").fetchSemanticsNode().boundsInRoot.top
                val names = listOf("Import", "Camera", "IDs", "Expenses", "Large sheet", "Signatures")
                val buttons = names.map { onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode() }
                for ((name, button) in names.zip(buttons)) {
                    assertWhole(name)
                    val whole = button.positionInRoot.y + button.size.height
                    assertTrue("$height, showing $showing: $name ends at $whole, the bar starts at $deck", whole <= deck && button.size.height >= 48)
                }
                val end = onNodeWithContentDescription(if (showing) "Hide the code" else "Show the code").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.bottom
                assertTrue(end < buttons.minOf { it.positionInRoot.y })
                val places = onAllNodesWithText(drop).fetchSemanticsNodes()
                if (height >= ScreenRender.HEIGHT_DP && !showing) assertEquals("room for it at $height", 1, places.size)
                for (place in places) {
                    assertTrue(place.positionInRoot.y >= buttons.maxOf { it.positionInRoot.y + it.size.height })
                    assertTrue(place.positionInRoot.y + place.size.height <= deck)
                }
                if (places.isNotEmpty()) onNodeWithText(drop).performClick()
                assertEquals(places.size, chosen)
                chosen = 0
                onNodeWithContentDescription(if (showing) "Hide the code" else "Show the code").performClick()
            }
        }
    }

    /** All its words can be read, on one line. */
    @OptIn(ExperimentalTestApi::class)
    private fun ComposeUiTest.assertWhole(words: String) {
        val found = mutableListOf<TextLayoutResult>()
        onNodeWithText(words, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(found)
        val text = found.single()
        assertTrue("$words: ${text.multiParagraph.maxIntrinsicWidth} in ${text.size.width}", text.lineCount == 1 && !text.isLineEllipsized(0) && text.size.width >= text.multiParagraph.maxIntrinsicWidth - 1)
    }

    /** The point of the size: with the code showing, everything on the left is seen without scrolling. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theCodeAndEveryButtonFit() {
        val hosts = listOf("192.168.1.20")
        val ready = Status.Ready(Pairing.random().qrPayload("SAMPLE-PC", hosts, 48613), hosts, 48613)
        val prefs = Prefs("SAMPLE-PC", Paths.get("C:\\Users\\Sample\\Downloads\\Scancade"), remember = false)
        runDesktopComposeUiTest(ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP) {
            setContent {
                ScancadeTheme { ReceiveScreen(ready, Activity.Waiting, emptyList(), prefs, ReceiveActions(), LocalDateTime.of(2026, 12, 24, 9, 21), startShowing = true) }
            }
            mainClock.advanceTimeBy(1_000)
            onNodeWithContentDescription("Hide the code").assertIsDisplayed()
            val import = onNodeWithText("Import").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            // Where it is, not only the part that shows.
            val last = onNodeWithText(hosts.first()).assertIsDisplayed().fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
            assertTrue("the address ends at $last, the buttons start at ${import.top}", last < import.top)
            for (button in listOf("Camera", "IDs", "Expenses", "Large sheet", "Signatures", "Open folder")) onNodeWithText(button).assertIsDisplayed()
            // With the code hidden there is room for a few words about each.
            onNodeWithContentDescription("Hide the code").performClick()
            mainClock.advanceTimeBy(1_000)
            for (hint in listOf("Pictures, PDFs", "Use a webcam", "Cards, photos", "Make a report", "Posters, maps", "And stamps")) assertWhole(hint)
            val folder = onNodeWithText("Open folder").fetchSemanticsNode().boundsInRoot
            assertTrue(onNodeWithText("IDs").fetchSemanticsNode().boundsInRoot.bottom < folder.top)
        }
    }
}
