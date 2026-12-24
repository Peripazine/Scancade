package com.scancade.scanner.imaging

import java.util.stream.IntStream
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// This file is the same in both apps.

/** A poster with columns of made-up letters and a few coloured boxes, and photos of parts of it. */
internal class MadeUpSheet(val w: Int = 1800, val h: Int = 2400, seed: Int = 1, density: Double = 1.0) {

    val pixels = Pixels(w, h, IntArray(w * h) { 0xFFFAF8F2.toInt() })

    init {
        val random = Random(seed)
        fun box(x: Int, y: Int, wide: Int, high: Int, colour: Int) {
            for (py in y until y + high) for (px in x until x + wide) if (px in 0 until w && py in 0 until h) pixels.argb[py * w + px] = colour
        }
        // 26 letters of 5 x 7 dots.
        val letters = List(26) { List(35) { random.nextInt(100) < 45 } }
        for (row in 0 until (h - 120) / 46) for (column in 0 until 3) {
            if (random.nextDouble() > density) continue
            var x = 60 + column * (w - 60) / 3
            val y = 60 + row * 46
            val end = x + (w - 60) / 3 - 90
            if (row % 11 == 5) {
                box(x, y, 120 + random.nextInt(200), 34, 0xFF000000.toInt() or random.nextInt(0xFFFFFF))
                continue
            }
            while (x < end) {
                repeat(2 + random.nextInt(7)) {
                    if (x < end) letters.random(random).forEachIndexed { i, isInk -> if (isInk) box(x + i % 5 * 4, y + i / 5 * 4, 4, 4, 0xFF303030.toInt()) }
                    x += 24
                }
                x += 18
            }
        }
    }

    /** A photo with the place ([x], [y]) of the sheet, as shares of its size, in its middle. It shows [wide] of the sheet's width. */
    inner class Shot(
        val x: Double, val y: Double, val wide: Double = 0.62,
        lean: Double = 0.0, private val slant: Double = 0.0, private val light: Double = 1.0,
        val w: Int = 900, val h: Int = 1200,
    ) {
        private val sheet get() = this@MadeUpSheet
        private val tall = h / w.toDouble()
        private val angle = Math.toRadians(lean)

        /** The place on the sheet, in its pixels, that is seen at (u, v), as shares of the photo's width. */
        fun truth(u: Double, v: Double): Pair<Double, Double> {
            val (a, b) = u - 0.5 to v - tall / 2
            val far = 1 + slant * a + slant / 2 * b
            val (p, q) = (a * cos(angle) - b * sin(angle)) / far to (a * sin(angle) + b * cos(angle)) / far
            return (x + p * wide) * sheet.w to y * sheet.h + q * wide * sheet.w
        }

        fun take(seed: Int = 1): Pixels {
            val out = Pixels(w, h)
            IntStream.range(0, h).parallel().forEach { py ->
                val grain = Random(seed * 10_000 + py)
                for (px in 0 until w) {
                    val (sx, sy) = truth((px + 0.5) / w, (py + 0.5) / w)
                    // Around the sheet is a dark table.
                    val shade = light * (1 - 0.15 * px / w)
                    var colour = 0xFF shl 24
                    val (ix, iy) = (sx - 0.5).toInt() to (sy - 0.5).toInt()
                    val inside = sx > 1 && sy > 1 && sx < sheet.w - 2 && sy < sheet.h - 2
                    val (fx, fy) = sx - 0.5 - ix to sy - 0.5 - iy
                    val noise = grain.nextDouble(-6.0, 6.0)
                    for (shift in intArrayOf(16, 8, 0)) {
                        fun at(i: Int) = pixels.argb[i] shr shift and 0xFF
                        val i = iy * sheet.w + ix
                        val value = if (!inside) 60.0 + 10 * sin(sx / 90) else {
                            (at(i) * (1 - fx) + at(i + 1) * fx) * (1 - fy) + (at(i + sheet.w) * (1 - fx) + at(i + sheet.w + 1) * fx) * fy
                        }
                        colour = colour or ((value * shade * 0.9 + noise).roundToInt().coerceIn(0, 255) shl shift)
                    }
                    out.argb[py * w + px] = colour
                }
            }
            return out
        }
    }

    /** Four photos, two beside each other in two rows, that share about a third. */
    fun four() = listOf(
        Shot(0.29, 0.28, lean = 1.5, slant = 0.04),
        Shot(0.71, 0.29, lean = -1.0, slant = -0.05, light = 0.85),
        Shot(0.28, 0.72, 0.6, lean = 0.5, slant = 0.03, light = 0.95),
        Shot(0.72, 0.71, 0.64, lean = -2.0, slant = 0.05, light = 0.8),
    )

    companion object {
        /** How far apart the same place of the sheet is painted for two photos of it, in pixels of the sheet: half of all places, and the most. */
        fun apart(layout: SheetLayout, shots: List<Shot>): Pair<Double, Double> {
            val far = ArrayList<Double>()
            val at = DoubleArray(2)
            for (first in layout.placed) for (second in layout.placed) if (first.index < second.index) for (i in 1..19) for (j in 1..19) {
                val (u, v) = i / 20.0 to j / 20.0 * first.tall
                first.onSheet(u, v) { x, y -> second.inPhoto(x, y, at) }
                if (at[0] !in 0.02..0.98 || at[1] !in 0.02..second.tall - 0.02) continue
                val (x, y) = shots[first.index].truth(u, v)
                val sheet = shots[first.index].let { x > 0 && y > 0 }
                val (p, q) = shots[second.index].truth(at[0], at[1])
                if (sheet) far += hypot(x - p, y - q)
            }
            far.sort()
            return far[far.size / 2] to far.last()
        }
    }
}
