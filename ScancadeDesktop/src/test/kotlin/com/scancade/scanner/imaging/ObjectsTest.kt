package com.scancade.scanner.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// This file is the same in both apps.

/** Taking things off a page. The page and the pen on it are made up. */
class ObjectsTest {

    private val covered = CoveredPage(0.45, 0.4)
    private val things = PageThings(covered.page())

    private fun underThePen(u: Double, v: Double) = covered.farFromPen(u, v) < 0

    @Test
    fun findsAPenAndItsShadowButNoPrint() {
        assertEquals(1, things.count)
        val mask = things.likely()
        for (y in 0 until mask.h) for (x in 0 until mask.w) {
            val far = covered.farFromPen((x + 0.5) / mask.w, (y + 0.5) / mask.h)
            if (far < 12) assertTrue("$x, $y belongs to it", mask[x, y])
            if (far > 170) assertFalse("$x, $y doesn't", mask[x, y])
        }
        val none = PageThings(CoveredPage(null).page())
        assertEquals("nothing lies on this page", 0, none.count)
        assertTrue(none.likely().isEmpty)
    }

    @Test
    fun paintsPaperWhereThePenWasAndLeavesTheRestAlone() {
        val page = covered.page()
        val done = PageRepair(things.small, things.likely()).preview(page)
        var darkest = 255
        for (i in done.argb.indices) {
            val (u, v) = (i % done.w + 0.5) / done.w to (i / done.w + 0.5) / done.h
            if (underThePen(u, v)) darkest = minOf(darkest, luminance(done.argb[i]))
            // Its faint shadow is taken away further out, but nobody can see that.
            if (covered.farFromPen(u, v) > 170) assertTrue("$u, $v changed", mostApart(page.argb[i], done.argb[i]) <= 5)
        }
        assertTrue("only paper is there, but something as dark as $darkest", darkest > 225)
    }

    @Test
    fun takesWhatWasHiddenFromASecondPhoto() {
        val second = CoveredPage(0.6, 0.85).photo(lean = 3.0, slant = 0.05, light = 0.8, seed = 2)
        val seen = SecondPhoto.of(things.page, second.smaller(SheetPiece.LOOK_DIM))
        assertNotNull("the page is found in it", seen)
        val repair = PageRepair(things.small, things.likely(), seen)
        assertFalse(repair.isStillThere)
        val page = covered.page()
        repair.paint(page, Corners.WHOLE, repair.neededOf(second))
        val paper = covered.page().also { PageRepair(things.small, things.likely()).paint(it, Corners.WHOLE, null) }
        val left = difference(page, covered.clean, ::underThePen)
        val without = difference(paper, covered.clean, ::underThePen)
        assertTrue("the text is back: $left, with paper only it is $without", left < 26 && left < without * 0.55)
    }

    @Test
    fun noticesThatThePenIsStillThere() {
        val second = covered.photo(lean = -2.0, light = 0.85, seed = 4)
        val seen = SecondPhoto.of(things.page, second.smaller(SheetPiece.LOOK_DIM))
        assertTrue(PageRepair(things.small, things.likely(), seen).isStillThere)
    }

    @Test
    fun anotherPageIsNotTheSame() {
        val other = CoveredPage(null, seed = 99).photo(seed = 5)
        assertNull(SecondPhoto.of(things.page, other.smaller(SheetPiece.LOOK_DIM)))
    }

    @Test
    fun aTouchMarksOrUnmarksAWholeThing() {
        val all = things.likely()
        val none = things.touched(all, 0.45f, 0.4f, marks = true, radius = 10f)
        assertTrue("it was marked, so it isn't any more", none.isEmpty)
        assertArrayEquals(all.cells, things.touched(none, 0.45f, 0.4f, marks = true, radius = 10f).cells)
        assertTrue("unmarking marks nothing", things.touched(none, 0.45f, 0.4f, marks = false, radius = 10f).isEmpty)
        val dot = things.touched(none, 0.9f, 0.9f, marks = true, radius = 10f)
        assertTrue("on bare paper it is a dot", dot.share > 0 && dot.share < 0.002f)
        assertTrue(things.touched(dot, 0.9f, 0.9f, marks = false, radius = 12f).isEmpty)
    }

    @Test
    fun keepsWhatIsMarkedAsText() {
        for (mask in listOf(PageMask(40, 30), PageMask(40, 30).stroke(3f, 4f, 30f, 20f, 3f), PageMask(5, 2, BooleanArray(10) { true }), PageMask(3, 3, BooleanArray(9) { it > 6 }))) {
            val again = PageMask.parse(mask.asText())!!
            assertEquals(mask.w to mask.h, again.w to again.h)
            assertArrayEquals(mask.cells, again.cells)
        }
        for (wrong in listOf(null, "", "5", "x 3", "40 30 -2", "4 4 99", "0 0", "99999 99999 1")) assertNull("$wrong", PageMask.parse(wrong))
    }

    @Test
    fun strokesReachOverTheEdge() {
        val mask = PageMask(50, 40).stroke(-20f, 10f, 80f, 10f, 4f)
        assertTrue(mask[0, 10] && mask[49, 10] && !mask[25, 20])
        assertTrue(mask.stroke(-20f, 10f, 80f, 10f, 6f, erase = true).isEmpty)
        val grown = PageMask(50, 40).stroke(25f, 20f, 25f, 20f, 1f).grown(5)
        assertTrue(grown[20, 20] && grown[30, 25] && !grown[32, 20])
    }
}
