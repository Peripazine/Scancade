package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Follows the lines of text on a page, however bent: every letter is linked to the next one beside it.
 * Text recognition can't be used for this, it reports a slightly bent line as a level one. Nothing is
 * read here, so it works for any script that is written on a line.
 */
internal object TextLines {

    private class Letter(val left: Int, val right: Int, val top: Int, val bottom: Int) {
        val height get() = bottom - top + 1
    }

    /** Places along the foot of each line of text, from left to right, as shares of the picture. [light] is its brightness, row by row. */
    fun find(light: IntArray, w: Int, h: Int): List<List<Spot>> {
        val marks = marks(ink(light, w, h), w, h)
        if (marks.size < FEWEST_LETTERS) return emptyList()
        val usual = marks.map { it.height }.sorted().let { it[it.size / 2] }
        // Dots and commas say nothing about where the line is, pictures and tall signs neither.
        val letters = marks.filter { it.height in (usual * 0.55f).toInt()..(usual * 2.2f).toInt() }.sortedBy { it.left }
        return chains(letters, usual)
            .filter { line -> line.size >= FEWEST_LETTERS && line.last().right - line.first().left > w * SHORTEST }
            .map { line ->
                // The foot of several letters together: some, like p and g, reach further down.
                line.chunked(GROUP).filter { it.size >= GROUP / 2 }.map { group ->
                    val foot = group.map { it.bottom }.sorted()[(group.size - 1) / 2]
                    Spot((group.first().left + group.last().right + 1) / 2f / w, (foot + 1f) / h)
                }
            }
            .filter { it.size >= 3 }
    }

    /** What is clearly darker than the paper around it. */
    private fun ink(light: IntArray, w: Int, h: Int): BooleanArray {
        val sums = IntArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                row += light[y * w + x]
                sums[(y + 1) * (w + 1) + x + 1] = sums[y * (w + 1) + x + 1] + row
            }
        }
        val reach = max(w, h) / 45
        return BooleanArray(w * h) { i ->
            val (x, y) = i % w to i / w
            val (l, r) = max(0, x - reach) to min(w, x + reach + 1)
            val (t, b) = max(0, y - reach) to min(h, y + reach + 1)
            val mean = (sums[b * (w + 1) + r] - sums[t * (w + 1) + r] - sums[b * (w + 1) + l] + sums[t * (w + 1) + l]) / ((r - l) * (b - t))
            light[i] < mean * 0.86f
        }
    }

    /** Connected ink, as letters. Joined writing is cut into pieces about as wide as it is tall. */
    private fun marks(ink: BooleanArray, w: Int, h: Int): List<Letter> {
        val letters = ArrayList<Letter>()
        val queue = IntArray(w * h)
        val tallest = max(w, h) * TALLEST
        for (start in ink.indices) {
            if (!ink[start]) continue
            var tail = 0
            var head = 0
            queue[tail++] = start
            ink[start] = false
            var left = w
            var right = 0
            var top = h
            var bottom = 0
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % w to i / w
                left = min(left, x)
                right = max(right, x)
                top = min(top, y)
                bottom = max(bottom, y)
                for (dy in -1..1) for (dx in -1..1) {
                    val (nx, ny) = x + dx to y + dy
                    if (nx !in 0 until w || ny !in 0 until h || !ink[ny * w + nx]) continue
                    ink[ny * w + nx] = false
                    queue[tail++] = ny * w + nx
                }
            }
            val height = bottom - top + 1
            val width = right - left + 1
            // What touches the edge is more likely background than text.
            if (height < 3 || height > tallest || left == 0 || top == 0 || right == w - 1 || bottom == h - 1) continue
            if (width <= height * 2) {
                if (width > 1) letters += Letter(left, right, top, bottom)
                continue
            }
            val pieces = width / height
            val tops = IntArray(pieces) { h }
            val bottoms = IntArray(pieces) { -1 }
            for (k in 0 until tail) {
                val piece = ((queue[k] % w - left) * pieces / width)
                tops[piece] = min(tops[piece], queue[k] / w)
                bottoms[piece] = max(bottoms[piece], queue[k] / w)
            }
            for (p in 0 until pieces) if (bottoms[p] - tops[p] >= 2) {
                letters += Letter(left + p * width / pieces, left + (p + 1) * width / pieces - 1, tops[p], bottoms[p])
            }
        }
        return letters
    }

    /** Links each letter to the nearest one on its right that stands beside it, not above or below. */
    private fun chains(letters: List<Letter>, usual: Int): List<List<Letter>> {
        val before = IntArray(letters.size) { -1 }
        val after = IntArray(letters.size) { -1 }
        fun gap(a: Int, b: Int) = letters[b].left - letters[a].right
        for (i in letters.indices) {
            val a = letters[i]
            var best = -1
            for (j in i + 1 until letters.size) {
                val b = letters[j]
                if (b.left > a.right + usual * WIDEST_GAP) break
                if (b.right <= a.right) continue
                val shared = min(a.bottom, b.bottom) - max(a.top, b.top) + 1
                if (shared < min(a.height, b.height) * 0.5f) continue
                if (best < 0 || gap(i, j) + abs(b.bottom - a.bottom) < gap(i, best) + abs(letters[best].bottom - a.bottom)) best = j
            }
            if (best < 0) continue
            val other = before[best]
            if (other >= 0) {
                if (gap(other, best) <= gap(i, best)) continue
                after[other] = -1
            }
            after[i] = best
            before[best] = i
        }
        return letters.indices.filter { before[it] < 0 }.map { first -> generateSequence(first) { i -> after[i].takeIf { it >= 0 } }.map { letters[it] }.toList() }
    }

    private const val FEWEST_LETTERS = 10
    private const val GROUP = 4
    private const val WIDEST_GAP = 3f
    private const val SHORTEST = 0.15f
    /** Letters are at most this tall, as a share of the page's longer side. */
    private const val TALLEST = 0.035f
}