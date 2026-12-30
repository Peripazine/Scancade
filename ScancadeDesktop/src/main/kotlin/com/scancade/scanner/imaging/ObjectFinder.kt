package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/** Something that may lie on a page: where it is, and whether it [looksLikeOne] rather than something printed. */
class FoundObject(val mask: PageMask, val looksLikeOne: Boolean)

/**
 * Finds what covers the paper of a page: fingers, pens, coins, notes. Print is much finer than any of them, so it goes
 * first; what is left is told from the paper by its colour, together with the shadow beside it.
 */
internal object ObjectFinder {

    /** The longer side of the picture that is looked at. */
    const val DIM = 700

    /** The largest first. */
    fun find(page: Pixels): List<FoundObject> {
        val (w, h) = page.w to page.h
        if (w < 60 || h < 60) return emptyList()
        val paper = PaperField.of(page) ?: return emptyList()
        val covered = withoutPrint(page)
        val differs = FloatArray(w * h) { i ->
            val (x, y) = (i % w + 0.5f) / w to (i / w + 0.5f) / h
            // Darker than the paper, or of another colour.
            var least = 9f
            var most = 0f
            for (k in 0..2) {
                val share = covered[k][i] / paper.at(x, y, k).coerceAtLeast(12f)
                least = min(least, share)
                most = max(most, share)
            }
            max(1 - most, most - least)
        }
        // On a colourful or dark cover, whatever is there may just as well be printed.
        val cover = PaperField.isCover(paper)
        val found = ArrayList<FoundObject>()
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        for (start in differs.indices) {
            if (seen[start] || differs[start] < CLEAR) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % w to i / w
                if (x > 0) (i - 1).let { if (!seen[it] && differs[it] >= CLEAR) { seen[it] = true; queue[tail++] = it } }
                if (x < w - 1) (i + 1).let { if (!seen[it] && differs[it] >= CLEAR) { seen[it] = true; queue[tail++] = it } }
                if (y > 0) (i - w).let { if (!seen[it] && differs[it] >= CLEAR) { seen[it] = true; queue[tail++] = it } }
                if (y < h - 1) (i + w).let { if (!seen[it] && differs[it] >= CLEAR) { seen[it] = true; queue[tail++] = it } }
            }
            if (tail < w * h * SMALLEST || tail > w * h * LARGEST) continue
            val cells = BooleanArray(w * h)
            for (k in 0 until tail) cells[queue[k]] = true
            val (mask, shadow) = withShadow(PageMask(w, h, cells), differs)
            val atEdge = (0 until tail).any { k -> queue[k] % w == 0 || queue[k] % w == w - 1 || queue[k] < w || queue[k] >= w * (h - 1) }
            // A printed logo has no shadow, and it seldom touches the edge or is as large as a note.
            val lies = atEdge || shadow > CLEAR_SHADOW || tail > w * h * AS_LARGE_AS_NOTES
            found += FoundObject(withoutShadow(cells, covered, paper, w, h) ?: mask, lies && !cover && !isBlock(queue, tail, w, h))
        }
        return found.sortedByDescending { it.mask.share }.take(MOST)
    }

    /** Printed pictures, bars and frames are level rectangles. Things that lie on a page seldom are, but for a finger that reaches in from one side. */
    private fun isBlock(places: IntArray, count: Int, w: Int, h: Int): Boolean {
        var left = w
        var right = 0
        var top = h
        var bottom = 0
        for (k in 0 until count) {
            val (x, y) = places[k] % w to places[k] / w
            left = min(left, x)
            right = max(right, x)
            top = min(top, y)
            bottom = max(bottom, y)
        }
        val sides = listOf(left == 0, right == w - 1, top == 0, bottom == h - 1).count { it }
        return sides != 1 && count > (right - left + 1) * (bottom - top + 1) * 0.88f
    }

    /**
     * Only the thing itself, and a little more: nothing of its edge may be left. What is in its shadow can still be read.
     * Null if it is nothing but a shadow.
     */
    private fun withoutShadow(cells: BooleanArray, covered: Array<IntArray>, paper: PaperField, w: Int, h: Int): PageMask? {
        // Thin things and their shadow can't be told apart so well.
        val thing = PageMask(w, h, cells)
        val count = cells.count { it }
        if (thing.shrunk(BODY).grown(BODY).cells.count { it } < count * 0.8f) return null
        val lit = PageShade.without(covered, w, h, cells)
        val (cols, rows) = w / 2 to h / 2
        val own = BooleanArray(w * h) { i ->
            if (!cells[i]) return@BooleanArray false
            val at = min(rows - 1, i / w / 2) * cols + min(cols - 1, i % w / 2)
            val (x, y) = (i % w + 0.5f) / w to (i / w + 0.5f) / h
            var least = 9f
            var most = 0f
            for (k in 0..2) {
                val share = lit[k][at] / paper.at(x, y, k).coerceAtLeast(12f)
                least = min(least, share)
                most = max(most, share)
            }
            max(1 - most, most - least) >= FAINT
        }
        // What is nearly as light as the paper can't be told from its shadow.
        if (own.count { it } < count * 0.78f) return null
        // The light parts of a hand or the shine on a pen belong to it as well.
        return PageMask(w, h, own).grown(HOLES).shrunk(HOLES).grown(RIM)
    }

    /** With the shadow around it, and a little more. Also how many cells wide that shadow is. */
    private fun withShadow(thing: PageMask, differs: FloatArray): Pair<PageMask, Float> {
        val (w, h) = thing.w to thing.h
        val round = thing.cells.indices.count { i -> thing.cells[i] && !(thing[i % w - 1, i / w] && thing[i % w + 1, i / w] && thing[i % w, i / w - 1] && thing[i % w, i / w + 1]) }
        var added = 0
        var edge = thing.cells.indices.filter { thing.cells[it] }
        val cells = thing.cells.copyOf()
        repeat(FURTHEST_SHADOW) {
            val next = ArrayList<Int>()
            for (i in edge) {
                val x = i % w
                for (j in intArrayOf(if (x > 0) i - 1 else i, if (x < w - 1) i + 1 else i, if (i >= w) i - w else i, if (i < w * (h - 1)) i + w else i)) {
                    if (cells[j] || differs[j] < SHADOW) continue
                    cells[j] = true
                    next += j
                }
            }
            added += next.size
            edge = next
        }
        return PageMask(w, h, cells).grown(RIM) to added / round.coerceAtLeast(1).toFloat()
    }

    /** The page as if nothing finer than [PRINT] pixels were on it: each colour first takes over its brighter surroundings, and then gives them back. */
    private fun withoutPrint(page: Pixels): Array<IntArray> = Array(3) { channel ->
        val shift = 16 - 8 * channel
        val from = IntArray(page.argb.size) { (page.argb[it] shr shift) and 255 }
        spread(spread(from, page.w, page.h, brightest = true), page.w, page.h, brightest = false)
    }

    private fun spread(from: IntArray, w: Int, h: Int, brightest: Boolean): IntArray {
        val across = IntArray(from.size)
        val out = IntArray(from.size)
        for (y in 0 until h) for (x in 0 until w) {
            var best = from[y * w + x]
            for (k in max(0, x - PRINT)..min(w - 1, x + PRINT)) from[y * w + k].let { if (if (brightest) it > best else it < best) best = it }
            across[y * w + x] = best
        }
        for (y in 0 until h) {
            for (x in 0 until w) out[y * w + x] = across[y * w + x]
            for (k in max(0, y - PRINT)..min(h - 1, y + PRINT)) for (x in 0 until w) {
                val at = across[k * w + x]
                if (if (brightest) at > out[y * w + x] else at < out[y * w + x]) out[y * w + x] = at
            }
        }
        return out
    }

    /** Lines of up to twice as many pixels vanish. */
    private const val PRINT = 5
    /** This much darker than the paper, or of another colour, is something; around it, less is still its shadow. */
    private const val CLEAR = 0.13f
    private const val SHADOW = 0.05f
    /** This much is left of a thing when the soft steps around it are gone. */
    private const val FAINT = 0.075f
    /** Print has a soft edge as well, but only half as wide. */
    private const val CLEAR_SHADOW = 1.1f
    private const val AS_LARGE_AS_NOTES = 0.045f
    private const val FURTHEST_SHADOW = 26
    private const val RIM = 4
    private const val HOLES = 6
    private const val BODY = 12
    private const val SMALLEST = 0.0025f
    /** More than this is not something on the page, but the page itself. */
    private const val LARGEST = 0.6f
    private const val MOST = 12
}
