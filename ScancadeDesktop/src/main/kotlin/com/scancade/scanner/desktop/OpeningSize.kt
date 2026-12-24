package com.scancade.scanner.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.awt.Dimension
import java.awt.GraphicsEnvironment

/** How large the window is when Scancade opens, its frame included. */
internal object OpeningSize {

    /** Smaller than this, the window can't be made. */
    val smallest = Dimension(900, 640)

    /** The size the user likes best: room for the code, large buttons below it and several files of the history. */
    private val usual = Dimension(1195, 938)

    /** The usual size, or less on a small screen: the bar at the bottom must not be behind Windows' taskbar. */
    fun within(room: Dimension?): DpSize {
        val width = minOf(usual.width, room?.width ?: usual.width).coerceAtLeast(smallest.width)
        val height = minOf(usual.height, room?.height ?: usual.height).coerceAtLeast(smallest.height)
        return DpSize(width.dp, height.dp)
    }

    /** The main screen without the taskbar. */
    fun here(): DpSize = within(runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.size }.getOrNull())
}
