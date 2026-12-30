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

    /** The same robot with another eye or another light on his head. The eye is six rows of eight, from its rim to its rim: a heart in it when he is glad. */
    private fun robot(eye: String? = null, light: Char = 'y'): Sprite {
        val rows = Robot.rows.toMutableList()
        rows[0] = rows[0].replace('y', light)
        eye?.trimIndent()?.lines()?.forEachIndexed { i, row -> rows[5 + i] = rows[5 + i].replaceRange(4, 12, row) }
        return Sprite(rows.joinToString("\n"), palette)
    }

    val RobotBlinking by lazy {
        robot(
            """
            bkbbbbkb
            kbbbbbbk
            kbbbbbbk
            kkkkkkkk
            kbbbbbbk
            bkbbbbkb
            """,
        )
    }
    val RobotHappy by lazy {
        robot(
            """
            bkccwwkb
            kcrccrck
            kcrrrrck
            kccrrcck
            kcccccck
            bkcccckb
            """,
        )
    }
    val RobotLeft by lazy {
        robot(
            """
            bkccwwkb
            kccccwwk
            kkkcccck
            kkkcccck
            kcccccck
            bkcccckb
            """,
        )
    }
    val RobotRight by lazy {
        robot(
            """
            bkccwwkb
            kccccwwk
            kcccckkk
            kcccckkk
            kcccccck
            bkcccckb
            """,
        )
    }
    val RobotLit by lazy { robot(light = 'w') }

    val Heart by lazy {
        Sprite(
            """
            .rr.rr.
            rwrrrrr
            rrrrrrr
            .rrrrr.
            ..rrr..
            ...r...
            """,
            palette,
        )
    }
    val Spark by lazy {
        Sprite(
            """
            ...y...
            ...y...
            ..ywy..
            yywwwyy
            ..ywy..
            ...y...
            ...y...
            """,
            palette,
        )
    }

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

    /** Where [scenery] puts the page and the robot, so that the scan line can be drawn over it and he can move. */
    class Scenery(val pixels: IntArray, val width: Int, val height: Int, val pageX: Int, val pageY: Int, val robotX: Int, val robotY: Int) {
        val image: ImageBitmap by lazy { pixelsToImage(pixels, width, height) }
    }

    /** Where the robot stands in a scene of this size. */
    fun robotSpot(width: Int, height: Int): Pair<Int, Int> = width - Robot.width - 4 to height - GROUND + 2 - Robot.height

    /**
     * The colors of the scene at one time of the day. The sky goes from its far corners to its glow, the mountains have their
     * own color and that of their edge. Places are shares of the picture. The sky is dark enough for white words on its left.
     */
    private class Light(
        val sky: IntArray, val far: IntArray, val near: IntArray, val grass: IntArray,
        /** Stars are where the glow is weaker than this. */
        val stars: Float = 0f,
        val glowX: Float = 0.74f, val glowY: Float = 0.72f,
        /** From its edge to its middle. */
        val sun: IntArray? = null, val sunX: Float = 0f, val sunY: Float = 0f, val sunSize: Float = 0f,
        val cloud: Sprite? = null,
    )

    private fun light(time: DayTime) = when (time) {
        DayTime.MORNING -> Light(
            sky = colors(0xFF23477A, 0xFF35598F, 0xFF5A6CA3, 0xFF9179AC, 0xFFCC8AA4, 0xFFF3A78E, 0xFFFFD28C),
            far = colors(0xFF3A5884, 0xFF9A93BC), near = colors(0xFF223D61, 0xFF39597F), grass = colors(0xFF4DBD8B, 0xFF2B8A6E, 0xFF1A5554, 0xFF164A4B),
            glowX = 0.64f, glowY = 0.62f, sun = colors(0xFFFFC873, 0xFFFFF0B8), sunX = 0.64f, sunY = 0.47f, sunSize = 6f,
            cloud = cloud(Color(0xFFFFDCCB), Color(0xFFE3A3AC)),
        )
        DayTime.DAY -> Light(
            sky = colors(0xFF1F5C9E, 0xFF2769AE, 0xFF3079BF, 0xFF3F8BCF, 0xFF5AA2DF, 0xFF82BFEC, 0xFFB5DEF7),
            far = colors(0xFF2C6E8F, 0xFF62A9C3), near = colors(0xFF1D5066, 0xFF2F7384), grass = colors(0xFF6BD66F, 0xFF3FA858, 0xFF2A7E4C, 0xFF246F45),
            sun = colors(0xFFFFD60A, 0xFFFFF3A6), sunX = 0.88f, sunY = 0.19f, sunSize = 5f,
            cloud = cloud(Color.White, Color(0xFFBBD9F0)),
        )
        DayTime.EVENING -> Light(
            sky = colors(0xFF2A2350, 0xFF45295F, 0xFF6E3169, 0xFFA23F68, 0xFFD65A5A, 0xFFF58A4E, 0xFFFFC65C),
            far = colors(0xFF4A2F5E, 0xFFB05A6E), near = colors(0xFF281D42, 0xFF4A2F5E), grass = colors(0xFF3E8F7A, 0xFF2A6960, 0xFF1B3D48, 0xFF17333F),
            stars = 0.12f, glowX = 0.64f, glowY = 0.66f, sun = colors(0xFFFF9A4A, 0xFFFFE07A), sunX = 0.64f, sunY = 0.52f, sunSize = 8f,
        )
        DayTime.NIGHT -> Light(
            sky = skyRamp, far = colors(0xFF124066, 0xFF3F86AE), near = colors(0xFF0B2744, 0xFF14405F), grass = colors(0xFF1FA38C, 0xFF13705F, 0xFF0C2F3B, 0xFF0A2431),
            stars = 0.5f,
        )
    }

    private fun cloud(top: Color, bottom: Color) = Sprite(
        """
        .....www......
        ...wwwwwww....
        .wwwwwwwwwwww.
        wwwwwwwwwwwwww
        .ssssssssssss.
        """,
        mapOf('w' to top, 's' to bottom),
    )

    /**
     * The banner scene: a glowing sky, mountains, and the robot about to scan a page. He can be left out, to draw him on
     * his own. Everything but the main screen shows it at night.
     */
    fun scenery(width: Int, height: Int, withRobot: Boolean = true, time: DayTime = DayTime.NIGHT): Scenery {
        val light = light(time)
        val ground = height - GROUND
        val glowX = width * light.glowX
        val glowY = height * light.glowY
        val (sunX, sunY) = (width * light.sunX).toInt() to (height * light.sunY).toInt()
        val far = light.far
        val near = light.near
        val grass = light.grass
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
                light.sun != null && hypot(x - sunX + 0.5f, y - sunY + 0.5f) < light.sunSize ->
                    light.sun[if (hypot(x - sunX + 0.5f, y - sunY + 0.5f) < light.sunSize - 1.6f) 1 else 0]
                glow < light.stars && noise(x, y) > 988 -> star[noise(y, x) % 2]
                else -> dithered(glow * 0.95f, x, y, light.sky)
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

        val (robotX, robotY) = robotSpot(width, height)
        val pageX = robotX - Page.width - 4
        val pageY = ground + 2 - Page.height
        light.cloud?.let {
            stamp(it, (width * 0.50f).toInt(), 3)
            stamp(it, (width * 0.68f).toInt(), 13)
        }
        stamp(Page, pageX, pageY)
        if (withRobot) stamp(Robot, robotX, robotY)
        return Scenery(pixels, width, height, pageX, pageY, robotX, robotY)
    }

    /** How many rows of grass there are. */
    private const val GROUND = 8
}
