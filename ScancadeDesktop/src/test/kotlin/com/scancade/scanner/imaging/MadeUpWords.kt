package com.scancade.scanner.imaging

import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

// This file is the same in both apps.

/** A page with these [lines], and something dark over the letters from [from] to [to] of the word [word] in the line [line]. */
internal class MadeUpWords(private val lines: List<String>, line: Int, word: Int, from: Int, to: Int, private val near: Int = 1) {
    val w = 1000
    val h = lines.size * STEP + 160
    private val words: List<List<List<Letter>>>
    val clean = Pixels(w, h)
    val page: Pixels
    val left: Int
    val top: Int
    val right: Int
    val bottom: Int

    init {
        val random = Random(4)
        val ink = FloatArray(w * h)
        words = lines.mapIndexed { n, text ->
            var x = 80
            text.split(" ").map { one ->
                one.map { char ->
                    val rows = FONT.getValue(char)
                    val y = 80 + n * STEP
                    val wide = rows.maxOf { it.length }
                    for ((v, row) in rows.withIndex()) for ((u, cell) in row.withIndex()) if (cell == '#') {
                        for (oy in 0 until DOT) for (ox in 0 until DOT) ink[(y + v * DOT + oy) * w + x + u * DOT + ox] = 1f
                    }
                    val high = rows.indices.filter { '#' in rows[it] }
                    Letter(char, x, y + high.first() * DOT, wide * DOT, (high.last() - high.first() + 1) * DOT).also { x += wide * DOT + DOT }
                }.also { x += 4 * DOT }
            }
        }
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            var sum = 0f
            for (oy in -1..1) for (ox in -1..1) sum += ink[(y + oy) * w + x + ox] * (if (ox == 0 && oy == 0) 8 else 1)
            clean.argb[y * w + x] = grey(244 - 205 * sum / 16 + random.nextInt(-2, 3))
        }
        for (i in clean.argb.indices) if (clean.argb[i] == 0) clean.argb[i] = grey(244f)
        val covered = words[line][word].subList(from, to + 1)
        left = covered.first().x - near
        right = covered.last().let { it.x + it.w } + near
        top = 80 + line * STEP - 6
        bottom = top + 9 * DOT + 12
        page = Pixels(w, h, clean.argb.copyOf())
        for (y in top until bottom) for (x in left until right) page.argb[y * w + x] = 0xFF1C3C9C.toInt()
    }

    private fun grey(v: Float) = v.toInt().coerceIn(0, 255) * 0x010101 or (0xFF shl 24)

    /** Which part of a letter can't be seen. */
    private fun hidden(one: Letter): Float =
        max(0, min(one.x + one.w, right) - max(one.x, left)) * max(0, min(one.y + one.h, bottom) - max(one.y, top)) / (one.w * one.h).toFloat()

    /** What can still be read. A word with a gap in it is read as two. */
    val read: List<OcrLine> = words.map { line ->
        OcrLine(line.flatMap { word ->
            val parts = ArrayList<MutableList<Letter>>()
            var open = false
            for (one in word) {
                if (hidden(one) > 0.4f) { open = false; continue }
                if (!open) parts += ArrayList<Letter>()
                parts.last() += one
                open = true
            }
            parts.map { part ->
                val box = Box(part.first().x.toFloat(), part.minOf { it.y }.toFloat(), part.last().let { it.x + it.w }.toFloat(), part.maxOf { it.y + it.h }.toFloat())
                OcrWord(part.map { it.char }.joinToString(""), box, 1f)
            }
        })
    }

    /** The same for a picture of the page that is so [wide]. */
    fun readIn(wide: Int): List<OcrLine> {
        val k = wide / w.toFloat()
        return read.map { line -> OcrLine(line.words.map { OcrWord(it.text, Box(it.box.left * k, it.box.top * k, it.box.right * k, it.box.bottom * k), it.sure) }) }
    }

    private class Letter(val char: Char, val x: Int, val y: Int, val w: Int, val h: Int)

    companion object {
        /** Something to write around it. */
        val REST = listOf(
            "the children walked along the river", "until they reached the old stone house", "some of the words here are often used",
            "the following questions are about plants", "read each question before the answer", "the leaves of a plant make its food",
        )

        /** Lines are this far apart, and a dot of a letter is this large. */
        private const val STEP = 76
        private const val DOT = 4

        private val FONT: Map<Char, List<String>> = mapOf(
            'a' to "|| ###|    #| ####|#   #| ####", 'b' to "#|#|# ##|##  #|#   #|#   #|####", 'c' to "|| ###|#   #|#|#   #| ###",
            'd' to "    #|    #| ## #|#  ##|#   #|#   #| ####", 'e' to "|| ###|#   #|#####|#| ###", 'f' to "  ##| #|####| #| #| #| #",
            'g' to "|| ####|#   #|#   #|#   #| ####|    #| ###", 'h' to "#|#|# ##|##  #|#   #|#   #|#   #", 'i' to "#||#|#|#|#|#",
            'k' to "#|#|#  #|# #|##|# #|#  #", 'l' to "#|#|#|#|#|#|#", 'm' to "||## #|# # #|# # #|# # #|# # #", 'n' to "||# ##|##  #|#   #|#   #|#   #",
            'o' to "|| ###|#   #|#   #|#   #| ###", 'p' to "||####|#   #|#   #|##  #|# ##|#|#", 'q' to "|| ####|#   #|#   #|#  ##| ## #|    #|    #",
            'r' to "||# ##|##|#|#|#", 's' to "|| ####|#| ###|    #|####", 't' to " #| #|####| #| #| #|  ##", 'u' to "||#   #|#   #|#   #|#  ##| ## #",
            'v' to "||#   #|#   #|#   #| # #|  #", 'w' to "||#   #|# # #|# # #|# # #| # #", 'y' to "||#   #|#   #|#   #|#   #| ####|    #| ###",
        ).mapValues { it.value.split("|") }
    }
}
