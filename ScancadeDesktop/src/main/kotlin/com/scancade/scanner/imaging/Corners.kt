package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on a picture, as a fraction of its width and height. */
data class Spot(val x: Float, val y: Float) {

    /** The same place once the picture was turned to the right, [quarters] times. */
    fun onTurned(quarters: Int): Spot = when (quarters.mod(4)) {
        1 -> Spot(1 - y, x)
        2 -> Spot(1 - x, 1 - y)
        3 -> Spot(y, 1 - x)
        else -> this
    }
}

/** Where the four corners of a page are in a photo. Plain Kotlin, so it can be unit-tested. */
data class Corners(val topLeft: Spot, val topRight: Spot, val bottomRight: Spot, val bottomLeft: Spot) {

    /** Clockwise from the top left. */
    val list: List<Spot> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun moved(index: Int, to: Spot): Corners = of(list.toMutableList().also { it[index] = to })

    /** The same corners with the page turned to the right, [quarters] times. */
    fun turned(quarters: Int = 1): Corners = of(List(4) { list[(it - quarters).mod(4)] })

    /** Where the corners are once the picture itself was turned to the right, [quarters] times. Each keeps its number. */
    fun onTurned(quarters: Int): Corners = of(list.map { it.onTurned(quarters) })

    /**
     * One side moved as a whole, on a picture shown at [w] x [h]: the one from corner [side] to the next, by as much of
     * ([dx], [dy]) as leads straight away from it. Its two corners slide along the sides next to it, so those stay where
     * they are, even on a page seen at an angle. It stops at the edge of the picture, and before it reaches the other side.
     */
    fun sideMoved(side: Int, dx: Float, dy: Float, w: Float, h: Float): Corners {
        val (first, second) = side to (side + 1) % 4
        fun at(i: Int) = list[i].let { it.x * w to it.y * h }
        val (ax, ay) = at(first)
        val (bx, by) = at(second)
        val long = hypot(bx - ax, by - ay)
        if (long < 1f) return this
        // Straight away from the side.
        val (nx, ny) = -(by - ay) / long to (bx - ax) / long
        val far = dx * nx + dy * ny

        /** The way of one corner for each step the side goes. */
        fun way(x: Float, y: Float, beside: Int): Pair<Float, Float> {
            val (ox, oy) = at(beside)
            val far1 = hypot(x - ox, y - oy)
            val straight = if (far1 < 1f) 0f else ((x - ox) * nx + (y - oy) * ny) / far1
            // Along a side that hardly leads away from this one the corner would shoot off.
            if (abs(straight) < 0.35f) return nx to ny
            return (x - ox) / far1 / straight to (y - oy) / far1 / straight
        }
        val (awx, awy) = way(ax, ay, (side + 3) % 4)
        val (bwx, bwy) = way(bx, by, (side + 2) % 4)
        fun by(share: Float): Corners {
            val s = far * share
            val a = Spot(((ax + awx * s) / w).coerceIn(0f, 1f), ((ay + awy * s) / h).coerceIn(0f, 1f))
            val b = Spot(((bx + bwx * s) / w).coerceIn(0f, 1f), ((by + bwy * s) / h).coerceIn(0f, 1f))
            return of(list.toMutableList().also { it[first] = a; it[second] = b })
        }
        /** How far the side is from the two corners across from it, at the least. */
        fun Corners.room() = list.let { l ->
            listOf(first to (side + 3) % 4, second to (side + 2) % 4).minOf { (i, j) -> hypot((l[i].x - l[j].x) * w, (l[i].y - l[j].y) * h) }
        }
        val whole = by(1f)
        if (!isUsable()) return whole
        val least = min(room(), LEAST_ROOM * max(w, h))
        fun Corners.isFine() = isUsable() && room() >= least
        if (whole.isFine()) return whole
        var (fine, not) = 0f to 1f
        repeat(14) { ((fine + not) / 2).let { if (by(it).isFine()) fine = it else not = it } }
        return by(fine)
    }

