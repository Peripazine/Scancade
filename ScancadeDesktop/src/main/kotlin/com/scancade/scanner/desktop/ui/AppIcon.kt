package com.scancade.scanner.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.scancade.scanner.ui.pixel.PixelArt
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelsToImage

/**
 * The window and taskbar icon: the robot in a yellow-edged panel, like the logo on the main screen.
 * [framed] is a 24x24 grid; small icons use the bare 16x16 robot so it stays sharp.
 */
object AppIcon {
    const val GRID = 24

    fun framed(): IntArray {
        val yellow = Px.Yellow.toArgb()
        val panel = Px.Panel.toArgb()
        val px = IntArray(GRID * GRID)
        for (y in 0 until GRID) for (x in 0 until GRID) {
            val edge = minOf(x, y, GRID - 1 - x, GRID - 1 - y)
            // Stepped corners, as PixelCorners draws them.
            val cx = minOf(x, GRID - 1 - x)
            val cy = minOf(y, GRID - 1 - y)
            val cut = (cx == 0 && cy < 2) || (cy == 0 && cx < 2)
            px[y * GRID + x] = when {
                cut -> 0
                edge < 2 || (cx == 1 && cy == 2) || (cy == 1 && cx == 2) || (cx == 2 && cy == 2) -> yellow
                else -> panel
            }
        }
        stampRobot(px, GRID, 4, 4)
        return px
    }

    fun robot(): IntArray = PixelArt.Robot.argb.copyOf()

    fun scale(pixels: IntArray, size: Int, factor: Int): IntArray {
        val out = size * factor
        return IntArray(out * out) { i -> pixels[(i / out / factor) * size + (i % out) / factor] }
    }

    /** For the window: 96 x 96. */
    fun image(): ImageBitmap = pixelsToImage(scale(framed(), GRID, 4), GRID * 4, GRID * 4)

    private fun stampRobot(px: IntArray, size: Int, left: Int, top: Int) {
        val r = PixelArt.Robot
        for (y in 0 until r.height) for (x in 0 until r.width) {
            val c = r.argb[y * r.width + x]
            if (c != 0) px[(top + y) * size + left + x] = c
        }
    }
}
