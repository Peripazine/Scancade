package com.scancade.scanner.imaging

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** The same places in two photos: [inFirst] and [inSecond], x and y in turn. */
class SheetLink internal constructor(internal val inFirst: DoubleArray, internal val inSecond: DoubleArray, internal val secondToFirst: View) {
    internal val size get() = inFirst.size / 2
}

/** Where a photo lies on the sheet. [bend] moves its parts a little, as paper is never quite flat. */
class PlacedPiece internal constructor(internal val index: Int, internal val view: View, internal val tall: Double, internal val scale: Double, internal val bend: Bend) {

    internal inline fun <T> onSheet(x: Double, y: Double, use: (Double, Double) -> T): T =
        view.at(x, y) { u, v -> use(u + bend.at(x, y / tall, 0), v + bend.at(x, y / tall, 1)) }

    private val back = view.back()

    /** The place in the photo that lies at ([x], [y]) on the sheet. */
    internal fun inPhoto(x: Double, y: Double, out: DoubleArray) {
        var u = 0.0
        var v = 0.0
        repeat(3) {
            back.at(x - u, y - v) { px, py ->
                out[0] = px
                out[1] = py
            }
            u = bend.at(out[0], out[1] / tall, 0)
            v = bend.at(out[0], out[1] / tall, 1)
        }
    }

    /** How far each knot of a grid over the photo is moved. */
    internal class Bend(private val moved: Array<DoubleArray> = Array(2) { DoubleArray(KNOTS * KNOTS) }) {

        fun at(across: Double, down: Double, k: Int): Double {
            val x = (across * (KNOTS - 1)).coerceIn(0.0, KNOTS - 1.0)
            val y = (down * (KNOTS - 1)).coerceIn(0.0, KNOTS - 1.0)
            val i = min(x.toInt(), KNOTS - 2)
            val j = min(y.toInt(), KNOTS - 2)
            val (fx, fy) = x - i to y - j
            val m = moved[k]
            val at = j * KNOTS + i
            return (m[at] * (1 - fx) + m[at + 1] * fx) * (1 - fy) + (m[at + KNOTS] * (1 - fx) + m[at + KNOTS + 1] * fx) * fy
        }

        /**
         * With more moves: each has its place (in widths of the photo), how far it goes in both directions, and its weight.
         * Not to be moved weighs as much as [first], so that nothing happens where nothing is known.
         */
        fun plus(places: List<DoubleArray>, tall: Double, first: Double = 2.0): Bend = Bend(Array(2) { k ->
            DoubleArray(KNOTS * KNOTS) { knot ->
                val (x, y) = (knot % KNOTS) / (KNOTS - 1.0) to (knot / KNOTS) / (KNOTS - 1.0) * tall
                var sum = 0.0
                var all = first
                for (place in places) {
                    val far = (place[0] - x) * (place[0] - x) + (place[1] - y) * (place[1] - y)
                    if (far > 0.09) continue
                    val weight = exp(-far / (2 * 0.06 * 0.06)) * place[4]
                    sum += weight * place[2 + k]
                    all += weight
                }
                moved[k][knot] + sum / all
            }
        })
    }

    internal companion object { const val KNOTS = 15 }
}

/** How the photos of a sheet lie beside each other. */
class SheetLayout internal constructor(
    /** Those that belong together. */
    val placed: List<PlacedPiece>,
    /** Those that don't overlap with the others, or not enough. */
    val left: List<Int>,
)

/** Finds out where photos of parts of a large sheet belong, from what can be seen on both of two neighbours. */
object SheetJoiner {

    /** What two photos have in common, or null if they don't overlap. */
    fun link(first: SheetPiece, second: SheetPiece): SheetLink? {
        if (first.marks.size < FEWEST || second.marks.size < FEWEST) return null
        // Mostly the phone was held the same way both times. If not, it was turned by a quarter, or the photo says so by mistake.
        for (quarters in intArrayOf(0, 1, 3, 2)) link(first, second, quarters)?.let { return it }
        return null
    }

