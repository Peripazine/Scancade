package com.scancade.scanner.export

import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/** How the pages of a PDF are laid out. Saved by name, so these names must not change. */
enum class PageLayout(val label: String, val about: String) {
    FULL("Full pages", "Every page is as large as the paper allows."),
    MARGINS("With margins", "White around every page, for printers that cut off the edges and for punching holes."),
    TWO_PER_PAGE("Two per page", "Two scans on each page, in their order. Saves paper."),
    ID_SIDE_BY_SIDE("Side by side", "Front and back beside each other, in their real size and in the middle of the page."),
    ID_STACKED("Top and bottom", "The front above the back, in their real size and in the middle of the page."),
    ID_BACK_TO_BACK("Back to back", "Front and back in their real size on two pages that line up. Print them on both sides of the paper."),
    ID_ALONE("Real size", "The ID in its real size, in the middle of the page."),
    CUSTOM("Custom", "Placed by you: move and resize everything as you like."),
    ;

    /** For IDs only, which it shows in their real size. */
    val isForId: Boolean get() = this in ID_SIDE_BY_SIDE..ID_ALONE

    companion object {
        /** What is offered for a document: layouts for IDs would only confuse anyone with another one. */
        fun choices(isId: Boolean, scans: Int): List<PageLayout> = when {
            isId && scans == 1 -> listOf(ID_ALONE, CUSTOM, FULL)
            isId -> listOf(ID_SIDE_BY_SIDE, ID_STACKED, ID_BACK_TO_BACK, CUSTOM, FULL)
            scans == 1 -> listOf(FULL, MARGINS, CUSTOM)
            else -> listOf(FULL, MARGINS, TWO_PER_PAGE, CUSTOM)
        }

        /**
         * What an ID starts with: upright cards go side by side, others one above the other, unless the [last] ID was made
         * for another use. Of one placed by hand, [placement] is only used for cards of the same shapes.
         */
        fun usualForId(last: PageLayout, scans: List<Pair<Int, Int>>, card: CardSize = CardSize.CARD, placement: Placement? = null): PageLayout = when {
            last == FULL -> FULL
            last == CUSTOM && placement != null && placement.isFor(scans, card) -> CUSTOM
            scans.size == 1 -> ID_ALONE
            last == ID_BACK_TO_BACK -> last
            scans.isNotEmpty() && scans.take(2).all { (w, h) -> h > w } -> ID_SIDE_BY_SIDE
            else -> ID_STACKED
        }

        /** What placing by hand starts from, when [now] is chosen: something with room around it to grab. */
        fun startForHand(now: PageLayout, isId: Boolean, scans: List<Pair<Int, Int>>): PageLayout = when {
            isId -> if (now.isForId) now else usualForId(ID_STACKED, scans)
            now == TWO_PER_PAGE -> now
            else -> MARGINS
        }

        fun ofId(name: String?): PageLayout = entries.firstOrNull { it.name == name } ?: ID_STACKED
    }
}

/** How large an ID really is, lying on its side and in millimetres. Saved by name, so these names must not change. */
enum class CardSize(val label: String, val about: String, val width: Float, val height: Float) {
    CARD("ID card", "8.6 × 5.4 cm, the size of national IDs, licenses, bank and school cards.", 85.6f, 54f),
    LARGE("Large ID", "10.5 × 7.4 cm, for larger cards and passes.", 105f, 74f),
    PASSPORT("Passport page", "12.5 × 8.8 cm, one page of a passport.", 125f, 88f),
    ;

    companion object {
        fun of(name: String?): CardSize = entries.firstOrNull { it.name == name } ?: CARD
    }
}

/**
 * A scan on its page, in points from the top left, turned [turns] quarters to the right. It covers [width] x [height]
 * there. A card has [round] corners; other scans have none.
 */
data class PlacedScan(
    val scan: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val turns: Int = 0,
    val round: Float = 0f,
) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height
    val centerX: Float get() = x + width / 2
    val centerY: Float get() = y + height / 2
    val isCard: Boolean get() = round > 0f

    /** Its size before it was turned. */
    val ownWidth: Float get() = if (turns % 2 == 0) width else height
    val ownHeight: Float get() = if (turns % 2 == 0) height else width

    /** Pixels along the longer side; printers show no more detail than this. */
    val sharpEnough: Int get() = (max(width, height) / 72f * 600).toInt().coerceAtLeast(1)

    fun overlaps(other: PlacedScan): Boolean =
        x < other.right - TINY && other.x < right - TINY && y < other.bottom - TINY && other.y < bottom - TINY

    /** [factor] times as large. The point at these shares of its width and height stays where it is. */
    fun scaled(factor: Float, shareX: Float = 0.5f, shareY: Float = 0.5f): PlacedScan = copy(
        x = x + width * (1 - factor) * shareX,
        y = y + height * (1 - factor) * shareY,
        width = width * factor,
        height = height * factor,
        round = round * factor,
    )
}

