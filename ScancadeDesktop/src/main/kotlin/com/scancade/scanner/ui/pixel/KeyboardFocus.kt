package com.scancade.scanner.ui.pixel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent

/**
 * Whether to draw the cyan edge that shows which button the keyboard is on. As in a web browser it
 * shows only while the keyboard is used to move around (Tab, arrows). A click with the mouse, or
 * coming back to Scancade from Explorer or a Windows dialog, hides it again: otherwise the last
 * button clicked stays outlined in blue.
 */
object KeyboardFocus {

    /** Read by the buttons while they are drawn. */
    var shown by mutableStateOf(false)

    private val moving = setOf(
        KeyEvent.VK_TAB, KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT,
    )
    private var watching = false

    /** Follows the keyboard and mouse in every Scancade window. Called once, when the app starts. */
    fun watch() {
        if (watching) return
        watching = true
        Toolkit.getDefaultToolkit().addAWTEventListener(
            { event -> seen(event) },
            AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or AWTEvent.WINDOW_FOCUS_EVENT_MASK,
        )
    }

    internal fun seen(event: AWTEvent) {
        when (event.id) {
            KeyEvent.KEY_PRESSED -> if ((event as KeyEvent).keyCode in moving) shown = true
            MouseEvent.MOUSE_PRESSED, WindowEvent.WINDOW_GAINED_FOCUS -> shown = false
        }
    }
}
