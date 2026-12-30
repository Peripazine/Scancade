package com.scancade.scanner.imaging

import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/** Which parts of a page are meant: a grid of [w] x [h] cells over it, from its upper left corner. */
class PageMask(val w: Int, val h: Int, val cells: BooleanArray = BooleanArray(w * h)) {

    val isEmpty get() = cells.none { it }

    /** The part of the page that is meant. */
    val share get() = cells.count { it } / cells.size.toFloat()

    operator fun get(x: Int, y: Int) = x in 0 until w && y in 0 until h && cells[y * w + x]

    /** How much a place belongs to it, from 0 to 1; places on the page go from 0 to 1 as well. A half is its outline. */
    fun at(x: Float, y: Float): Float {
        val gx = (x * w - 0.5f).coerceIn(0f, w - 1f)
        val gy = (y * h - 0.5f).coerceIn(0f, h - 1f)
        // It may be only one cell wide or high.
        val left = gx.toInt().coerceIn(0, max(0, w - 2))
        val top = gy.toInt().coerceIn(0, max(0, h - 2))
        val (right, below) = (if (w > 1) 1 else 0) to (if (h > 1) w else 0)
        val i = top * w + left
        val (a, b) = (if (cells[i]) 1f else 0f) to (if (cells[i + right]) 1f else 0f)
        val (c, d) = (if (cells[i + below]) 1f else 0f) to (if (cells[i + below + right]) 1f else 0f)
        val fx = gx - left
        val fy = gy - top
        return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy
    }

    operator fun plus(other: PageMask) = PageMask(w, h, BooleanArray(cells.size) { cells[it] || other.cells[it] })

    operator fun minus(other: PageMask) = PageMask(w, h, BooleanArray(cells.size) { cells[it] && !other.cells[it] })

    /** With a round stroke from one place to another, [radius] cells to each side; or without it, if it is to [erase]. */
    fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, erase: Boolean = false): PageMask {
        val drawn = cells.copyOf()
        val (dx, dy) = x1 - x0 to y1 - y0
        val long = dx * dx + dy * dy
        for (y in max(0, (min(y0, y1) - radius).toInt())..min(h - 1, (max(y0, y1) + radius).toInt() + 1)) {
            for (x in max(0, (min(x0, x1) - radius).toInt())..min(w - 1, (max(x0, x1) + radius).toInt() + 1)) {
                val way = if (long == 0f) 0f else (((x + 0.5f - x0) * dx + (y + 0.5f - y0) * dy) / long).coerceIn(0f, 1f)
                val (ax, ay) = x + 0.5f - x0 - dx * way to y + 0.5f - y0 - dy * way
                if (ax * ax + ay * ay <= radius * radius) drawn[y * w + x] = !erase
            }
        }
        return PageMask(w, h, drawn)
    }

    /** As much larger on every side. */
    fun grown(by: Int): PageMask {
        val across = BooleanArray(cells.size)
        val both = BooleanArray(cells.size)
        fun spread(from: BooleanArray, to: BooleanArray, lines: Int, length: Int, start: (Int) -> Int, step: Int) {
            for (line in 0 until lines) {
                var last = Int.MIN_VALUE / 2
                for (i in 0 until length + by) {
                    if (i < length && from[start(line) + i * step]) last = i
                    if (i - by >= 0 && i - last <= 2 * by) to[start(line) + (i - by) * step] = true
                }
            }
        }
        spread(cells, across, h, w, { it * w }, 1)
        spread(across, both, w, h, { it }, w)
        return PageMask(w, h, both)
    }

    /** As much smaller on every side, but not at the edge of the page. */
    fun shrunk(by: Int): PageMask {
        val rest = PageMask(w, h, BooleanArray(cells.size) { !cells[it] }).grown(by)
        return PageMask(w, h, BooleanArray(cells.size) { !rest.cells[it] })
    }

    /** Its size, and then how many cells in turn are not meant and are meant. */
    fun asText(): String = buildString {
        append(w).append(' ').append(h)
        var meant = false
        var count = 0
        for (cell in cells) {
            if (cell != meant) {
                append(' ').append(count)
                count = 0
                meant = cell
            }
            count++
        }
    }

    companion object {
        fun parse(text: String?): PageMask? {
            val numbers = text?.split(' ')?.map { it.toIntOrNull() ?: return null } ?: return null
            if (numbers.size < 2 || numbers[0] !in 2..4000 || numbers[1] !in 2..4000) return null
            val mask = PageMask(numbers[0], numbers[1])
            var at = 0
            for (i in 2 until numbers.size) {
                val end = at + numbers[i]
                if (numbers[i] < 0 || end > mask.cells.size) return null
                if (i % 2 == 1) mask.cells.fill(true, at, end)
                at = end
            }
            // Those at the end are left out, whatever they are.
            if (numbers.size % 2 == 1) mask.cells.fill(true, at, mask.cells.size)
            return mask
        }
    }
}
