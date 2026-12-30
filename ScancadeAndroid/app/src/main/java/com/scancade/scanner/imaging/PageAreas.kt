package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/**
 * How the paper and even, coloured areas go on in a gap. Every area that ends at the gap reaches into it as far as it is
 * nearer than the others, so their borders meet again, and light and colour change as smoothly as around it.
 */
internal class PageAreas private constructor(private val left: Int, private val top: Int, private val cols: Int, private val rows: Int, private val fields: List<Array<FloatArray>>, private val wide: Int) {

    /** The colour at a place of the board, both from its upper left corner, as red, green and blue. */
    fun at(x: Float, y: Float, out: FloatArray) {
        val gx = (x - 0.5f - left).coerceIn(0f, cols - 1.001f)
        val gy = (y - 0.5f - top).coerceIn(0f, rows - 1.001f)
        val (x0, y0) = gx.toInt() to gy.toInt()
        val (fx, fy) = gx - x0 to gy - y0
        val i = y0 * cols + x0
        fun mean(of: FloatArray) = (of[i] * (1 - fx) + of[i + 1] * fx) * (1 - fy) + (of[i + cols] * (1 - fx) + of[i + cols + 1] * fx) * fy
        var best = fields[0]
        var most = 0f
        for (g in 0 until wide) mean(fields[g][3]).let { if (it > most) { most = it; best = fields[g] } }
        for (field in fields) if (mean(field[4]) > 0.5f) mean(field[3]).let { if (it > 0.0005f) { most = it; best = field } }
        for (k in 0..2) out[k] = if (most > 0) mean(best[k]) / most else 0f
    }

