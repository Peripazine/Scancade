package com.scancade.scanner.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class PageLayoutsTest {

    private val lying = 1600 to 1000
    private val upright = 1000 to 1600
    private val pairs = listOf(listOf(lying, lying), listOf(upright, upright), listOf(lying, upright), listOf(upright, lying))
    private val idLayouts = PageLayout.entries.filter { it.isForId }

    private fun mm(points: Float) = points * 25.4f / 72

    private fun check(name: String, pages: List<PaperPage>, scans: List<Pair<Int, Int>>) {
        assertEquals(name, scans.indices.toList(), pages.flatMap { it.scans }.map { it.scan }.sorted())
        for (page in pages) {
            for (at in page.scans) assertTrue("$name on the page: $at", at.x >= -0.02f && at.y >= -0.02f && at.right <= page.width + 0.02f && at.bottom <= page.height + 0.02f)
            assertFalse("$name overlap", page.hasOverlap())
        }
    }

    private fun inTheMiddle(name: String, page: PaperPage) {
        assertEquals("$name, across", page.width / 2, (page.scans.minOf { it.x } + page.scans.maxOf { it.right }) / 2, 0.02f)
        assertEquals("$name, down", page.height / 2, (page.scans.minOf { it.y } + page.scans.maxOf { it.bottom }) / 2, 0.02f)
    }

    @Test
    fun onlyIdsGetTheLayoutsForIds() {
        for (scans in 1..5) {
            val others = PageLayout.choices(isId = false, scans)
            assertTrue("$others", others.none { it.isForId } && PageLayout.FULL == others.first() && PageLayout.CUSTOM in others && others.size >= 3)
            val ids = PageLayout.choices(isId = true, scans)
            assertTrue("$ids", ids.first().isForId && PageLayout.CUSTOM in ids && PageLayout.FULL in ids)
            assertEquals("two scans on a page need two scans", scans > 1, PageLayout.TWO_PER_PAGE in others)
        }
        assertTrue(PageLayout.ID_ALONE !in PageLayout.choices(true, 2))
    }

    @Test
    fun anIdStartsAsItWasScanned() {
        val none = PageLayout.ID_STACKED
        assertEquals("upright cards beside each other", PageLayout.ID_SIDE_BY_SIDE, PageLayout.usualForId(none, listOf(upright, upright)))
        assertEquals("lying ones one above the other", PageLayout.ID_STACKED, PageLayout.usualForId(PageLayout.ID_SIDE_BY_SIDE, listOf(lying, lying)))
        assertEquals(PageLayout.ID_STACKED, PageLayout.usualForId(none, listOf(lying, upright)))
        assertEquals(PageLayout.ID_ALONE, PageLayout.usualForId(PageLayout.ID_BACK_TO_BACK, listOf(lying)))
        assertEquals("chosen for the last one", PageLayout.ID_BACK_TO_BACK, PageLayout.usualForId(PageLayout.ID_BACK_TO_BACK, listOf(upright, upright)))
        assertEquals(PageLayout.FULL, PageLayout.usualForId(PageLayout.FULL, listOf(lying, lying)))
        val placed = Placement.of(listOf(lying, lying), PageLayout.ID_STACKED, PaperSize.A4, CardSize.CARD)
        assertEquals(PageLayout.CUSTOM, PageLayout.usualForId(PageLayout.CUSTOM, listOf(lying, lying), CardSize.CARD, placed))
        assertEquals("placed for cards of another shape", PageLayout.ID_SIDE_BY_SIDE, PageLayout.usualForId(PageLayout.CUSTOM, listOf(upright, upright), CardSize.CARD, placed))
        assertEquals("a name from an older version", PageLayout.ID_STACKED, PageLayout.ofId("ID_ONE_PAGE"))
        assertEquals(PageLayout.ID_STACKED, PageLayout.ofId(null))
    }

    /** As people place them by hand: together in the middle, with a finger's width or two between them. */
    @Test
    fun frontAndBackAreTogetherInTheMiddleOfThePage() {
        val beside = PageLayouts.of(listOf(upright, upright), PageLayout.ID_SIDE_BY_SIDE, PaperSize.LETTER).single()
        assertTrue("upright paper", beside.height > beside.width)
        inTheMiddle("beside", beside)
        val (left, right) = beside.scans
        assertEquals(left.y, right.y, 0.01f)
        assertEquals(25f, mm(right.x - left.right), 0.05f)
        val stacked = PageLayouts.of(listOf(lying, lying), PageLayout.ID_STACKED, PaperSize.LETTER).single()
        assertTrue("upright paper", stacked.height > stacked.width)
        inTheMiddle("stacked", stacked)
        val (front, back) = stacked.scans
        assertEquals(front.x, back.x, 0.01f)
        assertEquals(20f, mm(back.y - front.bottom), 0.05f)
        for (paper in PaperSize.entries - PaperSize.FIT) for (layout in idLayouts) for (scans in pairs) {
            PageLayouts.of(scans, layout, paper).forEach { inTheMiddle("$layout, $paper, $scans", it) }
        }
    }

    @Test
    fun everyIdHasItsRealSizeOnEveryPaper() {
        for (card in CardSize.entries) for (layout in idLayouts) for (paper in PaperSize.entries) {
            for (scans in pairs + listOf(listOf(lying), listOf(upright), listOf(lying, lying, upright))) {
                val name = "$card, $layout, $paper, $scans"
                val pages = PageLayouts.of(scans, layout, paper, card)
                check(name, pages, scans)
                for (page in pages) {
                    if (paper != PaperSize.FIT) assertEquals(name, setOf(paper.short, paper.long), setOf(page.width, page.height))
                    for (at in page.scans) {
                        val sides = listOf(mm(at.width), mm(at.height)).sorted()
                        assertEquals(name, card.height, sides[0], 0.01f)
                        assertEquals(name, card.width, sides[1], 0.01f)
                        assertTrue(name, at.hasRealSize(card))
                        // Printers can't print at the very edge.
                        if (paper != PaperSize.FIT) assertTrue("$name edge", mm(minOf(at.x, at.y, page.width - at.right, page.height - at.bottom)) >= 5.9f)
                    }
                }
            }
        }
    }

    /** Turned over at either edge, the outline of the back must fall on that of the front. */
    @Test
    fun backToBackSidesLineUp() {
        for (card in CardSize.entries) for (paper in PaperSize.entries) for (scans in pairs) {
            val (front, back) = PageLayouts.of(scans, PageLayout.ID_BACK_TO_BACK, paper, card).also { assertEquals(2, it.size) }
            assertEquals(front.width, back.width, 0f)
            assertEquals(front.height, back.height, 0f)
            val (f, b) = front.scans.single() to back.scans.single()
            for ((x, y) in listOf(front.width - b.right to b.y, b.x to front.height - b.bottom)) {
                assertEquals("$card $paper $scans", f.x, x, 0.01f)
                assertEquals("$card $paper $scans", f.y, y, 0.01f)
            }
            assertEquals(f.width, b.width, 0f)
            assertEquals("the back is turned if it was scanned the other way round", if (scans[0] != scans[1]) 1 else 0, b.turns)
            assertEquals(0, f.turns)
        }
    }

    @Test
    fun aCardPrinterGetsPagesOfTheCardsSize() {
        for (page in PageLayouts.of(listOf(lying, lying), PageLayout.ID_BACK_TO_BACK, PaperSize.FIT)) {
            assertEquals(85.6f, mm(page.width), 0.01f)
            assertEquals(54f, mm(page.height), 0.01f)
        }
    }

    @Test
    fun otherDocumentsKeepTheirShapeOnEveryPaper() {
        val shapes = listOf(listOf(1000 to 1414), listOf(1414 to 1000, 1000 to 1414), List(5) { 1000 to 1414 }, listOf(500 to 3000, 3000 to 500, 1000 to 1000), listOf(1 to 1))
        for (layout in listOf(PageLayout.FULL, PageLayout.MARGINS, PageLayout.TWO_PER_PAGE)) for (paper in PaperSize.entries) for (scans in shapes) {
            val name = "$layout, $paper, $scans"
            val pages = PageLayouts.of(scans, layout, paper)
            check(name, pages, scans)
            assertEquals(name, if (layout == PageLayout.TWO_PER_PAGE) (scans.size + 1) / 2 else scans.size, pages.size)
            for (at in pages.flatMap { it.scans }) {
                val (w, h) = scans[at.scan]
                assertEquals(name, w / h.toFloat(), at.width / at.height, 0.01f * w / h)
                assertFalse(at.isCard)
            }
            if (layout == PageLayout.MARGINS) for (page in pages) {
                assertTrue(name, mm(page.scans.single().let { minOf(it.x, it.y) }) >= 14.99f)
                inTheMiddle(name, page)
            }
        }
        val two = PageLayouts.of(List(2) { 1000 to 1414 }, PageLayout.TWO_PER_PAGE, PaperSize.A4).single()
        assertTrue("two upright pages fit best on paper on its side", two.width > two.height && two.scans[0].right < two.scans[1].x)
        assertTrue(PageLayouts.of(emptyList(), PageLayout.TWO_PER_PAGE, PaperSize.A4).isEmpty())
    }

    @Test
    fun aScanSeenAtAnAngleFillsTheCardButNothingElseIsStretched() {
        val (w, h) = 85.6f to 54f
        assertEquals("a little too tall", w to h, PageLayouts.shownIn(1500, 1000, w, h))
        val (wide, high) = PageLayouts.shownIn(1000, 1000, w, h)
        assertEquals("a square stays one", wide, high, 0.01f)
        assertTrue(abs(high - h) < 0.01f)
    }

    /** From a stamp to a banner. */
    private val own = PaperUnit.entries.flatMap { unit ->
        val sides = listOf(unit.smallest, unit.smallest * 2, unit.smallest * 4, unit.largest / 3, unit.largest)
        sides.flatMap { a -> sides.filter { it >= a }.map { b -> PaperSize.own(a, b, unit)!! } }
    }

    @Test
    fun everythingStaysOnAPaperOfOnesOwn() {
        val shapes = listOf(listOf(1000 to 1414), listOf(1414 to 1000, 1000 to 1414), listOf(500 to 3000, 3000 to 500, 1000 to 1000))
        for (paper in own) {
            for (layout in listOf(PageLayout.FULL, PageLayout.MARGINS, PageLayout.TWO_PER_PAGE)) for (scans in shapes) {
                val name = "$layout, $paper, $scans"
                val pages = PageLayouts.of(scans, layout, paper)
                check(name, pages, scans)
                for (page in pages) {
                    assertEquals(name, setOf(paper.short, paper.long), setOf(page.width, page.height))
                    for (at in page.scans) {
                        val (w, h) = scans[at.scan]
                        assertEquals(name, w / h.toFloat(), at.width / at.height, 0.01f * w / h)
                        // As large as this shape can be on it, but for the white around it.
                        val most = minOf(max(page.width, page.height) / max(w, h), minOf(page.width, page.height) / minOf(w, h))
                        assertTrue("$name isn't tiny", at.width > w * most * if (layout == PageLayout.TWO_PER_PAGE) 0.1f else 0.3f)
                    }
                }
            }
            for (layout in idLayouts) for (card in CardSize.entries) for (scans in pairs) {
                val name = "$card, $layout, $paper, $scans"
                val pages = PageLayouts.of(scans, layout, paper, card)
                check(name, pages, scans)
                val all = pages.flatMap { it.scans }
                assertEquals("$name in its real size if there is room", paper.holds(card), all.all { it.hasRealSize(card) })
                if (pages.size == 2) assertEquals("$name: both sides meet", pages[0].width to pages[0].height, pages[1].width to pages[1].height)
            }
        }
    }

    @Test
    fun theOwnPaperLiesAsItWasTyped() {
        val paper = PaperSize.own(1000, 1500, PaperUnit.CM)!!
        val upright = start().on(paper, wide = false)
        assertTrue(upright.paper == paper && upright.pages.all { it.width == paper.short && it.height == paper.long })
        val wide = upright.on(paper, wide = true)
        assertTrue(wide.pages.all { it.width == paper.long && it.height == paper.short })
        assertEquals("otherwise it stays as it lies", wide.pages.map { it.width > it.height }, wide.on(PaperSize.A5).pages.map { it.width > it.height })
        for (placed in listOf(upright, wide)) assertEquals(placed, Placement.parse(placed.asText()))
    }

    // ------------------------------------------------------------------ by hand

    private val scans = listOf(1000 to 1414, 1000 to 1414, 1414 to 1000)

    private fun start(paper: PaperSize = PaperSize.A4) = Placement.forScans(null, scans, PageLayout.TWO_PER_PAGE, false, paper, CardSize.CARD)

    @Test
    fun placingByHandStartsFromWhatIsSeen() {
        for (paper in PaperSize.entries) {
            for (now in PageLayout.choices(false, 3)) check("$paper, $now", Placement.forScans(null, scans, now, false, paper, CardSize.CARD).pages, scans)
            for (ids in pairs) for (now in PageLayout.choices(true, 2)) {
                val by = Placement.forScans(null, ids, now, true, paper, CardSize.LARGE)
                check("$paper, $now", by.pages, ids)
                assertTrue("$paper, $now", by.pages.flatMap { it.scans }.all { it.hasRealSize(CardSize.LARGE) } && by.isFor(ids, CardSize.LARGE))
            }
        }
        assertEquals("by hand there is always a sheet", PaperSize.A4, start(PaperSize.FIT).paper)
        val moved = start().moved(2, 0)
        assertEquals("what was placed is kept", moved, Placement.forScans(moved, scans, PageLayout.CUSTOM, false, PaperSize.A4, CardSize.CARD))
        assertTrue("but not for other scans", Placement.forScans(moved, scans.take(2), PageLayout.CUSTOM, false, PaperSize.A4, CardSize.CARD).isFor(scans.take(2)))
        assertEquals("the file never misses a page", 2, PageLayouts.of(scans.take(2), PageLayout.CUSTOM, PaperSize.A4, custom = moved).flatMap { it.scans }.size)
        assertEquals(3, PageLayouts.of(scans, PageLayout.CUSTOM, PaperSize.A4, custom = null).size)
    }

    /** Thousands of random steps: whatever anyone does, every scan stays there once, whole and in its shape. */
    @Test
    fun nothingGetsLostOrLeavesThePage() {
        val random = java.util.Random(7)
        for (round in 0 until 60) {
            val isId = round % 2 == 0
            val shapes = List(1 + random.nextInt(5)) { if (random.nextBoolean()) lying else upright }
            fun anyPaper() = (PaperSize.entries + own).let { it[random.nextInt(it.size)] }
            var now = Placement.forScans(null, shapes, PageLayout.choices(isId, shapes.size).random(kotlin.random.Random(round)), isId, anyPaper(), CardSize.CARD)
            val before = now.pages.flatMap { it.scans }.associate { it.scan to it.ownWidth / it.ownHeight }
            repeat(150) { step ->
                val scan = random.nextInt(shapes.size)
                val page = now.pages[now.pageOf(scan)]
                val at = now.find(scan)!!
                fun any() = (random.nextFloat() - 0.3f) * 1500
                val what = random.nextInt(10)
                now = when (what) {
                    0 -> now.turned(scan)
                    1 -> now.with(at.copy(x = any(), y = any()))
                    2 -> now.with(at.scaled(0.1f + random.nextFloat() * 3))
                    3 -> now.moved(scan, random.nextInt(now.pages.size + 2))
                    4 -> now.turnedPaper(random.nextInt(now.pages.size))
                    5 -> now.centered(random.nextInt(now.pages.size))
                    6 -> now.allAsLargeAs(scan)
                    7 -> now.with(page.pulled(at, random.nextBoolean(), random.nextBoolean(), any(), any(), listOf(200f), 10f))
                    8 -> now.with(page.snapped(page.keep(at.copy(x = any(), y = any())), 12f).scan)
                    else -> now.on(anyPaper(), listOf(null, true, false)[random.nextInt(3)])
                }
                val name = "round $round, step $step, $what"
                assertEquals(name, shapes.indices.toList(), now.pages.flatMap { it.scans }.map { it.scan }.sorted())
                for (p in now.pages) {
                    assertTrue(name, p.scans.isNotEmpty())
                    for (s in p.scans) {
                        assertTrue("$name: $s in ${p.width} x ${p.height}", s.x >= -0.05f && s.y >= -0.05f && s.right <= p.width + 0.05f && s.bottom <= p.height + 0.05f)
                        assertEquals("$name keeps its shape", before[s.scan]!!, s.ownWidth / s.ownHeight, 0.01f)
                        assertTrue("$name can still be grabbed: $s", mm(max(s.width, s.height)) > 14.9f)
                    }
                }
                assertEquals(name, now, Placement.parse(now.asText()))
                assertTrue(name, now.isFor(shapes))
            }
        }
    }

    @Test
    fun aScanSnapsIntoLine() {
        val page = PageLayouts.of(listOf(lying, lying), PageLayout.ID_STACKED, PaperSize.A4).single()
        val (front, back) = page.scans
        val near = page.snapped(front.copy(x = front.x + 3), 6f)
        assertEquals("the middle of the page", front.x, near.scan.x, 0.01f)
        assertEquals(page.width / 2, near.down!!, 0.01f)
        val far = page.snapped(front.copy(x = front.x + 40, y = 100f), 6f)
        assertEquals(front.x + 40, far.scan.x, 0.01f)
        assertNull(far.down)
        assertNull(far.across)
        val beside = page.copy(scans = listOf(front.copy(x = 0f, y = back.y + 4), back.copy(x = page.width - back.width)))
        assertEquals("in one row with the other", back.y, beside.snapped(beside.scans[0], 6f).scan.y, 0.01f)
    }

    @Test
    fun aCornerIsPulledWhileTheOneAcrossStays() {
        val page = PageLayouts.of(listOf(lying, lying), PageLayout.ID_STACKED, PaperSize.A4).single()
        val at = page.scans[0]
        for (right in listOf(true, false)) for (bottom in listOf(true, false)) {
            val grow = 1.3f
            val x = if (right) at.x + at.width * grow else at.right - at.width * grow
            val y = if (bottom) at.y + at.height * grow else at.bottom - at.height * grow
            val made = page.pulled(at, right, bottom, x, y, emptyList(), 5f)
            assertEquals(at.width * grow, made.width, 0.05f)
            assertEquals(if (right) at.x else at.right, if (right) made.x else made.right, 0.05f)
            assertEquals(if (bottom) at.y else at.bottom, if (bottom) made.y else made.bottom, 0.05f)
        }
        val real = CardSize.CARD.width * MM
        val larger = at.scaled(1.2f)
        val back = page.pulled(larger, true, true, larger.x + at.width + 2, larger.y + at.height + 1, listOf(real), 5f)
        assertEquals("near its real size it takes that", real, back.width, 0.01f)
        assertEquals("turned inside out it is only small", 15f, mm(page.pulled(at, true, true, -500f, -500f, emptyList(), 5f).width), 0.05f)
    }

    @Test
    fun movingToAnotherPageMakesRoomThere() {
        val both = Placement.of(listOf(lying, lying), PageLayout.ID_BACK_TO_BACK, PaperSize.A4, CardSize.CARD).moved(1, 0)
        val page = both.pages.single()
        assertFalse("two in the same place are put beside or below each other", page.hasOverlap())
        assertTrue(page.scans.all { it.hasRealSize(CardSize.CARD) })
        inTheMiddle("tidied", page)
        val apart = both.moved(0, 1)
        assertEquals(listOf(1, 0), apart.pages.map { it.scans.single().scan })
        assertEquals("nowhere to go", both, both.moved(0, 7))
        assertEquals("an empty page goes away", 1, start().moved(2, 0).pages.size)
        assertEquals(3, start().moved(2, 0).pages[0].scans.size)
    }

    @Test
    fun realSizeAndTheSameSize() {
        val placed = Placement.of(listOf(lying, upright), PageLayout.ID_STACKED, PaperSize.A4, CardSize.CARD)
        val small = placed.with(placed.find(0)!!.scaled(0.6f))
        assertFalse(small.find(0)!!.hasRealSize(CardSize.CARD))
        val same = small.allAsLargeAs(0)
        assertEquals(small.find(0)!!.width, same.find(1)!!.height, 0.05f)
        val real = small.inRealSize(CardSize.PASSPORT)
        assertTrue(real.pages.flatMap { it.scans }.all { it.hasRealSize(CardSize.PASSPORT) } && real.isFor(listOf(lying, upright), CardSize.PASSPORT))
        assertFalse(real.isFor(listOf(lying, upright), CardSize.CARD))
        assertEquals("round corners as large as before", PageLayouts.ROUND, real.find(0)!!.round, 0f)
    }

    /** Settings can be from another version, or damaged. */
    @Test
    fun whatIsNoPlacementIsLeftOut() {
        val good = start().asText()
        assertEquals(start(), Placement.parse(good))
        val bad = listOf(null, "", "A4", "A4|", "A4|true", "FIT|false;0,1,1,100,100,0,0", "XX|false;0,1,1,100,100,0,0", "A4|false;0,1,1,100,100,9,0", "A4|false;0,NaN,1,100,100,0,0",
            "A4|false;0,1,1,0,100,0,0", "A4|false;0,1,1,100,100,0", "A4|false;0,1,1,100,100,0,0;0,1,1,100,100,0,0", good.dropLast(3), "A4|maybe;0,1,1,100,100,0,0")
        for (text in bad) assertNull(text, Placement.parse(text)?.takeIf { text != good.dropLast(3) })
        val over = Placement.parse("A4|false;0,-900,9000,100000,50000,0,0")!!.find(0)!!
        assertTrue("$over", over.x >= 0 && over.right <= PaperSize.A4.short + 0.01f && over.bottom <= PaperSize.A4.long + 0.01f)
    }
}
