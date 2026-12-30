package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/**
 * The colour of the paper all over a page, in the light it lies in: red, green and blue in turn for each cell of a coarse
 * grid. Where something hides the paper, it goes smoothly from one side to the other.
 */
internal class PaperField private constructor(val cols: Int, val rows: Int, private val colour: FloatArray) {

    /** The colour of the paper at a place on the page, both from 0 to 1. */
    fun at(x: Float, y: Float, channel: Int): Float {
        val gx = (x * cols - 0.5f).coerceIn(0f, cols - 1f)
        val gy = (y * rows - 0.5f).coerceIn(0f, rows - 1f)
        val left = gx.toInt().coerceAtMost(cols - 2)
        val top = gy.toInt().coerceAtMost(rows - 2)
        val i = (top * cols + left) * 3 + channel
        val fx = gx - left
        val upper = colour[i] + (colour[i + 3] - colour[i]) * fx
        val lower = colour[i + cols * 3] + (colour[i + cols * 3 + 3] - colour[i + cols * 3]) * fx
        return upper + (lower - upper) * (gy - top)
    }

    companion object {
        /** So many pixels of the picture are one cell. */
        const val CELL = 10

        /** The paper of a [page], as it would be [without] what covers it. */
        fun of(page: Pixels, without: PageMask): PaperField {
            val cells = measured(page, without)
            return cells.filled()
        }

        /** The paper of a [page] that may have anything on it, or null if there is too little of it to tell. */
        fun of(page: Pixels): PaperField? {
            val cells = measured(page, null)
            return if (cells.keepPaper()) cells.filled() else null
        }

        /** Whether this is a colourful or a dark cover rather than paper. */
        fun isCover(field: PaperField): Boolean {
            val places = (0 until 25).map { i -> (0..2).map { field.at(0.1f + i % 5 * 0.2f, 0.1f + i / 5 * 0.2f, it) } }
            return places.count { it.min() < it.max() * 0.62f || it.max() < 90f } > places.size / 2
        }

        /** The colour of the paper of a [page] in the light it lies in, also where pictures and coloured areas are, or null if there is too little of it to tell. */
        fun lightOn(page: Pixels, without: PageMask): PaperField? {
            val cells = measured(page, without)
            return if (cells.keepPaper()) cells.oneHue().filled() else null
        }

        /** How many times as bright [one] is as [other] in each place, going by what is [without] things on it. Both show the same. */
        fun ratio(one: Pixels, other: Pixels, without: PageMask): PaperField {
            val gone = PageMask(without.w, without.h, BooleanArray(without.cells.size) { without.cells[it] || other.argb[it] == 0 })
            val first = measured(one, gone)
            val second = measured(other, gone)
            for (i in first.colour.indices) first.colour[i] /= second.colour[i].coerceAtLeast(8f)
            for (i in first.known.indices) first.known[i] = first.known[i] && second.known[i]
            return first.steady().filled(otherwise = 1f)
        }

        private fun measured(page: Pixels, without: PageMask?): Cells {
            val cols = max(2, page.w / CELL)
            val rows = max(2, page.h / CELL)
            val cells = Cells(cols, rows, FloatArray(cols * rows * 3), BooleanArray(cols * rows))
            val lights = IntArray((page.w / cols + 2) * (page.h / rows + 2))
            val places = IntArray(lights.size)
            for (row in 0 until rows) for (col in 0 until cols) {
                var n = 0
                var all = 0
                for (y in row * page.h / rows until (row + 1) * page.h / rows) for (x in col * page.w / cols until (col + 1) * page.w / cols) {
                    all++
                    val i = y * page.w + x
                    if (without != null && without.cells[i]) continue
                    places[n] = i
                    lights[n++] = luminance(page.argb[i])
                }
                if (n < all * 0.3f || n == 0) continue
                // The paper between the letters, but not the brightest specks.
                val sorted = lights.copyOf(n).also { it.sort() }
                val (from, to) = sorted[n * 6 / 10] to sorted[n * 95 / 100]
                var count = 0
                val sum = IntArray(3)
                for (k in 0 until n) if (lights[k] in from..to) {
                    val c = page.argb[places[k]]
                    sum[0] += (c shr 16) and 255
                    sum[1] += (c shr 8) and 255
                    sum[2] += c and 255
                    count++
                }
                val at = row * cols + col
                for (k in 0..2) cells.colour[at * 3 + k] = sum[k] / count.toFloat()
                cells.known[at] = true
            }
            return cells
        }
    }

    private class Cells(val cols: Int, val rows: Int, val colour: FloatArray, val known: BooleanArray) {

