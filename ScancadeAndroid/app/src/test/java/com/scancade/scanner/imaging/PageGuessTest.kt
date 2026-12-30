package com.scancade.scanner.imaging

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// This file is the same in both apps.

/** Working out how a page goes on where something lay on it. The page is made up: a table with a blue row, in uneven light. */
class PageGuessTest {

    private val w = 900
    private val h = 1270
    private val random = Random(7)
    private val clean = Pixels(w, h, IntArray(w * h) { i -> lit(inkAt(i % w, i / w), i % w, i / w) })

    /** What is printed there. The lines of the table are 3 pixels wide, 90 apart, and there are marks as large as letters. */
    private fun inkAt(x: Int, y: Int): Int {
        if (x in 100..800 && y in 100..1002) {
            if ((y - 100) % 90 < 3 || x == 100 || x in 400..402 || x in 799..800) return LINE
            if ((x / 9 + y / 90) % 3 != 0 && x % 9 < 6 && (y - 100) % 90 in 38..50 && x in 120..380) return TEXT
            if (y in 283..369) return BLUE
        }
        return PAPER
    }

    /** Darker to the right, and with a little noise. */
    private fun lit(c: Int, x: Int, y: Int): Int {
        val light = 1 - 0.2 * x / w - 0.08 * y / h
        val noise = random.nextInt(-3, 4)
        fun part(shift: Int) = (((c shr shift) and 255) * light + noise).toInt().coerceIn(0, 255) shl shift
        return 0xFF shl 24 or part(16) or part(8) or part(0)
    }

    private fun repaired(hides: (Int, Int) -> Boolean, guesses: Boolean = true): Pixels {
        val page = Pixels(w, h, IntArray(w * h) { if (hides(it % w, it / w)) 0xFFB03030.toInt() else clean.argb[it] })
        val small = page.smaller(ObjectFinder.DIM)
        val mask = PageMask(small.w, small.h, BooleanArray(small.w * small.h) { hides(it % small.w * w / small.w, it / small.w * h / small.h) }).grown(3)
        PageRepair(small, mask, large = page.takeIf { guesses }).paint(page, Corners.WHOLE, null)
        return page
    }

    @Test
    fun linesAndColouredRowsGoOn() {
        val hides = { x: Int, y: Int -> x in 560..700 && y in 215..520 }
        val done = repaired(hides)
        // Each line that ran under it is there again all the way, at most a pixel or two off.
        for (line in listOf(281, 371, 461)) for (x in 565..695 step 5) {
            val darkest = (line - 3..line + 3).minOf { luminance(done.argb[it * w + x]) }
            assertTrue("the line at $line goes on at $x, but it is $darkest there", darkest < 150)
        }
        for (x in 580..690 step 10) for (y in listOf(300, 330, 355)) {
            val c = done.argb[y * w + x]
            assertTrue("the row is still blue at $x, $y", (c and 255) - (c shr 16 and 255) > 20)
        }
        val left = difference(done, clean) { u, v -> hides((u * w).toInt(), (v * h).toInt()) }
        val withPaper = difference(repaired(hides, guesses = false), clean) { u, v -> hides((u * w).toInt(), (v * h).toInt()) }
        assertTrue("$left off, with plain paper it was $withPaper", left < 4 && left < withPaper * 0.6)
    }

    @Test
    fun wordsAreNeverMadeUp() {
        val hides = { x: Int, y: Int -> x in 200..330 && y in 480..620 }
        val done = repaired(hides)
        // Only paper and the two lines: none of the letters that stand all around it.
        for (y in 490..610) for (x in 210..320) {
            if ((y - 100) % 90 !in 6..84) continue
            assertTrue("nothing is written at $x, $y", luminance(done.argb[y * w + x]) > 180)
        }
    }

    @Test
    fun whatIsNotHiddenStaysAsItIs() {
        val hides = { x: Int, y: Int -> x in 560..700 && y in 215..520 }
        val done = repaired(hides)
        // Taking a faint shadow away may change a colour by a few steps, which nobody can see.
        for (i in done.argb.indices) if (i % w !in 530..730 || i / w !in 185..550) assertTrue("${i % w}, ${i / w} changed", mostApart(clean.argb[i], done.argb[i]) <= 5)
    }

    @Test
    fun oddPlacesAreNoProblem() {
        val odd = listOf<(Int, Int) -> Boolean>(
            { _, _ -> true },
            { x, _ -> x < w * 0.8 },
            { x, y -> x < 12 || y > h - 10 },
            { x, y -> (x / 40 + y / 40) % 3 == 0 },
            { x, y -> x == 450 && y == 600 },
            { x, y -> x > w - 4 && y < 4 },
        )
        for (hides in odd) repaired(hides)
        val tiny = Pixels(20, 30, IntArray(600) { PAPER })
        assertNull(PageGuess.of(tiny, PageMask(20, 30).stroke(5f, 5f, 9f, 9f, 2f), null, PaperField.of(tiny, PageMask(20, 30))))
        val black = Pixels(300, 400, IntArray(120_000) { 0xFF shl 24 })
        PageRepair(black.smaller(200), PageMask(150, 200).stroke(50f, 50f, 90f, 90f, 12f), large = black).paint(black, Corners.WHOLE, null)
    }

    @Test
    fun seamsAreTheCheapestThereAre() {
        val dice = Random(3)
        repeat(300) {
            val (cols, rows) = dice.nextInt(1, 5) to dice.nextInt(1, 4)
            val n = cols * rows
            val own = Array(n) { IntArray(2) { dice.nextInt(0, 40) } }
            val between = Array(n) { IntArray(4) { dice.nextInt(0, 25) } }
            val beside = IntArray(4 * n) { k ->
                val (x, y) = k / 4 % cols to k / 4 / cols
                when (k % 4) { 0 -> if (x < cols - 1) k / 4 + 1 else -1; 1 -> if (x > 0) k / 4 - 1 else -1; 2 -> if (y < rows - 1) k / 4 + cols else -1; else -> if (y > 0) k / 4 - cols else -1 }
            }
            fun cost(second: (Int) -> Boolean): Int = (0 until n).sumOf { i ->
                own[i][if (second(i)) 1 else 0] + (0..3).sumOf { d -> beside[i * 4 + d].let { j -> if (j >= 0 && !second(i) && second(j)) between[i][d] else 0 } }
            }
            val cut = SeamCut(n)
            beside.copyInto(cut.beside)
            for (i in 0 until n) {
                cut.costs(i, own[i][0], own[i][1])
                for (d in 0..3) if (beside[i * 4 + d] >= 0) cut.costsBetween(i, d, between[i][d])
            }
            cut.solve()
            val best = (0 until (1 shl n)).minOf { all -> cost { all shr it and 1 == 1 } }
            assertEquals("$cols x $rows", best, cost(cut::isInSecond))
        }
    }

    private companion object {
        const val PAPER = 0xFFF6F4EE.toInt()
        const val LINE = 0xFF464C58.toInt()
        const val TEXT = 0xFF202026.toInt()
        const val BLUE = 0xFFC8DAF6.toInt()
    }
}
