package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/**
 * A letter that is put on a page whose longer side is about [SheetPiece.LOOK_DIM]. It is taken from the box at ([left], [top]),
 * where [cells] says which pixels belong to it, and goes [dx] to the right and [dy] down from there. [ground] is
 * the colour of the paper right around it, if that isn't the one of the page.
 */
internal class Stamp(val left: Int, val top: Int, val w: Int, val h: Int, val cells: BooleanArray, val dx: Float = 0f, val dy: Float = 0f, val ground: FloatArray? = null) {
    val x get() = left + dx.roundToInt()
    val y get() = top + dy.roundToInt()

    /** Whether most of another one is under this one. */
    fun covers(other: Stamp): Boolean {
        val across = min(x + w, other.x + other.w) - max(x, other.x)
        val down = min(y + h, other.y + other.h) - max(y, other.y)
        return across > 0 && down > 0 && across * down > 0.5f * other.w * other.h
    }
}

/** The letters that are put on a page of [w] x [h], to be asked for each place on it. Nothing is taken from the [rim] of a thing. */
internal class PageStamps(private val w: Int, private val h: Int, val all: List<Stamp>, rim: BooleanArray) {

    private val left = (all.minOfOrNull { it.x } ?: 0) - RIM
    private val top = (all.minOfOrNull { it.y } ?: 0) - RIM
    private val cols = if (all.isEmpty()) 0 else all.maxOf { it.x + it.w } + RIM - left
    private val rows = if (all.isEmpty()) 0 else all.maxOf { it.y + it.h } + RIM - top

    /** For each pixel the letter there, counted from 1, and how much of it counts, in quarters. */
    private val which = IntArray(cols * rows)

    init {
        for ((n, stamp) in all.withIndex()) for (y in 0 until stamp.h) for (x in 0 until stamp.w) {
            if (!stamp.cells[y * stamp.w + x]) continue
            val (cx, cy) = stamp.x + x - left to stamp.y + y - top
            for (oy in -RIM..RIM) for (ox in -RIM..RIM) {
                val (fromX, fromY) = stamp.left + x + ox to stamp.top + y + oy
                if (fromX !in 0 until w || fromY !in 0 until h || rim[fromY * w + fromX]) continue
                val much = when (max(abs(ox), abs(oy))) { 0 -> 4; 1 -> 3; else -> 1 }
                val i = (cy + oy) * cols + cx + ox
                if (much > which[i] and 7) which[i] = ((n + 1) shl 3) or much
            }
        }
    }

    /** The letter at a place on the page, from 0 to 1, or null; [share] gets how much of it counts there. */
    fun at(u: Double, v: Double, share: FloatArray): Stamp? {
        val (x, y) = (u * w).toInt() - left to (v * h).toInt() - top
        if (x < 0 || y < 0 || x >= cols || y >= rows) return null
        val there = which[y * cols + x]
        if (there == 0) return null
        share[0] = (there and 7) / 4f
        return all[(there shr 3) - 1]
    }

    private companion object {
        const val RIM = 2
    }
}

/**
 * What can be seen of a page although it is marked, because whoever marked a thing painted over its edge: the
 * [letters] there, [parts] of others that stick out from under the thing, and which pixels are [unseen] in the end. [rim] is
 * where the colour of the thing runs into the paper.
 */
internal class SeenAnyway private constructor(val letters: List<Stamp>, val parts: List<Stamp>, val marked: BooleanArray, val unseen: BooleanArray, val rim: BooleanArray) {

