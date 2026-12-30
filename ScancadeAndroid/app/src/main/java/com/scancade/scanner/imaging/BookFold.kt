package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the fold between the two pages of an open book. The paper dips into it, so it is a dark valley, or a step
 * between a page turned to the light and one turned away from it. Unlike the edge of a picture or a table, it runs
 * from the very top of the book to the very bottom.
 */
internal class BookFold private constructor(
    /** The corners of both pages together, the upper left one of the left page first if the photo is the right way up. */
    val book: Corners,
    /** The ends of the fold, as places in the photo. */
    val top: Spot,
    val bottom: Spot,
    /** How clearly it is seen: 0 where there is none. */
    val clarity: Float,
) {

    val left get() = Corners(book.topLeft, top, bottom, book.bottomLeft)

    val right get() = Corners(top, book.topRight, book.bottomRight, bottom)

    /** The middle of the fold. */
    val middle get() = Spot((top.x + bottom.x) / 2, (top.y + bottom.y) / 2)

    /** Both pages in the order they are read, each [upright] as the corners of the book are. */
    fun pages(upright: Corners): List<Corners> =
        // Bound at the top, like a notepad: the upper page comes first.
        if (book == upright) listOf(left, right) else listOf(right.turned(3), left.turned(3))

    companion object {

    /** On which side of a page the fold beside it is: 0 for the left, 1 for the right, null if it isn't beside it. */
    fun sideOf(page: Corners, foldAt: Spot?): Float? {
        if (foldAt == null) return null
        val sides = page.list.indices.map { i ->
            val (a, b) = page.list[i] to page.list[(i + 1) % 4]
            Spot((a.x + b.x) / 2, (a.y + b.y) / 2)
        }
        return when (sides.indices.minBy { hypot(sides[it].x - foldAt.x, sides[it].y - foldAt.y) }) {
            PageEdges.LEFT -> 0f
            PageEdges.RIGHT -> 1f
            else -> null
        }
    }

    /**
     * Looks for the fold between [corners] that were found around something. It runs across the longer side: two pages
     * beside each other are wider than tall. If nothing is to be seen of it, it is taken to be in the middle.
     */
    fun find(colours: IntArray, w: Int, h: Int, corners: Corners): BookFold {
        fun length(a: Spot, b: Spot) = hypot((a.x - b.x) * w, (a.y - b.y) * h)
        val longer = with(corners) { (length(topLeft, topRight) + length(bottomLeft, bottomRight)) / (length(topLeft, bottomLeft) + length(topRight, bottomRight)).coerceAtLeast(1f) }
        val tries = ArrayList<BookFold>()
        if (longer > 1 / NEARLY_SQUARE) tries += across(colours, w, h, corners)
        if (longer < NEARLY_SQUARE) tries += across(colours, w, h, corners.turned())
        return tries.maxBy { it.clarity }
    }

    /** The same if it is known to run from the upper to the lower side of the [book]. */
    fun across(colours: IntArray, w: Int, h: Int, book: Corners): BookFold {
        val view = Perspective(book)
        val light = Array(ROWS) { row ->
            FloatArray(COLUMNS) { column ->
                val at = view.toPhoto(Spot(FIRST + column * STEP, (row + 0.5f) / ROWS))
                brightness(colours, w, h, at.x * w - 0.5f, at.y * h - 0.5f)
            }
        }
        val signs = Array(ROWS) { signs(light[it]) }
        var best = 0f
        var top = COLUMNS / 2
        var bottom = COLUMNS / 2
        val parts = FloatArray(PARTS)
        for (from in EDGE until COLUMNS - EDGE) for (to in max(EDGE, from - LEAN)..min(COLUMNS - EDGE - 1, from + LEAN)) {
            parts.fill(0f)
            for (row in 0 until ROWS) parts[row * PARTS / ROWS] += signs[row][((from + (to - from) * (row + 0.5f) / ROWS).roundToInt())]
            parts.sort()
            // Seen all along, even if a finger or a picture across both pages hides a part of it.
            var seen = 0f
            for (k in 1 until PARTS) seen += min(parts[k], parts[PARTS / 3] * 2)
            val aside = abs((from + to) / 2f - (COLUMNS - 1) / 2f) * STEP
            val score = seen * (1 - (aside / FURTHEST) * (aside / FURTHEST)).coerceAtLeast(0f)
            if (score > best) {
                best = score
                top = from
                bottom = to
            }
        }
        if (best < ROWS * FAINTEST) return BookFold(book, view.toPhoto(Spot(0.5f, 0f)), view.toPhoto(Spot(0.5f, 1f)), 0f)
        return BookFold(book, view.toPhoto(Spot(FIRST + top * STEP, 0f)), view.toPhoto(Spot(FIRST + bottom * STEP, 1f)), best / ROWS)
    }

    /** How much each place in a row looks like the fold: darker than the paper on both sides, or a sudden step. */
    private fun signs(row: FloatArray): FloatArray = FloatArray(COLUMNS) { x ->
        if (x < EDGE || x >= COLUMNS - EDGE) 0f else {
            fun usual(from: Int, to: Int): Float { var sum = 0f; for (i in from..to) sum += row[i]; return sum / (to - from + 1) }
            val here = usual(x - 1, x + 1)
            val (left, right) = usual(x - EDGE, x - 3) to usual(x + 3, x + EDGE)
            val valley = min(left, right) - here
            val step = abs(usual(x - 3, x - 1) - usual(x + 1, x + 3))
            ((max(valley, 0f) + step * 0.5f) / max(left, right).coerceAtLeast(20f)).coerceAtMost(CLEAR)
        }
    }

    private fun brightness(colours: IntArray, w: Int, h: Int, x: Float, y: Float): Float {
        val px = x.coerceIn(0f, w - 1.001f)
        val py = y.coerceIn(0f, h - 1.001f)
        val (ix, iy) = px.toInt() to py.toInt()
        val (fx, fy) = px - ix to py - iy
        val i = iy * w + ix
        val (right, down) = min(1, w - 1 - ix) to if (iy < h - 1) w else 0
        fun at(k: Int) = luminance(colours[k]).toFloat()
        return (at(i) * (1 - fx) + at(i + right) * fx) * (1 - fy) + (at(i + down) * (1 - fx) + at(i + down + right) * fx) * fy
    }

    /** Up to this many times as wide as tall it could be either way round. */
    private const val NEARLY_SQUARE = 1.12f
    private const val ROWS = 96
    /** The middle part of the book, in steps of half a percent. */
    private const val STEP = 0.005f
    private const val COLUMNS = 81
    private const val FIRST = 0.5f - (COLUMNS - 1) / 2 * STEP
    /** So many places on both sides are compared with the one between them. */
    private const val EDGE = 9
    /** How far apart its ends may be. */
    private const val LEAN = 10
    private const val PARTS = 12
    /** How far from the middle it may be, as a share of the book. */
    private const val FURTHEST = 0.17f
    private const val CLEAR = 0.25f
    private const val FAINTEST = 0.012f
}
}
