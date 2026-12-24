package com.scancade.scanner.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReadingsTest {

    /** A line of text at [x] on printed row [row], in letters [high] pixels high. */
    private fun line(text: String, row: Int, sure: Float, x: Int = 0, high: Int = 24): OcrLine {
        var left = x.toFloat()
        return OcrLine(text.split(" ").map { word ->
            val box = Box(left, row * 60f, left + word.length * 10, row * 60f + high)
            left = box.right + 10
            OcrWord(word, box, sure)
        })
    }

    private fun texts(lines: List<OcrLine>) = lines.sortedWith(compareBy({ it.box.top }, { it.box.left })).map { it.text }

    @Test
    fun onlyPagesThatAreHardToReadAreReadTwice() {
        assertFalse(Readings.isWeak(listOf(line("Laboratory Test Report", 0, 0.92f), line("Date", 1, 0.5f))))
        assertTrue(Readings.isWeak(listOf(line("Laboratory Test Report", 0, 0.6f), line("Date", 1, 0.95f))))
        assertTrue("nothing was found, so another look is worth it", Readings.isWeak(emptyList()))
    }

    @Test
    fun keepsTheSurerLineOfBoth() {
        val first = listOf(line("Clase Schedvle", 0, 0.5f), line("Monday to Friday", 1, 0.9f), line("Room 12", 3, 0.6f))
        val second = listOf(line("Class Schedule", 0, 0.8f), line("Monclay to Fridoy", 1, 0.5f), line("Bring a pencil", 2, 0.7f), line("Ii l;", 5, 0.2f))
        assertEquals("and what only the second saw, but no specks", listOf("Class Schedule", "Monday to Friday", "Bring a pencil", "Room 12"), texts(Readings.best(first, second)))
        assertEquals(texts(first), texts(Readings.best(first, emptyList())))
        assertEquals("the first saw nothing", listOf("Class Schedule"), texts(Readings.best(emptyList(), second.take(1))))
    }

    @Test
    fun aLineInPiecesIsNotKeptTwice() {
        val whole = listOf(line("Amount due 654.32", 0, 0.5f))
        val pieces = listOf(line("Amount due", 0, 0.9f), line("654.32", 0, 0.9f, x = 110))
        assertEquals(listOf("Amount due", "654.32"), texts(Readings.best(whole, pieces)))
        assertEquals(listOf("Amount due", "654.32"), texts(Readings.best(pieces, whole)))
    }

    @Test
    fun onlySmallLettersAreMadeLarger() {
        assertEquals("small print", 2f, Readings.enlargement(listOf(line("Small print", 0, 1f, high = 14)), 800, 1000), 0f)
        assertEquals("large enough", 1f, Readings.enlargement(listOf(line("LARGE PRINT", 0, 1f, high = 60)), 800, 1000), 0f)
        assertEquals("never too much for the memory", 1.33f, Readings.enlargement(listOf(line("Small print", 0, 1f, high = 14)), 1000, 3000), 0.01f)
        assertEquals("nothing was found", 2f, Readings.enlargement(emptyList(), 800, 1000), 0f)
        assertEquals("a huge picture stays as it is", 1f, Readings.enlargement(emptyList(), 6000, 8000), 0f)
    }

    @Test
    fun aCleanReadingIsOnlyAddedTo() {
        val clean = listOf(line("Class Schedule", 0, 1f))
        assertEquals(listOf("Class Schedule", "Room 12"), texts(Readings.joined(clean, listOf(line("Clase Schedvle", 0, 1f), line("Room 12", 3, 1f)))))
    }

    @Test
    fun neverFailsOrLosesAWord() {
        val random = Random(9)
        fun lines() = List(random.nextInt(0, 60)) { line(List(random.nextInt(1, 5)) { "w${random.nextInt(1_000)}" }.joinToString(" "), random.nextInt(0, 30), random.nextFloat(), random.nextInt(0, 400), random.nextInt(1, 70)) }
        repeat(400) {
            val (first, second) = lines() to lines()
            val made = Readings.best(first, second)
            assertTrue("a line is there once", made.size == made.toSet().size)
            assertTrue("each comes from one of them", (first + second).containsAll(made))
            // Every line of the first reading is there, or something of the second in its place.
            for (line in first) assertTrue(line in made || made.any { it in second })
            Readings.joined(first, second)
            Readings.enlargement(first, random.nextInt(1, 9_000), random.nextInt(1, 9_000))
        }
    }
}
