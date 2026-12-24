package com.scancade.scanner.smart

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// This file is the same in both apps.

/**
 * Two readings of the same page. Dim, blurred or small print is read a second time from a larger and cleaner
 * picture, which brings out much of it and now and then spoils a word that was right.
 */
object Readings {

    /** Whether so much of a page was hard to read that a second look is worth the wait. */
    fun isWeak(lines: List<OcrLine>): Boolean = sureness(lines) < CLEAR

    /** How sure the reader was of a page, letter by letter: 0 to 1. A page without text is 0. */
    fun sureness(lines: List<OcrLine>): Float {
        val words = lines.flatMap { it.words }
        val letters = words.sumOf { it.text.length }
        return if (letters == 0) 0f else words.sumOf { it.sure.toDouble() * it.text.length }.toFloat() / letters
    }

    /** The height of most letters, in pixels of the picture that was read; 0 without text. */
    fun letterHeight(lines: List<OcrLine>): Float {
        val sizes = lines.map { TextLayout.letterSize(it) to it.text.length }.sortedBy { it.first }
        var passed = 0
        val letters = sizes.sumOf { it.second }
        return sizes.firstOrNull { passed += it.second; passed * 2 >= letters }?.first ?: 0f
    }

    /** How much larger to make a picture of [width] x [height] pixels for its second reading, from the [lines] read in it. */
    fun enlargement(lines: List<OcrLine>, width: Int, height: Int): Float {
        val wanted = GOOD_HEIGHT / letterHeight(lines).coerceAtLeast(1f)
        val room = min(LARGEST_SIDE / max(width, height), sqrt(MOST_PIXELS / (width.toFloat() * height)))
        return min(wanted.coerceAtMost(MOST_LARGER), room).let { if (it < WORTH_IT) 1f else it }
    }

    /** What both read, for a reader that doesn't say how sure it is: the [clean] reading, and the lines that only the [plain] one has. */
    fun joined(clean: List<OcrLine>, plain: List<OcrLine>): List<OcrLine> = clean + plain.filter { line -> clean.none { touch(it.box, line.box) } }

    private fun touch(a: Box, b: Box) = min(a.right, b.right) > max(a.left, b.left) && min(a.bottom, b.bottom) > max(a.top, b.top)

    /** The best of both, line by line: the one that the reader was surer of. The places in both are those of the same picture. */
    fun best(first: List<OcrLine>, second: List<OcrLine>): List<OcrLine> {
        val leftOver = second.toMutableList()
        val made = mutableListOf<OcrLine>()
        val seen = BooleanArray(first.size)
        for (i in first.indices) {
            if (seen[i]) continue
            // What one reading has as a line can be two pieces in the other, so each brings in what touches it.
            val here = mutableListOf(i)
            val there = mutableListOf<OcrLine>()
            var at = 0
            seen[i] = true
            while (at < here.size) {
                val touching = leftOver.filter { samePlace(first[here[at]].box, it.box) }
                there += touching
                leftOver -= touching.toSet()
                for (k in first.indices) if (!seen[k] && touching.any { samePlace(first[k].box, it.box) }) {
                    seen[k] = true
                    here += k
                }
                at++
            }
            val before = here.map { first[it] }
            made += if (there.isNotEmpty() && value(there) > value(before)) there else before
        }
        // Lines that only the second reading saw, unless they are most likely specks and shadows.
        return made + leftOver.filter { line -> sureness(listOf(line)) >= SEEN_ONCE && line.text.count(Char::isLetterOrDigit) >= 2 }
    }

    private fun value(lines: List<OcrLine>): Float = lines.sumOf { line -> line.words.sumOf { it.sure.toDouble() * it.sure * it.text.count(Char::isLetterOrDigit) } }.toFloat()

    private fun samePlace(a: Box, b: Box): Boolean {
        val across = min(a.right, b.right) - max(a.left, b.left)
        val down = min(a.bottom, b.bottom) - max(a.top, b.top)
        return across > min(a.right - a.left, b.right - b.left) * 0.4f && down > min(a.height, b.height) * 0.5f
    }

    /** The reader does best with letters of about this many pixels. */
    private const val GOOD_HEIGHT = 45f
    private const val MOST_LARGER = 2f
    private const val WORTH_IT = 1.05f
    private const val LARGEST_SIDE = 4000f
    private const val MOST_PIXELS = 10_000_000f
    private const val CLEAR = 0.82f
    private const val SEEN_ONCE = 0.5f
}
