package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.sin

class PageBendTest {

    private val focal = (3000 * BentPaper.FOCAL).toFloat()
    private fun heightForWidth(corners: Corners) = Perspective(corners).heightForWidth(3000, 4000, focal)

    /** The sides as they are seen in the photo, beginning at the top, clockwise. */
    private fun sides(paper: BentPaper): List<List<Spot>> {
        val along = (0..40).map { 0.02 + 0.96 * it / 40 }
        return listOf(along.map { paper.place(it, 0.0) }, along.map { paper.place(1.0, it) }, along.map { paper.place(1 - it, 1.0) }, along.map { paper.place(0.0, 1 - it) })
    }

    private fun text(paper: BentPaper, lines: Int = 20, until: Double = 0.85): List<List<Spot>> {
        val random = Random(3)
        return List(lines) { n -> List(12) { paper.place(0.1 + (until - 0.1) * it / 11, 0.1 + 0.8 * n / lines + random.nextGaussian() * 0.0005) } }
    }

    /** How far places that are level on paper are apart in height on the flattened page, at worst. */
    private fun waviness(paper: BentPaper, shape: PageShape): Float {
        val page = Perspective(shape.corners)
        return (0..10).maxOf { v ->
            val heights = (0..20).map { u ->
                val at = page.toPage(paper.place(u / 20.0, v / 10.0))
                var (x, y) = at
                repeat(20) {
                    val from = shape.bend?.source(x, y) ?: Spot(x, y)
                    x += at.x - from.x
                    y += at.y - from.y
                }
                y
            }
            heights.max() - heights.min()
        }
    }

    @Test
    fun findsTheWayBetweenPhotoAndPage() {
        val view = Perspective(BentPaper().corners)
        assertEquals(BentPaper().corners.topRight.x, view.toPhoto(Spot(1f, 0f)).x, 1e-4f)
        val there = view.toPage(view.toPhoto(Spot(0.3f, 0.8f)))
        assertTrue("$there", abs(there.x - 0.3f) < 1e-3 && abs(there.y - 0.8f) < 1e-3)
    }

    @Test
    fun aPageSeenAtAnAngleGetsItsRealProportions() {
        for (pitch in listOf(0.0, 15.0, 30.0)) {
            val corners = BentPaper(arch = 0.0, pitch = pitch).corners
            assertEquals("seen from $pitch degrees", 1.414f, heightForWidth(corners), 0.005f)
            val (w, h) = corners.flatSize(3000, 4000, focal)
            assertEquals("A4", 1.4142f, h / w.toFloat(), 0.002f)
        }
        val (w, h) = BentPaper(arch = 0.0, pitch = 30.0).corners.flatSize(3000, 4000)
        assertTrue("by its sides alone it would be squashed: $w x $h", h < w * 1.1)
    }

    @Test
    fun flattensBentPaper() {
        for (paper in listOf(BentPaper(), BentPaper(arch = -50.0, pitch = 20.0, roll = -5.0), BentPaper(pitch = 0.0))) {
            // The first guess has the corners where straight sides would meet.
            val guess = paper.corners.let { it.moved(0, Spot(it.topLeft.x, it.topLeft.y - 0.02f)) }
            val before = waviness(paper, PageShape(guess, null))
            val shape = PageBend.find(guess, sides(paper), text(paper), ::heightForWidth)
            assertNotNull(shape.bend)
            assertTrue("with text: ${waviness(paper, shape)}, before $before", waviness(paper, shape) < 0.006f && before > 0.015f)
            val blank = PageBend.find(guess, sides(paper), emptyList(), ::heightForWidth)
            assertTrue("a page without text: ${waviness(paper, blank)}", waviness(paper, blank) < 0.006f)
            assertEquals("and it has its real proportions", 1.414f, heightForWidth(shape.corners), 0.05f)
        }
    }

    @Test
    fun theTextAloneShowsTheBendToo() {
        val paper = BentPaper()
        val shape = PageBend.find(paper.corners, List(4) { emptyList() }, text(paper), ::heightForWidth)
        val lines = waviness(paper, shape)
        assertTrue("$lines", lines < waviness(paper, PageShape(paper.corners, null)) / 4)
    }

    @Test
    fun leavesFlatPaperAlone() {
        val paper = BentPaper(arch = 0.0)
        assertNull("straight sides", PageBend.find(paper.corners, List(4) { null }, text(paper), ::heightForWidth).bend)
        val torn = sides(paper).mapIndexed { i, side ->
            if (i == 0) side.mapIndexed { n, it -> Spot(it.x, it.y + 0.02f * sin(n * Math.PI / 40).toFloat()) } else null
        }
        val shape = PageBend.find(paper.corners, torn, text(paper), ::heightForWidth)
        assertTrue("torn along the top, but the text is level", waviness(paper, shape) < 0.003f)
    }

    @Test
    fun cardsNeverBend() {
        val card = Corners(Spot(.2f, .4f), Spot(.8f, .4f), Spot(.8f, .4f + .6f * .75f / CARD_SHAPE), Spot(.2f, .4f + .6f * .75f / CARD_SHAPE))
        val printed = List(40) { Spot(0.212f + 0.576f * it / 39, 0.4f + 0.03f * sin(it * Math.PI / 39).toFloat()) }
        assertNull(PageBend.find(card, listOf(printed, null, null, null), emptyList(), ::heightForWidth).bend)
    }

    @Test
    fun followsLinesOfText() {
        val (w, h) = 700 to 990
        fun foot(x: Int, line: Int) = 150 + line * 40 + (14 * sin(x * Math.PI / w)).toInt()
        val light = IntArray(w * h) { 225 - 60 * (it % w) / w }
        for (line in 0 until 15) for (x in 70 until 600) {
            // Letters seven pixels wide, words of six of them, every fifth letter with a tail.
            if (x % 9 >= 7 || x % 63 >= 54) continue
            for (y in foot(x / 9 * 9, line) - 9..foot(x / 9 * 9, line) + if (x / 9 % 5 == 0) 4 else 0) light[y * w + x] = 50
        }
        val lines = TextLines.find(light, w, h)
        assertEquals(15, lines.size)
        for ((n, line) in lines.sortedBy { it.first().y }.withIndex()) for (place in line) {
            assertEquals("line $n at ${place.x}", foot((place.x * w).toInt(), n) + 1f, place.y * h, 2.1f)
        }
        assertTrue("nothing on a blank page", TextLines.find(IntArray(w * h) { 225 - 60 * (it % w) / w }, w, h).isEmpty())
    }
}