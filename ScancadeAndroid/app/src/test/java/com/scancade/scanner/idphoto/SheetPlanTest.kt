package com.scancade.scanner.idphoto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class SheetPlanTest {

    private fun plan(paper: PhotoPaper, edge: Boolean, vararg counts: Pair<PhotoSize, Int>) = SheetPlan(paper, edge, mapOf(*counts))

    @Test
    fun fillsTheUsualSheets() {
        fun most(paper: PhotoPaper, edge: Boolean, size: PhotoSize) = plan(paper, edge).filledUp(size).count(size)
        assertEquals("2×2 on short bond", 20, most(PhotoPaper.LETTER, false, PhotoSize.TWO))
        assertEquals("2×2 on A4", 15, most(PhotoPaper.A4, false, PhotoSize.TWO))
        assertEquals("2×2 on long bond", 24, most(PhotoPaper.LONG_BOND, false, PhotoSize.TWO))
        assertEquals("2×2 on 4R without a border", 6, most(PhotoPaper.R4, true, PhotoSize.TWO))
        assertEquals("1×1 on 4R without a border", 24, most(PhotoPaper.R4, true, PhotoSize.ONE))
        assertEquals("passport on A4, which fits more on its side", 32, most(PhotoPaper.A4, false, PhotoSize.PASSPORT))
        // The set that photo shops sell most, on one photo paper.
        assertEquals(1, plan(PhotoPaper.R4, true, PhotoSize.TWO to 4, PhotoSize.ONE to 4).sheets().size)
    }

    @Test
    fun everySizeFitsOnEveryPaper() {
        for (paper in PhotoPaper.entries) for (size in PhotoSize.entries) for (edge in listOf(true, false)) {
            assertEquals("$size on $paper", 1, plan(paper, edge, size to 1).sheets().single().pieces.size)
        }
    }

    @Test
    fun neverOverlapsLosesOrCutsOffAPhoto() {
        val random = Random(4)
        repeat(3000) {
            val paper = PhotoPaper.entries[random.nextInt(PhotoPaper.entries.size)]
            val edge = random.nextBoolean()
            val plan = SheetPlan(paper, edge, PhotoSize.entries.associateWith { if (random.nextInt(3) == 0) 0 else random.nextInt(25) })
            val sheets = plan.sheets()
            for (size in PhotoSize.entries) assertEquals("$plan", plan.count(size), sheets.sumOf { sheet -> sheet.pieces.count { it.size == size } })
            val border = if (edge) 0f else SheetPlan.MARGIN
            for (sheet in sheets) {
                assertEquals(setOf(paper.short, paper.long), setOf(sheet.width, sheet.height))
                for (p in sheet.pieces) assertTrue(
                    "$plan: $p is off the paper",
                    p.x >= border && p.y >= border && p.x + p.size.width <= sheet.width - border + 0.02f && p.y + p.size.height <= sheet.height - border + 0.02f,
                )
                for ((i, a) in sheet.pieces.withIndex()) for (b in sheet.pieces.drop(i + 1)) assertTrue(
                    "$plan: $a covers $b",
                    a.x + a.size.width <= b.x + 0.02f || b.x + b.size.width <= a.x + 0.02f || a.y + a.size.height <= b.y + 0.02f || b.y + b.size.height <= a.y + 0.02f,
                )
            }
        }
    }

    @Test
    fun fillingUpKeepsTheOtherPhotosAndTheSheet() {
        val plan = plan(PhotoPaper.A4, false, PhotoSize.TWO to 4)
        val full = plan.filledUp(PhotoSize.ONE)
        assertEquals(4, full.count(PhotoSize.TWO))
        assertEquals(1, full.sheets().size)
        assertEquals(2, full.with(PhotoSize.ONE, full.count(PhotoSize.ONE) + 1).sheets().size)
        assertEquals("nothing more fits", full, full.filledUp(PhotoSize.ONE))
    }

    @Test
    fun countsStayWithinReason() {
        assertEquals(0, SheetPlan().with(PhotoSize.TWO, -1).count(PhotoSize.TWO))
        assertEquals(SheetPlan.MOST, SheetPlan().with(PhotoSize.TWO, 1000).count(PhotoSize.TWO))
        assertEquals(0, plan(PhotoPaper.A4, false).sheets().size)
        val most = SheetPlan(PhotoPaper.R4, false, PhotoSize.entries.associateWith { SheetPlan.MOST })
        assertEquals(SheetPlan.MOST * PhotoSize.entries.size, most.sheets().sumOf { it.pieces.size })
    }

    @Test
    fun isRememberedAsText() {
        val plan = plan(PhotoPaper.R4, true, PhotoSize.TWO to 4, PhotoSize.PASSPORT to 2)
        assertEquals(plan, SheetPlan.parse(plan.asText()))
        assertEquals("none at all is remembered too", emptyMap<PhotoSize, Int>(), SheetPlan.parse(plan(PhotoPaper.A4, false).asText()).counts)
        assertEquals(SheetPlan(), SheetPlan.parse(null))
        assertEquals(SheetPlan(), SheetPlan.parse("something else"))
        assertEquals(plan(PhotoPaper.A4, false, PhotoSize.ONE to 3), SheetPlan.parse("A9|?|ONE=3,TWO=-5,THREE=1,WALLET=many,,="))
    }
}
