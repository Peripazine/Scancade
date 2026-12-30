package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.imaging.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Watches a book through the camera while somebody leafs through it, and tells when to take a photo: once a page has been
 * turned and the new ones lie still.
 *
 * The phone may be in a hand that shakes. So first it finds out how the camera has moved, from what most of the picture
 * does; only what moves differently is a hand or a page. The same goes for the pages: they are laid on the ones of the
 * last photo as the camera sees them now, and count as others only if both sides of the book show something else. While a
 * page is just being lifted, or a hand lies on it, one side is still the old one.
 */
class BookWatcher {

    enum class Step {
        /** No book has been seen yet. */
        LOOKING,
        /** Something moves, or did a moment ago. */
        MOVING,
        /** There is already a photo of these pages. */
        TURN,
    }

    var step = Step.LOOKING
        private set

    private var last: Look? = null
    /** What was seen when the last photo was taken, where the book was then, and how the camera has moved since. */
    private var taken: Look? = null
    private var takenBook: Corners? = null
    private var since = Shift.NONE
    /** Where the book was seen last. */
    private var lastBook: Corners? = null
    /** What has moved since the last photo, other than the camera. */
    private var swept = BooleanArray(0)
    private var stillSince = 0L
    private var asked = 0L
    private var others = 0
    private var isSame = false

    /**
     * What the camera shows at the time [now], in milliseconds: [pixels] row by row, [w] x [h], and where the [book] is, if
     * that can be seen. True when it is time for a photo; without a book in view only if it [mayBeHidden], and later.
     */
    fun look(pixels: IntArray, w: Int, h: Int, now: Long, book: Corners?, mayBeHidden: Boolean = false): Boolean {
        val look = Look.of(pixels, w, h, now)
        val before = last
        last = look
        if (book != null) lastBook = book
        if (before == null || !before.isLike(look)) {
            if (taken?.isLike(look) == false) taken = null
            swept = BooleanArray(look.patches)
            restart(now)
            return false
        }
        val shift = look.shiftFrom(before, Shift.NONE)
        val moved = look.movedSince(before, shift ?: Shift.NONE, swept)
        val pace = (shift ?: Shift.NONE).far * 1000 / (now - before.time).coerceAtLeast(1)
        if (moved > MOVES || pace > PACE) restart(now)
        val stillFor = now - stillSince
        val old = taken
        if (old == null) {
            step = if (book == null) Step.LOOKING else Step.MOVING
            return if (book != null) stillFor >= STILL else mayBeHidden && stillFor >= HIDDEN
        }
        if (shift != null) since = shift.after(since)
        val sweep = swept.count { it } / swept.size.toFloat()
        if (stillFor < STILL) {
            step = if (moved > MOVES || sweep > HAND) Step.MOVING else Step.TURN
            return false
        }
        // Seen once is enough until something moves again.
        if (isSame || now - asked < AGAIN) return false
        asked = now
        val news = look.newsSince(old, since, takenBook)
        if (news.isSame) {
            since = news.shift
            isSame = true
            swept.fill(false)
            step = Step.TURN
            return false
        }
        val isTurned = news.isOther && sweep > PAGE || news.isHalf && sweep > 1.6f * PAGE && stillFor > LONG
        others = if (isTurned) others + 1 else 0
        step = Step.MOVING
        return others >= 2
    }

    private fun restart(now: Long) {
        stillSince = now
        isSame = false
        others = 0
    }

    /** Call it when the photo was taken that was asked for, or one by hand: of what was seen last. */
    fun hasTaken() {
        taken = last
        takenBook = lastBook
        since = Shift.NONE
        swept.fill(false)
        isSame = true
        others = 0
        step = Step.TURN
    }

    /** From the beginning: the next pages that lie still are taken, whatever they are. */
    fun startOver() {
        taken = null
        last = null
        lastBook = null
        isSame = false
        others = 0
        swept.fill(false)
        step = Step.LOOKING
    }