    private class Pairs(val ax: DoubleArray, val ay: DoubleArray, val bx: DoubleArray, val by: DoubleArray, val scale: IntArray) {
        val size get() = ax.size
    }

    private fun link(a: SheetPiece, b: SheetPiece, quarters: Int): SheetLink? {
        val pairs = pairs(a, b, quarters)
        if (pairs.size < FEWEST) return null
        return likelyMoves(pairs, a, b, quarters).firstNotNullOfOrNull { likely -> precise(pairs, likely, b.tall)?.let { confirm(a, b, it) } }
    }

    /** Marks that look most like each other, both ways round. */
    private fun pairs(a: SheetPiece, b: SheetPiece, quarters: Int): Pairs {
        val (mine, others) = a.marks.answers(0) to b.marks.answers(quarters)
        val (n, m) = a.marks.size to b.marks.size
        val parts = (0 until n).chunked(200).mapAtOnce { part ->
            val nearest = IntArray(part.size) { -1 }
            val nearestTo = IntArray(m) { -1 }
            val farTo = IntArray(m) { Int.MAX_VALUE }
            for ((k, i) in part.withIndex()) {
                var least = MOST_DIFFERENT
                val (p, q, r, s) = listOf(mine[4 * i], mine[4 * i + 1], mine[4 * i + 2], mine[4 * i + 3])
                for (j in 0 until m) {
                    val far = java.lang.Long.bitCount(p xor others[4 * j]) + java.lang.Long.bitCount(q xor others[4 * j + 1]) +
                        java.lang.Long.bitCount(r xor others[4 * j + 2]) + java.lang.Long.bitCount(s xor others[4 * j + 3])
                    if (far < least) {
                        least = far
                        nearest[k] = j
                    }
                    if (far < farTo[j]) {
                        farTo[j] = far
                        nearestTo[j] = i
                    }
                }
            }
            Triple(nearest, nearestTo, farTo)
        }
        val back = IntArray(m) { j -> parts.minBy { it.third[j] }.second[j] }
        val pairs = parts.flatMapIndexed { p, part -> part.first.toList().mapIndexedNotNull { k, j -> (p * 200 + k to j).takeIf { j >= 0 && back[j] == it.first } } }
        fun places(marks: FloatArray, w: Int, which: (Pair<Int, Int>) -> Int) = DoubleArray(pairs.size) { marks[which(pairs[it])] / w.toDouble() }
        return Pairs(
            places(a.marks.x, a.w) { it.first }, places(a.marks.y, a.w) { it.first },
            places(b.marks.x, b.w) { it.second }, places(b.marks.y, b.w) { it.second },
            IntArray(pairs.size) { a.marks.level[pairs[it].first] - b.marks.level[pairs[it].second] },
        )
    }

    /** The ways of laying the second photo on the first (moved, turned a little and made larger or smaller) that most pairs agree on. */
    private fun likelyMoves(pairs: Pairs, a: SheetPiece, b: SheetPiece, quarters: Int): List<View> {
        val units = (max(a.w, a.h) / a.w.toDouble()) / (max(b.w, b.h) / b.w.toDouble())
        val straight = -quarters * PI / 2
        val random = Random(pairs.size)
        val found = ArrayList<Pair<View, Int>>()
        repeat(TRIES) {
            val i = random.nextInt(pairs.size)
            val j = random.nextInt(pairs.size)
            val (x, y) = pairs.bx[j] - pairs.bx[i] to pairs.by[j] - pairs.by[i]
            val (u, v) = pairs.ax[j] - pairs.ax[i] to pairs.ay[j] - pairs.ay[i]
            val far = x * x + y * y
            if (far < 0.004 || abs(pairs.scale[i] - pairs.scale[j]) > 1) return@repeat
            val (c, s) = (x * u + y * v) / far to (x * v - y * u) / far
            val scale = hypot(c, s) / units
            if (scale < STEP[max(0, pairs.scale[i] + 2)] || scale > STEP[min(6, pairs.scale[i] + 4)]) return@repeat
            // Nobody holds a phone at just any angle.
            if (cos(atan2(s, c) - straight) < 0.88) return@repeat
            val view = View(doubleArrayOf(c, -s, pairs.ax[i] - c * pairs.bx[i] + s * pairs.by[i], s, c, pairs.ay[i] - s * pairs.bx[i] - c * pairs.by[i], 0.0, 0.0, 1.0))
            val fits = (0 until pairs.size).count { far(view, pairs, it) < 0.022 }
            if (fits < FEWEST) return@repeat
            val same = found.indexOfFirst { (other, _) -> view.at(0.5, 0.5) { p, q -> other.at(0.5, 0.5) { r, t -> hypot(p - r, q - t) } } < 0.05 }
            if (same < 0) found += view to fits else if (found[same].second < fits) found[same] = view to fits
        }
        return found.sortedByDescending { it.second }.take(12).map { it.first }
    }

