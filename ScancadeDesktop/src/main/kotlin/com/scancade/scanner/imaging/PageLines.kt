package com.scancade.scanner.imaging

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds a page by its straight sides, in a small picture of it. There are lines everywhere: tiles, stripes, the edge of
 * the table, the print on the page. What sets the page's own sides apart is that there is another colour on either side
 * of them, and that they end where they meet: a line that runs on past a corner belongs to something else, or the
 * page does too.
 */
internal class PageLines(private val photo: Picture, private val most: Int) {

    private val w = photo.w
    private val h = photo.h
    private val longest = max(w, h)
    /** The longest line there can be, from corner to corner. */
    private val reach = sqrt((w * w + h * h).toFloat()).toInt() + 2
    /** The clearest straight lines, and the photo's own rim, where a page that is too large for it ends. */
    private val lines by lazy { lines() }

    /** How far past a corner a side is looked for: not as far on a small card. */
    private fun past(length: Float) = max(5f, min(length * 0.12f, longest * PAST))

    private class Stretch(val from: Float, val to: Float)

    /** The points where nx * x + ny * y is [off]. It runs along (-ny, nx), and [seen] adds up how clear it is, pixel by pixel from [start]. */
    private inner class Line(val nx: Float, val ny: Float, val off: Float, val isRim: Boolean = false) {
        val start: Float
        val end: Float
        /** Red, green and blue on one side less those on the other, added up. */
        private val sums: Array<FloatArray>

        init {
            // Where it enters and leaves the photo.
            var from = Float.NEGATIVE_INFINITY
            var to = Float.POSITIVE_INFINITY
            fun within(at: Float, by: Float, most: Float) {
                if (abs(by) < 1e-6f) return
                val (a, b) = -at / by to (most - at) / by
                from = max(from, min(a, b))
                to = min(to, max(a, b))
            }
            within(nx * off, -ny, w.toFloat())
            within(ny * off, nx, h.toFloat())
            start = from
            end = max(from, to)
            val count = (end - start).toInt().coerceAtLeast(0)
            sums = Array(3) { FloatArray(count + 1) }
            val apart = IntArray(3)
            if (!isRim) for (n in 0 until count) {
                val t = start + n + 0.5f
                difference(nx * off - ny * t, ny * off + nx * t, nx, ny, apart)
                for (k in 0..2) sums[k][n + 1] = sums[k][n] + apart[k] / 3f
            }
        }

        /** The stretch along which one side stays lighter than the other, or null if it is only short. */
        fun stretch(): Stretch? {
            var best: Stretch? = null
            var most = 0f
            for (sum in sums) for (way in intArrayOf(1, -1)) {
                var from = 0
                var all = 0f
                for (n in 1 until sum.size) {
                    all += min(way * (sum[n] - sum[n - 1]), SURE) - FAINT
                    if (all < 0) {
                        all = 0f
                        from = n
                    } else if (all > most) {
                        most = all
                        best = Stretch(start + from, start + n)
                    }
                }
            }
            return best?.takeIf { it.to - it.from > longest * 0.15f }
        }

        /** How much the two sides of it differ between two places on it, on average. A pattern cancels itself out. */
        fun step(a: Float, b: Float): Float {
            if (b - a < 1f) return 0f
            fun place(t: Float) = (t - start).roundToInt().coerceIn(0, sums[0].size - 1)
            val (from, to) = place(a) to place(b)
            return sums.maxOf { abs(it[to] - it[from]) } / (b - a)
        }
    }

    /** The colours of three pixels on one side of a line, less those of three on the other. Nothing where that isn't all in the photo. */
    private fun difference(x: Float, y: Float, nx: Float, ny: Float, out: IntArray) {
        out.fill(0)
        val farX = nx * 3.5f
        val farY = ny * 3.5f
        // Less far where the photo ends.
        val far = if (x - abs(farX) < 0 || y - abs(farY) < 0 || x + abs(farX) >= w || y + abs(farY) >= h) 2f else 4f
        if (far == 2f && (x - 1.5f * abs(nx) < 0 || y - 1.5f * abs(ny) < 0 || x + 1.5f * abs(nx) >= w || y + 1.5f * abs(ny) >= h)) return
        var d = 1.5f
        while (d < far) {
            val one = photo.colours[(y + ny * d).toInt() * w + (x + nx * d).toInt()]
            val two = photo.colours[(y - ny * d).toInt() * w + (x - nx * d).toInt()]
            out[0] += ((one shr 16) and 0xFF) - ((two shr 16) and 0xFF)
            out[1] += ((one shr 8) and 0xFF) - ((two shr 8) and 0xFF)
            out[2] += (one and 0xFF) - (two and 0xFF)
            d += 1f
        }
        if (far == 2f) for (k in 0..2) out[k] *= 3
    }