    /** How the camera has moved: where a place of the older picture is now. In widths of the picture, from its middle. */
    private class Shift(val a: Float, val b: Float, val x: Float, val c: Float, val d: Float, val y: Float) {
        fun xOf(u: Float, v: Float) = a * u + b * v + x
        fun yOf(u: Float, v: Float) = c * u + d * v + y

        /** First [other], then this. */
        fun after(other: Shift) = Shift(
            a * other.a + b * other.c, a * other.b + b * other.d, a * other.x + b * other.y + x,
            c * other.a + d * other.c, c * other.b + d * other.d, c * other.x + d * other.y + y,
        )

        /** How far it moves the middle of the picture. */
        val far get() = sqrt(x * x + y * y)

        /** Nobody turns, tilts or lifts a phone that much between two pages. */
        val isSensible get() = (a * d - b * c).let { it > 0.5f && it < 2f } && abs(a - d) < 0.25f && abs(b + c) < 0.25f && abs(b - c) < 0.9f && abs(x) < 0.45f && abs(y) < 0.45f

        companion object { val NONE = Shift(1f, 0f, 0f, 0f, 1f, 0f) }
    }

    /** What other pages show, compared to earlier ones. */
    private class News(val shift: Shift, val isSame: Boolean, val isOther: Boolean, val isHalf: Boolean)

    /** A small, grey picture of what the camera saw at a [time]. */
    private class Look(private val light: Grid, val tall: Float, val time: Long) {

        class Grid(val v: FloatArray, val w: Int, val h: Int) {
            fun half(): Grid {
                val (hw, hh) = w / 2 to h / 2
                return Grid(FloatArray(hw * hh) { i ->
                    val at = i / hw * 2 * w + i % hw * 2
                    (v[at] + v[at + 1] + v[at + w] + v[at + w + 1]) / 4
                }, hw, hh)
            }

            /** What stands out from its surroundings, such as print; not how bright the paper is. */
            fun detail(): Grid {
                val sums = FloatArray((w + 1) * (h + 1))
                for (y in 0 until h) {
                    var row = 0f
                    for (x in 0 until w) {
                        row += v[y * w + x]
                        sums[(y + 1) * (w + 1) + x + 1] = sums[y * (w + 1) + x + 1] + row
                    }
                }
                return Grid(FloatArray(w * h) { i ->
                    val (x, y) = i % w to i / w
                    val (l, r) = max(0, x - AROUND) to min(w, x + AROUND + 1)
                    val (t, b) = max(0, y - AROUND) to min(h, y + AROUND + 1)
                    val mean = (sums[b * (w + 1) + r] - sums[t * (w + 1) + r] - sums[b * (w + 1) + l] + sums[t * (w + 1) + l]) / ((r - l) * (b - t))
                    (v[i] - mean).coerceIn(-40f, 40f)
                }, w, h)
            }

            /** The value between the places. Outside of the picture there is none. */
            fun at(x: Float, y: Float): Float {
                if (x < 0 || y < 0 || x > w - 1.001f || y > h - 1.001f) return Float.NaN
                val (ix, iy) = x.toInt() to y.toInt()
                val (fx, fy) = x - ix to y - iy
                val i = iy * w + ix
                return (v[i] * (1 - fx) + v[i + 1] * fx) * (1 - fy) + (v[i + w] * (1 - fx) + v[i + w + 1] * fx) * fy
            }
        }

        private val middle = light.half()
        private val small = middle.half()
        /** Finest first. */
        private val details: List<Grid> by lazy { listOf(light.detail(), middle.detail(), small.detail()) }
        /** Where things move is looked at in larger places. */
        val patches get() = middle.w * middle.h

        fun isLike(other: Look) = light.w == other.light.w && light.h == other.light.h

