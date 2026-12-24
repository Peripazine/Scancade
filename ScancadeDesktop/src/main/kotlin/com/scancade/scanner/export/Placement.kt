package com.scancade.scanner.export

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/** Scans placed by hand, each of them once. Every change makes a new one, in which nothing reaches over the edge of its page. */
data class Placement(val paper: PaperSize, val pages: List<PaperPage>) {

    fun pageOf(scan: Int): Int = pages.indexOfFirst { page -> page.scans.any { it.scan == scan } }

    fun find(scan: Int): PlacedScan? = pages.firstNotNullOfOrNull { page -> page.scans.firstOrNull { it.scan == scan } }

    /** Whether it was made for scans of these shapes. If [card] is given, its IDs must have the shape of that one, too. */
    fun isFor(scans: List<Pair<Int, Int>>, card: CardSize? = null): Boolean {
        val placed = pages.flatMap { it.scans }.sortedBy { it.scan }
        return placed.map { it.scan } == scans.indices.toList() && placed.zip(scans).all { (at, size) ->
            val (w, h) = size
            if (!at.isCard) card == null && near(at.ownWidth / at.ownHeight, w / h.toFloat())
            else (at.ownHeight > at.ownWidth) == (h > w) && (card == null || near(max(at.width, at.height) / min(at.width, at.height), card.width / card.height))
        }
    }

    private fun near(a: Float, b: Float) = a / b in 0.97f..1.03f

    /** The same on another paper, as far from the middle as before. The pages lie as they did, unless it is said whether they are [wide]. */
    fun on(other: PaperSize, wide: Boolean? = null): Placement {
        val new = forHand(other)
        if (new == paper && wide == null) return this
        return Placement(new, pages.map { page -> if (wide ?: (page.width > page.height)) page.resized(new.long, new.short) else page.resized(new.short, new.long) })
    }

    private fun changePage(page: Int, by: (PaperPage) -> PaperPage) = copy(pages = pages.mapIndexed { i, it -> if (i == page) by(it) else it })

    private fun changeScan(scan: Int, by: (PlacedScan) -> PlacedScan): Placement =
        changePage(pageOf(scan)) { page -> page.copy(scans = page.scans.map { if (it.scan == scan) page.keep(by(it)) else it }) }

    /** Puts a scan somewhere else on the page it is on. */
    fun with(scan: PlacedScan): Placement = changeScan(scan.scan) { scan }

    fun turned(scan: Int): Placement = changeScan(scan) {
        it.copy(x = it.centerX - it.height / 2, y = it.centerY - it.width / 2, width = it.height, height = it.width, turns = (it.turns + 1) % 4)
    }

    /** Everything on a page together in its middle, as far from each other as before. */
    fun centered(page: Int): Placement = changePage(page) { it.centered() }

    fun turnedPaper(page: Int): Placement = changePage(page) { it.resized(it.height, it.width) }

    /** All scans as large as this one: their longer sides are the same. */
    fun allAsLargeAs(scan: Int): Placement {
        val like = find(scan) ?: return this
        return resizeAll { max(like.width, like.height) / max(it.width, it.height) }
    }

    /** All IDs in the size and the shape they really have. */
    fun inRealSize(card: CardSize): Placement = copy(pages = pages.map { page -> page.copy(scans = page.scans.map { if (it.isCard) page.keep(it.inRealSize(card)) else it }) })

    private fun resizeAll(factor: (PlacedScan) -> Float) = copy(pages = pages.map { page -> page.copy(scans = page.scans.map { page.keep(it.scaled(factor(it))) }) })

    /** Moves a scan to another page, or to a new one after the last. If it would cover something there, that page is tidied up. */
    fun moved(scan: Int, to: Int): Placement {
        val from = pageOf(scan)
        val moving = find(scan) ?: return this
        if (to == from || to !in 0..pages.size) return this
        val made = pages.toMutableList()
        made[from] = made[from].copy(scans = made[from].scans.filter { it.scan != scan })
        if (to == pages.size) made += pages[from].copy(scans = emptyList())
        val target = made[to]
        val placed = target.keep(moving)
        val both = target.copy(scans = (target.scans + placed).sortedBy { it.scan })
        made[to] = if (target.scans.any { it.overlaps(placed) }) both.tidied() else both
        return copy(pages = made.filter { it.scans.isNotEmpty() })
    }

