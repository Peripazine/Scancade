package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// This file is the same in both apps.

/** Straight lines on a page, and how they go on behind something that hides a part of them. */
internal object PageRules {

    /** One straight line: where it begins and ends, which way it runs, and how thick it is. */
    private class Rule(val x: Float, val y: Float, val dx: Float, val dy: Float, val long: Float, val thick: Float, val colour: Int)

    /**
     * Sets [from] for every hidden cell of a line that goes on at the other side: the cell of the same line that goes
     * there. [slots] says where in that list a cell is, [stands] is what is printed and [letters] what is written.
     */
    fun carryOn(colour: IntArray, stands: BooleanArray, letters: BooleanArray, hidden: BooleanArray, slots: IntArray, w: Int, h: Int, from: IntArray) {
        for (rule in find(colour, stands, letters, w, h)) {
            goOn(rule, 1, colour, hidden, slots, w, h, from)
            goOn(rule, -1, colour, hidden, slots, w, h, from)
        }
    }

    private fun find(colour: IntArray, stands: BooleanArray, letters: BooleanArray, w: Int, h: Int): List<Rule> {
        val rules = ArrayList<Rule>()
        val rest = BooleanArray(w * h)
        pieces(colour, BooleanArray(w * h) { stands[it] && !letters[it] }, w, h, rules, rest)
        // The lines of a table or a frame hang together: they are taken apart into those across and those down.
        if (rest.any { it }) for (down in listOf(false, true)) pieces(colour, runs(colour, rest, w, h, down), w, h, rules, null)
        return rules.sortedByDescending { it.long }.take(60)
    }

    /** Only what is part of a long, narrow run of cells, across or [down], that looks different from what is on both sides of it. */
    private fun runs(colour: IntArray, of: BooleanArray, w: Int, h: Int, down: Boolean): BooleanArray {
        val found = BooleanArray(of.size)
        val least = max(w, h) / 45
        val aside = intArrayOf(4, max(6, max(w, h) / 110))
        fun isNarrow(i: Int): Boolean {
            val at = if (down) i % w else i / w
            val last = if (down) w - 1 else h - 1
            val step = if (down) 1 else w
            return aside.any { d ->
                at - d >= 0 && at + d <= last && PageGuess.apart(colour[i], colour[i - d * step]) > INK && PageGuess.apart(colour[i], colour[i + d * step]) > INK
            }
        }
        val (lines, long) = if (down) w to h else h to w
        for (line in 0 until lines) {
            fun cell(t: Int) = if (down) t * w + line else line * w + t
            var t = 0
            while (t < long) {
                val begin = t
                while (t < long && of[cell(t)] && isNarrow(cell(t))) t++
                if (t - begin >= least) for (k in begin until t) found[cell(k)] = true
                t++
            }
        }
        return found
    }

