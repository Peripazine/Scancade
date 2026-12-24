package com.scancade.scanner.imaging

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A sheet that is too large for one photo, as far as it has been photographed: [names] of the photos, and how they lie. */
class LargeSheet private constructor(
    val names: List<String>,
    private val pieces: List<SheetPiece>,
    private val links: Map<Pair<Int, Int>, SheetLink>,
    private val layout: SheetLayout,
) {
    /** Those that belong together, in the order they were added. */
    val joined: List<String> get() = layout.placed.map { names[it.index] }

    /** Those whose place on the sheet wasn't found. */
    val left: List<String> get() = layout.left.map { names[it] }

    fun saysMuch(name: String): Boolean = pieces.getOrNull(names.indexOf(name))?.saysMuch ?: true

    /** With another photo. This takes a moment: it is compared with all others. */
    fun plus(name: String, piece: SheetPiece): LargeSheet {
        val more = pieces.indices.mapNotNull { i -> SheetJoiner.link(pieces[i], piece)?.let { (i to pieces.size) to it } }
        return of(names + name, pieces + piece, links + more)
    }

    fun without(name: String): LargeSheet {
        val gone = names.indexOf(name)
        if (gone < 0) return this
        fun now(i: Int) = if (i > gone) i - 1 else i
        val kept = links.filterKeys { (i, j) -> i != gone && j != gone }.mapKeys { (ends, _) -> now(ends.first) to now(ends.second) }
        return of(names - name, pieces.filterIndexed { i, _ -> i != gone }, kept)
    }

    /** What paints the sheet with at most so many pixels, from photos of the sizes that [sizeOf] gives, the right way up. */
    fun painter(mostPixels: Int, longestSide: Int, sizeOf: (String) -> Pair<Int, Int>): SheetPainter =
        SheetPainter(pieces, layout, names.map(sizeOf), mostPixels, longestSide)

    companion object {
        /** Enough for a poster in five rows of four. */
        const val MOST_PHOTOS = 20

        val EMPTY = of(emptyList(), emptyList(), emptyMap())

        private fun of(names: List<String>, pieces: List<SheetPiece>, links: Map<Pair<Int, Int>, SheetLink>) =
            LargeSheet(names, pieces, links, SheetJoiner.arrange(pieces, links))
    }
}

/** The most pixels that any picture is opened or made with: as many as 6000 x 4500 have. */
const val MOST_PIXELS_OPENED = 27_000_000

/**
 * The longer side of a picture of [w] x [h] opened at full size: all of it, unless it has more pixels than phones and
 * computers have memory for. A long banner may be longer than a photo.
 */
fun longestSideOpened(w: Int, h: Int): Int {
    val k = min(1.0, sqrt(MOST_PIXELS_OPENED / (w.toDouble() * h)))
    return min(LONGEST_SIDE_OPENED, (max(w, h) * k).roundToInt().coerceAtLeast(1))
}

const val LONGEST_SIDE_OPENED = 12_000

/** A picture in memory, row by row. */
class Pixels(override val w: Int, override val h: Int, val argb: IntArray = IntArray(w * h)) : PixelBoard {

    override fun read(into: IntArray, x: Int, y: Int, w: Int, h: Int) {
        for (row in 0 until h) System.arraycopy(argb, (y + row) * this.w + x, into, row * w, w)
    }

    override fun write(from: IntArray, x: Int, y: Int, w: Int, h: Int) {
        for (row in 0 until h) System.arraycopy(from, row * w, argb, (y + row) * this.w + x, w)
    }

    /** The same picture with its longer side at most [most]: every new pixel is the average of those it covers. */
    fun smaller(most: Int): Pixels {
        val k = most / max(w, h).toFloat()
        if (k >= 1) return this
        val (toW, toH) = (w * k).roundToInt().coerceAtLeast(1) to (h * k).roundToInt().coerceAtLeast(1)
        return Pixels(toW, toH, IntArray(toW * toH) { i ->
            val left = i % toW * w / toW
            val top = i / toW * h / toH
            val right = max(left + 1, (i % toW + 1) * w / toW)
            val bottom = max(top + 1, (i / toW + 1) * h / toH)
            var red = 0
            var green = 0
            var blue = 0
            for (y in top until bottom) for (x in left until right) {
                val c = argb[y * w + x]
                red += c shr 16 and 0xFF
                green += c shr 8 and 0xFF
                blue += c and 0xFF
            }
            val n = (right - left) * (bottom - top)
            0xFF shl 24 or (red / n shl 16) or (green / n shl 8) or blue / n
        })
    }
}

/** A photo of a part of a large sheet: what is needed to find its place, and a small version of it to show. */
class SheetPhoto private constructor(val piece: SheetPiece, val small: Pixels) {
    companion object {
        /** [photo] is the right way up, its longer side about [SheetPiece.LOOK_DIM]. */
        fun of(photo: Pixels) = SheetPhoto(SheetPiece.of(photo.argb, photo.w, photo.h), photo.smaller(640))
    }
}
