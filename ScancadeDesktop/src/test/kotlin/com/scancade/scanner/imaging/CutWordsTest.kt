package com.scancade.scanner.imaging

import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.WordList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// This file is the same in both apps.

/** Completing words when something lay over a part of them. The page and what is read on it are made up. */
class CutWordsTest {

    private val list = WordList.read(WORDS.trimIndent().toByteArray().inputStream())

    private inner class Page(lines: List<String>, line: Int, word: Int, from: Int, to: Int, near: Int = 1) {
        private val made = MadeUpWords(lines, line, word, from, to, near)
        val page = made.page

        val repair = PageThings(page).let { things ->
            val small = things.small
            val k = small.w / page.w.toFloat()
            val cells = BooleanArray(small.w * small.h) { i ->
                val (x, y) = (i % small.w + 0.5f) / k to (i / small.w + 0.5f) / k
                x > made.left - 3 && x < made.right + 3 && y > made.top - 3 && y < made.bottom + 3
            }
            PageRepair(things, PageMask(small.w, small.h, cells))
        }

        val completed = repair.complete(repair.toRead(page), made.read, list)

        /** How much what was hidden differs from the page as it really is. */
        fun off(): Double = difference(repair.preview(page), made.clean) { u, v ->
            u * page.w > made.left && u * page.w < made.right && v * page.h > made.top && v * page.h < made.bottom
        }
    }

    private val rest = MadeUpWords.REST

    @Test
    fun completesAWordWhoseEndWasHidden() {
        val page = Page(rest + "write the following words in a notebook", 6, 6, 5, 7)
        assertEquals(listOf("notebook"), page.completed.map { it.becomes })
        val with = page.off()
        page.repair.write(emptyList())
        val without = page.off()
        assertTrue("the letters stand where they were: $with, without them it is $without", with < without * 0.45)
    }

    @Test
    fun completesAWordWithAHoleInIt() {
        val page = Page(rest + "compare the questions with your answer", 6, 2, 3, 5)
        assertEquals(listOf("questions"), page.completed.map { it.becomes })
        assertTrue("${page.off()}", page.off() < 40)
    }

    @Test
    fun completesTheBeginningOfAWord() {
        assertEquals(listOf("children"), Page(rest + "how many children are there", 6, 2, 0, 3).completed.map { it.becomes })
    }

    @Test
    fun leavesAWordAloneThatCouldBeSeveral() {
        // "co" may be "common", "cover", "correct" and more.
        assertEquals(emptyList<String>(), Page(rest + "write the correct words", 6, 2, 2, 6).completed.map { it.becomes })
        // Nobody knows this one.
        assertEquals(emptyList<String>(), Page(rest + "write the wakoro words", 6, 2, 4, 5).completed.map { it.becomes })
    }

    @Test
    fun nothingIsMadeUpWhereAWholeWordWasHidden() {
        assertEquals(emptyList<String>(), Page(rest + "write the correct words", 6, 2, 0, 6, near = 6).completed.map { it.becomes })
    }

    @Test
    fun nothingToReadIsFine() {
        val page = Page(rest, 2, 1, 0, 1)
        assertEquals(0, page.repair.complete(page.page, emptyList(), list).size)
        assertEquals(0, page.repair.complete(page.page, listOf(OcrLine(listOf(OcrWord("", Box(5f, 5f, 5f, 5f), 1f), OcrWord("x", Box(-20f, -9f, 4000f, 9000f), 1f)))), list).size)
        page.repair.preview(page.page)
    }

    /** Readers make mistakes, and people paint anywhere. */
    @Test
    fun whateverIsReadNothingBreaks() {
        val made = MadeUpWords(rest + "write the following words in a notebook", 6, 6, 5, 7)
        for (seed in 0 until 12) {
            val random = Random(seed)
            val (w, h) = if (seed % 3 == 2) random.nextInt(1, 40) to random.nextInt(1, 40) else made.w to made.h
            val page = Pixels(w, h, IntArray(w * h) { made.page.argb[it / w * made.w + it % w] })
            fun next() = random.nextFloat() * (if (random.nextInt(5) == 0) 300 else 4) - 2
            val lines = made.read.map { line ->
                OcrLine(line.words.shuffled(random).map { word ->
                    val text = when (random.nextInt(4)) { 0 -> String(CharArray(random.nextInt(45)) { ODD[random.nextInt(ODD.length)] }); 1 -> word.text.drop(1); else -> word.text }
                    val box = word.box
                    OcrWord(text, when (random.nextInt(9)) {
                        0 -> Box(box.right, box.bottom, box.left, box.top)
                        1 -> Box(Float.NaN, box.top, 1e9f, box.bottom)
                        else -> Box(box.left - next(), box.top - next(), box.right + next(), box.bottom + next())
                    }, random.nextFloat())
                })
            }
            val things = PageThings(page)
            val (left, top) = random.nextFloat() * 0.8f to random.nextFloat() * 0.8f
            val small = things.small
            val cells = BooleanArray(small.w * small.h) { (it % small.w) / small.w.toFloat() in left..left + 0.3f && (it / small.w) / small.h.toFloat() in top..top + 0.3f }
            val repair = PageRepair(things, PageMask(small.w, small.h, cells))
            repair.write(repair.complete(repair.toRead(page), lines, list).drop(1))
            assertEquals(w * h, repair.preview(page).argb.size)
        }
    }

    private companion object {
        const val ODD = "aeinorst ñéüß日本0123.,;:'\"()-&"
        const val WORDS = """
            a7e
            about6e
            along5e
            answer5e
            are6e
            before6e
            carefully4e
            children5e
            common5e
            compare4e
            correct4e
            cover4e
            each5e
            following5e
            food5e
            here5e
            house5e
            how6e
            in7e
            leaves4e
            many6e
            make5e
            notebook3e
            of7e
            often5e
            old5e
            plant4e
            plants4e
            question5e
            questions4e
            reached4e
            read5e
            river4e
            some6e
            stone4e
            the7e
            there6e
            they6e
            until5e
            used5e
            walked4e
            with6e
            word5e
            words5e
            write4e
            your6e
        """
    }
}