        /** Where each place of the older picture is in this one, laid back onto the older one. */
        private fun laidOn(size: Int, shift: Shift): Grid {
            val g = details[size]
            val out = FloatArray(g.w * g.h)
            for (y in 0 until g.h) for (x in 0 until g.w) {
                val u = (x + 0.5f - g.w / 2f) / g.w
                val v = (y + 0.5f - g.h / 2f) / g.w
                out[y * g.w + x] = g.at(shift.xOf(u, v) * g.w + g.w / 2f - 0.5f, shift.yOf(u, v) * g.w + g.h / 2f - 0.5f)
            }
            return Grid(out, g.w, g.h)
        }

        /** One part of the older picture: whether something is [printed] there or here, how [alike] they are at best, and how far away that is. */
        private class Tile(val u: Float, val v: Float, val printed: Boolean, val alike: Float, val dx: Float, val dy: Float)

        /** Looks for each part of the [old] picture near the place where [shift] says it is now, up to [reach] places away. */
        private fun tiles(old: Look, size: Int, shift: Shift, reach: Int): List<Tile> {
            val from = old.details[size]
            val now = laidOn(size, shift)
            val (w, h) = from.w to from.h
            val side = TILE
            val found = ArrayList<Tile>()
            for (row in 0 until h / side) for (column in 0 until w / side) {
                val (x0, y0) = column * side to row * side
                var bb = 0f
                for (y in y0 until y0 + side) for (x in x0 until x0 + side) bb += from.v[y * w + x].let { it * it }
                var best = -1f
                var most = 0f
                var bx = 0
                var by = 0
                val scores = FloatArray((2 * reach + 1) * (2 * reach + 1)) { -1f }
                for (dy in -reach..reach) for (dx in -reach..reach) {
                    if (y0 + dy < 0 || x0 + dx < 0 || y0 + dy + side > h || x0 + dx + side > w) continue
                    var ab = 0f
                    var aa = 0f
                    for (y in y0 until y0 + side) {
                        var i = (y + dy) * w + x0 + dx
                        var j = y * w + x0
                        repeat(side) {
                            val a = now.v[i++]
                            ab += a * from.v[j++]
                            aa += a * a
                        }
                    }
                    if (ab.isNaN()) continue
                    if (dx == 0 && dy == 0) most = aa
                    val alike = ab / sqrt(max(aa, 1f) * max(bb, 1f))
                    scores[(dy + reach) * (2 * reach + 1) + dx + reach] = alike
                    if (alike > best) {
                        best = alike
                        bx = dx
                        by = dy
                    }
                }
                if (best == -1f) continue
                fun score(x: Int, y: Int) = if (abs(x) > reach || abs(y) > reach) -1f else scores[(y + reach) * (2 * reach + 1) + x + reach]
                fun top(before: Float, after: Float) = if (before == -1f || after == -1f) 0f else (before - 2 * best + after).let { if (it > -1e-5f) 0f else ((before - after) / (2 * it)).coerceIn(-0.5f, 0.5f) }
                found += Tile(
                    (x0 + side / 2f - w / 2f) / w, (y0 + side / 2f - h / 2f) / w,
                    max(most, bb) > side * side * PRINT * PRINT, best,
                    (bx + top(score(bx - 1, by), score(bx + 1, by))) / w, (by + top(score(bx, by - 1), score(bx, by + 1))) / w,
                )
            }
            return found
        }

        /** [shift] made better with the parts that agree on where they are. */
        private fun better(shift: Shift, tiles: List<Tile>, within: Float): Shift? {
            val good = tiles.filter { it.printed && it.alike > LIKE }
            if (good.size < FEWEST) return null
            // Where each of them is, in this picture. What was found beside its place moves with everything else.
            val to = good.map { shift.xOf(it.u + it.dx, it.v + it.dy) to shift.yOf(it.u + it.dx, it.v + it.dy) }
            // Most go the same way; a hand and a page that moves don't.
            val mx = good.map { it.dx }.sorted()[good.size / 2]
            val my = good.map { it.dy }.sorted()[good.size / 2]
            var weights = FloatArray(good.size) { i -> val (p, q) = good[i].dx - mx to good[i].dy - my; good[i].alike / (1 + (p * p + q * q) / (within * within)) }
            var now: Shift? = null
            repeat(4) {
                now = fitted(good, to, weights) ?: return null
                weights = FloatArray(good.size) { i ->
                    val (p, q) = now!!.xOf(good[i].u, good[i].v) - to[i].first to now!!.yOf(good[i].u, good[i].v) - to[i].second
                    good[i].alike / (1 + (p * p + q * q) * 9 / (within * within)).let { it * it }
                }
            }
            return now?.takeIf { it.isSensible }
        }

