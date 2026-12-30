package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/**
 * Works out how a page goes on where something hides it: lines, frames, coloured areas, pictures and the grain of the paper
 * continue as they do elsewhere on the page. Wherever a pattern repeats, a piece of the page, moved by as much, fits into
 * the gap; the pieces meet where they look the same. Letters are left out: what was written there nobody can know, and
 * made-up words would be worse than none.
 */
internal class PageGuess private constructor(
    val w: Int,
    val h: Int,
    /** For each cell of the page where in the lists below it is, or -1 if it isn't hidden. */
    private val slots: IntArray,
    /** The cell that goes there, or -1 for plain paper. */
    private val from: IntArray,
    /** What it looks like in small, and how much lighter or darker it has to be than where it comes from: red, green and blue in turn. */
    private val colour: FloatArray,
    private val shift: FloatArray,
) {
    fun slot(x: Int, y: Int): Int = slots[y * w + x]

    fun sourceOf(slot: Int): Int = from[slot]

    fun colourOf(slot: Int, channel: Int): Float = colour[slot * 3 + channel]

    fun shiftOf(slot: Int, channel: Int): Float = shift[slot * 3 + channel]

    /** The page in one size. Its colours are shares of the paper's colour there: [PAPER] is as bright as the paper. */
    private class Board(val w: Int, val h: Int, val colour: IntArray, val hidden: BooleanArray, val letters: BooleanArray) {
        fun half(): Board {
            val (hw, hh) = (w + 1) / 2 to (h + 1) / 2
            val small = IntArray(hw * hh)
            val gone = BooleanArray(hw * hh)
            val written = BooleanArray(hw * hh)
            for (y in 0 until hh) for (x in 0 until hw) {
                var (r, g, b) = Triple(2, 2, 2)
                val at = y * hw + x
                for (dy in 0..1) for (dx in 0..1) {
                    val i = min(h - 1, 2 * y + dy) * w + min(w - 1, 2 * x + dx)
                    if (hidden[i]) gone[at] = true
                    if (letters[i]) written[at] = true
                    val c = colour[i]
                    r += c shr 16 and 255
                    g += c shr 8 and 255
                    b += c and 255
                }
                small[at] = (r / 4 shl 16) or (g / 4 shl 8) or b / 4
            }
            return Board(hw, hh, small, gone, written)
        }
    }

    companion object {
        private const val PAPER = 200
        /** So many cells of a gap at most are looked at one by one to begin with. */
        private const val MOST_CELLS = 7000

        /**
         * What the [page], seen straight on, looks like where a mask [hides] it. [light] is the colour of the paper all
         * over it, if that can be told, and [plain] what goes there if nothing fits.
         */
        fun of(page: Pixels, hides: PageMask, light: PaperField?, plain: PaperField): PageGuess? {
            val (w, h) = page.w to page.h
            if (w < 60 || h < 60 || hides.isEmpty) return null
            fun share(colour: Float, x: Int, y: Int, k: Int): Int {
                val paper = light?.at((x + 0.5f) / w, (y + 0.5f) / h, k)?.coerceAtLeast(24f) ?: 235f
                return (colour / paper * PAPER).roundToInt().coerceIn(0, 255)
            }
            val gaps = hides.grown(1)
            val hidden = BooleanArray(w * h) { gaps.at((it % w + 0.5f) / w, (it / w + 0.5f) / h) > 0 }
            val colour = IntArray(w * h)
            (0 until h).chunked(64).mapAtOnce { rows ->
                for (y in rows) for (x in 0 until w) {
                    val c = page.argb[y * w + x]
                    colour[y * w + x] = (share((c shr 16 and 255).toFloat(), x, y, 0) shl 16) or (share((c shr 8 and 255).toFloat(), x, y, 1) shl 8) or share((c and 255).toFloat(), x, y, 2)
                }
            }
            val stands = Letters.standing(colour, hidden, w, h)
            val letters = Letters.find(colour, stands, hidden, w, h)
            Letters.cover(colour, letters, hidden, w, h)
            val boards = arrayListOf(Board(w, h, colour, hidden, letters))
            while (min(boards.last().w, boards.last().h) > 120) boards += boards.last().half()

            val slots = IntArray(w * h) { -1 }
            val gapsOf = Gaps.of(boards[0])
            var first = 0
            val starts = gapsOf.map { cells -> first.also { for ((n, i) in cells.withIndex()) slots[i] = first + n; first += cells.size } }
            val from = IntArray(first)
            fun plainOf(x: Int, y: Int, bw: Int, bh: Int) = (0..2).fold(0) { c, k -> c shl 8 or plain.at((x + 0.5f) / bw, (y + 0.5f) / bh, k).let { value ->
                val paper = light?.at((x + 0.5f) / bw, (y + 0.5f) / bh, k)?.coerceAtLeast(24f) ?: 235f
                (value / paper * PAPER).roundToInt().coerceIn(0, 255)
            } }
            val empty = IntArray(first)
            for (i in slots.indices) if (slots[i] >= 0) empty[slots[i]] = plainOf(i % w, i / w, w, h)
            // Paper and even areas simply go on. Only where there is more to see, pieces are brought from elsewhere.
            val even = arrayOfNulls<PageAreas>(gapsOf.size)
            val half = boards[min(1, boards.lastIndex)]
            val size = if (half === boards[0]) 1 else 2
            val skip = PageMask(half.w, half.h, half.letters).grown(1).cells.also { for (i in it.indices) if (half.hidden[i]) it[i] = true }
            gapsOf.withIndex().toList().mapAtOnce { (n, cells) ->
                val small = cells.map { (it / w / size) * half.w + it % w / size }.distinct().toIntArray()
                even[n] = PageAreas.of(half.colour, skip, small, half.w, half.h)
                if (even[n] != null) return@mapAtOnce from.fill(-1, starts[n], starts[n] + cells.size)
                Gap(boards, cells) { x, y, board -> plainOf(x, y, board.w, board.h) }.solve().copyInto(from, starts[n])
                PageRules.dropStray(colour, hidden, letters, cells, slots, empty, w, h, from)
            }
            PageRules.carryOn(colour, stands, letters, hidden, slots, w, h, from)
            val made = FloatArray(first * 3)
            val flat = arrayOfNulls<PageAreas>(first)
            for ((n, cells) in gapsOf.withIndex()) even[n]?.let { flat.fill(it, starts[n], starts[n] + cells.size) }
            val here = FloatArray(3)
            val shift = FloatArray(first * 3)
            for (i in slots.indices) {
                val slot = slots[i]
                if (slot < 0) continue
                val c = if (from[slot] >= 0) colour[from[slot]] else 0
                if (from[slot] < 0 && flat[slot] != null) {
                    flat[slot]!!.at((i % w + 0.5f) / size, (i / w + 0.5f) / size, here)
                    for (k in 0..2) made[slot * 3 + k] = here[k] / PAPER
                    continue
                }
                for (k in 0..2) made[slot * 3 + k] = if (from[slot] >= 0) (c shr (16 - 8 * k) and 255) / PAPER.toFloat() else share(plain.at((i % w + 0.5f) / w, (i / w + 0.5f) / h, k), i % w, i / w, k) / PAPER.toFloat()
            }
            Blend(w, h, colour, slots, from, made).into(shift)
            for (i in made.indices) made[i] += shift[i]
            for (slot in from.indices) if (from[slot] >= 0 && letters[from[slot]]) from[slot] = -1
            return PageGuess(w, h, slots, from, made, shift)
        }

        fun apart(a: Int, b: Int): Int {
            if (a < 0 || b < 0) return if (a == b) 0 else 900
            return abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))
        }
    }

    private object Gaps {
        /** The hidden cells, those of each gap together. Gaps that nearly touch are one. */
        fun of(board: Board): List<IntArray> {
            val (w, h) = board.w to board.h
            val near = PageMask(w, h, board.hidden).grown(max(w, h) / 160).cells
            val done = BooleanArray(w * h)
            val queue = IntArray(w * h)
            val gaps = ArrayList<IntArray>()
            for (start in near.indices) {
                if (!near[start] || done[start]) continue
                var (head, tail) = 0 to 0
                queue[tail++] = start
                done[start] = true
                while (head < tail) {
                    val i = queue[head++]
                    val (x, y) = i % w to i / w
                    if (x > 0 && near[i - 1] && !done[i - 1]) { done[i - 1] = true; queue[tail++] = i - 1 }
                    if (x < w - 1 && near[i + 1] && !done[i + 1]) { done[i + 1] = true; queue[tail++] = i + 1 }
                    if (y > 0 && near[i - w] && !done[i - w]) { done[i - w] = true; queue[tail++] = i - w }
                    if (y < h - 1 && near[i + w] && !done[i + w]) { done[i + w] = true; queue[tail++] = i + w }
                }
                var n = 0
                for (k in 0 until tail) if (board.hidden[queue[k]]) n++
                val cells = IntArray(n)
                n = 0
                for (k in 0 until tail) if (board.hidden[queue[k]]) cells[n++] = queue[k]
                cells.sort()
                gaps += cells
            }
            return gaps
        }
    }

    /** One gap in the page, whose [cells] are those of the largest board. */
    private class Gap(private val boards: List<Board>, private val cells: IntArray, private val plainAt: (Int, Int, Board) -> Int) {

        /** The gap in one size: its cells, where they are in the list, and by how much the piece is moved that covers them. */
        private inner class View(val board: Board, val cells: IntArray) {
            val w = board.w
            val left = cells.minOf { it % w }
            val right = cells.maxOf { it % w }
            val top = cells[0] / w
            val bottom = cells.last() / w
            val wide = right - left + 1
            val tall = bottom - top + 1
            private val slots = IntArray(wide * tall) { -1 }.also { for ((n, i) in cells.withIndex()) it[(i / w - top) * wide + i % w - left] = n }
            val plain = IntArray(cells.size) { plainAt(cells[it] % w, cells[it] / w, board) }
            val moves = IntArray(cells.size) { NOTHING }
            private val dx = intArrayOf(1, -1, 0, 0)
            private val dy = intArrayOf(0, 0, 1, -1)
            val beside = IntArray(4 * cells.size) { k ->
                val i = cells[k / 4]
                slotAt(i % w + dx[k % 4], i / w + dy[k % 4])
            }
            /** What is seen near each cell at the edge of the gap: how many, where, and how much each counts. */
            private val edges = arrayOfNulls<IntArray>(cells.size).also { edges ->
                for ((n, i) in cells.withIndex()) {
                    val (x, y) = i % w to i / w
                    var count = 0
                    val near = IntArray(49)
                    for (ey in -3..3) for (ex in -3..3) {
                        if (x + ex !in 0 until w || y + ey !in 0 until board.h) continue
                        val k = i + ey * w + ex
                        if (!board.hidden[k]) near[count++] = k * 16 + min(15, 24 / (ex * ex + ey * ey))
                    }
                    if (count > 0) edges[n] = near.copyOf(count)
                }
            }

            fun isAtEdge(n: Int) = edges[n] != null

            fun slotAt(x: Int, y: Int) = if (x < left || y < top || x > right || y > bottom) -1 else slots[(y - top) * wide + x - left]

            /** The colour at a cell of the board if a piece is moved by [move], or -1 if there is none. */
            fun moved(i: Int, move: Int): Int {
                val x = i % w + moveX(move)
                val y = i / w + moveY(move)
                if (x < 0 || y < 0 || x >= w || y >= board.h) return -1
                val j = y * w + x
                return if (board.hidden[j]) -1 else board.colour[j]
            }

            fun colourOf(n: Int, move: Int) = if (move == NOTHING) plain[n] else moved(cells[n], move)

            /** What it costs to cover a cell with a piece: whether it fits what is seen around there. */
            fun cost(n: Int, move: Int): Int {
                var cost = 0
                if (move != NOTHING) {
                    if (moved(cells[n], move) < 0) return NEVER
                    val i = cells[n]
                    if (board.letters[(i / w + moveY(move)) * w + i % w + moveX(move)]) cost += WRITTEN
                    cost += (abs(moveX(move)) + abs(moveY(move))) * 4 / (w + board.h)
                    // A line that leads nowhere, or a stray spot, is less likely than paper.
                    cost += apart(moved(i, move), plain[n]) / STRAY
                } else cost += UNKNOWN
                val edge = edges[n] ?: return cost
                var sum = 0
                var all = 0
                for (k in edge) {
                    val (i, weight) = k / 16 to k % 16
                    sum += weight * apart(board.colour[i], if (move == NOTHING) plain[n] else moved(i, move))
                    all += weight
                }
                return cost + EDGE * sum / all
            }

            /** What it costs that one cell is covered by this piece and the one beside it by that one. */
            fun seam(n: Int, other: Int, move: Int, otherMove: Int): Int =
                if (move == otherMove) 0
                else SEAM + apart(colourOf(n, move), colourOf(n, otherMove)) + apart(colourOf(other, move), colourOf(other, otherMove))

            /** Covers as many of [these] cells with the piece moved by [move] as makes everything fit better. */
            fun spread(move: Int, these: IntArray, slotIn: IntArray, costs: (Int, Int) -> Int = ::cost) {
                val cut = SeamCut(these.size)
                for ((k, n) in these.withIndex()) {
                    val now = moves[n]
                    var (keep, take) = costs(n, now) to costs(n, move)
                    for (d in 0..3) {
                        val m = beside[n * 4 + d]
                        if (m < 0) continue
                        val there = moves[m]
                        val j = slotIn[m]
                        if (j < 0) {
                            keep += seam(n, m, now, there)
                            take += seam(n, m, move, there)
                            continue
                        }
                        cut.beside[k * 4 + d] = j
                        if (d % 2 == 1) continue
                        val both = seam(n, m, now, there)
                        val first = seam(n, m, now, move)
                        val second = seam(n, m, move, there)
                        take += second - both
                        cut.costs(j, 0, -second)
                        cut.costsBetween(k, d, max(0, first + second - both))
                    }
                    cut.costs(k, keep, take)
                }
                cut.solve()
                for ((k, n) in these.withIndex()) if (cut.isInSecond(k)) moves[n] = move
            }
        }

        /** For each cell the one that goes there, or -1. */
        fun solve(): IntArray {
            val views = arrayListOf(View(boards[0], cells))
            while (views.last().cells.size > MOST_CELLS && views.size < boards.size) views += View(boards[views.size], halved(views.last()))
            val small = views.last()
            val moves = Moves(small.board, small.left, small.top, small.right, small.bottom).likely(small.cells)
            settle(small, moves)
            for (n in views.lastIndex - 1 downTo 0) refine(views[n], views[n + 1])
            val done = views[0]
            return IntArray(cells.size) { n -> if (done.moves[n] == NOTHING) -1 else cells[n] + moveY(done.moves[n]) * done.w + moveX(done.moves[n]) }
        }

        private fun halved(view: View): IntArray {
            val small = boards[boards.indexOf(view.board) + 1]
            return view.cells.map { (it / view.w / 2) * small.w + it % view.w / 2 }.toIntArray().also { it.sort() }.distinct().toIntArray()
        }

        /** Tries one piece after the other, until none makes it better. */
        private fun settle(view: View, moves: IntArray) {
            val all = IntArray(view.cells.size) { it }
            val costs = HashMap<Int, IntArray>()
            val each = moves.toList() + NOTHING
            for ((move, cost) in each.zip(each.mapAtOnce { move -> IntArray(all.size) { view.cost(it, move) } })) costs[move] = cost
            val fixed: (Int, Int) -> Int = { n, move -> costs.getValue(move)[n] }
            repeat(3) { round ->
                val before = view.moves.copyOf()
                for (move in moves) view.spread(move, all, all, fixed)
                if (round > 0 && before.contentEquals(view.moves)) return
            }
        }

        /** The same pieces on a board twice as large, each moved to where it fits exactly. */
        private fun refine(view: View, small: View) {
            for ((n, i) in view.cells.withIndex()) {
                val move = small.moves[small.slotAt(i % view.w / 2, i / view.w / 2)]
                view.moves[n] = if (move == NOTHING) NOTHING else moveOf(moveX(move) * 2, moveY(move) * 2).let { if (view.moved(i, it) < 0) NOTHING else it }
            }
            nudge(view)
            // Only where pieces meet, or at the edge of the gap, can there be anything left to improve.
            val near = seams(view)
            val slotIn = IntArray(view.cells.size) { -1 }
            for (move in view.moves.distinct()) {
                if (move == NOTHING) continue
                val these = around(view, move, near)
                for ((k, n) in these.withIndex()) slotIn[n] = k
                for (y in -1..1) for (x in -1..1) if (x != 0 || y != 0) view.spread(moveOf(moveX(move) + x, moveY(move) + y), these, slotIn)
                for (n in these) slotIn[n] = -1
            }
        }

        /** Moves each piece as a whole by up to one cell, to where it fits best. */
        private fun nudge(view: View) {
            val piece = IntArray(view.cells.size) { -1 }
            val pieces = ArrayList<IntArray>()
            val queue = IntArray(view.cells.size)
            for (start in piece.indices) {
                if (piece[start] >= 0) continue
                var (head, tail) = 0 to 0
                queue[tail++] = start
                piece[start] = pieces.size
                while (head < tail) for (d in queue[head++].let { it * 4 until it * 4 + 4 }) {
                    val m = view.beside[d]
                    if (m >= 0 && piece[m] < 0 && view.moves[m] == view.moves[start]) { piece[m] = pieces.size; queue[tail++] = m }
                }
                pieces += queue.copyOf(tail)
            }
            repeat(2) {
                for ((p, cells) in pieces.withIndex()) {
                    val now = view.moves[cells[0]]
                    if (now == NOTHING || cells.size < 4) continue
                    val rim = cells.filter { n -> view.isAtEdge(n) || (0..3).any { d -> view.beside[n * 4 + d].let { it >= 0 && piece[it] != p } } }
                    var best = now
                    var least = Long.MAX_VALUE
                    for (k in 0..8) {
                        // The one it has comes first: another has to be better.
                        val move = if (k == 0) now else moveOf(moveX(now) + NEAR_X[k], moveY(now) + NEAR_Y[k])
                        if (k > 0 && cells.any { view.moved(view.cells[it], move) < 0 }) continue
                        var sum = 0L
                        for (n in rim) {
                            sum += view.cost(n, move)
                            for (d in 0..3) view.beside[n * 4 + d].let { if (it >= 0 && piece[it] != p) sum += view.seam(n, it, move, view.moves[it]) }
                        }
                        if (sum < least) { least = sum; best = move }
                    }
                    if (best != now) for (n in cells) view.moves[n] = best
                }
            }
        }

        private fun seams(view: View): BooleanArray {
            val near = BooleanArray(view.cells.size) { n -> view.isAtEdge(n) || (0..3).any { d -> view.beside[n * 4 + d].let { it >= 0 && view.moves[it] != view.moves[n] } } }
            repeat(4) { spread(view, near) }
            return near
        }

        private fun spread(view: View, near: BooleanArray) {
            val before = near.copyOf()
            for (n in near.indices) if (before[n]) for (d in 0..3) view.beside[n * 4 + d].let { if (it >= 0) near[it] = true }
        }

        /** The cells covered by this piece, and those right beside them, as far as they are [near] a seam. */
        private fun around(view: View, move: Int, near: BooleanArray): IntArray {
            val these = BooleanArray(view.cells.size) { view.moves[it] == move }
            repeat(2) { spread(view, these) }
            return these.indices.filter { these[it] && near[it] }.toIntArray()
        }

        private companion object {
            /** What fits what is seen around the gap counts so many times as much as what fits inside it. */
            const val EDGE = 3
            val NEAR_X = intArrayOf(0, 1, -1, 0, 0, 1, -1, 1, -1)
            val NEAR_Y = intArrayOf(0, 0, 0, 1, -1, 1, -1, -1, 1)
            const val SEAM = 4
            const val WRITTEN = 2
            const val UNKNOWN = 14
            const val STRAY = 48
            const val NEVER = 100_000
        }
    }

    /** By how much pieces of a board have to be moved to show the same as they do. */
    private class Moves(private val board: Board, private val left: Int, private val top: Int, private val right: Int, private val bottom: Int) {
        private val w = board.w
        private val h = board.h
        private var state = 20

        private fun dice(below: Int): Int {
            state = state xor (state shl 13)
            state = state xor (state ushr 17)
            state = state xor (state shl 5)
            return (state ushr 1) % below
        }

        /** The most likely ones, and a few that bring something from right beside the gap. */
        fun likely(cells: IntArray): IntArray {
            val reach = max(30, max(right - left, bottom - top) * 5 / 4)
            val (l, r) = max(R, left - reach) to min(w - 1 - R, right + reach)
            val (t, b) = max(R, top - reach) to min(h - 1 - R, bottom + reach)
            val whole = wholePlaces()
            val wide = r - l + 1
            val votes = HashMap<Int, Int>()
            if (wide > 0 && b >= t) {
                val places = ArrayList<Int>()
                for (y in t..b) for (x in l..r) if (whole[y * w + x]) places += y * w + x
                val says = places.filter { contrast(it) > 14 }.toIntArray()
                if (places.isNotEmpty() && says.isNotEmpty()) {
                    val known = places.toIntArray()
                    val to = IntArray(w * h) { -1 }
                    val cost = IntArray(w * h)
                    for (i in says) {
                        to[i] = known[dice(known.size)]
                        cost[i] = if (tooNear(i, to[i])) Int.MAX_VALUE else apart(i, to[i], Int.MAX_VALUE)
                    }
                    for (round in 0 until 4) {
                        val step = if (round % 2 == 0) 1 else -1
                        var n = if (step > 0) 0 else says.lastIndex
                        while (n in says.indices) {
                            val i = says[n]
                            n += step
                            fun attempt(j: Int) {
                                val (x, y) = j % w to j / w
                                if (j < 0 || x < l || x > r || y < t || y > b || !whole[j] || tooNear(i, j)) return
                                val c = apart(i, j, cost[i])
                                if (c < cost[i]) { cost[i] = c; to[i] = j }
                            }
                            if (to[i - step] >= 0) attempt(to[i - step] + step)
                            if (i - step * w in to.indices && to[i - step * w] >= 0) attempt(to[i - step * w] + step * w)
                            var far = max(r - l, b - t)
                            while (far >= 1) {
                                attempt((to[i] / w + dice(2 * far + 1) - far) * w + (to[i] % w + dice(2 * far + 1) - far).coerceIn(0, w - 1))
                                far /= 2
                            }
                        }
                    }
                    for (i in says) if (cost[i] < contrast(i) * PLACES / 3) {
                        val (x, y) = to[i] % w - i % w to to[i] / w - i / w
                        votes.merge(moveOf(x, y), 1, Int::plus)
                        votes.merge(moveOf(-x, -y), 1, Int::plus)
                    }
                }
            }
            fun near(move: Int): Int {
                var sum = 0
                for (dy in -1..1) for (dx in -1..1) sum += votes[moveOf(moveX(move) + dx, moveY(move) + dy)] ?: 0
                return sum
            }
            val few = IntArray(min(cells.size, 160)) { cells[(it.toLong() * cells.size / min(cells.size, 160)).toInt()] }
            fun helps(move: Int) = few.count { i ->
                val (x, y) = i % w + moveX(move) to i / w + moveY(move)
                x in 0 until w && y in 0 until h && !board.hidden[y * w + x]
            } >= few.size / 12
            val best = votes.keys.map { it to near(it) }.sortedWith(compareByDescending<Pair<Int, Int>> { it.second }.thenBy { it.first })
            val chosen = LinkedHashSet<Int>()
            for ((move, _) in best) {
                if (chosen.size >= MOST) break
                if (helps(move) && chosen.none { abs(moveX(it) - moveX(move)) + abs(moveY(it) - moveY(move)) < 2 }) chosen += move
            }
            val thick = thickness()
            for (far in intArrayOf(thick + 4, thick * 3 / 2 + 6, thick * 5 / 2 + 8)) for (dy in -1..1) for (dx in -1..1) {
                if (dx != 0 || dy != 0) moveOf(dx * far, dy * far).let { if (helps(it)) chosen += it }
            }
            return chosen.toIntArray()
        }

        private fun tooNear(i: Int, j: Int) = abs(i % w - j % w) + abs(i / w - j / w) < 10

        /** How wide the gap is where it is widest. */
        private fun thickness(): Int {
            val (bw, bh) = right - left + 1 to bottom - top + 1
            val depth = IntArray(bw * bh)
            fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= bw || y >= bh) 0 else depth[y * bw + x]
            for (y in 0 until bh) for (x in 0 until bw) depth[y * bw + x] = if (board.hidden[(y + top) * w + x + left]) min(at(x - 1, y), at(x, y - 1)) + 1 else 0
            for (y in bh - 1 downTo 0) for (x in bw - 1 downTo 0) depth[y * bw + x] = min(at(x, y), min(at(x + 1, y), at(x, y + 1)) + 1)
            return depth.max() * 2
        }

        private fun wholePlaces(): BooleanArray {
            val near = PageMask(w, h, board.hidden).grown(R).cells
            return BooleanArray(w * h) { !near[it] }
        }

        /** How much there is to go by around a place. */
        private fun contrast(i: Int): Int {
            var (least, most) = 255 to 0
            for (y in -R..R) for (x in -R..R) {
                val g = board.colour[i + y * w + x] shr 8 and 255
                least = min(least, g)
                most = max(most, g)
            }
            return most - least
        }

        private fun apart(i: Int, j: Int, limit: Int): Int {
            var sum = 0
            for (y in -R..R) {
                for (x in -R..R) sum += apart(board.colour[i + y * w + x], board.colour[j + y * w + x])
                if (sum >= limit) return limit
            }
            return sum
        }

        private companion object {
            const val R = 3
            const val PLACES = 49
            const val MOST = 60
        }
    }

    /** Takes away the steps where two pieces meet, and at the edge of the gap: small differences in light go smoothly from one side to the other. */
    private class Blend(private val w: Int, private val h: Int, private val colour: IntArray, private val slots: IntArray, private val from: IntArray, private val made: FloatArray) {
        fun into(shift: FloatArray) {
            val cells = IntArray(from.size)
            for (i in slots.indices) if (slots[i] >= 0) cells[slots[i]] = i
            val beside = IntArray(from.size * 4) { k ->
                val i = cells[k / 4]
                when (k % 4) { 0 -> if (i % w < w - 1) i + 1 else -1; 1 -> if (i % w > 0) i - 1 else -1; 2 -> if (i / w < h - 1) i + w else -1; else -> if (i / w > 0) i - w else -1 }
            }
            // How much more a cell has to change than the one beside it.
            val steps = FloatArray(from.size * 12)
            for (n in from.indices) for (d in 0..3) {
                val j = beside[n * 4 + d]
                if (j < 0) continue
                val m = slots[j]
                for (k in 0..2) {
                    fun seen(i: Int) = (colour[i] shr (16 - 8 * k) and 255) / PAPER.toFloat()
                    fun moved(slot: Int, i: Int) = if (from[slot] < 0) null else (i + from[slot] - cells[slot]).let { if (it in slots.indices && slots[it] < 0) seen(it) else null }
                    steps[(n * 4 + d) * 3 + k] = if (m < 0) moved(n, j)?.let { seen(j) - it } ?: (seen(j) - made[n * 3 + k])
                    else if (from[n] - cells[n] == from[m] - cells[m] && from[n] >= 0 && from[m] >= 0) 0f
                    else {
                        val one = (moved(n, j) ?: made[n * 3 + k])
                        val other = (moved(m, cells[n]) ?: made[m * 3 + k])
                        ((made[m * 3 + k] - one) + (other - made[n * 3 + k])) / 2
                    }
                    steps[(n * 4 + d) * 3 + k] = onlyLight(steps[(n * 4 + d) * 3 + k])
                }
            }
            // What each cell is to differ by, together from all sides, so that only the cells beside it are looked at again and again.
            for (k in beside.indices) if (beside[k] >= 0) beside[k] = slots[beside[k]].let { if (it < 0) SEEN else it }
            listOf(0, 1, 2).mapAtOnce { k ->
                val own = FloatArray(from.size)
                val step = FloatArray(from.size) { n -> (0..3).sumOf { d -> steps[(n * 4 + d) * 3 + k].toDouble() }.toFloat() }
                val part = FloatArray(from.size) { n -> 1f / (0..3).count { d -> beside[n * 4 + d] != -1 } }
                for (round in 0 until ROUNDS) {
                    var most = 0f
                    for (n in own.indices) {
                        var sum = step[n]
                        for (d in n * 4 until n * 4 + 4) if (beside[d] >= 0) sum += own[beside[d]]
                        val change = (sum * part[n] - own[n]) * 1.85f
                        own[n] += change
                        most = max(most, abs(change))
                    }
                    if (most < 0.0008f) break
                }
                for (n in own.indices) shift[n * 3 + k] = own[n]
            }
        }

        /** A large step isn't the light: something ends there, and is to end there. */
        private fun onlyLight(step: Float): Float {
            val rest = max(0f, 1 - step * step / (MOST * MOST))
            return step * rest * rest
        }

        private companion object {
            const val MOST = 0.12f
            const val ROUNDS = 120
            const val SEEN = -2
        }
    }
}