/** A page of a file, and the scans on it. */
data class PaperPage(val width: Float, val height: Float, val scans: List<PlacedScan>)

/** Points in a millimetre. */
internal const val MM = 72 / 25.4f

/** Rounding must not keep out what fits exactly. */
internal const val TINY = 0.01f

/** Where scans go on paper. The files are made by these rules, and so are the previews of them. */
object PageLayouts {

    /** The corners of cards are this round, in points: 3.18 mm. */
    internal const val ROUND = 9f
    /** Between the front and the back of an ID: room for scissors, and for a signature beside the card. */
    internal const val GAP = 20 * MM
    private const val GAP_BESIDE = 25 * MM
    /** Printers leave this much white at least. */
    internal const val EDGE = 6 * MM
    private const val MARGIN = 15 * MM
    private const val BETWEEN = 8 * MM

    /** A scan is a little off the card's shape when it was photographed at an angle: up to this it is made to fit. */
    private const val NEARLY = 1.14f

    /** For scans of so many pixels, in order. Of an ID, every two are the front and the back. */
    fun of(scans: List<Pair<Int, Int>>, layout: PageLayout, paper: PaperSize, card: CardSize = CardSize.CARD, custom: Placement? = null): List<PaperPage> = when (layout) {
        PageLayout.FULL -> scans.mapIndexed { i, (w, h) ->
            val place = paper.place(w, h)
            PaperPage(place.pageWidth, place.pageHeight, listOf(PlacedScan(i, place.x, place.pageHeight - place.y - place.height, place.width, place.height)))
        }
        PageLayout.MARGINS -> scans.mapIndexed { i, (w, h) -> withMargins(i, w, h, paper) }
        PageLayout.TWO_PER_PAGE -> twoPerPage(scans, paper)
        PageLayout.CUSTOM -> custom?.takeIf { it.isFor(scans) }?.on(paper)?.pages ?: of(scans, PageLayout.FULL, paper)
        else -> cards(scans, card, layout, paper)
    }

    private fun withMargins(scan: Int, w: Int, h: Int, paper: PaperSize): PaperPage {
        val (wide, high) = if (w > h) paper.long to paper.short else paper.short to paper.long
        // Narrower on a small paper, or nothing would be left between them.
        val margin = min(MARGIN, paper.short / 8)
        val scale = min((wide - 2 * margin) / w, (high - 2 * margin) / h)
        val (width, height) = w * scale to h * scale
        val (pageW, pageH) = if (paper == PaperSize.FIT) width + 2 * margin to height + 2 * margin else wide to high
        return PaperPage(pageW, pageH, listOf(PlacedScan(scan, (pageW - width) / 2, (pageH - height) / 2, width, height)))
    }

    /** Whichever way the paper and the scans have to go for the scans to be largest, the same on every page. */
    private fun twoPerPage(scans: List<Pair<Int, Int>>, paper: PaperSize): List<PaperPage> {
        val edge = min(EDGE, paper.short / 12)
        val between = min(BETWEEN, paper.short / 10)
        class Way(val width: Float, val height: Float, val beside: Boolean) {
            val cellW = if (beside) (width - 2 * edge - between) / 2 else width - 2 * edge
            val cellH = if (beside) height - 2 * edge else (height - 2 * edge - between) / 2
            fun scale(scan: Pair<Int, Int>) = min(cellW / scan.first, cellH / scan.second)
        }
        val ways = listOf(true, false).flatMap { listOf(Way(paper.long, paper.short, it), Way(paper.short, paper.long, it)) }
        val way = ways.maxByOrNull { way -> scans.sumOf { (way.scale(it) * it.first).toDouble() * (way.scale(it) * it.second) } } ?: return emptyList()
        return scans.indices.chunked(2).map { pair ->
            val page = PaperPage(way.width, way.height, pair.mapIndexed { cell, i ->
                val (w, h) = scans[i].let { it.first * way.scale(it) to it.second * way.scale(it) }
                val left = edge + if (way.beside) cell * (way.cellW + between) else 0f
                val top = edge + if (way.beside) 0f else cell * (way.cellH + between)
                PlacedScan(i, left + (way.cellW - w) / 2, top + (way.cellH - h) / 2, w, h)
            })
            if (paper == PaperSize.FIT) cropped(page) else page
        }
    }