        private fun fitted(from: List<Tile>, to: List<Pair<Float, Float>>, weights: FloatArray): Shift? {
            var (n, u, v) = Triple(0.0, 0.0, 0.0)
            for (i in from.indices) { n += weights[i]; u += weights[i] * from[i].u; v += weights[i] * from[i].v }
            u /= n
            v /= n
            // A little trust that nothing is squeezed, for when all that is seen lies on one line.
            var (uu, uv, vv) = Triple(n * 1e-4, 0.0, n * 1e-4)
            val x = doubleArrayOf(n * 1e-4, 0.0, 0.0)
            val y = doubleArrayOf(0.0, n * 1e-4, 0.0)
            for (i in from.indices) {
                val (p, q, k) = Triple(from[i].u - u, from[i].v - v, weights[i].toDouble())
                uu += k * p * p
                uv += k * p * q
                vv += k * q * q
                for ((sums, goal) in listOf(x to to[i].first, y to to[i].second)) {
                    sums[0] += k * p * goal
                    sums[1] += k * q * goal
                    sums[2] += k * goal
                }
            }
            val det = uu * vv - uv * uv
            if (det <= 0 || n <= 0) return null
            fun line(s: DoubleArray): Triple<Float, Float, Float> {
                val a = (s[0] * vv - s[1] * uv) / det
                val b = (s[1] * uu - s[0] * uv) / det
                return Triple(a.toFloat(), b.toFloat(), (s[2] / n - a * u - b * v).toFloat())
            }
            val (a, b, dx) = line(x)
            val (c, d, dy) = line(y)
            return Shift(a, b, dx, c, d, dy)
        }

        /** How the camera has moved since it saw the picture [before], or null if there is no telling. */
        fun shiftFrom(before: Look, guess: Shift): Shift? {
            val rough = better(guess, tiles(before, 2, guess, 6), 0.03f) ?: guess
            val good = better(rough, tiles(before, 1, rough, 4), 0.02f) ?: return null
            return better(good, tiles(before, 1, good, 2), 0.01f)
        }

        /**
         * The share of the picture that is different from a moment [before], apart from the camera's [shift]; those places
         * are noted in [swept]. What was right beside a place before doesn't count there.
         */
        fun movedSince(before: Look, shift: Shift, swept: BooleanArray): Float {
            val (w, h) = middle.w to middle.h
            val old = before.middle
            val back = back(shift) ?: return 1f
            // The camera may just have made everything brighter or darker.
            val gain = (middle.v.sum() / old.v.sum().coerceAtLeast(1f)).coerceIn(0.7f, 1.4f)
            val differs = ByteArray(w * h)
            var seen = 0
            for (y in 0 until h) for (x in 0 until w) {
                val u = (x + 0.5f - w / 2f) / w
                val v = (y + 0.5f - h / 2f) / w
                val ox = (back.xOf(u, v) * w + w / 2f).toInt()
                val oy = (back.yOf(u, v) * w + h / 2f).toInt()
                if (ox < 1 || oy < 1 || ox >= w - 1 || oy >= h - 1) continue
                seen++
                var least = 255f
                var most = 0f
                for (dy in -1..1) for (dx in -1..1) {
                    val at = old.v[(oy + dy) * w + ox + dx]
                    least = min(least, at)
                    most = max(most, at)
                }
                val at = middle.v[y * w + x] / gain
                if (at < least - 6 - least * 0.04f || at > most + 6 + most * 0.04f) differs[y * w + x] = 1
            }
            // A hand or a page changes whole patches; a phone that shakes only thin lines along what has an edge.
            var count = 0
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                if (differs[i] == 0.toByte()) continue
                var around = 0
                for (dy in -1..1) for (dx in -1..1) around += differs[i + dy * w + dx]
                if (around >= PATCH) {
                    count++
                    swept[i] = true
                }
            }
            return count / max(seen, w * h / 3).toFloat()
        }

