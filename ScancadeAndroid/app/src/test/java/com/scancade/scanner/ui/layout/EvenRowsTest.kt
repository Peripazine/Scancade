package com.scancade.scanner.ui.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvenRowsTest {

    @Test
    fun asFewRowsAsHaveRoomEachWithAboutAsMany() {
        assertEquals(listOf(0..3), evenRows(listOf(50, 50, 50, 50), 224, 8))
        assertEquals("one pixel is missing", listOf(0..1, 2..3), evenRows(listOf(50, 50, 50, 50), 223, 8))
        assertEquals("the first ones have one more", listOf(0..2, 3..4), evenRows(List(5) { 100 }, 332, 8))
        assertEquals("not more rows than needed", listOf(0..1, 2..3, 4..5, 6..6), evenRows(listOf(60, 60, 70, 100, 120, 170, 130), 300, 8))
        assertEquals("a wide one gets its own row", listOf(0..1, 2..2, 3..4), evenRows(listOf(100, 100, 290, 100, 100), 300, 8))
        assertEquals("not even one has room", listOf(0..0, 1..1), evenRows(listOf(400, 400), 300, 8))
        assertEquals(emptyList<IntRange>(), evenRows(emptyList(), 300, 8))
    }

    @Test
    fun whoNeedsMoreGetsItAndTheOthersShareTheRest() {
        assertEquals(listOf(100, 100, 100), shares(listOf(20, 60, 99), 300))
        assertEquals(listOf(200, 50, 50), shares(listOf(200, 10, 40), 300))
        assertEquals("the last pixel isn't lost", 301, shares(listOf(10, 10, 10), 301).sum())
    }

    @Test
    fun everyRowIsFullAndNoTextIsCutOffIfThereIsRoom() {
        val random = java.util.Random(3)
        repeat(5_000) { round ->
            val needs = List(1 + random.nextInt(12)) { 30 + random.nextInt(250) }
            val width = 200 + random.nextInt(900)
            val rows = evenRows(needs, width, 8)
            assertEquals("round $round", needs.indices.toList(), rows.flatten())
            // As few as if every row were filled up as far as it goes.
            var used = 0
            val few = 1 + needs.count { need -> (used > 0 && used + 8 + need > width).also { used = if (it || used == 0) need else used + 8 + need } }
            assertEquals("round $round, $needs in $width", few, rows.size)
            for (row in rows) {
                val room = width - 8 * (row.count() - 1)
                val widths = shares(row.map { needs[it] }, room)
                assertEquals("round $round, $needs in $width", room, widths.sum())
                if (needs.max() <= width) row.zip(widths).forEach { (i, wide) -> assertTrue("round $round: ${needs[i]} in $wide", wide >= needs[i]) }
            }
        }
    }
}