    /** Adds the straight lines among the pieces of [of] to [rules]. What is long, but not straight, goes into [rest]. */
    private fun pieces(colour: IntArray, of: BooleanArray, w: Int, h: Int, rules: ArrayList<Rule>, rest: BooleanArray?) {
        val dim = max(w, h)
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        for (start in of.indices) {
            if (!of[start] || seen[start]) continue
            var (head, tail) = 0 to 0
            queue[tail++] = start
            seen[start] = true
            var (sx, sy) = 0.0 to 0.0
            var (xx, yy, xy) = Triple(0.0, 0.0, 0.0)
            var (r, g, b) = Triple(0L, 0L, 0L)
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % w to i / w
                sx += x; sy += y; xx += x.toDouble() * x; yy += y.toDouble() * y; xy += x.toDouble() * y
                r += colour[i] shr 16 and 255; g += colour[i] shr 8 and 255; b += colour[i] and 255
                for (dy in -1..1) for (dx in -1..1) {
                    if (x + dx !in 0 until w || y + dy !in 0 until h) continue
                    val j = i + dy * w + dx
                    if (of[j] && !seen[j]) { seen[j] = true; queue[tail++] = j }
                }
            }
            if (tail < dim / 25) continue
            // Which way it runs, and how far it spreads along that way and across it.
            val (mx, my) = sx / tail to sy / tail
            val (a, c, d) = Triple(xx / tail - mx * mx, xy / tail - mx * my, yy / tail - my * my)
            val root = sqrt((a - d) * (a - d) / 4 + c * c)
            val most = (a + d) / 2 + root
            val least = max(0.0, (a + d) / 2 - root)
            val long = sqrt(12 * most).toFloat()
            val thick = tail / max(1f, long)
            if (long < dim / 25f || thick > dim / 60f || long < 8 * thick || sqrt(12 * least) > thick * 1.6 + 1.5) {
                if (rest != null) for (k in 0 until tail) rest[queue[k]] = true
                continue
            }
            val size = if (abs(c) > 1e-9) hypot(most - d, c) else 1.0
            val (ux, uy) = if (abs(c) > 1e-9) (most - d) / size to c / size else if (a >= d) 1.0 to 0.0 else 0.0 to 1.0
            rules += Rule(mx.toFloat(), my.toFloat(), ux.toFloat(), uy.toFloat(), long, thick, ((r / tail).toInt() shl 16) or ((g / tail).toInt() shl 8) or (b / tail).toInt())
        }
    }

    private fun goOn(rule: Rule, way: Int, colour: IntArray, hidden: BooleanArray, slots: IntArray, w: Int, h: Int, from: IntArray) {
        val (dx, dy) = rule.dx * way to rule.dy * way
        fun cell(t: Float, across: Float): Int {
            val x = (rule.x + dx * t - dy * across).roundToInt()
            val y = (rule.y + dy * t + dx * across).roundToInt()
            return if (x in 0 until w && y in 0 until h) y * w + x else -1
        }
        // Where it vanishes behind something.
        val end = rule.long / 2
        var begins = -1f
        for (k in -4..5) cell(end + k, 0f).let { if (begins < 0 && it >= 0 && hidden[it]) begins = end + k }
        if (begins < 0) return
        var t = begins
        while (true) {
            val i = cell(t, 0f)
            // It may end at the margin or at the edge of the page: nobody can tell.
            if (i < 0) return
            if (!hidden[i]) break
            t += 1f
        }
        val ends = t
        // On the other side the same line has to come out again. How far it is off there, and how far on this side:
        val away = rule.thick / 2 + 4 + (ends - begins) * 0.03f
        fun off(at: Int): Float? {
            var (sum, n) = 0f to 0
            var rows = 0
            for (k in 0..11) {
                var here = false
                var across = -away
                while (across <= away) {
                    val i = cell(at + k.toFloat(), across)
                    if (i >= 0 && !hidden[i] && PageGuess.apart(colour[i], rule.colour) < 110) { sum += across; n++; here = true }
                    across += 0.5f
                }
                if (here) rows++
            }
            return if (rows < 9 || n > 12 * 2 * (rule.thick * 1.7f + 3)) null else sum / n
        }
        val there = off(ends.roundToInt() + 3 + rule.thick.toInt()) ?: return
        val here = off(begins.roundToInt() - 16 - rule.thick.toInt()) ?: return
        val side = rule.thick / 2 + 2.5f
        val usable = max(3f, min(rule.long - 14 - rule.thick, 160f))
        t = begins - 2
        while (t <= ends + 2) {
            val share = ((t - begins) / max(1f, ends - begins)).coerceIn(0f, 1f)
            val from0 = begins - 6 - rule.thick
            val source = from0 - (t - from0).coerceAtLeast(0f) % usable
            var across = -side
            while (across <= side) {
                val to = cell(t, across + here + (there - here) * share)
                if (to >= 0 && slots[to] >= 0) {
                    val at = cell(source, across + here)
                    if (at >= 0 && !hidden[at]) from[slots[to]] = at
                }
                across += 0.5f
            }
            t += 0.5f
        }
    }

    /** So many cells beside a gap something has to go on for what is in the gap to belong to it. */
    private const val BESIDE = 3

    /** Takes what was brought from elsewhere, but leads to nothing that can be seen beside the gap, away again. */
    fun dropStray(colour: IntArray, hidden: BooleanArray, letters: BooleanArray, cells: IntArray, slots: IntArray, plain: IntArray, w: Int, h: Int, from: IntArray) {
        fun ink(slot: Int) = from[slot] >= 0 && PageGuess.apart(colour[from[slot]], plain[slot]) > INK
        val seen = BooleanArray(from.size)
        val queue = IntArray(cells.size)
        for (start in cells) {
            val first = slots[start]
            if (seen[first] || !ink(first)) continue
            var (head, tail) = 0 to 0
            queue[tail++] = start
            seen[first] = true
            var leads = 0
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % w to i / w
                var here = false
                for (ny in max(0, y - BESIDE)..min(h - 1, y + BESIDE)) for (nx in max(0, x - BESIDE)..min(w - 1, x + BESIDE)) {
                    val j = ny * w + nx
                    if (slots[j] < 0) {
                        if (!here && !hidden[j] && !letters[j] && PageGuess.apart(colour[j], colour[from[slots[i]]]) < INK) here = true
                    } else if (abs(nx - x) <= 1 && abs(ny - y) <= 1 && !seen[slots[j]] && ink(slots[j])) {
                        seen[slots[j]] = true
                        queue[tail++] = j
                    }
                }
                if (here) leads++
            }
            if (leads < 2) for (k in 0 until tail) from[slots[queue[k]]] = -1
        }
    }

    private const val INK = 45
}