        private fun back(s: Shift): Shift? {
            val det = s.a * s.d - s.b * s.c
            if (abs(det) < 0.1f) return null
            val (a, b, c) = Triple(s.d / det, -s.b / det, -s.c / det)
            val d = s.a / det
            return Shift(a, b, -a * s.x - b * s.y, c, d, -c * s.x - d * s.y)
        }

        /** Whether this shows the same pages as the [old] picture did, whose [book] was there. [guess] is how the camera may have moved since. */
        fun newsSince(old: Look, guess: Shift, book: Corners?): News {
            var best: Shift? = null
            var most = -1f
            for (start in listOf(guess, Shift.NONE) + likely(old)) {
                if (!start.isSensible) continue
                var shift = better(start, tiles(old, 1, start, 5), 0.03f) ?: continue
                shift = better(shift, tiles(old, 1, shift, 3), 0.015f) ?: continue
                val same = 1 - (shareOf(tiles(old, 1, shift, 2), book) { it.alike < SAME } ?: 1f)
                if (same > most) {
                    most = same
                    best = shift
                }
                if (same > 0.7f) break
            }
            val rough = best ?: return News(guess, isSame = false, isOther = false, isHalf = false)
            val shift = better(rough, tiles(old, 0, rough, 3), 0.01f) ?: rough
            val tiles = tiles(old, 0, shift, 3)
            // Each half of the book on its own, across as well as down: a page that is only lifted changes one of them.
            val quads = (book ?: AROUND_MIDDLE).list
            val (mx, my) = quads.map { it.x }.average().toFloat() - 0.5f to (quads.map { it.y }.average().toFloat() - 0.5f) * tall
            val halves = listOf<(Tile) -> Boolean>({ it.u < mx }, { it.u >= mx }, { it.v < my }, { it.v >= my })
                .mapNotNull { side -> shareOf(tiles.filter(side), book) { it.alike < SAME } }
            val all = shareOf(tiles, book) { it.alike < SAME } ?: return News(shift, isSame = false, isOther = true, isHalf = true)
            return News(shift, isSame = halves.none { it > UNCHANGED }, isOther = halves.all { it > CHANGED }, isHalf = all > CHANGED / 2)
        }

        /** The share of the printed parts of the [book] for which this is true, or null if there are too few. */
        private fun shareOf(tiles: List<Tile>, book: Corners?, test: (Tile) -> Boolean): Float? {
            val inside = tiles.filter { it.printed && (book ?: AROUND_MIDDLE).holds(it.u + 0.5f, it.v / tall + 0.5f) }
            return if (inside.size < FEWEST_PRINTED) null else inside.count(test) / inside.size.toFloat()
        }

        private fun Corners.holds(x: Float, y: Float): Boolean {
            val mx = list.map { it.x }.average().toFloat()
            val my = list.map { it.y }.average().toFloat()
            val inner = list.map { Spot(mx + (it.x - mx) * INNER, my + (it.y - my) * INNER) }
            val turns = inner.indices.map { i ->
                val (a, b) = inner[i] to inner[(i + 1) % 4]
                (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)
            }
            return turns.all { it > 0 } || turns.all { it < 0 }
        }