    /** The same shape with its sides laid on the clear lines that they already follow roughly. */
    fun snapped(shape: Corners): Corners {
        val points = shape.list.map { it.x * w to it.y * h }
        val sides = List(4) { i ->
            val (a, b) = points[i] to points[(i + 1) % 4]
            fun off(line: Line, p: Pair<Float, Float>) = abs(line.nx * p.first + line.ny * p.second - line.off)
            lines.minBy { max(off(it, a), off(it, b)) }.takeIf { max(off(it, a), off(it, b)) < CLOSE }
        }
        if (sides.all { it == null }) return shape
        // Each side as nx * x + ny * y = off.
        val ways = List(4) { i ->
            sides[i]?.let { Triple(it.nx, it.ny, it.off) } ?: run {
                val (a, b) = points[i] to points[(i + 1) % 4]
                val length = max(1f, sqrt((b.first - a.first) * (b.first - a.first) + (b.second - a.second) * (b.second - a.second)))
                val nx = (b.second - a.second) / length
                val ny = (a.first - b.first) / length
                Triple(nx, ny, nx * a.first + ny * a.second)
            }
        }
        val corners = List(4) { i ->
            val (a, b) = ways[(i + 3) % 4] to ways[i]
            val cross = a.first * b.second - a.second * b.first
            if (abs(cross) < 0.3f) return shape
            Spot((((a.third * b.second - a.second * b.third) / cross) / w).coerceIn(0f, 1f), (((a.first * b.third - a.third * b.first) / cross) / h).coerceIn(0f, 1f))
        }
        return Corners.of(corners).takeIf { it.isUsable() } ?: shape
    }