    private fun far(view: View, pairs: Pairs, i: Int) = view.at(pairs.bx[i], pairs.by[i]) { x, y -> hypot(x - pairs.ax[i], y - pairs.ay[i]) }

    /** [likely] made precise with all pairs that fit it, or null if there are too few. */
    private fun precise(pairs: Pairs, likely: View, tall: Double): View? {
        var view = likely
        for ((round, within) in doubleArrayOf(0.025, 0.02, 0.02, 0.012, 0.008, 0.006, 0.006).withIndex()) {
            val some = (0 until pairs.size).filter { far(view, pairs, it) < within }
            if (some.size < FEWEST) return null
            val last = view
            view = View.through(
                DoubleArray(some.size * 2) { if (it % 2 == 0) pairs.bx[some[it / 2]] else pairs.by[some[it / 2]] },
                DoubleArray(some.size * 2) { if (it % 2 == 0) pairs.ax[some[it / 2]] else pairs.ay[some[it / 2]] },
                flat = round < 2,
            ) { 1 / (1 + (far(last, pairs, some[it]) / (within / 2)).let { d -> d * d }) }?.takeIf { it.isSensible(tall) } ?: return null
        }
        return view
    }

    /**
     * Looks at both photos side by side as [view] says they lie. If they really show the same there, that also gives
     * the exact places; otherwise only some letters looked alike, and the answer is null.
     *
     * Where paper isn't flat, the two only meet in a part of what they share. From there it goes on to the places
     * around it, each time as far as the paper has moved so far.
     */
    private fun confirm(a: SheetPiece, b: SheetPiece, view: View): SheetLink? {
        val back = view.back()
        var moved = PlacedPiece.Bend()
        var good = emptyList<DoubleArray>()
        // Every few marks are enough, but from all over the photo. The first look is only at some of them: mostly that settles it.
        val marks = a.marks.x.indices.toList()
        val step = max(1, marks.size / MARKS_COMPARED)
        var isFlat = false
        for (round in 0..5) {
            if (isFlat && round < 5) continue
            val some = marks.filter { it % (if (round == 0) 3 * step else step) == 0 }
            val same = some.chunked(40).mapAtOnce { part -> part.map { compare(a, b, back, moved, a.marks.x[it], a.marks.y[it], if (round < 5) 9 else 4) } }.flatten().filterNotNull()
            good = same.filter { it.size == 6 }
            // The places around have to agree with each other: letters that only look alike lie anywhere.
            repeat(2) {
                moved = PlacedPiece.Bend().plus(good.map { doubleArrayOf(it[0], it[1], it[4], it[5], 1.0) }, a.tall, first = 0.2)
                good = good.filter { hypot(it[4] - moved.at(it[0], it[1] / a.tall, 0), it[5] - moved.at(it[0], it[1] / a.tall, 1)) < 0.004 }
            }
            val share = good.size / same.size.toFloat()
            if (good.size < (if (round == 0) SAME_PLACES / 4 else SAME_PLACES) || share < if (round < 5) 0.12f else SAME_SHARE) return null
            isFlat = share > 0.9f && good.size >= 60
        }
        val inA = DoubleArray(good.size * 2) { good[it / 2][it % 2] }
        val inB = DoubleArray(good.size * 2) { good[it / 2][2 + it % 2] }
        fun off(view: View, i: Int) = view.at(inB[2 * i], inB[2 * i + 1]) { x, y -> hypot(x - inA[2 * i], y - inA[2 * i + 1]) }
        var toFirst = view
        repeat(4) { round ->
            val last = toFirst
            toFirst = View.through(inB, inA, flat = good.size < 30) { if (round == 0) 1.0 else 1 / (1 + (off(last, it) / 0.003).let { d -> d * d }) }?.takeIf { it.isSensible(b.tall) } ?: return null
        }
        return SheetLink(inA, inB, toFirst)
    }