        /** Ways the camera may have moved, from what can be made out in the smallest picture: mostly the outline of the book. */
        private fun likely(old: Look): List<Shift> {
            val from = old.details[2]
            val (w, h) = from.w to from.h
            val found = ArrayList<Pair<Shift, Float>>()
            for (turn in TURNS) for (size in SIZES) {
                val start = Shift(size, -turn, 0f, turn, size, 0f)
                val now = laidOn(2, start)
                for (i in now.v.indices) if (now.v[i].isNaN()) now.v[i] = 0f
                for (dy in -h / 5..h / 5) for (dx in -w / 5..w / 5) {
                    var (ab, aa, bb) = Triple(0f, 1f, 1f)
                    for (y in max(0, -dy) until min(h, h - dy) step 2) for (x in max(0, -dx) until min(w, w - dx) step 2) {
                        val a = now.v[(y + dy) * w + x + dx]
                        val b = from.v[y * w + x]
                        ab += a * b
                        aa += a * a
                        bb += b * b
                    }
                    val alike = ab / sqrt(aa * bb)
                    if (alike > 0.25f) found += Shift(start.a, start.b, start.xOf(dx / w.toFloat(), dy / w.toFloat()), start.c, start.d, start.yOf(dx / w.toFloat(), dy / w.toFloat())) to alike
                }
            }
            found.sortByDescending { it.second }
            val best = ArrayList<Shift>()
            for ((shift, _) in found) {
                if (best.size == 3) break
                if (best.none { abs(it.x - shift.x) + abs(it.y - shift.y) < 0.06f && abs(it.b - shift.b) < 0.08f && abs(it.a - shift.a) < 0.09f }) best += shift
            }
            return best
        }

        companion object {
            fun of(pixels: IntArray, w: Int, h: Int, time: Long): Look {
                val by = max(1, max(w, h) / LONGEST)
                val (lw, lh) = w / by / 4 * 4 to h / by / 4 * 4
                return Look(Grid(FloatArray(lw * lh) { i ->
                    val (x0, y0) = i % lw * by to i / lw * by
                    var sum = 0
                    for (y in y0 until y0 + by) for (x in x0 until x0 + by) sum += luminance(pixels[y * w + x])
                    sum / (by * by).toFloat()
                }, lw, lh), h / w.toFloat(), time)
            }
        }
    }

    private companion object {
        /** So many milliseconds the pages have to lie still. */
        const val STILL = 900L
        /** And so many if there is no telling whether there is a book, or whether both sides are new. */
        const val HIDDEN = 2500L
        const val LONG = 3000L
        /** The pages are compared so often, until it is clear. */
        const val AGAIN = 250L
        const val LONGEST = 320
        const val AROUND = 5
        const val TILE = 16
        const val PRINT = 3.5f
        /** So much alike are two pictures of the same print at least, and different ones at most. */
        const val SAME = 0.82f
        /** Such a share of one side of the book looks different at most if the page is still the same, and at least if it is another. */
        const val UNCHANGED = 0.25f
        const val CHANGED = 0.45f
        /** The outline of the book stays the same whatever page is open. */
        const val INNER = 0.88f
        const val LIKE = 0.5f
        const val FEWEST = 6
        const val FEWEST_PRINTED = 5
        /** So many of nine places beside each other are a patch. */
        const val PATCH = 7
        /** More of the picture than this changes when something moves. */
        const val MOVES = 0.007f
        /** The camera moves less than this in a second, in widths of the picture, when it is held still. */
        const val PACE = 0.25f
        /** A hand that passes by covers more of the picture than this, one after the other, and a page that is turned at least so much. */
        const val HAND = 0.05f
        const val PAGE = 0.15f
        /** Turned to the right by so much, as the tangent, and so many times larger. */
        val TURNS = floatArrayOf(0f, -0.1f, 0.1f)
        val SIZES = floatArrayOf(1f, 0.9f, 1.1f)
        val AROUND_MIDDLE = Corners(Spot(0.08f, 0.08f), Spot(0.92f, 0.08f), Spot(0.92f, 0.92f), Spot(0.08f, 0.92f))
    }
}
