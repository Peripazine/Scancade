package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.luminance
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Follows the phone while it is moved over a large sheet, row by row, and tells when to take the next photo: while the last
 * one is still half in view. It finds its way by what is printed on the sheet.
 */
internal class SweepWatcher {

    enum class Step {
        /** There is no photo yet to go on from. */
        START,
        /** All is well: go on. */
        MOVE,
        /** It is time for a photo, as soon as the phone is held still. */
        HOLD,
        /** Too fast for sharp photos. */
        FAST,
        /** Hardly any of the parts that have been photographed is in view. */
        FAR,
        /** It doesn't know any more where on the sheet this is. */
        LOST,
        /** There is too little on this part of the sheet to find the way. */
        EMPTY,
    }

    /** Where the middle of a picture is on the sheet. Everything is measured in widths of the picture. */
    data class Place(val x: Float, val y: Float)

    /** A photo of a part of the sheet, by its name, and where that part is. */
    data class Photo(val name: String, val place: Place)

    /** A photo from before, as a small [picture]. */
    class Earlier(val name: String, val picture: Pixels, val place: Place)

    /**
     * All there is to show: where the photos are, and where the phone is now, unless it is lost. What the photos show that
     * are [missing] can't be joined, and no other one shows it yet.
     */
    class Seen(val photos: List<Photo>, val here: Place?, val tall: Float, val step: Step, val missing: Set<String> = emptySet())

    var seen = Seen(emptyList(), null, 4 / 3f, Step.START)
        private set

    private class Known(val look: Look, val place: Place, val name: String = "")

    private val photos = ArrayList<Known>()
    /** Photos that can't be joined with the others, by their names. What they show has to be photographed once more. */
    var misfits: Set<String> = emptySet()
    private val good get() = photos.filter { it.name !in misfits }.ifEmpty { photos }
    /** The picture that the next ones are compared with, and the last one. */
    private var anchor: Known? = null
    private var last: Known? = null
    private var here: Place? = null
    private val trail = ArrayDeque<Pair<Long, Place>>()
    private var turn = 0

    /** Goes on from photos that were taken before, and whose places are known. */
    fun startFrom(before: List<Earlier>) {
        photos.clear()
        before.mapTo(photos) { Known(Look.of(it.picture.argb, it.picture.w, it.picture.h), it.place, it.name) }
        forgetWhere()
        show(if (photos.isEmpty()) Step.START else Step.LOST)
    }

    /** What the camera shows at the time [now], in milliseconds. True when it is time for a photo. */
    fun look(pixels: IntArray, w: Int, h: Int, now: Long): Boolean {
        val look = Look.of(pixels, w, h)
        // Photos of another shape, or from a phone that was held the other way, are of no use here.
        if (photos.none { it.look.isLike(look) }) photos.clear()
        if (photos.isEmpty()) {
            anchor = null
            last = Known(look, Place(0f, 0f))
            here = last!!.place
            return show(Step.START, look)
        }
        val place = where(look)
        here = place
        if (place == null) {
            trail.clear()
            return show(if (look.isEmpty) Step.EMPTY else Step.LOST, look)
        }
        trail += now to place
        while (trail.size > 2 && now - trail.first().first > PACE_TIME) trail.removeFirst()
        val (since, from) = trail.first()
        val pace = if (now - since < PACE_TIME / 3) 0f else hypot(place.x - from.x, place.y - from.y) * 1000 / (now - since)
        val shared = good.maxOf { shared(place, it.place, look.tall) }
        val isNew = shared < HALF && bare(place, look.tall) > NEW
        return when {
            shared < LEAST -> show(Step.FAR, look)
            pace > FAST || isNew && pace > SLOW -> show(Step.FAST, look)
            !isNew -> show(Step.MOVE, look)
            // Whoever doesn't stop gets a photo anyway before it is too late.
            now - since >= PACE_TIME / 3 && (pace < STILL || shared < LATE) -> {
                show(Step.HOLD, look)
                true
            }
            else -> show(Step.HOLD, look)
        }
    }

