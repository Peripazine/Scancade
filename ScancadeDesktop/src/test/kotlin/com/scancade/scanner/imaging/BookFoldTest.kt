package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// This file is the same in both apps.

class BookFoldTest {

    private fun near(expected: Spot, found: Spot, within: Float = 0.012f) =
        assertTrue("$found instead of $expected", abs(found.x - expected.x) < within && abs(found.y - expected.y) < within * 2)

    @Test
    fun findsTheBookAndItsFold() {
        for (seed in 1L..6L) {
            val book = MadeUpBook(seed)
            val photo = book.photo(960, 720)
            val corners = PageFinder.find(photo.argb, photo.w, photo.h, null)
            assertNotNull("book $seed", corners)
            val fold = BookFold.find(photo.argb, photo.w, photo.h, corners!!)
            near(book.at(0, 1f, 0f), fold.top)
            near(book.at(0, 1f, 1f), fold.bottom)
            assertTrue("clarity ${fold.clarity}", fold.clarity > 0.04f)
            near(fold.top, fold.left.topRight)
            near(fold.top, fold.right.topLeft)
        }
    }

    @Test
    fun findsItInABookThatLiesSideways() {
        val book = MadeUpBook(2)
        val photo = book.photo(960, 720).turnedRight()
        val fold = BookFold.find(photo.argb, photo.w, photo.h, book.corners.let { c -> Corners.of(c.list.map { Spot(1 - it.y, it.x) }).turned(3) })
        // What was up is at the right now.
        val top = book.at(0, 1f, 0f).let { Spot(1 - it.y, it.x) }
        val bottom = book.at(0, 1f, 1f).let { Spot(1 - it.y, it.x) }
        val (first, second) = if (abs(fold.top.x - top.x) < 0.1f) top to bottom else bottom to top
        // The ends are on the straight line between the corners; the paper itself curves a little there.
        near(first, fold.top, 0.025f)
        near(second, fold.bottom, 0.025f)
    }

    @Test
    fun withoutAFoldItIsTheMiddle() {
        val plain = IntArray(400 * 300) { 0xFFF0F0F0.toInt() }
        val fold = BookFold.find(plain, 400, 300, Corners.WHOLE)
        assertEquals(0f, fold.clarity, 0.001f)
        near(Spot(0.5f, 0f), fold.top)
        near(Spot(0.5f, 1f), fold.bottom)
    }

    /** How far places that are level on paper are apart in height on the flat page, at worst. */
    private fun waviness(book: MadeUpBook, page: Int, shape: PageShape): Float {
        val view = Perspective(shape.corners)
        return (1..9).maxOf { v ->
            val heights = (1..19).map { u ->
                val at = view.toPage(book.at(page, u / 20f, v / 10f))
                var y = at.y
                if (shape.bend != null) repeat(20) { y += at.y - shape.bend.source(at.x, y).y }
                y
            }
            heights.max() - heights.min()
        }
    }

    @Test
    fun flattensAPageThatDipsIntoTheFold() {
        val book = MadeUpBook(3)
        for (page in 0..1) {
            val corners = Corners(book.at(page, 0f, 0f), book.at(page, 1f, 0f), book.at(page, 1f, 1f), book.at(page, 0f, 1f))
            val text = (1..24).map { line -> (1..18).map { book.at(page, 0.06f + 0.88f * it / 19, 0.03f + 0.94f * line / 25) } }
            val upper = (1..40).map { book.at(page, it / 41f, 0f) }
            val lower = (1..40).map { book.at(page, 1 - it / 41f, 1f) }
            val before = waviness(book, page, PageShape(corners, null))
            val shape = PageBend.findInBook(corners, if (page == 0) 1f else 0f, listOf(upper, null, lower, null), text)
            assertNotNull(shape.bend)
            val after = waviness(book, page, shape)
            assertTrue("page $page: $after, before $before", after < before / 3 && after < 0.008f)
        }
    }

    @Test
    fun leavesAPageAloneThatIsFlatAlready() {
        val corners = Corners(Spot(0.1f, 0.1f), Spot(0.5f, 0.1f), Spot(0.5f, 0.9f), Spot(0.1f, 0.9f))
        val view = Perspective(corners)
        val text = (1..24).map { line -> (1..18).map { view.toPhoto(Spot(it / 19f, line / 25f)) } }
        val shape = PageBend.findInBook(corners, 1f, List(4) { null }, text)
        for (u in 1..9) for (v in 1..9) {
            val from = shape.bend?.source(u / 10f, v / 10f) ?: Spot(u / 10f, v / 10f)
            assertTrue("$u $v: $from", abs(from.x - u / 10f) < 0.01f && abs(from.y - v / 10f) < 0.004f)
        }
    }
}
