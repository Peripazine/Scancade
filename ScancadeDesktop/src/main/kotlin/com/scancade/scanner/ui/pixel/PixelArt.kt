package com.scancade.scanner.ui.pixel

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.hypot

/** The larger artwork: the scanner robot, the page it reads, and the scenery behind them. */
object PixelArt {

    private val palette = mapOf(
        'k' to Color(0xFF06111F),
        'b' to Color(0xFF2E7BC4),
        'h' to Color(0xFF6DB5F2),
        'c' to Px.Cyan,
        'w' to Color.White,
        'y' to Px.Yellow,
        'n' to Color(0xFF1B4C80),
        'g' to Color(0xFF8FB3D9),
        'r' to Px.Coral,
        'p' to Color(0xFFF3F7FF),
        's' to Color(0xFFC3D3E6),
        'd' to Color(0xFF4A6C92),
    )

    /** Scancade's mascot: a little robot with a camera lens for a face. */
    val Robot = Sprite(
        """
        .......yy.......
        .......kk.......
        ..kkkkkkkkkkkk..
        .khhhhhhhhhhhhk.
        .kbwbbkkkkbbybk.
        .kbbbkccwwkbbbk.
        .kbbkccccwwkbbk.
        kkbbkcckkcckbbkk
        kgkbkcckkcckbkgk
        kgkbkcccccckbkgk
        .kkbbkcccckbbkk.
        ..kbbbkkkkbbbk..
        ..knnrnnnnynnk..
        ...kkkkkkkkkk...
        ....kyk..kyk....
        ....kkk..kkk....
        """,
        palette,
    )

    /** The page being scanned. */
    val Page = Sprite(
        """
        kkkkkkkkkkkkk...
        kppppppppppkkk..
        kppppppppppkskk.
        kpddddddpppkkkkk
        kpppppppppppppsk
        kpppppppppppppsk
        kpddddddddddppsk
        kpppppppppppppsk
        kpddddddddppppsk
        kpppppppppppppsk
        kpddddddddddppsk
        kpppppppppppppsk
        kpdddddpppppppsk
        kpppppppppppppsk
        kppppppppyyyypsk
        kppppppppyyyypsk
        kpppppppppppppsk
        kkkkkkkkkkkkkkkk
        """,
        palette,
    )

    private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    /** Picks from [colors] by [level] (0..1), mixing neighbours with a checkered pattern like old consoles did. */
    private fun dithered(level: Float, x: Int, y: Int, colors: IntArray): Int {
        val v = level.coerceIn(0f, 1f) * (colors.size - 1)
        val i = v.toInt()
        val threshold = (bayer[(y and 3) * 4 + (x and 3)] + 0.5f) / 16f
        return if (v - i > threshold) colors[i + 1] else colors[i]
    }

    /** Repeatable "random" number in 0..999 for a position. */
    private fun noise(x: Int, y: Int): Int {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0x7FFFFFFF) % 1000
    }

    /** A zigzag between 0 and 1. */
    private fun ridge(x: Int, period: Int): Float = 1f - abs(x % period - period / 2f) / (period / 2f)

    private fun colors(vararg argb: Long) = IntArray(argb.size) { Color(argb[it]).toArgb() }

    private val nightRamp = colors(0xFF091A32, 0xFF0A1F3B, 0xFF0B2546, 0xFF0D2C53, 0xFF0F3562, 0xFF114072)
    private val skyRamp = colors(0xFF0A1F3D, 0xFF0D2E54, 0xFF10426F, 0xFF155E8D, 0xFF1C82AC, 0xFF2BAAC9, 0xFF6FDCE6)

    /** Quiet background for the whole app: lighter at the top, with a few stars. */
    fun backdrop(width: Int, height: Int): ImageBitmap {
        val stars = colors(0xFF2A5C8E, 0xFF3F7DB4)
        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val depth = y.toFloat() / height
            if (depth < 0.5f && noise(x, y) > 996) stars[noise(y, x) % 2]
            else dithered((1f - depth) * (1f - depth), x, y, nightRamp)
        }
        return pixelsToImage(pixels, width, height)
    }

    /** Where [scenery] puts the page, so the scan line can be drawn over it. */
    class Scenery(val pixels: IntArray, val width: Int, val height: Int, val pageX: Int, val pageY: Int) {
        val image: ImageBitmap by lazy { pixelsToImage(pixels, width, height) }
    }

    /** The banner scene: a glowing night sky, mountains, and the robot about to scan a page. */
    fun scenery(width: Int, height: Int): Scenery {
        val ground = height - 8
        val glowX = width * 0.74f
        val glowY = height * 0.72f
        val far = colors(0xFF124066, 0xFF3F86AE)
        val near = colors(0xFF0B2744, 0xFF14405F)
        val grass = colors(0xFF1FA38C, 0xFF13705F, 0xFF0C2F3B, 0xFF0A2431)
        val star = colors(0xFFFFFFFF, 0xFF8FE6FF)

        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val farTop = (height * 0.74f - ridge(x + 9, 46) * height * 0.30f - ridge(x, 19) * 4f).toInt()
            val nearTop = (height * 0.86f - ridge(x + 20, 34) * height * 0.14f - ridge(x + 5, 11) * 2f).toInt()
            val glow = (1f - hypot((x - glowX), (y - glowY) * 1.4f) / (width * 0.55f)).coerceAtLeast(0f)
            when {
                y >= ground -> when (y - ground) {
                    0 -> if (noise(x, 1) > 350) grass[0] else grass[1]
                    1 -> if (noise(x, 2) > 600) grass[1] else grass[2]
                    else -> if (noise(x, y) > 930) grass[1] else grass[if (y and 1 == 0) 2 else 3]
                }
                y >= nearTop -> if (y == nearTop) near[1] else near[0]
                y >= farTop -> if (y <= farTop + 1) far[1] else far[0]
                glow < 0.5f && noise(x, y) > 988 -> star[noise(y, x) % 2]
                else -> dithered(glow * 0.95f, x, y, skyRamp)
            }
        }

        fun stamp(sprite: Sprite, left: Int, top: Int) {
            for (sy in 0 until sprite.height) for (sx in 0 until sprite.width) {
                val x = left + sx
                val y = top + sy
                val c = sprite.argb[sy * sprite.width + sx]
                if (c != 0 && x in 0 until width && y in 0 until height) pixels[y * width + x] = c
            }
        }

        val robotX = width - Robot.width - 4
        val pageX = robotX - Page.width - 4
        val pageY = ground + 2 - Page.height
        stamp(Page, pageX, pageY)
        stamp(Robot, robotX, ground + 2 - Robot.height)
        return Scenery(pixels, width, height, pageX, pageY)
    }
}