    /** Call it when the photo was taken that was asked for, or one by hand: of what was seen last. */
    fun hasTaken(name: String) {
        val now = last?.let { Known(it.look, it.place, name) } ?: return
        photos += now
        anchor = now
        last = now
        trail.clear()
        show(Step.MOVE)
    }

    /** This photo isn't wanted. */
    fun forget(name: String) {
        photos.removeAll { it.name == name }
        if (photos.isEmpty()) forgetWhere()
        show(if (photos.isEmpty()) Step.START else if (here == null) Step.LOST else Step.MOVE)
    }

    private fun forgetWhere() {
        anchor = null
        last = null
        here = null
        trail.clear()
    }

    private fun show(step: Step, look: Look? = null): Boolean {
        val tall = look?.tall ?: seen.tall
        val missing = photos.filter { it.name in misfits && bare(it.place, tall) > NEW }.mapTo(HashSet()) { it.name }
        // One whose place is taken by a better one is of no interest any more.
        val shown = photos.filter { it.name !in misfits || it.name in missing }
        seen = Seen(shown.map { Photo(it.name, it.place) }, here, tall, step, missing)
        return false
    }

    /** How much of one picture is also on another. */
    private fun shared(a: Place, b: Place, tall: Float) = max(0f, 1 - abs(a.x - b.x)) * max(0f, 1 - abs(a.y - b.y) / tall)

    /** How much of the picture is on no photo yet. */
    private fun bare(place: Place, tall: Float): Float {
        var bare = 0
        val good = good
        for (row in 0 until 12) for (column in 0 until 12) {
            val (x, y) = place.x + (column + 0.5f) / 12 - 0.5f to place.y + ((row + 0.5f) / 12 - 0.5f) * tall
            if (good.none { abs(x - it.place.x) < 0.5f && abs(y - it.place.y) < tall / 2 }) bare++
        }
        return bare / 144f
    }

    private fun where(look: Look): Place? {
        if (look.isEmpty) return null
        val before = last
        val from = anchor
        var place: Place? = null
        if (from != null && before != null && from.look.isLike(look)) {
            // It is most likely still near where it was a moment ago.
            val guess = Place(before.place.x - from.place.x, before.place.y - from.place.y)
            place = look.shiftFrom(from.look, guess, NEAR)?.let { Place(from.place.x + it.x, from.place.y + it.y) }
            if (place == null && before !== from) {
                anchor = before
                place = look.shiftFrom(before.look, Place(0f, 0f), WIDE)?.let { Place(before.place.x + it.x, before.place.y + it.y) }
            } else if (place != null && shared(place, from.place, look.tall) < 0.6f && before !== from) anchor = before
        }
        if (place != null) {
            // The way adds up small errors. The photos say where this really is.
            val near = photos.maxBy { shared(place!!, it.place, look.tall) }
            if (near !== anchor && shared(place, near.place, look.tall) > 0.45f && near.look.isLike(look)) {
                look.shiftFrom(near.look, Place(place.x - near.place.x, place.y - near.place.y), NEAR, SURE)?.let {
                    place = Place(near.place.x + it.x, near.place.y + it.y)
                    anchor = Known(look, place!!)
                }
            }
        } else {
            // Somewhere on the sheet: a few of the photos each time, the last ones first.
            for (k in 0 until min(photos.size, 4)) {
                val photo = photos[photos.lastIndex - (turn + k) % photos.size]
                if (!photo.look.isLike(look)) continue
                val shift = look.shiftFrom(photo.look, null, 0, SURE) ?: continue
                place = Place(photo.place.x + shift.x, photo.place.y + shift.y)
                anchor = Known(look, place!!)
                turn = 0
                break
            }
            if (place == null) turn = (turn + 4) % photos.size
        }
        place?.let { last = Known(look, it) }
        return place
    }