    companion object {
        private const val BAND = 14
        private const val STEP = 21
        private const val MOST = 7

        private const val OPEN = 2
        private const val FIXED = 1

        /**
         * For a gap of these [cells] in a board of [w] x [h]. [skip] is what is written or hidden and says nothing about the
         * areas. Null if what is around the gap isn't even: a photo, for example.
         */
        fun of(colour: IntArray, skip: BooleanArray, cells: IntArray, w: Int, h: Int): PageAreas? {
            val l = max(0, cells.minOf { it % w } - BAND - 1)
            val r = min(w - 1, cells.maxOf { it % w } + BAND + 1)
            val t = max(0, cells.minOf { it / w } - BAND - 1)
            val b = min(h - 1, cells.maxOf { it / w } + BAND + 1)
            val (cols, rows) = r - l + 1 to b - t + 1
            if (cols < 4 || rows < 4) return null
            fun board(i: Int) = (t + i / cols) * w + l + i % cols
            val far = IntArray(cols * rows) { -1 }
            val queue = IntArray(cols * rows)
            var (head, tail) = 0 to 0
            for (i in cells) ((i / w - t) * cols + i % w - l).let { far[it] = 0; queue[tail++] = it }
            while (head < tail) {
                val i = queue[head++]
                if (far[i] >= BAND) continue
                eachBeside(i, cols, rows) { j -> if (far[j] < 0) { far[j] = far[i] + 1; queue[tail++] = j } }
            }
            val tells = BooleanArray(far.size) { far[it] > 0 && !skip[board(it)] }
            // What belongs together: from one cell to the next, an area changes only little.
            val area = IntArray(far.size) { -1 }
            val areas = ArrayList<Area>()
            var beside = 0
            for (start in tells.indices) {
                if (!tells[start]) continue
                if (far[start] == 1) beside++
                if (area[start] >= 0) continue
                head = 0
                tail = 0
                queue[tail++] = start
                area[start] = areas.size
                val found = Area(areas.size)
                while (head < tail) {
                    val i = queue[head++]
                    if (far[i] <= 2) found.add(colour[board(i)])
                    if (far[i] == 1) found.touches++
                    eachBeside(i, cols, rows) { j ->
                        if (tells[j] && area[j] < 0 && PageGuess.apart(colour[board(i)], colour[board(j)]) < STEP) { area[j] = areas.size; queue[tail++] = j }
                    }
                }
                found.size = tail
                areas += found
            }
            if (beside == 0) return null
            val known = areas.filter { it.touches >= max(7, beside / 150) && it.size >= 45 }.sortedByDescending { it.touches }
            if (known.sumOf { it.touches } < beside * 0.66f) return null
            if (isRough(colour, tells, area, known.mapTo(HashSet()) { it.name }, cols, rows, ::board)) return null
            // The same area on another side.
            val group = IntArray(areas.size) { -1 }
            val groups = ArrayList<ArrayList<Area>>()
            for (one in known) {
                val same = groups.indices.filter { g -> groups[g].any { it.isLike(one) } }
                if (same.isEmpty()) {
                    if (groups.size < MOST) groups += arrayListOf(one)
                    continue
                }
                groups[same[0]] += one
                for (g in same.drop(1).reversed()) groups[same[0]] += groups.removeAt(g)
            }
            // A thin line doesn't reach into the gap by itself, but it goes on if it comes out again.
            val wide = groups.size
            for (one in areas) if (one !in known && one.touches in 2..40 && one.size >= 24) {
                val same = (wide until groups.size).firstOrNull { g -> groups[g].any { it.isLike(one) } }
                if (same != null) groups[same] += one else if (groups.size < 2 * MOST) groups += arrayListOf(one)
            }
            for ((g, members) in groups.withIndex()) for (one in members) group[one.name] = g
            val belongs = IntArray(far.size) { if (area[it] >= 0) group[area[it]] else -1 }
            closeUp(belongs, BooleanArray(far.size) { far[it] == 1 && skip[board(it)] }, cols, rows)
            val across = bridges(far, belongs, groups.size, cols, rows)
            val fields = groups.indices.toList().mapAtOnce { g ->
                // Not the single cell beside the gap counts, but what it looks like around there.
                val kind = ByteArray(far.size) { i -> if (far[i] == 0) OPEN.toByte() else if (far[i] == 1 && area[i] >= 0 && group[area[i]] >= 0) FIXED.toByte() else 0 }
                val mine = Array(4) { FloatArray(far.size) }
                for (i in kind.indices) if (kind[i].toInt() == FIXED && group[area[i]] == g) {
                    val (cx, cy) = i % cols to i / cols
                    var n = 0
                    for (y in max(0, cy - 3)..min(rows - 1, cy + 3)) for (x in max(0, cx - 3)..min(cols - 1, cx + 3)) {
                        val j = y * cols + x
                        if (area[j] < 0 || group[area[j]] != g) continue
                        val c = colour[board(j)]
                        for (k in 0..2) mine[k][i] += (c shr (16 - 8 * k) and 255).toFloat()
                        n++
                    }
                    for (k in 0..2) mine[k][i] /= max(1, n).toFloat()
                    mine[3][i] = 1f
                }
                for (field in mine) even(field, kind, cols, rows)
                mine + FloatArray(far.size) { if (across[it] == g) 1f else 0f }
            }
            return PageAreas(l, t, cols, rows, fields, wide)
        }

        /** What is [written] beside the gap belongs to the area it stands on, if that is the same on both sides of it. */
        private fun closeUp(group: IntArray, written: BooleanArray, cols: Int, rows: Int) {
            for (start in written.indices) {
                if (!written[start]) continue
                val cells = arrayListOf(start)
                written[start] = false
                var on = -1
                var head = 0
                var several = false
                while (head < cells.size) {
                    val (x, y) = cells[head] % cols to cells[head] / cols
                    head++
                    for (ny in max(0, y - 1)..min(rows - 1, y + 1)) for (nx in max(0, x - 1)..min(cols - 1, x + 1)) {
                        val j = ny * cols + nx
                        if (written[j]) { written[j] = false; cells += j }
                        if (group[j] >= 0) { if (on >= 0 && group[j] != on) several = true; on = group[j] }
                    }
                }
                if (!several && on >= 0) for (i in cells) group[i] = on
            }
        }

        /** Bars, stripes and other narrow areas that end at the gap and go on right across from there: which one each open cell belongs to, or -1. */
        private fun bridges(far: IntArray, group: IntArray, groups: Int, cols: Int, rows: Int): IntArray {
            val across = IntArray(far.size) { -1 }
            if (groups < 2) return across
            // Where each of them touches the gap, piece by piece.
            class Side(val group: Int, val one: Int, val two: Int, val dx: Float, val dy: Float) { val long = away(one, two, cols) + 1 }
            val sides = ArrayList<Side>()
            val seen = BooleanArray(far.size)
            for (start in far.indices) {
                if (far[start] != 1 || group[start] < 0 || seen[start]) continue
                val cells = arrayListOf(start)
                seen[start] = true
                var head = 0
                while (head < cells.size) {
                    val i = cells[head++]
                    val (x, y) = i % cols to i / cols
                    for (ny in max(0, y - 2)..min(rows - 1, y + 2)) for (nx in max(0, x - 2)..min(cols - 1, x + 2)) {
                        val j = ny * cols + nx
                        if (far[j] == 1 && group[j] == group[i] && !seen[j]) { seen[j] = true; cells += j }
                    }
                }
                if (cells.size < 2) continue
                val one = cells.maxBy { away(it, start, cols) }
                val two = cells.maxBy { away(it, one, cols) }
                // Which way it runs into the gap.
                var (sx, sy) = 0f to 0f
                var n = 0
                val (mx, my) = (one % cols + two % cols) / 2 to (one / cols + two / cols) / 2
                for (y in max(0, my - 12)..min(rows - 1, my + 12)) for (x in max(0, mx - 12)..min(cols - 1, mx + 12)) {
                    val j = y * cols + x
                    if (group[j] == group[start] && far[j] in 5..12) { sx += x; sy += y; n++ }
                }
                val (dx, dy) = if (n < 6) 0f to 0f else mx - sx / n to my - sy / n
                val size = kotlin.math.hypot(dx, dy).coerceAtLeast(0.01f)
                sides += Side(group[start], one, two, dx / size, dy / size)
            }
            val pairs = ArrayList<Triple<Float, Side, Side>>()
            for (a in sides) for (b in sides) {
                if (a === b || a.group != b.group || a.one > b.one || min(a.long, b.long) < 0.45f * max(a.long, b.long)) continue
                val gap = (min(away(a.one, b.one, cols) + away(a.two, b.two, cols), away(a.one, b.two, cols) + away(a.two, b.one, cols))) / 2
                val short = min(a.long, b.long)
                if (gap < short * 0.8f || gap > (if (short < 14) 200f else 2.6f * short)) continue
                if (short < 14) {
                    // A line has to aim at where it comes out.
                    val (vx, vy) = (b.one % cols + b.two % cols - a.one % cols - a.two % cols) / 2f to (b.one / cols + b.two / cols - a.one / cols - a.two / cols) / 2f
                    val size = kotlin.math.hypot(vx, vy).coerceAtLeast(0.01f)
                    if (a.dx * vx + a.dy * vy < 0.93f * size || b.dx * vx + b.dy * vy > -0.93f * size) continue
                }
                pairs += Triple(gap / min(a.long, b.long) + min(a.long, b.long) / 200, a, b)
            }
            // What most of the surroundings belong to is behind the rest.
            for ((_, a, b) in pairs.sortedWith(compareBy({ it.second.group == 0 }, { it.first }))) {
                val straight = away(a.one, b.one, cols) + away(a.two, b.two, cols) <= away(a.one, b.two, cols) + away(a.two, b.one, cols)
                val (c, d) = if (straight) b.one to b.two else b.two to b.one
                val corners = intArrayOf(a.one, a.two, d, c)
                val inside = ArrayList<Int>()
                for (y in corners.minOf { it / cols }..corners.maxOf { it / cols }) for (x in corners.minOf { it % cols }..corners.maxOf { it % cols }) {
                    var (plus, minus) = false to false
                    for (k in 0..3) {
                        val (p, q) = corners[k] to corners[(k + 1) % 4]
                        val turn = (q % cols - p % cols) * (y - p / cols) - (q / cols - p / cols) * (x - p % cols)
                        if (turn > 0) plus = true
                        if (turn < 0) minus = true
                    }
                    if (!(plus && minus)) inside += y * cols + x
                }
                // Only over the gap, and only where nothing else goes on already.
                if (inside.isEmpty() || inside.count { far[it] != 0 } > inside.size * 0.3f || inside.any { across[it] >= 0 && across[it] != a.group }) continue
                for (i in inside) if (far[i] == 0) across[i] = a.group
            }
            return across
        }

        private fun away(i: Int, j: Int, cols: Int) = kotlin.math.hypot((i % cols - j % cols).toFloat(), (i / cols - j / cols).toFloat())

        private class Area(val name: Int) {
            var touches = 0
            var size = 0
            private var n = 0
            private val sum = LongArray(3)

            fun add(c: Int) { for (k in 0..2) sum[k] += (c shr (16 - 8 * k) and 255).toLong(); n++ }

            private fun mean(k: Int) = sum[k] / max(1, n).toFloat()

            /** Of the same colour, if perhaps not as bright. */
            fun isLike(other: Area): Boolean {
                val (one, two) = (0..2).sumOf { mean(it).toDouble() }.toFloat() / 3 + 1 to (0..2).sumOf { other.mean(it).toDouble() }.toFloat() / 3 + 1
                val apart = (0..2).sumOf { abs(mean(it) - other.mean(it)).toDouble() }
                if (apart < 26) return true
                if (max(one, two) > 1.5f * min(one, two)) return false
                val hue = (0..2).sumOf { abs(mean(it) / one - other.mean(it) / two).toDouble() }
                return hue < 0.16 && apart < 90
            }
        }

        private inline fun eachBeside(i: Int, cols: Int, rows: Int, what: (Int) -> Unit) {
            val (x, y) = i % cols to i / cols
            if (x > 0) what(i - 1)
            if (x < cols - 1) what(i + 1)
            if (y > 0) what(i - cols)
            if (y < rows - 1) what(i + cols)
        }

        /** A photo has small differences everywhere. */
        private fun isRough(colour: IntArray, tells: BooleanArray, area: IntArray, known: Set<Int>, cols: Int, rows: Int, board: (Int) -> Int): Boolean {
            var (sum, n) = 0L to 0
            for (y in 2 until rows - 2) for (x in 2 until cols - 2) {
                val i = y * cols + x
                if (!tells[i] || area[i] !in known) continue
                val four = intArrayOf(i - 2, i + 2, i - 2 * cols, i + 2 * cols)
                if (four.any { !tells[it] || area[it] != area[i] }) continue
                var off = 0
                for (k in 0..2) {
                    val shift = 16 - 8 * k
                    off += abs(4 * (colour[board(i)] shr shift and 255) - four.sumOf { colour[board(it)] shr shift and 255 })
                }
                sum += off / 4
                n++
            }
            return n > 40 && sum > n * 11L
        }

        /** Fills the open cells so that each is the mean of those beside it: first roughly, and then more and more finely. */
        private fun even(field: FloatArray, kind: ByteArray, cols: Int, rows: Int) {
            if (cols > 6 && rows > 6) {
                val (hc, hr) = (cols + 1) / 2 to (rows + 1) / 2
                val half = FloatArray(hc * hr)
                val kinds = ByteArray(hc * hr)
                for (y in 0 until hr) for (x in 0 until hc) {
                    var (sum, n) = 0f to 0
                    var open = false
                    for (dy in 0..1) for (dx in 0..1) {
                        val i = min(rows - 1, 2 * y + dy) * cols + min(cols - 1, 2 * x + dx)
                        if (kind[i].toInt() == FIXED) { sum += field[i]; n++ }
                        if (kind[i].toInt() == OPEN) open = true
                    }
                    val i = y * hc + x
                    if (n > 0) { half[i] = sum / n; kinds[i] = FIXED.toByte() } else if (open) kinds[i] = OPEN.toByte()
                }
                even(half, kinds, hc, hr)
                for (i in field.indices) if (kind[i].toInt() == OPEN) field[i] = half[i / cols / 2 * hc + i % cols / 2]
            }
            val open = kind.indices.filter { kind[it].toInt() == OPEN }.toIntArray()
            repeat(if (cols * rows < 2000) 60 else 26) {
                for (i in open) {
                    val (x, y) = i % cols to i / cols
                    var (sum, n) = 0f to 0
                    if (x > 0 && kind[i - 1] > 0) { sum += field[i - 1]; n++ }
                    if (x < cols - 1 && kind[i + 1] > 0) { sum += field[i + 1]; n++ }
                    if (y > 0 && kind[i - cols] > 0) { sum += field[i - cols]; n++ }
                    if (y < rows - 1 && kind[i + cols] > 0) { sum += field[i + cols]; n++ }
                    if (n > 0) field[i] += (sum / n - field[i]) * 1.55f
                }
            }
        }
    }
}