/** How far a piece is moved, both ways in one number. */
private fun moveOf(x: Int, y: Int) = (x + 8192 shl 16) or (y + 8192)
private fun moveX(move: Int) = (move shr 16) - 8192
private fun moveY(move: Int) = (move and 0xFFFF) - 8192
private const val NOTHING = -1

/** Finds what is written on a page: small things that stand out from even ground. */
internal object Letters {
    /** Everything printed: what is darker or brighter than most of its surroundings. */
    fun standing(colour: IntArray, hidden: BooleanArray, w: Int, h: Int): BooleanArray = standsOut(ByteArray(w * h) { luminance(colour[it]).toByte() }, hidden, w, h)

    /** Every cell with a letter, and those right beside it. */
    fun find(colour: IntArray, stands: BooleanArray, hidden: BooleanArray, w: Int, h: Int): BooleanArray {
        val light = ByteArray(w * h) { luminance(colour[it]).toByte() }
        val seen = BooleanArray(w * h)
        val found = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val dim = max(w, h)
        val doubtful = ArrayList<IntArray>()
        val boxes = ArrayList<IntArray>()
        for (start in stands.indices) {
            if (!stands[start] || seen[start]) continue
            var (head, tail) = 0 to 0
            queue[tail++] = start
            seen[start] = true
            var (l, t) = w to h
            var (r, b) = 0 to 0
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % w to i / w
                l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
                for (dy in -1..1) for (dx in -1..1) {
                    if (x + dx !in 0 until w || y + dy !in 0 until h) continue
                    val j = i + dy * w + dx
                    if (stands[j] && !seen[j]) { seen[j] = true; queue[tail++] = j }
                }
            }
            val (short, long) = min(r - l, b - t) + 1 to max(r - l, b - t) + 1
            if (short > dim * 0.14f || long > w * 0.9f) continue
            // Large letters may touch each other. Frames and tables are as wide, but with straight lines.
            if (long > w / 3) {
                var run = 0
                for (y in t..b) {
                    var now = 0
                    for (x in l..r) { now = if (stands[y * w + x]) now + 1 else 0; run = max(run, now) }
                }
                if (run > long * 0.4f || b - t > r - l) continue
            }
            // A rule, or a piece of one.
            if (short <= max(3, dim / 230) && long >= 5 * short && long >= dim / 50) continue
            if (short <= dim / 80 && long >= 7 * short && long >= dim / 40) continue
            // A large one is made of strokes; a printed shape is filled.
            if (short > dim * 0.03f) {
                var rim = 0
                for (k in 0 until tail) {
                    val i = queue[k]
                    val (x, y) = i % w to i / w
                    if (x == 0 || x == w - 1 || y == 0 || y == h - 1 || !stands[i - 1] || !stands[i + 1] || !stands[i - w] || !stands[i + w]) rim++
                }
                if (2f * tail / rim > short * 0.47f && long !in short * 2..short * 6) continue
            }
            // A letter stands on even ground. Something in a picture seldom does.
            var (sum, squares, n) = Triple(0f, 0f, 0)
            for (y in max(0, t - 2)..min(h - 1, b + 2)) for (x in max(0, l - 2)..min(w - 1, r + 2)) {
                val i = y * w + x
                if (stands[i] || hidden[i]) continue
                val bright = light[i].toInt() and 255
                sum += bright; squares += bright * bright; n++
            }
            if (n < 6) continue
            val mean = sum / n
            var own = 0f
            for (k in 0 until tail) own += light[queue[k]].toInt() and 255
            val uneven = max(10f, abs(own / tail - mean) * 0.16f)
            boxes += intArrayOf(l, t, r, b)
            if (squares / n - mean * mean > uneven * uneven) { doubtful += intArrayOf(l, t, r, b) + queue.copyOf(tail); continue }
            for (k in 0 until tail) found[queue[k]] = true
        }
        // On a shiny or colourful cover the ground isn't even. There, letters are what stands in a line with others as high.
        for (one in doubtful) {
            val high = one[3] - one[1] + 1
            val others = boxes.count { (l, t, r, b) ->
                val tall = b - t + 1
                val shared = min(b, one[3]) - max(t, one[1]) + 1
                val gap = max(l - one[2], one[0] - r)
                tall in high * 6 / 10..high * 17 / 10 && shared > min(high, tall) / 2 && gap > -high / 2 && gap < high * 3 / 2
            }
            // It counts itself, if it overlaps itself enough.
            if (others >= 2) for (k in 4 until one.size) found[one[k]] = true
        }
        return PageMask(w, h, found).grown(max(2, dim / 500)).cells
    }

    /** What is darker or brighter than most of its surroundings. */
    private fun standsOut(light: ByteArray, hidden: BooleanArray, w: Int, h: Int): BooleanArray {
        val cell = max(w, h) / 58
        val (cols, rows) = (w + cell - 1) / cell to (h + cell - 1) / cell
        val coarse = IntArray(cols * rows) { -1 }
        val each = (0 until rows).toList().mapAtOnce { row -> Array(cols) { col ->
            IntArray(256).also { some ->
                for (y in row * cell until min(h, (row + 1) * cell) step 2) for (x in col * cell until min(w, (col + 1) * cell) step 2) if (!hidden[y * w + x]) some[light[y * w + x].toInt() and 255]++
            }
        } }
        (0 until rows).toList().mapAtOnce { row ->
            val some = IntArray(256)
            fun gather(col: Int, reach: Int): Int {
                some.fill(0)
                var n = 0
                for (y in max(0, row - reach)..min(rows - 1, row + reach)) for (x in max(0, col - reach)..min(cols - 1, col + reach)) for (i in some.indices) each[y][x][i].let { some[i] += it; n += it }
                return n
            }
            // The most common brightness, give or take a little, and how much of it there is.
            fun usual(): Pair<Int, Int> {
                var (best, most) = 0 to -1
                var count = 0
                for (i in 0 until 256) {
                    count += some[i] - (if (i >= 15) some[i - 15] else 0)
                    if (count > most) { most = count; best = i }
                }
                var sum = 0
                for (i in max(0, best - 14)..best) sum += some[i] * i
                return sum / max(1, most) to most
            }
            for (col in 0 until cols) {
                val n = gather(col, 1)
                if (n < 20) continue
                val (near, much) = usual()
                coarse[row * cols + col] = near
                if (much > n * 0.8f) continue
                // Between the strokes of large, bold letters there is more ink than paper. Further around there isn't.
                val beside = some.copyOf()
                gather(col, 4)
                val wide = usual().first
                if (abs(wide - near) > 18 && (max(0, wide - 14)..min(255, wide + 14)).sumOf { beside[it] } > n * 0.04f) coarse[row * cols + col] = wide
            }
        }
        return BooleanArray(w * h) { i ->
            val ground = coarse[(i / w / cell) * cols + i % w / cell]
            !hidden[i] && ground >= 0 && abs((light[i].toInt() and 255) - ground) > 18
        }
    }

    /** Puts what is around the letters where they are. */
    fun cover(colour: IntArray, letters: BooleanArray, hidden: BooleanArray, w: Int, h: Int) {
        val clean = BooleanArray(w * h) { !letters[it] && !hidden[it] }
        val above = IntArray(w) { -1 }
        val below = IntArray(w) { -1 }
        val before = IntArray(w)
        val after = IntArray(w)
        val four = IntArray(4)
        for (y in 0 until h) {
            var last = -1
            for (x in 0 until w) { val i = y * w + x; if (clean[i]) last = i; before[x] = last }
            last = -1
            for (x in w - 1 downTo 0) { val i = y * w + x; if (clean[i]) last = i; after[x] = last }
            for (x in 0 until w) {
                val i = y * w + x
                if (clean[i]) above[x] = i
                if (!letters[i] || hidden[i]) continue
                if (below[x] < i) {
                    var j = i + w
                    while (j < clean.size && !clean[j]) j += w
                    // None at all counts as one far below.
                    below[x] = j
                }
                var n = 0
                for (j in intArrayOf(before[x], after[x], above[x], below[x])) if (j in clean.indices) four[n++] = colour[j]
                if (n == 0) continue
                // Neither the darkest nor the brightest: one of them may be a line.
                for (a in 1 until n) for (b in a downTo 1) if (luminance(four[b]) < luminance(four[b - 1])) { val c = four[b]; four[b] = four[b - 1]; four[b - 1] = c }
                val (one, two) = if (n < 3) four[n - 1] to four[n - 1] else four[n - 2] to four[(n - 1) / 2]
                colour[i] = ((one and 0xFEFEFE) shr 1) + ((two and 0xFEFEFE) shr 1)
            }
        }
    }
}
