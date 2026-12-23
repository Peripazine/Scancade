package com.scancade.scanner.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.scancade.scanner.ui.pixel.Px
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.awt.Window

/**
 * Paints the Windows title bar in the app's night navy with white text, through the same setting
 * Windows' own apps use (DwmSetWindowAttribute). Windows 10 gets a dark title bar; Windows 11 the
 * exact colours. Anything older, or any failure, leaves the normal title bar.
 */
object TitleBar {

    @Suppress("FunctionName")
    private interface Dwm : Library {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: IntByReference, size: Int): Int
    }

    private const val USE_DARK_MODE = 20
    private const val BORDER_COLOR = 34
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36

    fun paint(window: Window) {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        runCatching {
            val dwm = Native.load("dwmapi", Dwm::class.java)
            val hwnd = Native.getComponentPointer(window) ?: return
            fun set(attribute: Int, value: Int) = dwm.DwmSetWindowAttribute(hwnd, attribute, IntByReference(value), 4)
            set(USE_DARK_MODE, 1)
            set(CAPTION_COLOR, colorRef(Px.Night))
            set(TEXT_COLOR, colorRef(Color.White))
            set(BORDER_COLOR, colorRef(Px.Line))
        }
    }

    /** Windows wants 0x00BBGGRR. */
    private fun colorRef(color: Color): Int {
        val argb = color.toArgb()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (b shl 16) or (g shl 8) or r
    }
}