    private val DIFFERENT
 = DoubleArray(0)

    /**
     * What is around ([px], [py]) in the first photo, searched for in the second up to [within] pixels from where it
     * should be, which is where [back] says, [moved] a little. Null if that is outside of it, nothing if it isn't
     * there, or else both places and how far the second is from where [back] says.
     */
    private fun compare(a: SheetPiece, b: SheetPiece, back: View, moved: PlacedPiece.Bend, px: Float, py: Float, within: Int): DoubleArray? {
        val (cx, cy) = px.roundToInt() to py.roundToInt()
        if (cx < PATCH || cy < PATCH || cx >= a.w - PATCH || cy >= a.h - PATCH) return null
        val reach = PATCH + within
        val wide = 2 * reach + 1
        val offX = moved.at(cx / a.w.toDouble(), cy / a.h.toDouble(), 0)
        val offY = moved.at(cx / a.w.toDouble(), cy / a.h.toDouble(), 1)
        fun inB(x: Double, y: Double, use: (Double, Double) -> Boolean) = back.at(x / a.w, y / a.w) { u, v -> use((u + offX) * b.w - 0.5, (v + offY) * b.w - 0.5) }
        for (dx in intArrayOf(-reach, reach)) for (dy in intArrayOf(-reach, reach)) {
            if (!inB(cx + 0.5 + dx, cy + 0.5 + dy) { x, y -> x >= 0 && y >= 0 && x < b.w - 1 && y < b.h - 1 }) return null
        }
        var sum = 0f
        var squares = 0f
        val mine = FloatArray((2 * PATCH + 1) * (2 * PATCH + 1)) { k ->
            val value = (a.light[(cy - PATCH + k / (2 * PATCH + 1)) * a.w + cx - PATCH + k % (2 * PATCH + 1)].toInt() and 0xFF).toFloat()
            sum += value
            squares += value * value
            value
        }
        val mean = sum / mine.size
        val spread = squares / mine.size - mean * mean
        if (spread < 30) return null
        val theirs = FloatArray(wide * wide)
        for (k in theirs.indices) inB(cx + 0.5 + k % wide - reach, cy + 0.5 + k / wide - reach) { x, y ->
            val (ix, iy) = x.toInt() to y.toInt()
            val (fx, fy) = (x - ix).toFloat() to (y - iy).toFloat()
            val at = iy * b.w + ix
            fun v(i: Int) = (b.light[i].toInt() and 0xFF).toFloat()
            theirs[k] = (v(at) * (1 - fx) + v(at + 1) * fx) * (1 - fy) + (v(at + b.w) * (1 - fx) + v(at + b.w + 1) * fx) * fy
            true
        }
        /** How alike they are with the second moved by this much, up to 1. */
        fun alike(mx: Int, my: Int, step: Int): Float {
            var s = 0f
            var ss = 0f
            var both = 0f
            var own = 0f
            var ownSquares = 0f
            var n = 0
            for (y in 0..2 * PATCH step step) for (x in 0..2 * PATCH step step) {
                val value = theirs[(y + within + my) * wide + x + within + mx]
                val here = mine[y * (2 * PATCH + 1) + x]
                s += value
                ss += value * value
                both += value * here
                own += here
                ownSquares += here * here
                n++
            }
            val apart = (ss / n - s / n * (s / n)) * (ownSquares / n - own / n * (own / n))
            return if (apart < 100) 0f else (both / n - s / n * (own / n)) / sqrt(apart)
        }
        var best = 0f
        var bx = 0
        var by = 0
        for (my in -within..within) for (mx in -within..within) {
            val like = alike(mx, my, 2)
            if (like > best) {
                best = like
                bx = mx
                by = my
            }
        }
        if (best < 0.6f || abs(bx) == within || abs(by) == within) return DIFFERENT
        val here = alike(bx, by, 1)
        if (here < 0.7f) return DIFFERENT
        // Between the pixels: the top of a parabola through this one and its neighbours.
        fun top(before: Float, after: Float): Double = (before - 2 * here + after).let { if (it > -1e-4f) 0.0 else ((before - after) / (2 * it)).toDouble().coerceIn(-0.5, 0.5) }
        val mx = bx + top(alike(bx - 1, by, 1), alike(bx + 1, by, 1))
        val my = by + top(alike(bx, by - 1, 1), alike(bx, by + 1, 1))
        val (ax, ay) = (cx + 0.5) / a.w to (cy + 0.5) / a.w
        return back.at(ax + mx / a.w, ay + my / a.w) { x, y -> back.at(ax, ay) { u, v -> doubleArrayOf(ax, ay, x + offX, y + offY, x + offX - u, y + offY - v) } }
    }

