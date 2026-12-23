package com.scancade.scanner.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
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
    private val green = rgb(62, 110, 90)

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
        onTop: (Int, Int) -> Int? = { _, _ -> null },
        isPage: (Int, Int) -> Boolean,
    ): PageView {
        val width = w + 2 * m
        val pixels = IntArray(width * (h + 2 * m)) { i ->
            val x = i % width - m
            val y = i / width - m
            val grain = (sin(y * 0.4 + sin(x * 0.02) * 3) * 8).toInt()
            val text = y in 60 until h - 60 && y % 14 < 4 && x in 20 until w - 60 && x % 7 < 4
            val colour = onTop(x, y) ?: when {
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

    /** How far a place is inside a thumb that comes in from the left and holds the page, from 0 at its outline to 1 in the middle. */
    private fun inThumb(x: Int, y: Int): Float {
        val nearest = x.toFloat().coerceAtMost(52f)
        return (1 - hypot(x - nearest, y - (300 - nearest * 0.35f)) / 26).coerceAtLeast(0f)
    }

    /** Rounded, so darker towards its outline. */
    private fun thumb(skin: Int) = { x: Int, y: Int ->
        val inside = inThumb(x, y)
        val k = 0.65f + 0.35f * (inside * 2).coerceAtMost(1f)
        if (inside == 0f) null else rgb(((skin shr 16 and 255) * k).toInt(), ((skin shr 8 and 255) * k).toInt(), ((skin and 255) * k).toInt())
    }

    private fun isHidden(edges: PageEdges?, x: Int, y: Int): Boolean = edges != null && (
        y < edges.depths(PageEdges.TOP, w, h)[x] || h - 1 - y < edges.depths(PageEdges.BOTTOM, w, h)[x] ||
            x < edges.depths(PageEdges.LEFT, h, w)[y] || w - 1 - x < edges.depths(PageEdges.RIGHT, h, w)[y] ||
            (edges.fingers()?.at((x + 0.5f) / w, (y + 0.5f) / h) ?: 0f) > 0.5f
        )

    /** What share of the places that [which] picks out is hidden. */
    private fun hiddenShare(edges: PageEdges?, which: (Int, Int) -> Boolean): Float {
        val places = (0 until h step 3).flatMap { y -> (0 until w step 3).map { x -> x to y } }.filter { (x, y) -> which(x, y) }
        return places.count { (x, y) -> isHidden(edges, x, y) } / places.size.toFloat()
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

    /** Like a page of a thick book: its top edge curves, and the heading is printed right up to it. */
    private fun book(x: Int, y: Int) = y > 18 + 14 * sin(x * 0.02) && x in -4..w + 3 && y < h + 4

    private fun bookHeading(x: Int, y: Int): Int? = if (y < 18 + 14 * sin(x * 0.02) + 34) green else null

    @Test
    fun keepsAHeadingThatTouchesTheTable() {
        for ((name, table) in mapOf("black" to black, "dark wood" to darkWood, "light wood" to lightWood, "grey" to grey)) for (m in listOf(margin, 0)) {
            val edges = EdgeFinder.find(view(table, m = m, printed = ::bookHeading, isPage = ::book))
            val heading = hiddenShare(edges) { x, y -> x in 4 until w - 4 && book(x, y - 4) && bookHeading(x, y) != null }
            assertTrue("$name, $m around it, heading hidden: $heading", heading == 0f)
            // An even grey without anything around it to go by could be a shadow, so there it stays.
            if (table == grey && m == 0) continue
            val (showing, hidden) = mistakes(edges, ::book)
            assertTrue("$name, $m around it, still showing: $showing", showing < 0.05f)
            // Two pixels along every side are always covered, so that no dark line stays.
            assertTrue("$name, $m around it, page hidden: $hidden", hidden < 0.025f)
        }
    }

    @Test
    fun hidesAThumbThatHoldsThePage() {
        for (skin in listOf(rgb(232, 190, 165), rgb(190, 135, 105), rgb(120, 78, 58))) for (table in listOf(black, grey, lightWood, cloth)) for (m in listOf(margin, 0)) {
            val name = "skin ${skin and 0xFFFFFF}, table ${table and 0xFFFFFF}, $m around it"
            val edges = EdgeFinder.find(view(table, m = m, onTop = thumb(skin), isPage = ::straight))
            assertNotNull(name, edges?.fingers())
            val left = 1 - hiddenShare(edges) { x, y -> inThumb(x, y) > 0.08f }
            assertTrue("$name, still showing: $left", left < 0.02f)
            val page = hiddenShare(edges) { x, y -> (-9..9 step 3).all { dy -> (-9..9 step 3).all { dx -> inThumb(x + dx, y + dy) == 0f } } }
            assertTrue("$name, page hidden: $page", page < 0.005f)
        }
    }

    @Test
    fun aPrintedBoxInTheColourOfSkinIsNoFinger() {
        for (colour in listOf(rgb(225, 125, 45), rgb(200, 150, 120), rgb(120, 78, 58))) {
            val box = { x: Int, y: Int -> if (x > w - 60 && y in 200..290) colour else null }
            for (table in listOf(black, grey, cloth)) for (m in listOf(margin, 0)) {
                val edges = EdgeFinder.find(view(table, m = m, printed = box, isPage = ::straight))
                assertNull("no finger", edges?.fingers())
                val hidden = hiddenShare(edges) { x, y -> box(x, y) != null }
                assertTrue("box hidden: $hidden", hidden < 0.02f)
            }
        }
    }

    @Test
    fun findsThePaperBetweenLargeTintedBoxes() {
        for (tint in listOf(rgb(196, 214, 228), rgb(240, 222, 180))) {
            val boxes = { x: Int, y: Int -> if (x in 14..w - 14 && (y in 60..250 || y in 262..h - 20)) tint else null }
            val (showing, hidden) = mistakes(EdgeFinder.find(view(black, printed = boxes, isPage = ::curledAndTorn)), ::curledAndTorn)
            assertTrue("$showing, $hidden", showing < 0.02f && hidden < 0.02f)
        }
    }

    @Test
    fun paintsPaperWhereTheThumbWas() {
        val view = view(black, m = 0, onTop = thumb(rgb(190, 135, 105)), isPage = ::straight)
        val edges = EdgeFinder.find(view)!!
        val out = view.pixels.copyOf()
        TableCover.measure(w, h, edges) { y, row -> view.pixels.copyInto(row, 0, y * w, (y + 1) * w) }.cleanRows(out, 0, h)
        for ((x, y) in listOf(2 to 300, 30 to 290, 60 to 282)) {
            val paper = 250 * (0.95f - 0.25f * x / w)
            for (shift in listOf(16, 8, 0)) assertEquals("at $x, $y", paper, ((out[y * w + x] shr shift) and 255).toFloat(), 14f)
        }
        // The same when the page is worked on in strips, as the app does.
        val strips = view.pixels.copyOf()
        val cover = TableCover.measure(w, h, edges) { y, row -> view.pixels.copyInto(row, 0, y * w, (y + 1) * w) }
        for (y in 0 until h step 50) {
            val rows = minOf(50, h - y)
            val strip = strips.copyOfRange(y * w, (y + rows) * w)
            cover.another().cleanRows(strip, y, rows)
            strip.copyInto(strips, y * w)
        }
        assertArrayEquals(out, strips)
    }

    @Test
    fun remembersFingers() {
        val edges = EdgeFinder.find(view(grey, onTop = thumb(rgb(190, 135, 105)), isPage = ::straight))!!
        val back = PageEdges.parse(edges.asText())!!
        assertEquals(edges.asText(), back.asText())
        assertNotNull(back.fingers())
        assertEquals("turned all the way round", edges.asText(), back.turned().turned().turned().turned().asText())
        // From the left side near the bottom to the top side near the left.
        val turned = back.turned().fingers()!!
        assertTrue(back.fingers()!!.at(0.05f, 0.61f) > 0.5f && turned.at(0.39f, 0.05f) > 0.5f)
        assertFalse(turned.at(0.05f, 0.61f) > 0.5f)
        val sides = List(4) { "0*240" }.joinToString(";")
        for (broken in listOf("", "5", "5:1", "5:9-2", "240:0-1", "0:0-240", "a:b-c", "-1:0-3")) assertNull(broken, PageEdges.parse("$sides;$broken"))
    }

    /** Nothing here has to be found, but it must not crash, take ages or give a shape that can't be drawn. */
    @Test(timeout = 30_000)
    fun survivesOddPictures() {
        val random = java.util.Random(7)
        val skin = rgb(190, 135, 105)
        fun rough(colour: Int, by: Int): Int {
            val k = random.nextInt(2 * by + 1) - by
            return rgb(((colour shr 16 and 255) + k).coerceIn(0, 255), ((colour shr 8 and 255) + k).coerceIn(0, 255), ((colour and 255) + k).coerceIn(0, 255))
        }
        fun onPage(x: Int, y: Int) = x in 12..500 && y in 30..390
        val white = rgb(240, 238, 232)
        val pictures = mapOf<String, (Int, Int) -> Int>(
            "random colours" to { _, _ -> random.nextInt() or (0xFF shl 24) },
            "one colour" to { _, _ -> white },
            "black" to { _, _ -> 0xFF shl 24 },
            "see-through" to { _, _ -> 0 },
            "half see-through" to { x, _ -> if (x < 200) 0 else white },
            "all skin" to { _, _ -> rough(skin, 6) },
            "rough brown carpet" to { x, y -> if (onPage(x, y)) rough(white, 3) else rough(rgb(120, 78, 58), 70) },
            "tiles in the colour of skin" to { x, y -> if (onPage(x, y)) rough(white, 3) else if (x % 9 == 0 || y % 9 == 0) black else rough(skin, 40) },
            "checked page" to { x, y -> if ((x / 4 + y / 4) % 2 == 0) skin else white },
        )
        for ((name, colour) in pictures) for ((width, height) in listOf(520 to 400, 60 to 520, 40 to 40, 7 to 9)) for (m in listOf(0, 47)) {
            val vw = width + 2 * m
            val edges = EdgeFinder.find(PageView(IntArray(vw * (height + 2 * m)) { colour(it % vw, it / vw) }, vw, height + 2 * m, m)) ?: continue
            for (side in 0..3) assertTrue("$name, $width x $height", edges.depths(side, width, height).all { it.isFinite() && it >= 0f })
            assertEquals("$name, $width x $height", edges.asText(), PageEdges.parse(edges.asText())!!.asText())
        }
    }
}
