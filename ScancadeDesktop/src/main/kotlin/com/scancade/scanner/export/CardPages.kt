package com.scancade.scanner.export

import kotlin.math.max
import kotlin.math.min

/** How the pages of a PDF are laid out. Saved by name, so these names must not change. */
enum class PageLayout(val label: String, val about: String) {
    FULL("Full pages", "Every page is as large as the paper allows."),
    ID_ONE_PAGE("ID, one page", "Front and back in their real size on one page, with room below to sign."),
    ID_BACK_TO_BACK("ID, back to back", "Front and back in their real size on two pages that line up. Print them on both sides of the paper."),
    ;

    val isId: Boolean get() = this != FULL

    companion object {
        fun ofId(name: String?): PageLayout = entries.firstOrNull { it.name == name } ?: ID_ONE_PAGE
    }
}

/** How large an ID really is, lying on its side and in millimetres. Saved by name, so these names must not change. */
enum class CardSize(val label: String, val about: String, val width: Float, val height: Float) {
    CARD("ID card", "8.6 × 5.4 cm, the size of national IDs, licenses, bank and school cards.", 85.6f, 54f),
    LARGE("Large ID", "10.5 × 7.4 cm, for larger cards and passes.", 105f, 74f),
    PASSPORT("Passport page", "12.5 × 8.8 cm, one page of a passport.", 125f, 88f),
    ;

    /** Pixels along the longer side of a scan; printers show no more detail than this. */
    val sharpEnough: Int get() = (width / 25.4f * 600).toInt()

    companion object {
        fun of(name: String?): CardSize = entries.firstOrNull { it.name == name } ?: CARD
    }
}

/**
 * One side of an ID on its page, in points from the top left. The card covers [width] x [height] there. If it was
 * [turned] a quarter to the right to get there, its own width is that [height].
 */
class CardSide(val scan: Int, val x: Float, val y: Float, val width: Float, val height: Float, val turned: Boolean)

class CardPage(val width: Float, val height: Float, val sides: List<CardSide>)

/** Where the scans of IDs go on paper so that they print in their real size. Every two scans are the front and back of one. */
object CardPages {

    /** The corners of cards are this round, in points: 3.18 mm. */
    const val ROUND = 9f

    private const val MM = 72 / 25.4f
    /** Between the front and the back. */
    private const val GAP = 10 * MM
    /** Printers leave this much white at least. */
    private const val EDGE = 6 * MM
    /** From the top of the page: what is below has room for signatures. */
    private const val TOP = 30 * MM

    /** A scan is a little off the card's shape when it was photographed at an angle: up to this it is made to fit. */
    private const val NEARLY = 1.14f

    private class Box(val width: Float, val height: Float) {
        val isUpright get() = height > width
        fun turned() = Box(height, width)
    }

    /** For scans of so many pixels, in order. */
    fun of(scans: List<Pair<Int, Int>>, card: CardSize, layout: PageLayout, paper: PaperSize): List<CardPage> {
        val boxes = scans.map { (w, h) -> Box(card.width * MM, card.height * MM).let { if (h > w) it.turned() else it } }
        return boxes.indices.chunked(2).flatMap { pair ->
            val together = if (layout == PageLayout.ID_BACK_TO_BACK) null else onePage(pair, pair.map { boxes[it] }, paper)
            if (together != null) listOf(together) else pair.map { i -> alone(i, boxes[i], boxes[pair.first()], paper) }
        }
    }

    /** The middle of the paper stays in place whichever way it is turned over, so there the two sides meet. */
    private fun alone(scan: Int, box: Box, front: Box, paper: PaperSize): CardPage {
        val turned = box.isUpright != front.isUpright
        val shown = if (turned) box.turned() else box
        val (w, h) = if (paper == PaperSize.FIT) shown.width to shown.height else paper.short to paper.long
        return CardPage(w, h, listOf(CardSide(scan, (w - shown.width) / 2, (h - shown.height) / 2, shown.width, shown.height, turned)))
    }

    /** One below the other, or side by side if the cards are upright; null if they don't fit on one page. */
    private fun onePage(scans: List<Int>, boxes: List<Box>, paper: PaperSize): CardPage? {
        fun width(beside: Boolean) = if (beside) boxes.map { it.width }.sum() + GAP * (boxes.size - 1) else boxes.maxOf { it.width }
        fun height(beside: Boolean) = if (beside) boxes.maxOf { it.height } else boxes.map { it.height }.sum() + GAP * (boxes.size - 1)
        val ways = if (boxes.all { it.isUpright }) listOf(true, false) else listOf(false, true)
        val papers = if (paper == PaperSize.FIT) ways.take(1).map { width(it) to height(it) } else listOf(paper.short to paper.long, paper.long to paper.short)
        val edge = if (paper == PaperSize.FIT) 0f else EDGE
        for ((w, h) in papers) for (beside in ways) {
            val (wide, high) = width(beside) to height(beside)
            // Rounding must not keep out what fits exactly.
            if (wide > w - 2 * edge + 0.01f || high > h - 2 * edge + 0.01f) continue
            var x = (w - wide) / 2
            var y = max(0f, min((h - high) / 2, TOP))
            return CardPage(w, h, boxes.mapIndexed { i, box ->
                val side = if (beside) CardSide(scans[i], x, y, box.width, box.height, false)
                else CardSide(scans[i], (w - box.width) / 2, y, box.width, box.height, false)
                if (beside) x += box.width + GAP else y += box.height + GAP
                side
            })
        }
        return null
    }

    /** The size a scan of [w] x [h] pixels has on a card of [width] x [height]: all of it, unless it has another shape. */
    fun onCard(w: Int, h: Int, width: Float, height: Float): Pair<Float, Float> {
        val off = (w / h.toFloat()) / (width / height)
        if (off in 1 / NEARLY..NEARLY) return width to height
        val scale = min(width / w, height / h)
        return w * scale to h * scale
    }
}