    /** A small, grey picture without the light on it: only what stands out from what is around it. Three sizes, each half of the one before. */
    private class Look(private val sizes: List<Grid>, val tall: Float) {

        class Grid(val v: FloatArray, val w: Int, val h: Int)

        val isEmpty: Boolean = sizes[0].v.let { v -> sqrt(v.sumOf { (it * it).toDouble() } / v.size) < 1.6 }

        fun isLike(other: Look) = sizes[0].w == other.sizes[0].w && sizes[0].h == other.sizes[0].h

        /**
         * How far the camera has moved since it saw [old], in widths of the picture, or null if there is no telling: about
         * as far as [guess], give or take [reach] places of the middle size, or anywhere. Lines of text look alike all
         * over a sheet. So the right place is not just the one where most is alike, but one that stands out from those
         * beside it: by [clear].
         */
        fun shiftFrom(old: Look, guess: Place?, reach: Int, clear: Float = LIKELY): Place? {
            val middle = sizes[1]
            var best = ArrayList<IntArray>()
            if (guess != null) {
                val (gx, gy) = Math.round(guess.x * middle.w) to Math.round(guess.y * middle.w)
                best.add(search(1, old, gx, gy, reach, 2) ?: return null)
            } else {
                val small = sizes[2]
                val all = ArrayList<Pair<IntArray, Float>>()
                for (dy in -small.h * 2 / 3..small.h * 2 / 3) for (dx in -small.w * 2 / 3..small.w * 2 / 3) {
                    val a = alike(2, old, dx, dy, 1)
                    if (a > 0.2f) all += intArrayOf(dx, dy) to a
                }
                all.sortByDescending { it.second }
                for ((shift, _) in all) {
                    if (best.size == 5) break
                    if (best.none { abs(it[0] - 2 * shift[0]) + abs(it[1] - 2 * shift[1]) < 6 }) best.add(intArrayOf(2 * shift[0], 2 * shift[1]))
                }
                best = best.mapNotNullTo(ArrayList()) { search(1, old, it[0], it[1], 2, 2) }
            }
            val found = best.mapNotNull { search(0, old, 2 * it[0], 2 * it[1], 2, 2) }.maxByOrNull { alike(0, old, it[0], it[1], 1) } ?: return null
            val (dx, dy) = found[0] to found[1]
            val top = alike(0, old, dx, dy, 1)
            if (top < LEAST_ALIKE || top - beside(old, dx, dy, top - clear) < clear) return null
            fun between(before: Float, after: Float) = (before - after) / (2 * (before - 2 * top + after)).let { if (it > -1e-6f) -1f else it }
            val x = dx + between(alike(0, old, dx - 1, dy, 1), alike(0, old, dx + 1, dy, 1)).coerceIn(-0.5f, 0.5f)
            val y = dy + between(alike(0, old, dx, dy - 1, 1), alike(0, old, dx, dy + 1, 1)).coerceIn(-0.5f, 0.5f)
            return Place(x / sizes[0].w, y / sizes[0].w)
        }

        /** The most that is alike at some distance from the shift ([dx], [dy]). It stops looking once that is [enough]. */
        private fun beside(old: Look, dx: Int, dy: Int, enough: Float): Float {
            var most = 0f
            for (y in -10..10) for (x in -10..10) {
                if (max(abs(x), abs(y)) < 3) continue
                most = max(most, alike(0, old, dx + x, dy + y, 2))
                if (most > enough) return most
            }
            return most
        }

        private fun search(size: Int, old: Look, x: Int, y: Int, reach: Int, step: Int): IntArray? {
            var most = 0f
            var best: IntArray? = null
            for (dy in y - reach..y + reach) for (dx in x - reach..x + reach) {
                val a = alike(size, old, dx, dy, step)
                if (a > most) { most = a; best = intArrayOf(dx, dy) }
            }
            return best
        }