        private fun alike(a: Int, b: Int): Boolean = (0..2).all { k ->
            val (x, y) = colour[a * 3 + k] to colour[b * 3 + k]
            abs(x - y) < max(x, y) * 0.07f + 2
        }

        /**
         * Keeps only the part that is the paper: the largest one without a sudden change, but a printed picture may be
         * larger, so a lighter one counts for more. False if there is too little of it.
         */
        fun keepPaper(): Boolean {
            val part = IntArray(known.size) { -1 }
            val sizes = ArrayList<Int>()
            val lights = ArrayList<Float>()
            val queue = IntArray(known.size)
            for (start in known.indices) {
                if (!known[start] || part[start] >= 0) continue
                var (head, tail) = 0 to 0
                queue[tail++] = start
                part[start] = sizes.size
                while (head < tail) {
                    val i = queue[head++]
                    val (x, y) = i % cols to i / cols
                    for ((nx, ny) in arrayOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                        if (nx !in 0 until cols || ny !in 0 until rows) continue
                        val next = ny * cols + nx
                        if (!known[next] || part[next] >= 0 || !alike(i, next)) continue
                        part[next] = sizes.size
                        queue[tail++] = next
                    }
                }
                sizes += tail
                var light = 0f
                for (k in 0 until tail) for (c in 0..2) light += colour[queue[k] * 3 + c]
                lights += light / (tail * 3)
            }
            val paper = sizes.indices.maxByOrNull { sizes[it] * lights[it] * lights[it] } ?: return false
            for (i in known.indices) if (part[i] != paper) known[i] = false
            return sizes[paper] > known.size * 0.15f
        }

        /** Leaves out pale coloured areas: light makes paper brighter or darker, but hardly changes its hue. */
        fun oneHue(): Cells {
            fun hue(i: Int, k: Int) = colour[i * 3 + k] / max(1f, colour[i * 3 + 1])
            for (k in intArrayOf(0, 2)) {
                val all = known.indices.filter { known[it] }.map { hue(it, k) }.sorted()
                val usual = all[all.size / 2]
                for (i in known.indices) if (known[i] && abs(hue(i, k) - usual) > usual * 0.05f) known[i] = false
            }
            return this
        }

        /** Every value as it mostly is around there: beside a dark bar, one photo may show a little more of it than the other. */
        fun steady(): Cells {
            val calm = colour.copyOf()
            val near = FloatArray(49)
            for (row in 0 until rows) for (col in 0 until cols) if (known[row * cols + col]) for (k in 0..2) {
                var n = 0
                for (y in max(0, row - 3)..min(rows - 1, row + 3)) for (x in max(0, col - 3)..min(cols - 1, col + 3)) {
                    if (known[y * cols + x]) near[n++] = colour[(y * cols + x) * 3 + k]
                }
                near.sort(0, n)
                calm[(row * cols + col) * 3 + k] = near[n / 2]
            }
            return Cells(cols, rows, calm, known)
        }

        /** What isn't known becomes a smooth way between what is around it. */
        fun filled(otherwise: Float = 235f): PaperField {
            if (known.none { it }) {
                colour.fill(otherwise)
                return PaperField(cols, rows, colour)
            }
            // From the nearest known cells first; then it only has to become smooth.
            val settled = known.copyOf()
            while (settled.any { !it }) {
                val before = settled.copyOf()
                for (i in before.indices) if (!before[i]) {
                    val around = around(i).filter { before[it] }
                    if (around.isEmpty()) continue
                    for (k in 0..2) colour[i * 3 + k] = around.map { colour[it * 3 + k] }.average().toFloat()
                    settled[i] = true
                }
            }
            val open = known.indices.filter { !known[it] }
            val beside = open.map { i -> around(i).toIntArray() }
            repeat(if (open.isEmpty()) 0 else 400) {
                for ((n, i) in open.withIndex()) for (k in 0..2) {
                    var sum = 0f
                    for (j in beside[n]) sum += colour[j * 3 + k]
                    val better = sum / beside[n].size
                    colour[i * 3 + k] += (better - colour[i * 3 + k]) * 1.7f
                }
            }
            for (i in colour.indices) colour[i] = min(255f, max(0f, colour[i]))
            return PaperField(cols, rows, colour)
        }

        private fun around(i: Int): List<Int> {
            val (x, y) = i % cols to i / cols
            return listOfNotNull(
                (i - 1).takeIf { x > 0 }, (i + 1).takeIf { x < cols - 1 },
                (i - cols).takeIf { y > 0 }, (i + cols).takeIf { y < rows - 1 },
            )
        }
    }
}