    /**
     * Every point on an edge votes for the lines through it that lie as the edge does there; those with most votes are laid
     * exactly along their points.
     */
    private fun lines(): List<Line> {
        val votes = Array(TURNS) { FloatArray(2 * reach + 1) }
        // Where the colour changes fastest, and how much it differs a bit further on both sides.
        val xs = FloatArray(w * h)
        val ys = FloatArray(w * h)
        val turns = IntArray(w * h)
        val weights = FloatArray(w * h)
        var count = 0
        val rate = FloatArray(w * h)
        val gx = FloatArray(w * h)
        val gy = FloatArray(w * h)
        val colours = photo.colours
        val apart = IntArray(3)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            var fastest = 0f
            for (shift in 0..16 step 8) {
                fun c(n: Int) = (colours[n] shr shift) and 0xFF
                val dx = (c(i + 1) - c(i - 1)) * 2 + c(i + 1 - w) - c(i - 1 - w) + c(i + 1 + w) - c(i - 1 + w)
                val dy = (c(i + w) - c(i - w)) * 2 + c(i + w - 1) - c(i - w - 1) + c(i + w + 1) - c(i - w + 1)
                val all = (dx * dx + dy * dy).toFloat()
                if (all > fastest) {
                    fastest = all
                    gx[i] = dx.toFloat()
                    gy[i] = dy.toFloat()
                }
            }
            rate[i] = sqrt(fastest) / 8
        }
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val here = rate[i]
            if (here < SLOWEST) continue
            // Only the crest: no neighbour across the edge changes faster.
            val ax = abs(gx[i])
            val ay = abs(gy[i])
            val next = when {
                ax > ay * 2.4f -> 1
                ay > ax * 2.4f -> w
                gx[i] * gy[i] > 0 -> w + 1
                else -> w - 1
            }
            if (rate[i - next] > here || rate[i + next] >= here) continue
            val length = here * 8
            val nx = gx[i] / length
            val ny = gy[i] / length
            difference(x + 0.5f, y + 0.5f, nx, ny, apart)
            val weight = clear(max(abs(apart[0]), max(abs(apart[1]), abs(apart[2]))) / 3f)
            if (weight <= 0.1f) continue
            var angle = atan2(ny, nx)
            if (angle < 0) angle += PI.toFloat()
            xs[count] = x + 0.5f
            ys[count] = y + 0.5f
            turns[count] = (angle / PI.toFloat() * TURNS).toInt().coerceIn(0, TURNS - 1)
            weights[count++] = weight
        }
        for (n in 0 until count) for (away in -SPREAD..SPREAD) {
            val turn = (turns[n] + away).mod(TURNS)
            val at = COS[turn] * xs[n] + SIN[turn] * ys[n] + reach
            val low = at.toInt()
            val share = at - low
            votes[turn][low] += weights[n] * (1 - share)
            votes[turn][low + 1] += weights[n] * share
        }
        val peaks = ArrayList<Pair<Float, Int>>()
        for (turn in 0 until TURNS) for (at in 1 until 2 * reach) {
            val v = votes[turn][at - 1] + votes[turn][at] + votes[turn][at + 1]
            if (v > longest * SHORTEST) peaks += v to turn * 10_000 + at
        }
        peaks.sortByDescending { it.first }
        val found = ArrayList<Line>()
        for ((_, place) in peaks) {
            if (found.size == most) break
            val turn = place / 10_000
            val off = place % 10_000 - reach.toFloat()
            // Exactly, by the points close to it.
            var sum = 0f; var sx = 0f; var sy = 0f; var sxx = 0f; var sxy = 0f; var syy = 0f
            val (c, s) = COS[turn] to SIN[turn]
            for (n in 0 until count) {
                val apart = abs(turns[n] - turn)
                if (min(apart, TURNS - apart) > SPREAD || abs(c * xs[n] + s * ys[n] - off) > 2f) continue
                val v = weights[n]
                sum += v; sx += v * xs[n]; sy += v * ys[n]; sxx += v * xs[n] * xs[n]; sxy += v * xs[n] * ys[n]; syy += v * ys[n] * ys[n]
            }
            if (sum < 1f) continue
            val (mx, my) = sx / sum to sy / sum
            val (vx, vxy, vy) = Triple(sxx / sum - mx * mx, sxy / sum - mx * my, syy / sum - my * my)
            // The way in which the points vary least is across the line.
            val lean = 0.5f * atan2(2 * vxy, vx - vy) + PI.toFloat() / 2
            var nx = cos(lean)
            var ny = sin(lean)
            if (nx * c + ny * s < 0) { nx = -nx; ny = -ny }
            if (nx * c + ny * s < 0.99f) { nx = c; ny = s }
            val line = Line(nx, ny, nx * mx + ny * my)
            if (line.end - line.start < 8 || found.any { it.isLike(line) }) continue
            found += line
        }
        found += Line(1f, 0f, 0f, isRim = true)
        found += Line(1f, 0f, w.toFloat(), isRim = true)
        found += Line(0f, 1f, 0f, isRim = true)
        found += Line(0f, 1f, h.toFloat(), isRim = true)
        return found
    }

    private fun Line.isLike(other: Line): Boolean {
        val same = nx * other.nx + ny * other.ny
        if (abs(same) < 0.9994f) return false
        // Measured in the middle of the photo.
        val (x, y) = w / 2f to h / 2f
        return abs((nx * x + ny * y - off) - (if (same > 0) 1 else -1) * (other.nx * x + other.ny * y - other.off)) < 2f
    }

    /** Shapes with four sides along the clearest lines, the most page-like first. */
    fun shapes(count: Int): List<Pair<Corners, Float>> {
        val n = lines.size
        // Where each line crosses each other one, as a place on the first.
        val at = Array(n) { FloatArray(n) { Float.NaN } }
        for (i in 0 until n) for (k in 0 until n) if (i != k) {
            val (a, b) = lines[i] to lines[k]
            val cross = a.nx * b.ny - a.ny * b.nx
            if (abs(cross) < CROSSING) continue
            // On line a: (nx * off - ny * t, ny * off + nx * t).
            val t = (b.off - a.off * (a.nx * b.nx + a.ny * b.ny)) / cross
            if (t > a.start - 1.5f && t < a.end + 1.5f) at[i][k] = t
        }
        // How well the part of a line between two others would do as the side of a page.
        val side = Array(n) { i ->
            Array(n) { FloatArray(n) { Float.NaN } }.also { rows ->
                for (k in 0 until n) if (!at[i][k].isNaN()) for (l in k + 1 until n) if (!at[i][l].isNaN()) {
                    rows[k][l] = side(lines[i], at[i][k], at[i][l])
                    rows[l][k] = rows[k][l]
                }
            }
        }
        val best = ArrayList<Pair<Corners, Float>>()
        for (i in 0 until n) for (j in i + 1 until n) {
            val (a, b) = lines[i] to lines[j]
            if (abs(a.nx * b.nx + a.ny * b.ny) < ALIKE) continue
            for (k in 0 until n) {
                if (k == i || k == j || at[i][k].isNaN() || at[j][k].isNaN() || at[k][i].isNaN() || at[k][j].isNaN()) continue
                val onK = side[k][i][j]
                if (onK.isNaN()) continue
                for (l in k + 1 until n) {
                    if (l == i || l == j) continue
                    val (c, d) = lines[k] to lines[l]
                    if (abs(c.nx * d.nx + c.ny * d.ny) < ALIKE) continue
                    val onI = side[i][k][l]
                    val onJ = side[j][k][l]
                    val onL = side[l][i][j]
                    if (onI.isNaN() || onJ.isNaN() || onL.isNaN()) continue
                    if (a.isRim && b.isRim && (c.isRim || d.isRim) || c.isRim && d.isRim && (a.isRim || b.isRim)) continue
                    val sum = onI + onJ + onK + onL
                    val worst = min(min(onI, onJ), min(onK, onL))
                    if (sum < 1.6f) continue
                    val same = (at[i][l] - at[i][k]) * (at[j][l] - at[j][k]) * (a.nx * b.nx + a.ny * b.ny)
                    if (same <= 0 || (at[k][j] - at[k][i]) * (at[l][j] - at[l][i]) * (c.nx * d.nx + c.ny * d.ny) <= 0) continue
                    fun spot(line: Line, t: Float) = Spot(((line.nx * line.off - line.ny * t) / w).coerceIn(0f, 1f), ((line.ny * line.off + line.nx * t) / h).coerceIn(0f, 1f))
                    var shape = Corners.of(listOf(spot(a, at[i][k]), spot(a, at[i][l]), spot(b, at[j][l]), spot(b, at[j][k])))
                    if (shape.area() < 0) shape = Corners.of(shape.list.reversed())
                    val area = shape.area()
                    if (area !in 0.04f..0.97f || !shape.isUsable()) continue
                    // Seen at an angle a page's corners aren't quite square, but nearly.
                    val skewed = max(max(abs(a.nx * c.nx + a.ny * c.ny), abs(a.nx * d.nx + a.ny * d.ny)), max(abs(b.nx * c.nx + b.ny * c.ny), abs(b.nx * d.nx + b.ny * d.ny)))
                    val score = sum / 4 - SKEWED * skewed + LARGE * area + WEAKEST * min(0f, worst - 0.5f)
                    if (best.size == count && score <= best.last().second) continue
                    val near = best.indexOfFirst { it.first.isClose(shape) }
                    if (near >= 0) {
                        if (best[near].second >= score) continue
                        best.removeAt(near)
                    }
                    best.add(best.indexOfFirst { it.second < score }.let { if (it < 0) best.size else it }, shape to score)
                    if (best.size > count) best.removeAt(best.lastIndex)
                }
            }
        }
        return best
    }

    /**
     * Shapes between two clear sides, from where these begin to where they end: the top or bottom of curled paper
     * isn't straight, so there is no line for it.
     */
    fun between(count: Int): List<Corners> {
        val parts = lines.filter { !it.isRim }.mapNotNull { line -> line.stretch()?.let { line to it } }
        val best = ArrayList<Pair<Corners, Float>>()
        for (i in parts.indices) for (j in i + 1 until parts.size) {
            val (a, onA) = parts[i]
            val (b, onB) = parts[j]
            val same = a.nx * b.nx + a.ny * b.ny
            if (abs(same) < ALIKE) continue
            val long = onA.to - onA.from
            val other = onB.to - onB.from
            if (min(long, other) < max(long, other) * 0.7f) continue
            fun x(line: Line, t: Float) = line.nx * line.off - line.ny * t
            fun y(line: Line, t: Float) = line.ny * line.off + line.nx * t
            val (first, second) = if (same > 0) onB.from to onB.to else onB.to to onB.from
            // Across, the ends are nearly square to the sides.
            fun lean(t: Float, u: Float): Float {
                val dx = x(b, u) - x(a, t)
                val dy = y(b, u) - y(a, t)
                val length = sqrt(dx * dx + dy * dy)
                return if (length < longest * 0.1f) 1f else abs(-a.ny * dx + a.nx * dy) / length
            }
            val skewed = max(lean(onA.from, first), lean(onA.to, second))
            if (skewed > 0.4f) continue
            fun spot(line: Line, t: Float) = Spot((x(line, t) / w).coerceIn(0f, 1f), (y(line, t) / h).coerceIn(0f, 1f))
            var shape = Corners.of(listOf(spot(a, onA.from), spot(a, onA.to), spot(b, second), spot(b, first)))
            if (shape.area() < 0) shape = Corners.of(shape.list.reversed())
            if (shape.area() !in 0.04f..0.97f || !shape.isUsable()) continue
            val score = clear(a.step(onA.from, onA.to)) + clear(b.step(onB.from, onB.to)) + shape.area() - skewed
            if (best.none { it.first.isClose(shape) && it.second >= score }) best += shape to score
        }
        return best.sortedByDescending { it.second }.take(count).map { it.first }
    }

    private fun Corners.isClose(other: Corners): Boolean = (0..3).any { k -> (0..3).all { abs(list[it].x - other.list[(it + k) % 4].x) < 0.02f && abs(list[it].y - other.list[(it + k) % 4].y) < 0.02f } }

    private fun side(line: Line, t1: Float, t2: Float): Float {
        val (a, b) = min(t1, t2) to max(t1, t2)
        val length = b - a
        if (length < longest * 0.1f) return Float.NaN
        if (line.isRim) return RIM
        // Not right at the corners: a card is round there.
        val (from, to) = a + length * 0.06f to b - length * 0.06f
        val part = (to - from) / PIECES
        var on = 0f
        for (n in 0 until PIECES) on += clear(line.step(from + n * part, from + (n + 1) * part))
        val gap = 2f + length * 0.02f
        val past = past(length)
        fun further(from: Float, to: Float, before: Float) = ((line.step(from, to) - 2f) / max(3f, before * SAME - 2f)).coerceIn(0f, 1f)
        val before = line.step(from, from + part)
        val after = line.step(to - part, to)
        return on / PIECES - ENDS / 2 * (further(a - gap - past, a - gap, before) + further(b + gap, b + gap + past, after))
    }

    /** From 0 to 1. */
    private fun clear(step: Float) = ((step - FAINT) / (SURE - FAINT)).coerceIn(0f, 1f)

    private companion object {
        /** A step in colour this small is noise, and one this large is an edge for sure. */
        const val FAINT = 3f
        const val SURE = 12f
        /** What the photo's rim counts as: no edge, but no bad sign in itself. */
        const val RIM = 0.45f
        const val PAST = 0.07f
        const val SAME = 0.5f
        // How much running on, size, the worst side and crooked corners count.
        const val ENDS = 1f
        const val LARGE = 0.25f
        const val WEAKEST = 0.5f
        const val SKEWED = 0.4f
        const val PIECES = 6
        /** So many pixels from a line, a side is meant to lie on it. */
        const val CLOSE = 3.5f
        const val SLOWEST = 1.6f
        const val SHORTEST = 0.08f
        /** 2 degrees each. */
        const val TURNS = 90
        const val SPREAD = 2
        /** Sides that meet at less than 45 degrees, or opposite ones that lean by more than 35, are no page's. */
        const val CROSSING = 0.7f
        const val ALIKE = 0.82f
        val COS = FloatArray(TURNS) { cos((it + 0.5) * PI / TURNS).toFloat() }
        val SIN = FloatArray(TURNS) { sin((it + 0.5) * PI / TURNS).toFloat() }
    }
}