        /** How much what both show is alike if the camera has moved by so many places. 1 is the same. */
        private fun alike(size: Int, old: Look, dx: Int, dy: Int, step: Int): Float {
            val (a, b) = sizes[size] to old.sizes[size]
            val (l, r) = max(0, -dx) to min(a.w, a.w - dx)
            val (t, u) = max(0, -dy) to min(a.h, a.h - dy)
            if (r <= l || u <= t || (r - l) * (u - t) < a.w * a.h * 0.28f) return -1f
            var ab = 0f
            var aa = 1f
            var bb = 1f
            for (y in t until u step step) {
                var i = y * a.w + l
                var j = (y + dy) * a.w + l + dx
                val end = y * a.w + r
                while (i < end) {
                    val p = a.v[i]
                    val q = b.v[j]
                    ab += p * q
                    aa += p * p
                    bb += q * q
                    i += step
                    j += step
                }
            }
            return ab / sqrt(aa * bb)
        }

        companion object {
            fun of(pixels: IntArray, w: Int, h: Int): Look {
                val by = max(1, max(w, h) / 160)
                val (lw, lh) = w / by / 4 * 4 to h / by / 4 * 4
                val light = FloatArray(lw * lh) { i ->
                    val (x0, y0) = i % lw * by to i / lw * by
                    var sum = 0
                    for (y in y0 until y0 + by) for (x in x0 until x0 + by) sum += luminance(pixels[y * w + x])
                    sum / (by * by).toFloat()
                }
                var grid = Grid(light, lw, lh)
                val sizes = ArrayList<Grid>()
                repeat(3) {
                    sizes += standingOut(grid)
                    grid = half(grid)
                }
                return Look(sizes, h / w.toFloat())
            }

            private fun half(g: Grid): Grid {
                val (w, h) = g.w / 2 to g.h / 2
                return Grid(FloatArray(w * h) { i ->
                    val at = i / w * 2 * g.w + i % w * 2
                    (g.v[at] + g.v[at + 1] + g.v[at + g.w] + g.v[at + g.w + 1]) / 4
                }, w, h)
            }

            private fun standingOut(g: Grid): Grid {
                val (w, h) = g.w to g.h
                val sums = FloatArray((w + 1) * (h + 1))
                for (y in 0 until h) {
                    var row = 0f
                    for (x in 0 until w) {
                        row += g.v[y * w + x]
                        sums[(y + 1) * (w + 1) + x + 1] = sums[y * (w + 1) + x + 1] + row
                    }
                }
                return Grid(FloatArray(w * h) { i ->
                    val (x, y) = i % w to i / w
                    val (l, r) = max(0, x - AROUND) to min(w, x + AROUND + 1)
                    val (t, b) = max(0, y - AROUND) to min(h, y + AROUND + 1)
                    val mean = (sums[b * (w + 1) + r] - sums[t * (w + 1) + r] - sums[b * (w + 1) + l] + sums[t * (w + 1) + l]) / ((r - l) * (b - t))
                    // Dark and light parts of a picture count no more than letters.
                    (g.v[i] - mean).coerceIn(-40f, 40f)
                }, w, h)
            }

            private const val AROUND = 5
        }
    }

    private companion object {
        /** A photo is due once it shares less than this with all others, and shows so much that is new. */
        const val HALF = 0.5f
        const val NEW = 0.15f
        /** With less than this in common photos can't be joined. */
        const val LEAST = 0.3f
        const val LATE = 0.42f
        /** Widths of the picture in a second: hardly moving at all, slow enough for a photo, and too fast to follow. */
        const val STILL = 0.07f
        const val SLOW = 0.18f
        const val FAST = 0.6f
        /** The pace is measured over so many milliseconds. */
        const val PACE_TIME = 300L
        const val NEAR = 7
        const val WIDE = 16
        /** How alike two pictures of the same place are at least, and by how much that stands out: beside the last place, and anywhere. */
        const val LEAST_ALIKE = 0.3f
        const val LIKELY = 0.09f
        const val SURE = 0.12f
    }
}
