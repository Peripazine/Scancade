package com.scancade.scanner.imaging

import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/**
 * An open book on a table with made-up text, as a camera above it sees it: the pages rise steeply from the fold and are
 * larger where they are closer to the camera, so their lines of text are curved. [spread] is which pages are open.
 */
internal class MadeUpBook(private val seed: Long = 1, spread: Int = 0, private val table: Int = 0xFF6B4A2F.toInt()) {

    private val left = page(Random(seed * 1000 + spread * 2))
    private val right = page(Random(seed * 1000 + spread * 2 + 1))

    /** The words of a page, as places from 0 to 1 across and down. */
    private class Page(val words: BooleanArray) {
        fun isInk(u: Float, v: Float) = words[(v * ROWS).toInt().coerceIn(0, ROWS - 1) * COLUMNS + (u * COLUMNS).toInt().coerceIn(0, COLUMNS - 1)]
    }

    private fun page(r: Random): Page {
        val words = BooleanArray(ROWS * COLUMNS)
        var row = 30
        while (row < ROWS - 30) {
            var x = 24 + if (r.nextInt(5) == 0) 16 else 0
            val end = if (r.nextInt(5) == 0) 60 + r.nextInt(80) else COLUMNS - 24
            while (x < end - 6) {
                val long = min(end - x, 6 + r.nextInt(22))
                // Letters, not bars: every third column is empty.
                for (y in row until row + 6) for (i in x until x + long) if (i % 3 != 2) words[y * COLUMNS + i] = true
                x += long + 5
            }
            row += if (r.nextInt(7) == 0) 22 else 13
        }
        return Page(words)
    }

    /** How far out a place on the paper looks to be, for its real distance [s] from the fold, both from 0 to 1. */
    private val places = FloatArray(201).also { places ->
        for (i in 1..200) {
            val slope = steepness(i / 200f)
            places[i] = places[i - 1] + 1 / kotlin.math.sqrt(1 + slope * slope)
        }
        val all = places[200]
        for (i in places.indices) places[i] /= all
    }

    private fun steepness(s: Float) = 1.3f * exp(-s / 0.1f)

    /** How much larger the paper looks there than at the fold. */
    private fun nearness(s: Float) = 1 + 0.06f * (1 - exp(-s / 0.1f))

    /** Where a place on the left (0) or right page (1) is in the photo: [u] and [v] as one reads, from 0 to 1. */
    fun at(page: Int, u: Float, v: Float): Spot {
        val s = if (page == 0) 1 - u else u
        val at = s * 200
        val i = at.toInt().coerceAtMost(199)
        val out = places[i] + (places[i + 1] - places[i]) * (at - i)
        val x = FOLD + (if (page == 0) -out else out) * WIDE
        return Spot(x, 0.5f + (v - 0.5f) * HIGH * nearness(s))
    }

    val corners get() = Corners(at(0, 0f, 0f), at(1, 1f, 0f), at(1, 1f, 1f), at(0, 0f, 1f))

    /** A photo of it, [w] x [h] large, with the book [dx] and [dy] pixels further to the right and down. */
    fun photo(w: Int = 1600, h: Int = 1200, dx: Int = 0, dy: Int = 0, light: Float = 1f): Pixels {
        val photo = Pixels(w, h)
        val noise = Random(seed)
        // For each column: which page, how far from the fold, how much larger, how bright.
        val s = FloatArray(w) { column ->
            val out = abs((column - dx + 0.5f) / w - FOLD) / WIDE
            if (out >= 1) return@FloatArray -1f
            val i = places.indexOfFirst { it > out }.coerceAtLeast(1)
            (i - 1 + (out - places[i - 1]) / (places[i] - places[i - 1])) / 200f
        }
        for (y in 0 until h) for (x in 0 until w) {
            val from = s[x]
            val v = if (from < 0) -1f else ((y - dy + 0.5f) / h - 0.5f) / (HIGH * nearness(from)) + 0.5f
            val isLeft = (x - dx + 0.5f) / w < FOLD
            val colour = if (from < 0 || v < 0 || v >= 1) {
                val grain = 0.94f + 0.06f * (((x * 7 + y / 9 * 13) % 17) / 17f)
                shade(table, grain * light)
            } else {
                val ink = (if (isLeft) left else right).isInk(if (isLeft) 1 - from else from, v)
                val steep = steepness(from)
                shade(if (ink) 0xFF2A2A2E.toInt() else 0xFFF3EFE4.toInt(), light * (1 - 0.38f * exp(-from / 0.03f)) * (1 + (if (isLeft) 0.05f else -0.05f) * steep))
            }
            val shift = noise.nextInt(7) - 3
            photo.argb[y * w + x] = moved(colour, shift)
        }
        return photo
    }

    private fun shade(colour: Int, by: Float): Int {
        fun part(shift: Int) = (((colour shr shift) and 255) * by).toInt().coerceIn(0, 255) shl shift
        return (255 shl 24) or part(16) or part(8) or part(0)
    }

    private fun moved(colour: Int, by: Int): Int {
        fun part(shift: Int) = max(0, min(255, ((colour shr shift) and 255) + by)) shl shift
        return (255 shl 24) or part(16) or part(8) or part(0)
    }

    companion object {
        const val COLUMNS = 240
        const val ROWS = 340
        /** The fold, the width of a page and the height of the book, as shares of the photo. */
        const val FOLD = 0.51f
        const val WIDE = 0.4f
        const val HIGH = 0.78f
    }
}

/** The photo turned a quarter to the right. */
internal fun Pixels.turnedRight() = Pixels(h, w).also { turned ->
    for (y in 0 until h) for (x in 0 until w) turned.argb[x * h + h - 1 - y] = argb[y * w + x]
}
