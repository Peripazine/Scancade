package com.scancade.scanner.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.ui.pixel.KeyboardFocus
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.After
import org.junit.Test
import java.awt.Canvas
import java.awt.Frame
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The cyan edge that marks the keyboard's button shows only while the keyboard is used: a button
 * clicked with the mouse, then left for a Windows dialog or Explorer, doesn't stay outlined in blue.
 */
@OptIn(ExperimentalTestApi::class)
class KeyboardFocusTest {

    @After
    fun tearDown() {
        KeyboardFocus.shown = false
    }

    private fun SemanticsNodeInteraction.hasCyan(): Boolean {
        val image = captureToImage().toAwtImage()
        val cyan = Px.Cyan.toArgb()
        for (y in 0 until image.height) for (x in 0 until image.width) if (image.getRGB(x, y) == cyan) return true
        return false
    }

    @Test
    fun theEdgeShowsOnlyWhileTheKeyboardIsUsed() = runComposeUiTest {
        KeyboardFocus.shown = false
        setContent {
            ScancadeTheme {
                Column {
                    PixelButton("Open folder", {})
                    PixelIconButton(PixelIcons.Folder, "Show in folder", {})
                }
            }
        }
        val button = onNodeWithText("Open folder")
        val icon = onNodeWithContentDescription("Show in folder")

        // Clicked with the mouse: Compose may keep the button focused, but no edge is drawn.
        button.performMouseInput { click() }
        button.requestFocus()
        waitForIdle()
        assertFalse(button.hasCyan(), "a clicked button isn't outlined")
        icon.performMouseInput { click() }
        icon.requestFocus()
        waitForIdle()
        assertFalse(icon.hasCyan(), "a clicked icon isn't outlined")

        // Moving with Tab: the button the keyboard is on is outlined.
        KeyboardFocus.shown = true
        waitForIdle()
        assertTrue(icon.hasCyan(), "the icon the keyboard is on is outlined")
        button.requestFocus()
        waitForIdle()
        assertTrue(button.hasCyan(), "the button the keyboard is on is outlined")
        assertFalse(icon.hasCyan(), "only one button is outlined")
    }

    @Test
    fun tabShowsItAndTheMouseOrComingBackHidesIt() {
        val source = Canvas()
        val window = Frame()
        try {
            KeyboardFocus.shown = false
            KeyboardFocus.seen(KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_A, 'a'))
            assertFalse(KeyboardFocus.shown, "typing a letter isn't moving around")
            KeyboardFocus.seen(KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_TAB, '\t'))
            assertTrue(KeyboardFocus.shown, "Tab shows it")
            KeyboardFocus.seen(MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1))
            assertFalse(KeyboardFocus.shown, "a mouse click hides it")
            KeyboardFocus.seen(KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED))
            assertTrue(KeyboardFocus.shown, "arrows show it")
            KeyboardFocus.seen(WindowEvent(window, WindowEvent.WINDOW_GAINED_FOCUS))
            assertFalse(KeyboardFocus.shown, "coming back from a Windows dialog or Explorer hides it")
        } finally {
            window.dispose()
        }
    }
}
