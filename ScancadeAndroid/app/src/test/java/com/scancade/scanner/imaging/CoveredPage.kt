package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// This file is the same in both apps.

/** A made-up page of text on a table, with a pen on it that lies at ([x], [y]), as shares of the page. Null for no pen. */
internal class CoveredPage(private val x: Double?, private val y: Double = 0.5, seed: Int = 3) {

    private val sheet = MadeUpSheet(1240, 1754, seed)

    /** The text, without the pen. */
    val clean = Pixels(sheet.w, sheet.h, sheet.pixels.argb.copyOf())

    init {
        val argb = sheet.pixels.argb
        for (i in argb.indices) {
            val far = farFromPen((i % sheet.w + 0.5) / sheet.w, (i / sheet.w + 0.5) / sheet.h)
            if (far <= 0) argb[i] = 0xFF1C3C9C.toInt()
            // Its shadow gets softer further away.
            else if (far < 26) argb[i] = darker(argb[i], 1 - 0.35 * (1 - far / 26))
        }
    }

    /** How many pixels of the page a place is away from the pen. */
    fun farFromPen(u: Double, v: Double): Double {
        if (x == null) return 1e6
        val (dx, dy) = (u - x) * sheet.w to (v - y) * sheet.h
        val (along, across) = dx * cos(LEAN) + dy * sin(LEAN) to -dx * sin(LEAN) + dy * cos(LEAN)
        return hypot(max(0.0, abs(along) - 330), across) - 28
    }

    private fun darker(c: Int, k: Double) = 0xFF shl 24 or
        (((c shr 16 and 255) * k).toInt() shl 16) or (((c shr 8 and 255) * k).toInt() shl 8) or ((c and 255) * k).toInt()

    /** The page as if it had been cut out of a photo. */
    fun page(): Pixels = Pixels(sheet.w, sheet.h, sheet.pixels.argb.copyOf())

    /** A photo of the whole page on a dark table. */
    fun photo(lean: Double = 0.0, slant: Double = 0.0, light: Double = 1.0, seed: Int = 1): Pixels =
        sheet.Shot(0.5, 0.5, wide = 1.3, lean = lean, slant = slant, light = light, w = 1500, h = 2000).take(seed)

    private companion object {
        const val LEAN = 0.7
    }
}

/** How far apart two colours are in the channel in which they differ most. */
internal fun mostApart(a: Int, b: Int): Int = maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)), abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255)))

/** How much two pictures of the same size differ in brightness on average, where [where] says to look. */
internal fun difference(a: Pixels, b: Pixels, where: (Double, Double) -> Boolean): Double {
    var sum = 0.0
    var n = 0
    for (y in 0 until min(a.h, b.h) step 2) for (x in 0 until min(a.w, b.w) step 2) {
        if (!where((x + 0.5) / a.w, (y + 0.5) / a.h)) continue
        sum += abs(luminance(a.argb[y * a.w + x]) - luminance(b.argb[y * b.w + x]))
        n++
    }
    return sum / max(1, n)
}
