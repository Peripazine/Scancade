package com.scancade.scanner.imaging

// This file is the same in both apps.

/** A [page] cut out of a photo, seen straight on, its longer side about [SheetPiece.LOOK_DIM], and what may lie on it. */
class PageThings(val page: Pixels) {

    val small = page.smaller(ObjectFinder.DIM)

    val found: List<FoundObject> = ObjectFinder.find(small)

    /** How many things there seem to be that don't belong to the page. */
    val count get() = found.count { it.looksLikeOne }

    /** All of them. */
    fun likely(): PageMask = found.filter { it.looksLikeOne }.fold(PageMask(small.w, small.h)) { all, thing -> all + thing.mask }

    /**
     * What is marked after a touch at a place on the page, both from 0 to 1. A thing is marked or not as a whole;
     * where there is none, it is a dot of the brush, which reaches [radius] cells to each side.
     */
    fun touched(marked: PageMask, x: Float, y: Float, marks: Boolean, radius: Float): PageMask {
        val (cx, cy) = x * small.w to y * small.h
        val thing = found.lastOrNull { it.mask[cx.toInt(), cy.toInt()] }?.mask ?: return marked.stroke(cx, cy, cx, cy, radius, erase = !marks)
        val already = thing.cells.indices.count { thing.cells[it] && marked.cells[it] }
        return when {
            already * 2 > thing.cells.count { it } -> marked - thing
            marks -> marked + thing
            else -> marked
        }
    }
}
