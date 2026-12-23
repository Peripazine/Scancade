package com.scancade.scanner.imaging

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Reduces the blur of a photo that is a little out of focus. Such a lens spreads every spot over a small
 * disc; knowing its size, the page that gives this photo is worked out step by step (Richardson and Lucy's
 * method). Nothing is made up: what was smeared beyond recognition stays that way.
 *
 * A blurry picture has no detail as small as its own pixels, so this is worked out on a smaller copy of
 * the page, and only how much lighter or darker each spot gets is carried over.
 */
internal class FocusFixer private constructor(
    private val w: Int,
    /** Pixels of the page, across and down, for each cell of the smaller copy. */
    private val size: Int,
    private val cols: Int,
    private val rows: Int,
    /** How much lighter or darker each cell gets. */
    private val push: FloatArray,
) : RowFilter {

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (r in 0 until rowCount) {
            val down = ((firstRow + r + 0.5f) / size - 0.5f).coerceIn(0f, rows - 1f)
            val top = down.toInt()
            val bottom = min(rows - 1, top + 1)
            val ky = down - top
            for (x in 0 until w) {
                val across = ((x + 0.5f) / size - 0.5f).coerceIn(0f, cols - 1f)
                val left = across.toInt()
                val right = min(cols - 1, left + 1)
                val kx = across - left
                val change = (push[top * cols + left] * (1 - kx) + push[top * cols + right] * kx) * (1 - ky) +
                    (push[bottom * cols + left] * (1 - kx) + push[bottom * cols + right] * kx) * ky
                if (change == 0f) continue
                val c = pixels[r * w + x]
                val light = luminance(c)
                // Darker ink keeps its hue; brighter spots are only lifted.
                val k = if (change < 0 && light > 8) max(0f, (light + change) / light) else 1f
                val lift = change.coerceAtLeast(0f)
                pixels[r * w + x] = colour(((c shr 16) and 0xFF) * k + lift, ((c shr 8) and 0xFF) * k + lift, (c and 0xFF) * k + lift)
            }
        }
    }

    companion object {
        /** More of them look crisper, but on a real photo they bring out things that aren't there. */
        private const val ROUNDS = 6
        private const val BRIGHTEST = 1.5f
        /** Keeps the grain in dark places from being taken for detail. */
        private const val CALM = 0.002f
        /** How far a letter may go past the darkest spot around it, as a share of the difference there. */
        private const val BEYOND = 0.6f
        /** A larger disc leaves too little to work with. */
        private const val LARGEST = 16f
        /** Enough cells for any page, and little enough memory for any phone. */
        private const val MOST_CELLS = 2_500_000

        /** Light adds up in the lens, not the numbers that a picture stores for it. */
        private val LINEAR = FloatArray(256) { (it / 255f).pow(2.2f) }

        private fun shade(light: Float) = light.coerceIn(0f, 1f).pow(1 / 2.2f) * 255

        /** Null if the page is sharp enough, or if there is too little on it to tell. */
        fun measure(w: Int, h: Int, read: RowReader): FocusFixer? {
            val blur = blurOf(w, h, read)
            return if (isBlurry(blur, w, h)) correct(w, h, blur.coerceAtMost(LARGEST), read) else null
        }

        /** Whether a [blur] can be seen with the whole page on the screen. Less than that is better left alone. */
        fun isBlurry(blur: Float, w: Int, h: Int): Boolean = blur > max(1.3f, 0.001f * max(w, h))

        private fun correct(w: Int, h: Int, blur: Float, read: RowReader): FocusFixer {
            var size = (blur / 2).toInt().coerceAtLeast(1)
            while ((w / size).toLong() * (h / size) > MOST_CELLS) size++
            val cols = (w + size - 1) / size
            val rows = (h + size - 1) / size
            val seen = FloatArray(cols * rows)
            val row = IntArray(w)
            for (y in 0 until h) {
                read.read(y, row)
                val first = y / size * cols
                for (x in 0 until w) seen[first + x / size] += LINEAR[luminance(row[x])]
            }
            for (i in seen.indices) {
                // The cells at the right and the bottom may be cut off by the edge of the page.
                seen[i] /= (min(w, (i % cols + 1) * size) - i % cols * size) * (min(h, (i / cols + 1) * size) - i / cols * size)
            }
            return FocusFixer(w, size, cols, rows, Page(cols, rows, blur / size).changes(seen))
        }

        /** About how large the disc is that every spot was spread over, in pixels; 0 for a sharp page. */
        fun blurOf(w: Int, h: Int, read: RowReader): Float {
            val across = ArrayList<Float>()
            val down = ArrayList<Float>()
            val row = IntArray(w)
            val columns = Array((w + 2) / 3) { Edges(down) }
            for (y in 0 until h) {
                read.read(y, row)
                if (y % 3 == 0) {
                    val line = Edges(across)
                    for (x in 0 until w) line.next(luminance(row[x]))
                }
                for (x in 0 until w step 3) columns[x / 3].next(luminance(row[x]))
            }
            if (across.size < FEWEST || down.size < FEWEST) return 0f
            across.sort()
            down.sort()
            // The sharpest ones tell what the lens did; the others may be soft by themselves.
            val width = (across[across.size / 5] + down[down.size / 5]) / 2
            return ((width - 1.2f) * 1.33f).coerceAtLeast(0f)
        }

        private const val FEWEST = 50
        private const val CLEAR = 45
        private const val GRAIN = 6
    }

    /** The smaller copy of the page, on which every spot was spread over a disc of this [radius]. */
    private class Page(private val w: Int, private val h: Int, radius: Float) {
        private val reach = ceil(radius).toInt()

        /** For each row of the disc, how far it goes to the left and right of its middle; the last spot counts in part. */
        private val half = FloatArray(2 * reach + 1) { n ->
            val dy = n - reach
            sqrt(max(0f, (radius + 0.25f) * (radius + 0.25f) - dy * dy))
        }
        private val area = half.filter { it > 0f }.map { 1 + 2 * (it - 0.5f).coerceAtLeast(0f) }.sum()

        fun changes(seen: FloatArray): FloatArray {
            val guess = sharpened(seen)
            val low = extremes(seen, most = false)
            val high = extremes(seen, most = true)
            // Far enough to see the paper between the lines, also where letters stand close together.
            val mean = average(seen, 8 * reach)
            return FloatArray(seen.size) { i ->
                val range = high[i] - low[i]
                // Letters may become stronger than they were, but the paper around them gets no bright rim.
                val ground = if (range < 1e-4f) 0.5f else ((mean[i] - low[i]) / range).coerceIn(0f, 1f)
                val above = range * (0.04f + BEYOND * max(0f, 1 - 2 * ground))
                val below = range * (0.04f + BEYOND * max(0f, 2 * ground - 1))
                val better = guess[i].coerceIn(max(0f, low[i] - below), min(1f, high[i] + above))
                // Where there is only grain, nothing changes.
                val sure = ((range / (seen[i] + 0.02f) - 0.10f) / 0.15f).coerceIn(0f, 1f)
                (shade(better) - shade(seen[i])) * sure
            }
        }

        private fun sharpened(seen: FloatArray): FloatArray {
            val guess = seen.copyOf()
            val before = seen.copyOf()
            val ratio = FloatArray(seen.size)
            repeat(ROUNDS) { round ->
                // Each round also goes a bit further the way the last one went, which saves about half of them.
                val ahead = (round - 1f).coerceAtLeast(0f) / (round + 2)
                for (i in guess.indices) {
                    val now = guess[i]
                    guess[i] = (now + ahead * (now - before[i])).coerceIn(0f, BRIGHTEST)
                    before[i] = now
                }
                val blurred = spread(guess)
                for (i in ratio.indices) ratio[i] = (seen[i] + CALM) / (blurred[i] + CALM)
                val back = spread(ratio)
                for (i in guess.indices) guess[i] = min(BRIGHTEST, guess[i] * back[i])
            }
            return guess
        }

        /** What the lens does: each spot becomes the average of the disc around it. */
        private fun spread(a: FloatArray): FloatArray {
            val out = FloatArray(a.size)
            each(h) { y ->
                for (n in half.indices) {
                    if (half[n] <= 0f) continue
                    // Beyond the edge of the page its last spot is repeated.
                    val line = (y + n - reach).coerceIn(0, h - 1) * w
                    val wide = (half[n] - 0.5f).coerceAtLeast(0f)
                    val whole = wide.toInt()
                    val part = wide - whole
                    fun at(x: Int) = a[line + x.coerceIn(0, w - 1)]
                    var sum = 0f
                    for (x in -whole..whole) sum += at(x)
                    for (x in 0 until w) {
                        out[y * w + x] += sum + part * (at(x - whole - 1) + at(x + whole + 1))
                        sum += at(x + whole + 1) - at(x - whole)
                    }
                }
                for (x in 0 until w) out[y * w + x] /= area
            }
            return out
        }

        private fun average(a: FloatArray, far: Int) = twoWays(a) { line, out ->
            var sum = 0f
            for (i in 0 until min(far, line.size)) sum += line[i]
            for (i in line.indices) {
                if (i + far < line.size) sum += line[i + far]
                if (i - far - 1 >= 0) sum -= line[i - far - 1]
                out[i] = sum / (min(line.size - 1, i + far) - max(0, i - far) + 1)
            }
        }

        /** The darkest or brightest spot within [reach]. */
        private fun extremes(a: FloatArray, most: Boolean) = twoWays(a) { line, out ->
            for (i in line.indices) {
                var v = line[i]
                for (j in max(0, i - reach)..min(line.size - 1, i + reach)) v = if (most) max(v, line[j]) else min(v, line[j])
                out[i] = v
            }
        }

        /** Does the same [work] along every row, and then along every column of the result. */
        private fun twoWays(a: FloatArray, work: (FloatArray, FloatArray) -> Unit): FloatArray {
            val across = FloatArray(a.size)
            each(h) { y ->
                val out = FloatArray(w)
                work(a.copyOfRange(y * w, (y + 1) * w), out)
                out.copyInto(across, y * w)
            }
            val result = FloatArray(a.size)
            each(w) { x ->
                val out = FloatArray(h)
                work(FloatArray(h) { across[it * w + x] }, out)
                for (y in 0 until h) result[y * w + x] = out[y]
            }
            return result
        }

        /** On all cores at once: there is a lot to work out. */
        private fun each(count: Int, work: (Int) -> Unit) = IntStream.range(0, count).parallel().forEach { work(it) }
    }

    /** Follows the brightness along a line, and notes how wide each clear step from light to dark or back is. */
    private class Edges(private val widths: MutableList<Float>) {
        private var start = -1
        private var furthest = 0
        private var last = 0
        private var steepest = 0

        fun next(value: Int) {
            if (start < 0) {
                start = value
                furthest = value
                last = value
                return
            }
            val goesOn = when {
                furthest > start -> value >= furthest
                furthest < start -> value <= furthest
                else -> true
            }
            if (goesOn) {
                steepest = max(steepest, abs(value - last))
                furthest = value
            } else if (abs(value - furthest) > GRAIN) {
                // It turned back, by more than grain does: one step is complete.
                if (abs(furthest - start) >= CLEAR) widths += abs(furthest - start) / steepest.toFloat()
                start = furthest
                furthest = value
                steepest = abs(value - last)
            }
            last = value
        }
    }
}