    private fun cards(scans: List<Pair<Int, Int>>, card: CardSize, layout: PageLayout, paper: PaperSize): List<PaperPage> {
        val all = scans.mapIndexed { i, (w, h) ->
            val (long, short) = card.width * MM to card.height * MM
            if (h > w) PlacedScan(i, 0f, 0f, short, long, round = ROUND) else PlacedScan(i, 0f, 0f, long, short, round = ROUND)
        }
        return all.chunked(2).flatMap { pair ->
            val together = when (layout) {
                PageLayout.ID_SIDE_BY_SIDE -> together(pair, 2, paper) ?: together(pair, 1, paper)
                PageLayout.ID_STACKED -> together(pair, 1, paper) ?: together(pair, 2, paper)
                else -> null
            }
            if (together != null) listOf(together) else pair.map { alone(it, pair.first(), paper) }
        }
    }

    /** The middle of the paper stays in place whichever way it is turned over, so there the two sides meet. */
    private fun alone(scan: PlacedScan, front: PlacedScan, paper: PaperSize): PaperPage {
        val turned = (scan.height > scan.width) != (front.height > front.width)
        val shown = if (turned) scan.copy(width = scan.height, height = scan.width, turns = 1) else scan
        val (w, h) = when {
            paper == PaperSize.FIT -> shown.width to shown.height
            // On a small paper of one's own, there may only be room if it lies on its side, too.
            shown.width > shown.height && shown.width > paper.short -> paper.long to paper.short
            else -> paper.short to paper.long
        }
        val page = PaperPage(w, h, listOf(shown.copy(x = (w - shown.width) / 2, y = (h - shown.height) / 2)))
        // And if there is none at all, the card is made smaller.
        return page.copy(scans = page.scans.map(page::keep))
    }

    /** Null if they don't fit on one page like this. */
    private fun together(scans: List<PlacedScan>, columns: Int, paper: PaperSize): PaperPage? {
        val usual = if (columns > 1) GAP_BESIDE else GAP
        if (paper == PaperSize.FIT) return inRows(scans, columns, usual / 2, 2000f, 2000f)?.let { cropped(PaperPage(2000f, 2000f, it)) }
        for ((w, h) in listOf(paper.short to paper.long, paper.long to paper.short)) for (gap in listOf(usual, usual / 2)) {
            inRows(scans, columns, gap, w, h)?.let { return PaperPage(w, h, it) }
        }
        return null
    }

    /** In rows of so many, all together in the middle of a page. Null if they need more room than it has. */
    internal fun inRows(scans: List<PlacedScan>, columns: Int, gap: Float, width: Float, height: Float): List<PlacedScan>? {
        class Row(val inIt: List<PlacedScan>) {
            val wide = inIt.map { it.width }.sum() + gap * (inIt.size - 1)
            val high = inIt.maxOf { it.height }
        }
        val rows = scans.chunked(columns).map(::Row)
        val high = rows.map { it.high }.sum() + gap * (rows.size - 1)
        if (rows.maxOf { it.wide } > width - 2 * EDGE + TINY || high > height - 2 * EDGE + TINY) return null
        var top = (height - high) / 2
        return rows.flatMap { row ->
            var left = (width - row.wide) / 2
            row.inIt.map { scan ->
                scan.copy(x = left, y = top + (row.high - scan.height) / 2).also { left += scan.width + gap }
            }.also { top += row.high + gap }
        }
    }

    /** Only as much of a page as there is something on. */
    private fun cropped(page: PaperPage): PaperPage {
        val left = page.scans.minOf { it.x }
        val top = page.scans.minOf { it.y }
        return PaperPage(page.scans.maxOf { it.right } - left, page.scans.maxOf { it.bottom } - top, page.scans.map { it.copy(x = it.x - left, y = it.y - top) })
    }

    /** The size a picture of [w] x [h] pixels has in a place of [width] x [height]: all of it, unless it has another shape. */
    fun shownIn(w: Int, h: Int, width: Float, height: Float): Pair<Float, Float> {
        val off = (w / h.toFloat()) / (width / height)
        if (off in 1 / NEARLY..NEARLY) return width to height
        val scale = min(width / w, height / h)
        return w * scale to h * scale
    }
}
