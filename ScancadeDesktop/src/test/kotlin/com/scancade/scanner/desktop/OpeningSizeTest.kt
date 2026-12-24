package com.scancade.scanner.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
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
        val usual = DpSize(1191.dp, 811.dp)
        assertEquals("a large screen", usual, OpeningSize.within(Dimension(2560, 1392)))
        assertEquals("full HD at 100%", usual, OpeningSize.within(Dimension(1920, 1032)))
        assertEquals("a screen nobody can measure", usual, OpeningSize.within(null))
        assertEquals("a laptop with 1366 × 768", DpSize(1191.dp, 720.dp), OpeningSize.within(Dimension(1366, 720)))
        assertEquals("full HD at 150%", DpSize(1191.dp, 672.dp), OpeningSize.within(Dimension(1280, 672)))
        assertEquals("never smaller than the window can be", DpSize(900.dp, 640.dp), OpeningSize.within(Dimension(800, 552)))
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
            val import = onNodeWithText("Import pictures").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            // Where it is, not only the part that shows.
            val last = onNodeWithText(hosts.first()).assertIsDisplayed().fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
            assertTrue("the address ends at $last, the buttons start at ${import.top}", last < import.top)
            for (button in listOf("Camera", "IDs", "Open folder")) onNodeWithText(button).assertIsDisplayed()
            val folder = onNodeWithText("Open folder").fetchSemanticsNode().boundsInRoot
            assertTrue(onNodeWithText("IDs").fetchSemanticsNode().boundsInRoot.bottom < folder.top)
        }
    }
}
