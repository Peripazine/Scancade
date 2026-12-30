package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/**
 * The shadow around something that lies on a page, which would stay behind when the thing itself is gone: how much
 * brighter each place around it has to be. A shadow gets darker little by little, while print begins at once. So
 * it adds up only the small steps between neighbours, from where the shadow ends inwards.
 */
internal class PageShade private constructor(private val w: Int, private val h: Int, private val left: Int, private val top: Int, private val cols: Int, private val rows: Int, private val more: FloatArray) {

    /** So many times as bright it is without the shadow, at a place on the page, both from 0 to 1. */
    fun at(x: Float, y: Float, channel: Int): Float {
        val gx = x * w - 0.5f - left
        val gy = y * h - 0.5f - top
        if (gx <= 0 || gy <= 0 || gx >= cols - 1 || gy >= rows - 1) {
            if (gx < -1 || gy < -1 || gx > cols || gy > rows) return 1f
        }
        val cx = gx.coerceIn(0f, cols - 1.001f)
        val cy = gy.coerceIn(0f, rows - 1.001f)
        val (x0, y0) = cx.toInt() to cy.toInt()
        val (fx, fy) = cx - x0 to cy - y0
        val i = (y0 * cols + x0) * 3 + channel
        val upper = more[i] + (more[i + 3] - more[i]) * fx
        val lower = more[i + cols * 3] + (more[i + cols * 3 + 3] - more[i + cols * 3]) * fx
        return upper + (lower - upper) * fy
    }

    /** Where there is anything to change, as parts of the page: left, top, right and bottom. */
    val area get() = floatArrayOf(left / w.toFloat(), top / h.toFloat(), (left + cols) / w.toFloat(), (top + rows) / h.toFloat())

    /** The [page] without the shadow. */
    fun off(page: Pixels): Pixels {
        val out = Pixels(page.w, page.h, page.argb.copyOf())
        val (l, t, r, b) = area.toList()
        ((t * page.h).toInt()..min(page.h - 1, (b * page.h).toInt())).chunked(64).mapAtOnce { lines ->
            for (y in lines) for (x in (l * page.w).toInt()..min(page.w - 1, (r * page.w).toInt())) {
                val i = y * page.w + x
                val c = page.argb[i]
                var made = 0xFF
                for (k in 0..2) made = made shl 8 or ((c shr (16 - 8 * k) and 255) * at((x + 0.5f) / page.w, (y + 0.5f) / page.h, k) + 0.5f).toInt().coerceIn(0, 255)
                out.argb[i] = made
            }
        }
        return out
    }