    /** False when sides cross or the shape is squashed flat: there would be nothing sensible to cut out. */
    fun isUsable(): Boolean = list.indices.all { i ->
        val a = list[i]
        val b = list[(i + 1) % 4]
        val c = list[(i + 2) % 4]
        (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 0.002f
    }

    /** A hair smaller, so that no sliver of the background shows along the sides. */
    fun trimmed(share: Float): Corners {
        val middleX = list.map { it.x }.average().toFloat()
        val middleY = list.map { it.y }.average().toFloat()
        return of(list.map { Spot(it.x + (middleX - it.x) * share, it.y + (middleY - it.y) * share) })
    }

    /** Share of the picture inside the corners. */
    fun area(): Float {
        var twice = 0f
        for (i in list.indices) {
            val a = list[i]
            val b = list[(i + 1) % 4]
            twice += a.x * b.y - b.x * a.y
        }
        return twice / 2
    }

    /** A straight piece of the photo, where nothing is seen at an angle. */
    private val isCrop: Boolean
        get() = list.indices.all { i -> list[i].x == list[(i + 1) % 4].x || list[i].y == list[(i + 1) % 4].y }

    /**
     * Size of the flattened page in a photo of [w] x [h], so that no side of it loses detail. Seen at an
     * angle a page looks shorter than it is. With the camera's [focal] length in pixels it gets its real
     * proportions back, and if those are within [tolerance] of a usual paper size, exactly that shape.
     * Proportions that are [known] already are kept.
     */
    fun flatSize(w: Int, h: Int, focal: Float? = null, tolerance: Float = 0.02f, known: Float? = null): Pair<Int, Int> {
        fun length(a: Spot, b: Spot) = hypot((a.x - b.x) * w, (a.y - b.y) * h)
        val wide = max(length(topLeft, topRight), length(bottomLeft, bottomRight)).coerceAtLeast(1f)
        val tall = max(length(topLeft, bottomLeft), length(topRight, bottomRight)).coerceAtLeast(1f)
        val shape = known?.takeIf { it.isFinite() && it > 0f } ?: run {
            if (focal == null || isCrop || !isUsable()) return wide.roundToInt() to tall.roundToInt()
            val seen = tall / wide
            val real = Perspective(this).heightForWidth(w, h, focal)
            if (!real.isFinite()) return wide.roundToInt() to tall.roundToInt()
            usualShape(real.coerceIn(seen * 0.55f, seen * 1.8f), tolerance)
        }
        val (fullW, fullH) = max(wide, tall / shape).let { it to it * shape }
        // Never more pixels than the photo has: there is memory for one picture of that size.
        val k = min(1f, sqrt(w.toFloat() * h / (fullW * fullH)))
        return (fullW * k).roundToInt().coerceAtLeast(1) to (fullH * k).roundToInt().coerceAtLeast(1)
    }

    /** The paper size nearest to a page that is [shape] times as tall as wide, upright or on its side. */
    private fun usualShape(shape: Float, tolerance: Float): Float =
        PAPER_SHAPES.flatMap { listOf(it, 1 / it) }.minBy { abs(it / shape - 1) }.takeIf { abs(it / shape - 1) < tolerance } ?: shape

    /** The same frame turned by [degrees] to the right on a photo of [w] x [h], and small enough to stay in it. */
    fun leaning(degrees: Float, w: Int, h: Int): Corners {
        val angle = Math.toRadians(degrees.toDouble())
        val (cos, sin) = cos(angle).toFloat() to sin(angle).toFloat()
        val around = list.map { (x, y) ->
            val (dx, dy) = (x - 0.5f) * w to (y - 0.5f) * h
            Spot((dx * cos - dy * sin) / w, (dx * sin + dy * cos) / h)
        }
        val furthest = around.maxOf { max(abs(it.x), abs(it.y)) }
        val k = min(1f, 0.5f / furthest)
        return of(around.map { Spot(0.5f + it.x * k, 0.5f + it.y * k) })
    }

    companion object {
        /** How much taller than wide: A4, letter, legal, long bond paper (folio), and cards. */
        private val PAPER_SHAPES = listOf(1.4142f, 11 / 8.5f, 14 / 8.5f, 13 / 8.5f, CARD_SHAPE)

        /** How close a side can be moved to the one across from it, as a share of the picture. */
        private const val LEAST_ROOM = 0.05f

        /** The photo from edge to edge. */
        val WHOLE = Corners(Spot(0f, 0f), Spot(1f, 0f), Spot(1f, 1f), Spot(0f, 1f))

        /** A frame a little inside the photo, for when the page can't be found. */
        val DEFAULT = Corners(Spot(0.06f, 0.06f), Spot(0.94f, 0.06f), Spot(0.94f, 0.94f), Spot(0.06f, 0.94f))

        fun of(clockwise: List<Spot>) = Corners(clockwise[0], clockwise[1], clockwise[2], clockwise[3])
    }
}

/**
 * Phone cameras store a photo as the sensor saw it, plus a note (EXIF orientation, 1 to 8) on how
 * to turn it. This finds the stored place of a point on the upright picture.
 */
internal fun storedSpot(upright: Spot, orientation: Int): Spot = with(upright) {
    when (orientation) {
        2 -> Spot(1 - x, y)
        3 -> Spot(1 - x, 1 - y)
        4 -> Spot(x, 1 - y)
        5 -> Spot(y, x)
        6 -> Spot(y, 1 - x)
        7 -> Spot(1 - y, 1 - x)
        8 -> Spot(1 - y, x)
        else -> this
    }
}

internal fun isSideways(orientation: Int): Boolean = orientation in 5..8