    /** For the settings; [parse] reads it. */
    fun asText(): String = paper.name + pages.joinToString("") { page ->
        "|${page.width > page.height}" + page.scans.joinToString("") { ";${it.scan},${it.x},${it.y},${it.width},${it.height},${it.turns},${it.round}" }
    }

    companion object {
        /** By hand there is always a sheet of paper to place something on. */
        fun forHand(paper: PaperSize): PaperSize = if (paper == PaperSize.FIT) PaperSize.A4 else paper

        /** To start from: the scans as this layout places them. */
        fun of(scans: List<Pair<Int, Int>>, layout: PageLayout, paper: PaperSize, card: CardSize): Placement =
            forHand(paper).let { Placement(it, PageLayouts.of(scans, layout, it, card)) }

        /** What was [placed] by hand, if that was for scans like these; otherwise to start from, as [now] places them. */
        fun forScans(placed: Placement?, scans: List<Pair<Int, Int>>, now: PageLayout, isId: Boolean, paper: PaperSize, card: CardSize): Placement =
            (placed?.takeIf { it.isFor(scans, card.takeIf { isId }) } ?: of(scans, PageLayout.startForHand(now, isId, scans), paper, card)).on(paper)

        /** Null if it isn't one, or was damaged. */
        fun parse(text: String?): Placement? = runCatching {
            val parts = text!!.split('|')
            val paper = PaperSize.parse(parts[0])!!
            require(paper == forHand(paper) && parts.size > 1)
            val pages = parts.drop(1).map { part ->
                val fields = part.split(';')
                val (w, h) = if (fields[0].toBooleanStrict()) paper.long to paper.short else paper.short to paper.long
                val scans = fields.drop(1).map { field ->
                    val v = field.split(',')
                    val numbers = v.subList(1, 5).map { it.toFloat() } + v[6].toFloat()
                    require(v.size == 7 && numbers.all { it.isFinite() } && numbers[2] >= 1 && numbers[3] >= 1 && numbers[4] >= 0)
                    PlacedScan(v[0].toInt(), numbers[0], numbers[1], numbers[2], numbers[3], v[5].toInt().also { require(it in 0..3) }, numbers[4])
                }
                require(scans.isNotEmpty())
                PaperPage(w, h, scans).let { page -> page.copy(scans = scans.map(page::keep)) }
            }
            require(pages.flatMap { it.scans }.map { it.scan }.let { it.distinct().size == it.size })
            Placement(paper, pages)
        }.getOrNull()
    }
}

/** The smallest anyone can still grab, along the longer side. */
private const val SMALLEST = 15 * MM

private fun PlacedScan.inRealSize(card: CardSize): PlacedScan {
    val (long, short) = card.width * MM to card.height * MM
    val (w, h) = if (width > height) long to short else short to long
    return copy(x = centerX - w / 2, y = centerY - h / 2, width = w, height = h, round = PageLayouts.ROUND)
}

fun PlacedScan.hasRealSize(card: CardSize): Boolean = isCard && abs(max(width, height) - card.width * MM) < MM / 2

/** This scan, inside the page: smaller if it has to be, and moved back from over the edge. */
fun PaperPage.keep(scan: PlacedScan): PlacedScan {
    val longer = max(scan.width, scan.height)
    val fit = min(width / scan.width, height / scan.height)
    val factor = min(fit, max(1f, SMALLEST / longer))
    // Already right but for rounding: then it isn't changed at all.
    val sized = if (abs(factor - 1) < 0.00001f) scan else scan.scaled(factor)
    return sized.copy(x = sized.x.coerceIn(0f, max(0f, width - sized.width)), y = sized.y.coerceIn(0f, max(0f, height - sized.height)))
}

private fun PaperPage.resized(w: Float, h: Float): PaperPage {
    val new = copy(width = w, height = h)
    return new.copy(scans = scans.map { new.keep(it.copy(x = it.x + (w - width) / 2, y = it.y + (h - height) / 2)) })
}