    companion object {
        /** The [page] is without shadow, and [paper] is its colour. */
        fun of(page: Pixels, mask: PageMask, paper: PaperField): SeenAnyway {
            val (w, h) = page.w to page.h
            val hidden = BooleanArray(w * h) { mask.at((it % w + 0.5f) / w, (it / w + 0.5f) / h) > 0.2f }
            val nothing = SeenAnyway(emptyList(), emptyList(), hidden, hidden, BooleanArray(w * h))
            if (PaperField.isCover(paper)) return nothing
            var (l, t) = w to h
            var (r, b) = 0 to 0
            for (i in hidden.indices) if (hidden[i]) { l = min(l, i % w); r = max(r, i % w); t = min(t, i / w); b = max(b, i / w) }
            if (r < l) return nothing
            l = max(0, l - AROUND); t = max(0, t - AROUND); r = min(w, r + AROUND + 1); b = min(h, b + AROUND + 1)
            val (cols, rows) = r - l to b - t
            // How bright each pixel is beside the paper, and whether it has the paper's colour.
            val share = FloatArray(cols * rows)
            val grey = BooleanArray(cols * rows)
            // The same without its neighbours, to tell letters apart that nearly touch.
            val sharp = FloatArray(cols * rows)
            /** Whether a pixel alone has a colour that the paper doesn't have. */
            val tinted = BooleanArray(cols * rows)
            (0 until rows).chunked(32).mapAtOnce { some ->
                for (y in some) for (x in 0 until cols) {
                    var (low, high) = 9f to 0f
                    var sum = 0f
                    var own = 0f
                    var (least, most) = 9f to 0f
                    for (k in 0..2) {
                        var here = 0
                        var n = 0
                        for (py in max(0, t + y - 1)..min(h - 1, t + y + 1)) for (px in max(0, l + x - 1)..min(w - 1, l + x + 1)) { here += (page.argb[py * w + px] shr (16 - 8 * k)) and 255; n++ }
                        val plain = paper.at((l + x + 0.5f) / w, (t + y + 0.5f) / h, k).coerceAtLeast(24f)
                        val part = here / n / plain
                        val alone = ((page.argb[(t + y) * w + l + x] shr (16 - 8 * k)) and 255) / plain
                        own += alone
                        least = min(least, alone)
                        most = max(most, alone)
                        low = min(low, part)
                        high = max(high, part)
                        sum += part
                    }
                    share[y * cols + x] = sum / 3
                    sharp[y * cols + x] = own / 3
                    tinted[y * cols + x] = most - least > 0.1f
                    grey[y * cols + x] = high - low < 0.075f && sum / 3 in 0.58f..1.2f
                }
            }
            // Paper that is reached from outside without crossing an edge is really there.
            val open = BooleanArray(cols * rows)
            val queue = IntArray(cols * rows)
            var (head, tail) = 0 to 0
            for (i in open.indices) if (!hidden[(t + i / cols) * w + l + i % cols] && grey[i] && share[i] > 0.82f) { open[i] = true; queue[tail++] = i }
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % cols to i / cols
                for (side in 0..3) {
                    val (nx, ny) = x + STEPS[side] to y + STEPS[side + 1]
                    if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) continue
                    val j = ny * cols + nx
                    if (!open[j] && grey[j] && abs(share[j] - share[i]) < 0.03f) { open[j] = true; queue[tail++] = j }
                }
            }
            // What is dark on it, or has another colour, piece by piece. The soft edges of letters belong to none.
            val name = IntArray(cols * rows)
            fun isSolid(i: Int) = !open[i] && sharp[i] < 0.74f || !open[i] && !grey[i] && sharp[i] > 0.74f && share[i] > 0.74f
            class Piece(val name: Int, val cells: IntArray, val left: Int, val top: Int, val right: Int, val bottom: Int, val marked: Int) { val h get() = bottom - top + 1; val w get() = right - left + 1 }
            val pieces = ArrayList<Piece>()
            for (start in name.indices) {
                if (!isSolid(start) || name[start] != 0) continue
                head = 0; tail = 0
                queue[tail++] = start
                name[start] = pieces.size + 1
                var (left, right) = start % cols to start % cols
                var (top, bottom) = start / cols to start / cols
                var marked = 0
                while (head < tail) {
                    val i = queue[head++]
                    val (x, y) = i % cols to i / cols
                    left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
                    if (hidden[(t + y) * w + l + x]) marked++
                    for (side in 0..3) {
                        val (nx, ny) = x + STEPS[side] to y + STEPS[side + 1]
                        if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) continue
                        val j = ny * cols + nx
                        if (name[j] == 0 && isSolid(j)) { name[j] = pieces.size + 1; queue[tail++] = j }
                    }
                }
                pieces += Piece(pieces.size + 1, queue.copyOf(tail), left, top, right, bottom, marked)
            }
            // Letters are as high as those that aren't marked.
            val most = max(w, h) * 0.05f
            fun isInk(piece: Piece) = piece.cells.any { share[it] < 0.62f }
            val heights = pieces.filter { it.marked == 0 && it.h in 6..most.toInt() && it.w < 4 * it.h && isInk(it) }.map { it.h }.sorted()
            val thing = pieces.filter { it.marked > 0 && (it.h > most || it.w > 2 * most || it.cells.size > most * most) }
            if (heights.size < 6 || thing.isEmpty()) return nothing
            // Where a thing doesn't stand out from the page, nothing is certain.
            val all = hidden.count { it }
            if (thing.sumOf { it.marked } < all * 0.3f) return nothing
            val (low, high) = heights[heights.size / 5] * 0.7f to heights[heights.size * 19 / 20] * 1.25f
            val things = BooleanArray(pieces.size + 1).also { for (one in thing) it[one.name] = true }
            /** Whether there is paper all around, and not the thing. */
            fun isFree(piece: Piece): Boolean {
                var (around, free) = 0 to 0
                for (i in piece.cells) {
                    val (x, y) = i % cols to i / cols
                    if (x < 4 || y < 4 || x >= cols - 4 || y >= rows - 4) return false
                    for (side in 0..3) {
                        if (name[i + STEPS[side] + STEPS[side + 1] * cols] == piece.name) continue
                        around++
                        for (far in 1..4) {
                            val j = i + (STEPS[side] + STEPS[side + 1] * cols) * far
                            if (far < 3 && things[name[j]]) return false
                            if (open[j] || name[j] != 0) { free++; break }
                        }
                    }
                }
                return free > around * 0.6f
            }
            val kept = pieces.filter { it.marked > 0 && it.h <= high && it.h >= low && it.w <= 5 * high && isInk(it) && isFree(it) }.toMutableList()
            // With their dots and commas.
            kept += pieces.filter { small -> small.marked > 0 && small.h < low && small.cells.size >= 3 && isInk(small) && isFree(small) && kept.any { it.left - high / 2 < small.right && it.right + high / 2 > small.left && it.top - high / 2 < small.bottom && it.bottom + high / 3 > small.top } }
            val unseen = hidden.copyOf()
            val body = thick(cols, rows) { isSolid(it) }
            for (i in open.indices) if (!body[i] && !(name[i] != 0 && things[name[i]] && isFar(body, i, cols, rows))) unseen[(t + i / cols) * w + l + i % cols] = false
            // What sticks out from under the thing, in line with letters, is a part of one.
            val lines = kept + pieces.filter { it.marked == 0 && it.h in low.toInt()..high.toInt() && it.w <= 5 * high && isInk(it) }
            val parts = ArrayList<Piece>()
            val part = IntArray(cols * rows)
            for (start in part.indices) {
                if (part[start] != 0 || body[start] || name[start] == 0 || !things[name[start]] || sharp[start] > 0.74f || !hidden[(t + start / cols) * w + l + start % cols]) continue
                head = 0; tail = 0
                queue[tail++] = start
                part[start] = 1
                var (left, right) = start % cols to start % cols
                var (top, bottom) = start / cols to start / cols
                while (head < tail) {
                    val i = queue[head++]
                    val (x, y) = i % cols to i / cols
                    left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
                    for (side in 0..3) {
                        val (nx, ny) = x + STEPS[side] to y + STEPS[side + 1]
                        if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) continue
                        val j = ny * cols + nx
                        if (part[j] == 0 && !body[j] && name[j] != 0 && sharp[j] < 0.74f) { part[j] = 1; queue[tail++] = j }
                    }
                }
                val piece = Piece(0, queue.copyOf(tail), left, top, right, bottom, tail)
                if (tail >= 6 && piece.h <= high && piece.w <= 3 * high && isInk(piece) && lines.any { it.left - 1.6f * it.h < right && it.right + 1.6f * it.h > left && top > it.top - 0.5f * it.h && bottom < it.bottom + 0.5f * it.h }) parts += piece
            }
            val rim = BooleanArray(w * h)
            // A small thing may be so close to a letter that both are in its soft edge.
            val small = BooleanArray(pieces.size + 1)
            for (one in pieces) if (one.marked > 0 && !things[one.name] && (one.h > high || one.w > 5 * high)) small[one.name] = true
            for (i in name.indices) {
                if (small[name[i]]) rim[(t + i / cols) * w + l + i % cols] = true
                if (name[i] != 0 || !tinted[i]) continue
                val (x, y) = i % cols to i / cols
                val isBeside = (max(0, y - 1)..min(rows - 1, y + 1)).any { ny -> (max(0, x - 1)..min(cols - 1, x + 1)).any { nx -> things[name[ny * cols + nx]] || small[name[ny * cols + nx]] } }
                if (isBeside) rim[(t + y) * w + l + x] = true
            }
            val letters = (kept + parts).map { piece ->
                val cells = BooleanArray(piece.w * piece.h)
                for (i in piece.cells) {
                    val (x, y) = i % cols to i / cols
                    cells[(y - piece.top) * piece.w + x - piece.left] = true
                    for (ny in max(0, y - 2)..min(rows - 1, y + 2)) for (nx in max(0, x - 2)..min(cols - 1, x + 2)) { val i = (t + ny) * w + l + nx; if (!rim[i]) unseen[i] = false }
                }
                Stamp(l + piece.left, t + piece.top, piece.w, piece.h, cells, ground = around(page, l + piece.left, t + piece.top, piece.w, piece.h) { x, y ->
                    val (cx, cy) = x - l to y - t
                    cx in 0 until cols && cy in 0 until rows && grey[cy * cols + cx] && share[cy * cols + cx] > 0.74f
                })
            }
            return SeenAnyway(letters.take(kept.size), letters.drop(kept.size), hidden, unseen, rim)
        }

        /** What is left of a shape without its thin parts, and a little more all around. */
        private fun thick(w: Int, h: Int, isIn: (Int) -> Boolean): BooleanArray {
            // First how far it goes on to the left and right, then up and down.
            fun within(has: (Int) -> Boolean, reach: Int, all: Boolean): BooleanArray {
                val across = BooleanArray(w * h)
                val sums = IntArray(max(w, h) + 1)
                for (y in 0 until h) {
                    for (x in 0 until w) sums[x + 1] = sums[x] + if (has(y * w + x)) 1 else 0
                    for (x in 0 until w) { val (a, b) = max(0, x - reach) to min(w, x + reach + 1); across[y * w + x] = if (all) sums[b] - sums[a] == b - a else sums[b] > sums[a] }
                }
                val both = BooleanArray(w * h)
                for (x in 0 until w) {
                    for (y in 0 until h) sums[y + 1] = sums[y] + if (across[y * w + x]) 1 else 0
                    for (y in 0 until h) { val (a, b) = max(0, y - reach) to min(h, y + reach + 1); both[y * w + x] = if (all) sums[b] - sums[a] == b - a else sums[b] > sums[a] }
                }
                return both
            }
            val core = within(isIn, THIN, true)
            return within({ core[it] }, THIN + 3, false)
        }

        /** Whether the thick part of the thing is too far away for it to be a letter that sticks out. */
        private fun isFar(body: BooleanArray, i: Int, cols: Int, rows: Int): Boolean {
            val (x, y) = i % cols to i / cols
            for (oy in -FAR..FAR step 6) for (ox in -FAR..FAR step 6) if (x + ox in 0 until cols && y + oy in 0 until rows && body[(y + oy) * cols + x + ox]) return false
            return true
        }

        /** The colour of the paper right around a letter, as it is where [open] says so. */
        private fun around(page: Pixels, left: Int, top: Int, w: Int, h: Int, open: (Int, Int) -> Boolean): FloatArray {
            val sums = LongArray(3)
            var n = 0
            for (y in max(0, top - 3) until min(page.h, top + h + 3)) for (x in max(0, left - 3) until min(page.w, left + w + 3)) {
                if (!open(x, y)) continue
                val c = page.argb[y * page.w + x]
                for (k in 0..2) sums[k] += ((c shr (16 - 8 * k)) and 255).toLong()
                n++
            }
            return FloatArray(3) { if (n == 0) 235f else sums[it] / n.toFloat() }
        }

        private val STEPS = intArrayOf(1, 0, -1, 0, 1)
        private const val AROUND = 60
        private const val THIN = 5
        private const val FAR = 42
    }
}