    /**
     * Right beside the thing the shadow is so narrow that it looks like print. But it is the same all along the edge: where
     * most cells just as far from the thing are darker than the paper further away, that is still the shadow.
     */
    private fun closest(page: Pixels, hidden: PageMask, far: FloatArray) {
        val lit = off(page)
        val paper = PaperField.of(lit, hidden.grown(NARROW + 3))
        val shares = FloatArray(more.size)
        val near = ArrayList<Int>()
        val further = FloatArray(3)
        var (plain, all) = 0 to 0
        for (i in far.indices) {
            if (far[i] <= 0f || far[i] > NARROW * 3) continue
            val (x, y) = left + i % cols to top + i / cols
            var even = true
            further.fill(255f)
            if (far[i] <= NARROW) lookOutwards(lit, far, i, further)
            for (k in 0..2) {
                val share = (lit.argb[y * w + x] shr (16 - 8 * k) and 255) / min(paper.at((x + 0.5f) / w, (y + 0.5f) / h, k), further[k]).coerceAtLeast(16f)
                shares[i * 3 + k] = share
                if (share !in 0.92f..1.08f) even = false
            }
            if (far[i] <= NARROW) near += i else { all++; if (even) plain++ }
        }
        // On a colourful cover, what is darker beside the thing may well be the picture.
        if (all == 0 || plain < all * 0.6f) return
        if (PaperField.isCover(paper)) return
        val factors = near.chunked(400).mapAtOnce { some ->
            val row = FloatArray((2 * ALONG + 1) * (2 * ALONG + 1))
            FloatArray(some.size * 3).also { out ->
                for ((n, i) in some.withIndex()) {
                    val (cx, cy) = i % cols to i / cols
                    for (k in 0..2) {
                        var count = 0
                        for (y in max(0, cy - ALONG)..min(rows - 1, cy + ALONG)) for (x in max(0, cx - ALONG)..min(cols - 1, cx + ALONG)) {
                            val j = y * cols + x
                            if (abs(far[j] - far[i]) < 0.8f && far[j] > 0) row[count++] = shares[j * 3 + k]
                        }
                        row.sort(0, count)
                        val usual = row[(count * 0.72f).toInt().coerceAtMost(count - 1)]
                        val fades = ((NARROW - far[i]) / 3f).coerceIn(0f, 1f)
                        out[n * 3 + k] = if (usual in 0.55f..0.999f) 1 + (1 / usual - 1) * fades else 1f
                    }
                }
            }
        }
        val factor = FloatArray(more.size) { 1f }
        var n = 0
        for (some in factors) for (c in 0 until some.size / 3) { val i = near[n++]; for (k in 0..2) factor[i * 3 + k] = some[c * 3 + k] }
        // It is never darker than closer to the thing: a line that runs along there is no shadow.
        val way = FloatArray(2)
        for (i in near.sortedBy { far[it] }) {
            if (far[i] < 3f || !outwards(far, i, way)) continue
            val closer = (i / cols - way[1] * 2).roundToInt().coerceIn(0, rows - 1) * cols + (i % cols - way[0] * 2).roundToInt().coerceIn(0, cols - 1)
            if (far[closer] > 0f && far[closer] < far[i]) for (k in 0..2) factor[i * 3 + k] = min(factor[i * 3 + k], factor[closer * 3 + k] * 1.02f)
        }
        for (i in near) for (k in 0..2) more[i * 3 + k] *= factor[i * 3 + k]
        // Under the edge of the mask it goes on like that.
        val before = more.copyOf()
        for (i in far.indices) if (far[i] == 0f) {
            val (cx, cy) = i % cols to i / cols
            var parts = 0
            val sums = FloatArray(3)
            for (y in max(0, cy - 2)..min(rows - 1, cy + 2)) for (x in max(0, cx - 2)..min(cols - 1, cx + 2)) {
                val j = y * cols + x
                if (far[j] > 0f && far[j] < 1.5f) { parts++; for (k in 0..2) sums[k] += before[j * 3 + k] }
            }
            if (parts > 0) for (k in 0..2) more[i * 3 + k] = sums[k] / parts
        }
    }

    /** Which way leads straight away from the thing. False in the middle between two of them. */
    private fun outwards(far: FloatArray, i: Int, way: FloatArray): Boolean {
        val (x, y) = i % cols to i / cols
        fun farAt(x: Int, y: Int) = far[y.coerceIn(0, rows - 1) * cols + x.coerceIn(0, cols - 1)]
        val (dx, dy) = farAt(x + 2, y) - farAt(x - 2, y) to farAt(x, y + 2) - farAt(x, y - 2)
        val size = hypot(dx, dy)
        if (size < 1f) return false
        way[0] = dx / size
        way[1] = dy / size
        return true
    }

    /** How bright it is straight away from the thing, where its shadow has ended: a coloured area that goes on there is no shadow. */
    private fun lookOutwards(lit: Pixels, far: FloatArray, i: Int, out: FloatArray) {
        val way = FloatArray(2)
        if (!outwards(far, i, way)) return
        // The second brightest of what is there, as there may be print.
        val (most, second) = FloatArray(3) to FloatArray(3)
        var n = 0
        for (s in 0..5) {
            val away = NARROW + 4 - far[i] + s * 3
            val (tx, ty) = (i % cols + way[0] * away).roundToInt() to (i / cols + way[1] * away).roundToInt()
            if (tx !in 0 until cols || ty !in 0 until rows || far[ty * cols + tx] <= NARROW) continue
            n++
            val c = lit.argb[(top + ty) * w + left + tx]
            for (k in 0..2) {
                val v = (c shr (16 - 8 * k) and 255).toFloat()
                if (v > most[k]) { second[k] = most[k]; most[k] = v } else if (v > second[k]) second[k] = v
            }
        }
        if (n >= 3) second.copyInto(out)
    }

