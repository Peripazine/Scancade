package com.scancade.scanner.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class PageEdgesTest {

    private val w = 300
    private val h = 480
    private val margin = 44

    private val lightWood = rgb(205, 165, 115)
    private val darkWood = rgb(95, 55, 35)
    private val grey = rgb(130, 130, 132)
    private val black = rgb(28, 28, 30)
    private val cloth = rgb(50, 80, 140)

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** Curls down in the middle of its top edge, and has lost its bottom left corner. */
    private fun curledAndTorn(x: Int, y: Int) = y > 24 * sin(Math.PI * x.coerceIn(0, w) / w) && x + (h - y) > 50 && x < w + 4 && y < h + 4 && x > -4
    private fun straight(x: Int, y: Int) = x in -4..w + 3 && y in -4..h + 3

    /** A page with lines of text on [table], in light that falls off to the right. [m] pixels of the table are in view. */
    private fun view(
        table: Int,
        m: Int = margin,
        light: (Int, Int) -> Float = { x, _ -> 0.95f - 0.25f * x / w },
        printed: (Int, Int) -> Int? = { _, _ -> null },
        isPage: (Int, Int) -> Boolean,
    ): PageView {
        val width = w + 2 * m
        val pixels = IntArray(width * (h + 2 * m)) { i ->
            val x = i % width - m
            val y = i / width - m
            val grain = (sin(y * 0.4 + sin(x * 0.02) * 3) * 8).toInt()
            val text = y in 60 until h - 60 && y % 14 < 4 && x in 20 until w - 60 && x % 7 < 4
            val colour = when {
                !isPage(x, y) -> table + grainOn(table, grain)
                else -> printed(x, y) ?: if (text) rgb(45, 45, 50) else rgb(250, 250, 248)
            }
            val k = light(x, y)
            rgb((((colour shr 16) and 255) * k).toInt(), (((colour shr 8) and 255) * k).toInt(), ((colour and 255) * k).toInt())
        }
        return PageView(pixels, width, h + 2 * m, m)
    }

    private fun grainOn(table: Int, grain: Int): Int {
        val k = grain.coerceIn(-(table and 255), 255 - ((table shr 16) and 255))
        return (k shl 16) + (k shl 8) + k
    }

    /** Share of the table that is still showing, and share of the page that is hidden. */
    private fun mistakes(edges: PageEdges?, isPage: (Int, Int) -> Boolean): Pair<Float, Float> {
        val top = edges?.depths(PageEdges.TOP, w, h)
        val right = edges?.depths(PageEdges.RIGHT, h, w)
        val bottom = edges?.depths(PageEdges.BOTTOM, w, h)
        val left = edges?.depths(PageEdges.LEFT, h, w)
        var table = 0
        var showing = 0
        var page = 0
        var hidden = 0
        for (y in 0 until h) for (x in 0 until w) {
            val covered = edges != null && (y < top!![x] || h - 1 - y < bottom!![x] || x < left!![y] || w - 1 - x < right!![y])
            if (isPage(x, y)) {
                page++
                if (covered) hidden++
            } else {
                table++
                if (!covered) showing++
            }
        }
        return showing.toFloat() / table.coerceAtLeast(1) to hidden.toFloat() / page
    }

    @Test
    fun hidesAnyTableAroundACurledAndTornPage() {
        for ((name, table) in mapOf("light wood" to lightWood, "dark wood" to darkWood, "grey" to grey, "black" to black, "cloth" to cloth)) {
            val (showing, hidden) = mistakes(EdgeFinder.find(view(table, isPage = ::curledAndTorn)), ::curledAndTorn)
            assertTrue("$name still showing: $showing", showing < 0.01f)
            assertTrue("page hidden on $name: $hidden", hidden < 0.02f)
        }
    }

    @Test
    fun hidesWoodOnAPageThatWasCutOutEarlier() {
        for (table in listOf(lightWood, darkWood)) {
            val (showing, hidden) = mistakes(EdgeFinder.find(view(table, m = 0, isPage = ::curledAndTorn)), ::curledAndTorn)
            assertTrue("still showing: $showing", showing < 0.01f)
            assertTrue("page hidden: $hidden", hidden < 0.02f)
        }
    }

    @Test
    fun leavesAStraightPageAlone() {
        for (table in listOf(lightWood, darkWood, grey, black, cloth)) {
            assertNull(EdgeFinder.find(view(table, isPage = ::straight)))
            assertNull(EdgeFinder.find(view(table, m = 0, isPage = ::straight)))
        }
    }

    @Test
    fun keepsWhatIsPrintedAlongTheEdge() {
        val heading = { _: Int, y: Int -> if (y < 34) rgb(40, 80, 170) else null }
        for (table in listOf(lightWood, darkWood, grey)) assertNull(EdgeFinder.find(view(table, printed = heading, isPage = ::straight)))
        assertNull("also without the photo around it", EdgeFinder.find(view(lightWood, m = 0, printed = heading, isPage = ::straight)))
        assertNull("blue on blue cloth", EdgeFinder.find(view(cloth, printed = heading, isPage = ::straight)))
    }

    @Test
    fun hidesAnEvenStripWhenThePageWasCutOutTooWide() {
        val lower = { x: Int, y: Int -> y > 20 && x in -4..w + 3 && y < h + 4 }
        val (showing, hidden) = mistakes(EdgeFinder.find(view(darkWood, isPage = lower)), lower)
        assertTrue("$showing, $hidden", showing < 0.01f && hidden < 0.02f)
    }

    /** A card as the app cuts it out: 520 x 328, with corners rounded by [round] pixels and a photo near its left side. */
    private fun card(table: Int, m: Int, round: Float = 19.3f, ragged: Boolean = false): PageView {
        val (cw, ch) = 520 to 328
        val width = cw + 2 * m
        return PageView(
            IntArray(width * (ch + 2 * m)) { i ->
                val x = (i % width - m).toFloat()
                val y = (i / width - m).toFloat()
                val dx = x - x.coerceIn(round, cw - 1 - round)
                val dy = y - y.coerceIn(round, ch - 1 - round)
                val torn = ragged && (y < 9 + 9 * sin(x * 0.05) || x < 6 + 6 * sin(y * 0.07))
                if (dx * dx + dy * dy > round * round || torn) table
                else if (x in 27f..146f && y in 115f..267f) rgb(90, 110, 150)
                else if (x > 300 && y > 120) rgb(226, 170, 170) else if (y > 250) rgb(170, 190, 226) else rgb(214, 222, 226)
            },
            width, ch + 2 * m, m,
        )
    }

    @Test
    fun hidesOnlyTheCornersAroundACard() {
        for (table in listOf(lightWood, darkWood, black, cloth, grey, rgb(222, 212, 192), rgb(240, 240, 238))) for (m in listOf(margin, 0)) {
            val edges = EdgeFinder.find(card(table, m))!!
            for (side in 0..3) {
                val along = if (side % 2 == 0) 520 else 328
                val depths = edges.depths(side, along, 520 + 328 - along)
                assertTrue("the corner is hidden", depths[0] > 15 && depths[along - 1] > 15)
                assertTrue("nothing else is", (24 until along - 24).all { depths[it] == 0f })
            }
        }
    }

    @Test
    fun tornPaperInTheShapeOfACardIsNoCard() {
        val edges = EdgeFinder.find(card(darkWood, margin, ragged = true))!!
        assertTrue("hidden all along its torn side", edges.depths(PageEdges.TOP, 520, 328).drop(40).dropLast(40).count { it > 0f } > 400)
    }

    @Test
    fun keepsTheTextUnderAShadow() {
        val hand = { x: Int, y: Int -> if (x * 0.6f + y > h * 0.9f) 0.48f else 0.9f }
        for (table in listOf(lightWood, grey)) {
            assertNull(EdgeFinder.find(view(table, light = hand, isPage = ::straight)))
            assertNull(EdgeFinder.find(view(table, m = 0, light = hand, isPage = ::straight)))
        }
    }

    @Test
    fun leavesPicturesAlone() {
        val painting = { x: Int, y: Int -> rgb(120 + x / 4, 40 + y / 6, 30) }
        assertNull(EdgeFinder.find(view(lightWood, printed = painting, isPage = ::curledAndTorn)))
    }

    @Test
    fun coversTheTableInTheColourOfThePaper() {
        val view = view(darkWood, m = 0, isPage = ::curledAndTorn)
        val edges = EdgeFinder.find(view)!!
        val read = RowReader { y, row -> view.pixels.copyInto(row, 0, y * w, (y + 1) * w) }
        val out = view.pixels.copyOf()
        TableCover.measure(w, h, edges, read).cleanRows(out, 0, h)
        for ((x, y) in listOf(w / 2 to 2, w / 3 to 5, 3 to h - 3, 20 to h - 8)) {
            val paper = 250 * (0.95f - 0.25f * x / w)
            for (shift in listOf(16, 8, 0)) assertEquals("at $x, $y", paper, ((out[y * w + x] shr shift) and 255).toFloat(), 12f)
        }
        val inside = h / 2 * w + w / 2
        assertEquals("the page itself is not touched", view.pixels.toList().subList(inside, inside + 50), out.toList().subList(inside, inside + 50))
    }

    @Test
    fun survivesTheDatabase() {
        val edges = EdgeFinder.find(view(lightWood, isPage = ::curledAndTorn))!!
        val text = edges.asText()
        val back = PageEdges.parse(text)!!
        assertEquals(text, back.asText())
        for (side in 0..3) assertArrayEquals(edges.depths(side, 500, 500), back.depths(side, 500, 500), 0.05f)
        for (broken in listOf(null, "", "1,2,3", "0*240;0*240;0*240", "0*240;0*240;0*240;0*240", "x*240;0*240;0*240;0*240", "5*99999999;0*240;0*240;0*240")) {
            assertNull(broken, PageEdges.parse(broken))
        }
    }

    @Test
    fun turnsWithThePage() {
        // Deep at the left end of the top edge only.
        val edges = PageEdges.parse("900*20,0*220;0*240;0*240;0*240")!!
        val right = edges.turned()
        val depths = right.depths(PageEdges.RIGHT, 240, 1000)
        assertTrue("now at the top of the right side", depths[5] > 80 && depths[100] == 0f)
        assertTrue(right.depths(PageEdges.TOP, 240, 1000).all { it == 0f })
        val upsideDown = right.turned().depths(PageEdges.BOTTOM, 240, 1000)
        assertTrue("now at the right end of the bottom", upsideDown[235] > 80 && upsideDown[100] == 0f)
        assertEquals(edges.asText(), right.turned().turned().turned().asText())
    }
}