package com.scancade.scanner.imaging

import kotlin.math.abs

/** The colour of the paper all over a page, in the light it was photographed in. */
internal class PaperColour private constructor(
    private val red: SmoothGrid,
    private val green: SmoothGrid,
    private val blue: SmoothGrid,
) {
    /** The same paper for another thread, which is on another row. */
    fun another() = PaperColour(red.another(), green.another(), blue.another())

    fun loadRow(y: Int) {
        red.loadRow(y)
        green.loadRow(y)
        blue.loadRow(y)
    }

    fun red(x: Int) = red.at(x)
    fun green(x: Int) = green.at(x)
    fun blue(x: Int) = blue.at(x)

    /** Average colour of the paper in each cell of a coarse grid, as red, green, blue in turn. */
    class Cells(val cols: Int, val rows: Int, val colour: FloatArray, val isPaper: BooleanArray, val tint: FloatArray) {
        fun level(i: Int) = maxOf(colour[i * 3], colour[i * 3 + 1], colour[i * 3 + 2])

        fun grid(channel: Int, w: Int, h: Int, value: (Float) -> Float) =
            SmoothGrid(cols, rows, FloatArray(cols * rows) { value(colour[it * 3 + channel]) }, w, h)

        /** Where a picture, a highlighter or a stamp covers the paper, the light is taken from around it. */
        fun fillGaps() {
            while (isPaper.any { !it }) {
                val before = isPaper.copyOf()
                for (cell in isPaper.indices) {
                    if (before[cell]) continue
                    val around = around(cell).filter { before[it] }
                    if (around.isEmpty()) continue
                    for (k in 0..2) colour[cell * 3 + k] = around.map { colour[it * 3 + k] }.average().toFloat()
                    isPaper[cell] = true
                }
            }
        }

        /**
         * Keeps only the cells that can be reached from the middle of the page without a sudden change
         * of brightness or colour. Light changes gradually over a page, but at once where a table begins.
         */
        fun keepConnected() {
            connected()?.copyInto(isPaper)
        }

        /**
         * Takes out parts that only look like paper in a shadow, such as the hair in a portrait. A real
         * shadow comes in from the side of the page.
         */
        fun dropPictures() {
            val seen = connected() ?: return
            for (start in isPaper.indices) {
                if (seen[start] || !isPaper[start]) continue
                val part = mutableListOf(start)
                seen[start] = true
                var next = 0
                while (next < part.size) {
                    for (cell in around(part[next++])) if (isPaper[cell] && !seen[cell]) {
                        seen[cell] = true
                        part += cell
                    }
                }
                val atSide = part.count { it % cols == 0 || it % cols == cols - 1 || it < cols || it >= cols * (rows - 1) }
                if (atSide < 3 && part.size < isPaper.size / 5) part.forEach { isPaper[it] = false }
            }
        }

        /** How much the colour of the paper differs from place to place. */
        fun tintSpread(): Float {
            val paper = isPaper.indices.filter { isPaper[it] }
            return (1..2).maxOf { k ->
                val tints = paper.map { colour[it * 3 + k] / colour[it * 3].coerceAtLeast(1f) }.sorted()
                tints[tints.size * 9 / 10] - tints[tints.size / 10]
            } / 2
        }

        private fun connected(): BooleanArray? {
            val middle = isPaper.indices.filter { isPaper[it] && it % cols in cols / 4..cols * 3 / 4 && it / cols in rows / 4..rows * 3 / 4 }
            if (middle.isEmpty()) return null
            val usual = middle.map(::level).sorted()[middle.size / 2]
            val reached = BooleanArray(isPaper.size)
            // What the paper looked like on the way here. It follows slowly, because a cell that is
            // half paper and half table would otherwise be a stepping stone to the table.
            val expected = colour.copyOf()
            fun expectedLevel(i: Int) = maxOf(expected[i * 3], expected[i * 3 + 1], expected[i * 3 + 2])
            fun tintDiffers(a: Int, b: Int, channel: Int, most: Float) =
                abs(colour[a * 3 + channel] / colour[a * 3].coerceAtLeast(1f) - expected[b * 3 + channel] / expected[b * 3].coerceAtLeast(1f)) > most
            val queue = ArrayDeque(middle.filter { level(it) in usual * 0.75f..usual * 1.35f })
            queue.forEach { reached[it] = true }
            while (queue.isNotEmpty()) {
                val from = queue.removeFirst()
                for (next in around(from)) {
                    if (reached[next] || !isPaper[next] || level(next) / expectedLevel(from) !in 0.76f..1.32f) continue
                    if (tintDiffers(next, from, 1, 0.05f) || tintDiffers(next, from, 2, 0.07f)) continue
                    for (k in 0..2) expected[next * 3 + k] = expected[from * 3 + k] * 0.65f + colour[next * 3 + k] * 0.35f
                    reached[next] = true
                    queue += next
                }
            }
            return reached
        }

        fun around(cell: Int): List<Int> = buildList {
            for (y in cell / cols - 1..cell / cols + 1) for (x in cell % cols - 1..cell % cols + 1) {
                if (y in 0 until rows && x in 0 until cols && y * cols + x != cell) add(y * cols + x)
            }
        }
    }

    companion object {
        private const val GRID = 32
        private const val LEVELS = 32

        /**
         * Null if the page isn't paper. [connectedOnly] leaves out a grey table around the page, [skip] single
         * pixels. Both look for the paper between coloured boxes too, however much of the page those fill.
         */
        fun measure(w: Int, h: Int, connectedOnly: Boolean = false, skip: ((Int, Int) -> Boolean)? = null, read: RowReader): PaperColour? {
            val cells = cells(w, h, skip, read, betweenBoxes = true) ?: return null
            if (connectedOnly) cells.keepConnected() else cells.dropPictures()
            if (cells.isPaper.none { it }) return null
            cells.fillGaps()
            fun grid(channel: Int) = cells.grid(channel, w, h) { it }
            return PaperColour(grid(0), grid(1), grid(2))
        }

        /** Finds the paper, or null if most of the page is something else: a book cover, a photo. */
        fun cells(w: Int, h: Int, skip: ((Int, Int) -> Boolean)?, read: RowReader, betweenBoxes: Boolean = false): Cells? {
            val cols = SmoothGrid.columnsFor(w, GRID)
            val rows = SmoothGrid.rowsFor(w, h, cols)
            val colour = brightestColour(w, h, cols, rows, skip, read)
            val level = FloatArray(cols * rows) { maxOf(colour[it * 3], colour[it * 3 + 1], colour[it * 3 + 2]) }
            val lit = level.indices.filter { level[it] >= 12f }
            if (lit.isEmpty()) return null

            fun green(i: Int) = colour[i * 3 + 1] / colour[i * 3].coerceAtLeast(1f)
            fun blue(i: Int) = colour[i * 3 + 2] / colour[i * 3].coerceAtLeast(1f)
            fun List<Float>.middle() = sorted()[size / 2]
            // Cells that were skipped altogether say nothing either way.
            val seen = if (skip == null) level.size else level.count { it > 0f }

            /** The page, if the paper has these proportions of green and blue to red and covers at least [share] of it. */
            fun paperLike(g: Float, b: Float, share: Float): Cells? {
                // White paper, in anything from lamp light to blue daylight.
                if (g !in 0.80f..1.20f || b !in 0.52f..1.35f) return null
                val sameColour = lit.filter { abs(green(it) - g) < 0.10f && abs(blue(it) - b) < 0.13f }
                if (sameColour.isEmpty()) return null
                val wellLit = sameColour.map { level[it] }.sorted()[(sameColour.size * 0.8f).toInt().coerceAtMost(sameColour.size - 1)]
                // Much darker than the rest is not paper in a shadow but ink, or the table.
                val paper = BooleanArray(level.size)
                for (i in sameColour) if (level[i] >= wellLit * 0.3f) paper[i] = true
                if (paper.count { it } < seen * share) return null
                val largest = maxOf(1f, g, b)
                return Cells(cols, rows, colour, paper, floatArrayOf(1f / largest, g / largest, b / largest))
            }

            // Most of a page is paper, so the middle value of the colour proportions is the paper's.
            val usual = paperLike(lit.map(::green).middle(), lit.map(::blue).middle(), 0.5f)
            if (!betweenBoxes) return usual
            // Unless large boxes are printed on it. Then the paper is the brightest of the colours on the page.
            fun light(i: Int) = 0.3f * colour[i * 3] + 0.59f * colour[i * 3 + 1] + 0.11f * colour[i * 3 + 2]
            val brightest = lit.sortedByDescending(::light).take((lit.size * 0.1f).toInt().coerceAtLeast(1))
            val between = paperLike(brightest.map(::green).middle(), brightest.map(::blue).middle(), 0.25f) ?: return usual
            if (usual == null) return between
            // Light of two colours looks much the same, but it changes gradually from the one to the other.
            var atBoxes = 0
            var brighter = 0
            for (i in lit) for (next in intArrayOf(i + 1, i + cols)) {
                if (next >= level.size || (next == i + 1 && next % cols == 0) || level[next] < 12f) continue
                val (box, paper) = if (between.isPaper[i]) next to i else i to next
                if (between.isPaper[box] || !between.isPaper[paper] || !usual.isPaper[box]) continue
                if (abs(green(box) - green(paper)) < 0.04f && abs(blue(box) - blue(paper)) < 0.08f) continue
                atBoxes++
                if (light(paper) > light(box) * 1.02f) brighter++
            }
            return if (atBoxes > cols && brighter > atBoxes * 0.8f) between else usual
        }

        /**
         * Average colour of the brightest part of each cell, as red, green, blue in turn: the paper
         * between the letters. The very brightest pixels are left out, they are specks of glare.
         */
        private fun brightestColour(w: Int, h: Int, cols: Int, rows: Int, skip: ((Int, Int) -> Boolean)?, read: RowReader): FloatArray {
            val count = IntArray(cols * rows * LEVELS)
            val sum = LongArray(count.size * 3)
            val row = IntArray(w)
            for (y in 0 until h step SmoothGrid.sampleStep(h)) {
                read.read(y, row)
                val first = (y.toLong() * rows / h).toInt() * cols
                for (x in 0 until w step SmoothGrid.sampleStep(w)) {
                    if (skip != null && skip(x, y)) continue
                    val c = row[x]
                    val i = (first + (x.toLong() * cols / w).toInt()) * LEVELS + luminance(c) * LEVELS / 256
                    count[i]++
                    sum[i * 3] += ((c shr 16) and 0xFF).toLong()
                    sum[i * 3 + 1] += ((c shr 8) and 0xFF).toLong()
                    sum[i * 3 + 2] += (c and 0xFF).toLong()
                }
            }
            val colour = FloatArray(cols * rows * 3)
            for (cell in 0 until cols * rows) {
                val total = (0 until LEVELS).sumOf { count[cell * LEVELS + it] }
                if (total == 0) continue
                var glare = total * 0.04f
                var wanted = total * 0.40f
                var used = 0f
                for (l in LEVELS - 1 downTo 0) {
                    val i = cell * LEVELS + l
                    if (count[i] == 0) continue
                    val skipped = minOf(glare, count[i].toFloat())
                    glare -= skipped
                    val take = minOf(wanted, count[i] - skipped)
                    if (take <= 0f) continue
                    for (k in 0..2) colour[cell * 3 + k] += take * sum[i * 3 + k] / count[i]
                    wanted -= take
                    used += take
                }
                for (k in 0..2) colour[cell * 3 + k] /= used.coerceAtLeast(0.001f)
            }
            return colour
        }
    }
}