private fun PaperPage.centered(): PaperPage {
    val dx = width / 2 - (scans.minOf { it.x } + scans.maxOf { it.right }) / 2
    val dy = height / 2 - (scans.minOf { it.y } + scans.maxOf { it.bottom }) / 2
    return copy(scans = scans.map { keep(it.copy(x = it.x + dx, y = it.y + dy)) })
}

/** In even rows in the middle of the page, the largest ones only as much smaller as they must be. */
internal fun PaperPage.tidied(): PaperPage {
    fun shape(w: Float, h: Float) = max(w / h, h / w)
    var sized = scans
    var longest = scans.maxOf { max(it.width, it.height) }
    while (longest >= SMALLEST) {
        for (gap in listOf(PageLayouts.GAP, PageLayouts.GAP / 2, PageLayouts.GAP / 4)) {
            val ways = (1..sized.size).mapNotNull { PageLayouts.inRows(sized, it, gap, width, height) }
            // Together they look best in the shape of the paper.
            ways.minByOrNull { way ->
                val wide = way.maxOf { it.right } - way.minOf { it.x }
                val high = way.maxOf { it.bottom } - way.minOf { it.y }
                shape(wide / width, high / height)
            }?.let { return copy(scans = it) }
        }
        longest *= 0.93f
        sized = scans.map { it.scaled(min(1f, longest / max(it.width, it.height))) }
    }
    return copy(scans = scans.map(::keep))
}

/** Whether two scans on a page cover each other. */
fun PaperPage.hasOverlap(): Boolean = scans.indices.any { i -> (i + 1 until scans.size).any { scans[i].overlaps(scans[it]) } }

/** A scan moved a little to line up with something, and the lines it is on now. */
class Snapped(val scan: PlacedScan, val across: Float?, val down: Float?)

/**
 * Pulls a scan that is being moved into line, if that takes it no farther than [within]: with the middle and the edges
 * of the page, and with the other scans on it.
 */
fun PaperPage.snapped(moving: PlacedScan, within: Float): Snapped {
    val others = scans.filter { it.scan != moving.scan }
    /** How far to go, and the line that is reached. */
    fun nearest(start: Float, size: Float, page: Float, along: List<Pair<Float, Float>>): Pair<Float, Float>? {
        val lines = listOf(start + size / 2 to page / 2, start to PageLayouts.EDGE, start + size to page - PageLayouts.EDGE) +
            along.flatMap { (from, to) -> listOf(start to from, start + size / 2 to (from + to) / 2, start + size to to) }
        return lines.map { (at, line) -> line - at to line }.filter { abs(it.first) <= within }.minByOrNull { abs(it.first) }
    }
    val x = nearest(moving.x, moving.width, width, others.map { it.x to it.right })
    val y = nearest(moving.y, moving.height, height, others.map { it.y to it.bottom })
    val there = keep(moving.copy(x = moving.x + (x?.first ?: 0f), y = moving.y + (y?.first ?: 0f)))
    return Snapped(there, across = y?.second, down = x?.second)
}

/**
 * A scan pulled to this point by the corner at its right or left, and at its bottom or top. The corner across from it
 * stays, and so does its shape. It takes one of these [sizes], given along the longer side, if that is [within] reach.
 */
fun PaperPage.pulled(scan: PlacedScan, right: Boolean, bottom: Boolean, x: Float, y: Float, sizes: List<Float>, within: Float): PlacedScan {
    val (fixedX, fixedY) = (if (right) scan.x else scan.right) to (if (bottom) scan.y else scan.bottom)
    val (w, h) = (if (right) scan.width else -scan.width) to (if (bottom) scan.height else -scan.height)
    val longer = max(scan.width, scan.height)
    val wanted = ((x - fixedX) * w + (y - fixedY) * h) / (w * w + h * h)
    val near = sizes.map { it / longer }.filter { abs(it - wanted) * longer <= within }.minByOrNull { abs(it - wanted) }
    val most = min((if (right) width - fixedX else fixedX) / scan.width, (if (bottom) height - fixedY else fixedY) / scan.height)
    val factor = max(near ?: wanted, SMALLEST / longer).coerceAtMost(max(most, SMALLEST / longer))
    return keep(scan.scaled(factor, if (right) 0f else 1f, if (bottom) 0f else 1f))
}