    // ------------------------------------------------------------------ all together

    private class Way(val from: Int, val to: Int, val link: SheetLink)

    /** Lays out all [pieces]. [links] has what each two of them (the lower number first) have in common. */
    fun arrange(pieces: List<SheetPiece>, links: Map<Pair<Int, Int>, SheetLink>): SheetLayout {
        if (pieces.isEmpty()) return SheetLayout(emptyList(), emptyList())
        val ways = links.map { (ends, link) -> Way(ends.first, ends.second, link) }
        val group = pieces.indices.map { start ->
            val seen = linkedSetOf(start)
            do {
                val more = ways.filter { (it.from in seen) != (it.to in seen) }.flatMap { listOf(it.from, it.to) }
                seen += more
            } while (more.isNotEmpty())
            seen
        }.maxBy { it.size }
        val views = arrayOfNulls<View>(pieces.size)
        val start = group.maxBy { i -> ways.filter { it.from == i || it.to == i }.sumOf { min(it.link.size, 150) } }
        views[start] = View.SAME
        // Along the clearest links first.
        while (true) {
            val way = ways.filter { (views[it.from] == null) != (views[it.to] == null) }.maxByOrNull { it.link.size } ?: break
            if (views[way.to] == null) views[way.to] = views[way.from]!! * way.link.secondToFirst
            else views[way.from] = views[way.to]!! * way.link.secondToFirst.back()
        }
        val those = group.sorted()
        var used = ways.filter { it.from in group }
        settle(pieces, those, used, views)
        // Now that it is known where to look, neighbours can be compared that weren't recognized before.
        val more = those.flatMap { i -> those.filter { it > i && i to it !in links }.map { i to it } }
            .mapNotNull { (i, j) -> confirm(pieces[i], pieces[j], views[i]!!.back() * views[j]!!)?.let { Way(i, j, it) } }
        if (more.isNotEmpty()) {
            used = used + more
            settle(pieces, those, used, views)
        }
        val bends = Array(pieces.size) { PlacedPiece.Bend() }
        fun placed(i: Int) = PlacedPiece(i, views[i]!!, pieces[i].tall, likeness(pieces[i], views[i]!!).let { hypot(it[0], it[1]) }, bends[i])
        repeat(12) {
            val now = pieces.indices.map { if (it in group) placed(it) else null }
            val moves = Array(pieces.size) { ArrayList<DoubleArray>() }
            for (way in used) {
                val (first, second) = now[way.from]!! to now[way.to]!!
                for (k in 0 until way.link.size) {
                    val (ax, ay) = way.link.inFirst[2 * k] to way.link.inFirst[2 * k + 1]
                    val (bx, by) = way.link.inSecond[2 * k] to way.link.inSecond[2 * k + 1]
                    val (dx, dy) = first.onSheet(ax, ay) { u, v -> second.onSheet(bx, by) { x, y -> x - u to y - v } }
                    val trust = 1 / (1 + (hypot(dx, dy) / 0.03).let { it * it })
                    moves[way.from] += doubleArrayOf(ax, ay, dx / 2, dy / 2, trust)
                    moves[way.to] += doubleArrayOf(bx, by, -dx / 2, -dy / 2, trust)
                }
            }
            val next = pieces.indices.toList().mapAtOnce { i -> if (moves[i].isEmpty()) bends[i] else bends[i].plus(moves[i], pieces[i].tall) }
            for (i in pieces.indices) bends[i] = next[i]
        }
        return SheetLayout(those.map(::placed), pieces.indices.filter { it !in group })
    }