    companion object {
        private const val NARROW = 11
        private const val ALONG = 11

        /** So far around the thing it may reach, for a page of [ObjectFinder.DIM]. */
        const val REACH = 52
        /** A larger step from one pixel to the next is print. */
        private const val STEP = 0.045f
        private const val ROUNDS = 220

        /** The shadow around what is [hidden] on a [page], its longer side about [ObjectFinder.DIM]. */
        fun around(page: Pixels, hidden: PageMask): PageShade? {
            val (w, h) = page.w to page.h
            var (l, t) = w to h
            var (r, b) = -1 to -1
            for (i in hidden.cells.indices) if (hidden.cells[i]) { l = min(l, i % w); r = max(r, i % w); t = min(t, i / w); b = max(b, i / w) }
            if (r < 0) return null
            l = max(0, l - REACH - 1); t = max(0, t - REACH - 1); r = min(w - 1, r + REACH + 1); b = min(h - 1, b + REACH + 1)
            val (cols, rows) = r - l + 1 to b - t + 1
            if (cols < 8 || rows < 8) return null
            val far = distances(hidden, l, t, cols, rows)
            // 0 where nothing changes, 1 where it has to be found out, 2 behind the thing.
            val kind = ByteArray(cols * rows) { when { far[it] <= 1 -> 2; far[it] <= REACH -> 1; else -> 0 } }
            val more = FloatArray(cols * rows * 3)
            listOf(0, 1, 2).mapAtOnce { k ->
                val light = FloatArray(cols * rows) { i -> ln(calm(page, l + i % cols, t + i / cols, 16 - 8 * k, hidden) + 6f) }
                val found = solve(light, kind, cols, rows)
                val even = smooth(found, kind, cols, rows)
                for (i in even.indices) more[i * 3 + k] = exp(even[i].coerceIn(0f, 1.1f))
            }
            // On something dark hardly any of it can be seen, but every small difference in colour can.
            val most = if (PaperField.isCover(PaperField.of(page, hidden))) 1.6f else 3f
            // A shadow is a little warmer or cooler, but never of quite another colour.
            for (i in 0 until cols * rows) {
                val (r1, g1, b1) = Triple(more[i * 3], more[i * 3 + 1], more[i * 3 + 2])
                val usual = max(min(r1, g1), min(max(r1, g1), b1))
                for (k in 0..2) more[i * 3 + k] = more[i * 3 + k].coerceIn(usual / 1.12f, usual * 1.12f).coerceAtMost(most)
            }
            val shade = PageShade(w, h, l, t, cols, rows, more)
            shade.closest(page, hidden, far)
            return shade
        }

        /**
         * The colours of a picture without print, [w] x [h], as if there were no soft shadow in the part that is [meant]
         * and around it: only what begins at once is still there. In half the size.
         */
        fun without(colours: Array<IntArray>, w: Int, h: Int, meant: BooleanArray): Array<FloatArray> {
            val (cols, rows) = w / 2 to h / 2
            val small = PageMask(cols, rows, BooleanArray(cols * rows) { i -> val (x, y) = i % cols * 2 to i / cols * 2; meant[y * w + x] || meant[y * w + x + 1] || meant[(y + 1) * w + x] || meant[(y + 1) * w + x + 1] })
            val far = distances(small, 0, 0, cols, rows)
            val kind = ByteArray(cols * rows) { if (far[it] <= REACH / 2) 1 else 0 }
            return listOf(0, 1, 2).mapAtOnce { k ->
                val light = FloatArray(cols * rows) { i ->
                    val (x, y) = i % cols * 2 to i / cols * 2
                    ln((colours[k][y * w + x] + colours[k][y * w + x + 1] + colours[k][(y + 1) * w + x] + colours[k][(y + 1) * w + x + 1]) / 4f + 6f)
                }
                val missing = solve(light, kind, cols, rows, STEP * 1.7f)
                FloatArray(light.size) { exp(light[it] + missing[it]) - 6f }
            }.toTypedArray()
        }

        /** The mean of a pixel and those around it that aren't hidden. */
        private fun calm(page: Pixels, x: Int, y: Int, shift: Int, hidden: PageMask): Float {
            var sum = 0
            var n = 0
            for (ny in max(0, y - 1)..min(page.h - 1, y + 1)) for (nx in max(0, x - 1)..min(page.w - 1, x + 1)) {
                val i = ny * page.w + nx
                if (hidden.cells[i] && !(nx == x && ny == y)) continue
                sum += page.argb[i] shr shift and 255
                n++
            }
            return sum / n.toFloat()
        }

        /** How many cells it is to what is hidden. */
        private fun distances(hidden: PageMask, l: Int, t: Int, cols: Int, rows: Int): FloatArray {
            val far = FloatArray(cols * rows) { if (hidden.cells[(t + it / cols) * hidden.w + l + it % cols]) 0f else 1e6f }
            fun near(i: Int, x: Int, y: Int, dx: Int, dy: Int, step: Float) {
                if (x + dx in 0 until cols && y + dy in 0 until rows) far[i] = min(far[i], far[i + dy * cols + dx] + step)
            }
            for (y in 0 until rows) for (x in 0 until cols) (y * cols + x).let { near(it, x, y, -1, 0, 1f); near(it, x, y, 0, -1, 1f); near(it, x, y, -1, -1, 1.41f); near(it, x, y, 1, -1, 1.41f) }
            for (y in rows - 1 downTo 0) for (x in cols - 1 downTo 0) (y * cols + x).let { near(it, x, y, 1, 0, 1f); near(it, x, y, 0, 1, 1f); near(it, x, y, 1, 1, 1.41f); near(it, x, y, -1, 1, 1.41f) }
            return far
        }

        /** How much is missing everywhere, so that no small steps are left. */
        private fun solve(light: FloatArray, kind: ByteArray, cols: Int, rows: Int, small: Float = STEP): FloatArray {
            val open = kind.indices.filter { kind[it].toInt() == 1 }.toIntArray()
            val beside = IntArray(open.size * 4) { -1 }
            val step = FloatArray(open.size)
            val part = FloatArray(open.size)
            for ((n, i) in open.withIndex()) {
                val (x, y) = i % cols to i / cols
                var count = 0
                for (d in 0..3) {
                    val j = when (d) { 0 -> if (x > 0) i - 1 else -1; 1 -> if (x < cols - 1) i + 1 else -1; 2 -> if (y > 0) i - cols else -1; else -> if (y < rows - 1) i + cols else -1 }
                    if (j < 0 || kind[j].toInt() == 2) continue
                    beside[n * 4 + d] = j
                    val by = light[j] - light[i]
                    if (abs(by) < small) step[n] += by
                    count++
                }
                part[n] = if (count == 0) 0f else 1f / count
            }
            val missing = FloatArray(light.size)
            repeat(ROUNDS) {
                for (n in open.indices) {
                    var sum = step[n]
                    for (d in n * 4 until n * 4 + 4) if (beside[d] >= 0) sum += missing[beside[d]]
                    val i = open[n]
                    missing[i] += (sum * part[n] - missing[i]) * 1.93f
                }
            }
            return missing
        }

        /** Without the grain of the paper and what is left of letters, and with a smooth way over the hidden part. */
        private fun smooth(found: FloatArray, kind: ByteArray, cols: Int, rows: Int): FloatArray {
            var sums = FloatArray(found.size) { if (kind[it].toInt() == 1) found[it] else 0f }
            var parts = FloatArray(found.size) { if (kind[it].toInt() == 2) 0f else 1f }
            for (radius in intArrayOf(4, 3)) { sums = blur(sums, cols, rows, radius); parts = blur(parts, cols, rows, radius) }
            return FloatArray(found.size) { if (parts[it] > 0.002f) sums[it] / parts[it] else 0f }
        }

        private fun blur(from: FloatArray, cols: Int, rows: Int, radius: Int): FloatArray {
            val across = FloatArray(from.size)
            val out = FloatArray(from.size)
            for (y in 0 until rows) {
                var sum = 0f
                for (x in -radius until cols) {
                    if (x + radius < cols) sum += from[y * cols + x + radius]
                    if (x - radius - 1 >= 0) sum -= from[y * cols + x - radius - 1]
                    if (x >= 0) across[y * cols + x] = sum
                }
            }
            for (x in 0 until cols) {
                var sum = 0f
                for (y in -radius until rows) {
                    if (y + radius < rows) sum += across[(y + radius) * cols + x]
                    if (y - radius - 1 >= 0) sum -= across[(y - radius - 1) * cols + x]
                    if (y >= 0) out[y * cols + x] = sum
                }
            }
            return out
        }
    }
}