    /** The five places of a photo that say how it lies: its corners and its middle. */
    private fun places(piece: SheetPiece) = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to piece.tall, 0.0 to piece.tall, 0.5 to piece.tall / 2)

    /** The photo as if taken from straight above that comes closest to [view]: cosine and sine times the size, and the move. */
    private fun likeness(piece: SheetPiece, view: View): DoubleArray {
        val from = places(piece)
        val to = from.map { (x, y) -> view.at(x, y) { u, v -> u to v } }
        val (mx, my) = from.sumOf { it.first } / 5 to from.sumOf { it.second } / 5
        val (nx, ny) = to.sumOf { it.first } / 5 to to.sumOf { it.second } / 5
        var a = 0.0
        var b = 0.0
        var all = 0.0
        for (k in from.indices) {
            val (x, y) = from[k].first - mx to from[k].second - my
            val (u, v) = to[k].first - nx to to[k].second - ny
            a += x * u + y * v
            b += x * v - y * u
            all += x * x + y * y
        }
        a /= all
        b /= all
        return doubleArrayOf(a, b, nx - a * mx + b * my, ny - b * mx - a * my)
    }

    /**
     * Moves all photos so that every link fits as well as it can at once: one after another, small errors would add up
     * around the sheet. Links alone would also fit if the whole sheet were seen at a slant, so of those the one
     * is taken in which the photos look most as if taken from straight above.
     */
    private fun settle(pieces: List<SheetPiece>, those: List<Int>, ways: List<Way>, views: Array<View?>) {
        val n = those.size * 8
        val slot = those.withIndex().associate { (k, i) -> i to k * 8 }
        // Photos taken with the same camera see about as much of the sheet each.
        fun unit(i: Int) = pieces[i].w / hypot(pieces[i].w.toDouble(), pieces[i].h.toDouble())
        val line = DoubleArray(16)
        for (round in 0 until 30) {
            val even = those.map { i -> likeness(pieces[i], views[i]!!).let { hypot(it[0], it[1]) } / unit(i) }.average()
            for (i in those) for (k in 0..5) views[i]!!.m[k] /= even
            val left = Array(n) { DoubleArray(n) }
            val right = DoubleArray(n)
            /** Adds the wish that [off], which changes with the numbers of one or two views as [line] says, becomes nothing. */
            fun wish(first: Int, second: Int, off: Double, weight: Double) {
                val at = IntArray(if (second < 0) 8 else 16) { if (it < 8) first + it else second + it - 8 }
                for (p in at.indices) if (line[p] != 0.0) {
                    for (q in at.indices) left[at[p]][at[q]] += weight * line[p] * line[q]
                    right[at[p]] -= weight * line[p] * off
                }
            }
            /** How the place of (x, y) changes with a view's numbers. */
            fun changes(view: View, x: Double, y: Double, k: Int, sign: Double, from: Int) {
                val z = view.m[6] * x + view.m[7] * y + 1
                val value = (view.m[3 * k] * x + view.m[3 * k + 1] * y + view.m[3 * k + 2]) / z
                for (p in 0..7) line[from + p] = 0.0
                line[from + 3 * k] = sign * x / z
                line[from + 3 * k + 1] = sign * y / z
                line[from + 3 * k + 2] = sign / z
                line[from + 6] = -sign * value * x / z
                line[from + 7] = -sign * value * y / z
            }
            for (way in ways) {
                val (first, second) = views[way.from]!! to views[way.to]!!
                val every = max(1, way.link.size / 120)
                for (k in 0 until way.link.size step every) {
                    val (ax, ay) = way.link.inFirst[2 * k] to way.link.inFirst[2 * k + 1]
                    val (bx, by) = way.link.inSecond[2 * k] to way.link.inSecond[2 * k + 1]
                    val (dx, dy) = first.at(ax, ay) { u, v -> second.at(bx, by) { x, y -> u - x to v - y } }
                    val trust = 1 / (1 + (hypot(dx, dy) / 0.003).let { it * it })
                    for (axis in 0..1) {
                        changes(first, ax, ay, axis, 1.0, 0)
                        changes(second, bx, by, axis, -1.0, 8)
                        wish(slot[way.from]!!, slot[way.to]!!, if (axis == 0) dx else dy, trust)
                    }
                }
            }
            for (i in those) {
                val view = views[i]!!
                val like = likeness(pieces[i], view)
                for ((x, y) in places(pieces[i])) {
                    val goal = doubleArrayOf(like[0] * x - like[1] * y + like[2], like[1] * x + like[0] * y + like[3])
                    for (axis in 0..1) {
                        changes(view, x, y, axis, 1.0, 0)
                        wish(slot[i]!!, -1, view.at(x, y) { u, v -> if (axis == 0) u else v } - goal[axis], 0.01)
                    }
                }
            }
            for (k in 0 until n) left[k][k] += 1e-7
            val change = solve(left, right) ?: return
            for (i in those) for (k in 0..7) views[i]!!.m[k] += change[slot[i]!! + k]
            if (change.all { abs(it) < 1e-7 }) break
        }
        // Upright like the first photo, or rather like all of them on average.
        val turns = those.map { i -> likeness(pieces[i], views[i]!!).let { atan2(it[1], it[0]) } }
        val turn = turns[0] + turns.map { angle -> (angle - turns[0]).let { it - (it / (PI / 2)).roundToInt() * (PI / 2) } }.average()
        val level = View(doubleArrayOf(cos(turn), sin(turn), 0.0, -sin(turn), cos(turn), 0.0, 0.0, 0.0, 1.0))
        for (i in those) views[i] = level * views[i]!!
    }

    /** With fewer pairs of marks than this, there is no saying how two photos lie. */
    private const val FEWEST = 10
    /** Of 256 answers. Marks that have nothing to do with each other differ in about 128, but there are millions of pairs. */
    private const val MOST_DIFFERENT = 82
    private const val TRIES = 6000
    /** Pixels around a mark that are compared. */
    private const val PATCH = 10
    private const val SAME_PLACES = 16
    private const val MARKS_COMPARED = 900
    /** Of the places that can be compared, this share has to look the same. */
    private const val SAME_SHARE = 0.55f
    /** Relative size of what is seen, by the difference of the levels. */
    private val STEP = DoubleArray(7) { k -> doubleArrayOf(0.5, 0.64, 0.8, 1.0, 1.25, 1.5625, 2.0)[k] }
}
