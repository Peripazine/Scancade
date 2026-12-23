package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where the background shows around a page that isn't a perfect rectangle: curled, torn, folded, with
 * round corners, or cut with the corners a little off. Kept as how far the background reaches in from
 * each side, so the page stays as it was photographed and the clean-up can be switched off again.
 * Plain Kotlin, so it can be unit-tested. The background is called the table here, for short.
 */
class PageEdges private constructor(private val sides: List<FloatArray>) {

    /** The same page turned a quarter to the right. */
    fun turned(): PageEdges =
        PageEdges(listOf(sides[LEFT].reversedArray(), sides[TOP], sides[RIGHT].reversedArray(), sides[BOTTOM]))

    /** How far the table reaches in from [side], in pixels, for each of the [along] pixels of that side. */
    internal fun depths(side: Int, along: Int, across: Int): FloatArray = FloatArray(along) { i ->
        val at = ((i + 0.5f) / along * SAMPLES - 0.5f).coerceIn(0f, SAMPLES - 1f)
        val k = at.toInt().coerceAtMost(SAMPLES - 2)
        (sides[side][k] * (1 - (at - k)) + sides[side][k + 1] * (at - k)) * across
    }

    /** For the database. */
    fun asText(): String = sides.joinToString(";") { side ->
        val numbers = side.map { (it * SCALE).roundToInt() }
        buildList {
            var i = 0
            while (i < numbers.size) {
                var end = i
                while (end < numbers.size && numbers[end] == numbers[i]) end++
                add(if (end - i > 1) "${numbers[i]}*${end - i}" else "${numbers[i]}")
                i = end
            }
        }.joinToString(",")
    }

    companion object {
        internal const val TOP = 0
        internal const val RIGHT = 1
        internal const val BOTTOM = 2
        internal const val LEFT = 3

        internal const val SAMPLES = 240
        private const val SCALE = 10_000

        /** Null when there is nothing to cover. */
        internal fun of(sides: List<FloatArray>): PageEdges? =
            if (sides.all { side -> side.all { it <= 0f } }) null else PageEdges(sides)

        fun parse(text: String?): PageEdges? {
            if (text.isNullOrEmpty()) return null
            val sides = text.split(';').map { side ->
                side.split(',').flatMap { part ->
                    val value = part.substringBefore('*').toIntOrNull() ?: return null
                    val times = if ('*' in part) part.substringAfter('*').toIntOrNull() ?: return null else 1
                    if (times !in 1..SAMPLES) return null
                    List(times) { value.coerceIn(0, SCALE) / SCALE.toFloat() }
                }.toFloatArray()
            }
            return if (sides.size == 4 && sides.all { it.size == SAMPLES }) of(sides) else null
        }
    }
}

/** How much longer than wide bank cards and IDs are. */
internal const val CARD_SHAPE = 85.6f / 54f

/** A small picture of a page, with [margin] pixels of the photo around it on every side. See-through pixels lie outside the photo. */
internal class PageView(val pixels: IntArray, val w: Int, val h: Int, val margin: Int)

/**
 * Tells table from page. Starting from the photo around the page, it follows the table's own colour
 * inwards for as long as that isn't the colour of the paper. A coloured band printed along the edge
 * is therefore left alone: it is not paper, but not the table either.
 *
 * Without any photo around the page (it was cut out earlier) only what lies along its very edge can
 * be judged, so there the shape has to look like table too.
 */
internal object EdgeFinder {

    fun find(view: PageView): PageEdges? {
        val w = view.w - 2 * view.margin
        val h = view.h - 2 * view.margin
        if (w < 40 || h < 40) return null
        roundCorners(view, w, h)?.let { return it }
        val ratio = comparedToPaper(view, w, h) ?: return null
        // With the photo around it to go by, a grey table can be told from paper too. But paper in the
        // shadow of a hand can be just as grey, and unlike the table it reaches far into the page.
        if (view.margin > 0) {
            val grey = cover(view, ratio, GREY, w, h)
            if (grey == null || grey.all { side -> side.max() < DEEPEST_GREY }) return grey?.let(PageEdges::of)
        }
        return cover(view, ratio, DARK, w, h)?.let(PageEdges::of)
    }

    /**
     * Bank cards and IDs all have one shape, with corners rounded by 3.18 mm on a width of 85.6 mm. They
     * don't curl or tear, so nothing but those corners needs to be covered. Null if it isn't such a card.
     */
    private fun roundCorners(view: PageView, w: Int, h: Int): PageEdges? {
        val long = max(w, h)
        if (abs(long / min(w, h).toFloat() - CARD_SHAPE) > 0.07f) return null
        val radius = long * CARD_CORNER
        /** Average colour of a small square. Null outside the photo. */
        fun colourAt(x: Float, y: Float): IntArray? {
            val sums = IntArray(3)
            for (dy in -1..1) for (dx in -1..1) {
                val (px, py) = x.roundToInt() + dx + view.margin to y.roundToInt() + dy + view.margin
                if (px !in 0 until view.w || py !in 0 until view.h) return null
                val c = view.pixels[py * view.w + px]
                if (c ushr 24 != 0xFF) return null
                for (k in 0..2) sums[k] += (c shr (16 - 8 * k)) and 0xFF
            }
            return IntArray(3) { sums[it] / 9 }
        }
        fun apart(a: IntArray, b: IntArray) = (0..2).maxOf { abs(a[it] - b[it]) }
        /** A place near a corner, so far from it along the top or bottom, and along the left or right. */
        fun nearCorner(corner: Int, along: Float, down: Float) =
            colourAt(if (corner % 2 == 0) along else w - 1 - along, if (corner < 2) down else h - 1 - down)

        val tips = List(4) { nearCorner(it, 1f, 1f) }
        /** The colours of the card beside each corner that is round. */
        val round = (0..3).mapNotNull { corner ->
            val tip = tips[corner] ?: return@mapNotNull null
            val card = nearCorner(corner, radius * 0.8f, radius * 0.8f) ?: return@mapNotNull null
            val beside = listOf(nearCorner(corner, radius * 1.5f, long * 0.012f), nearCorner(corner, long * 0.012f, radius * 1.5f))
            card.takeIf { apart(tip, card) > 14 && beside.all { it != null && apart(it, card) < apart(it, tip) } }
        }
        if (round.size < if (view.margin > 0) 2 else 3) return null

        // The sides of a card are straight. If the table shows inside of them, it is torn or curled paper.
        var showing = 0
        for (side in 0..3) for (n in 1..PLACES) {
            val k = 0.1f + 0.8f * (n - 0.5f) / PLACES
            fun inside(depth: Float) = when (side) {
                PageEdges.TOP -> colourAt(k * w, depth)
                PageEdges.RIGHT -> colourAt(w - 1 - depth, k * h)
                PageEdges.BOTTOM -> colourAt(k * w, h - 1 - depth)
                else -> colourAt(depth, k * h)
            }
            val table = (if (view.margin > 0) inside(-long * 0.03f) else tips[cornerNear(side, k)]) ?: continue
            val edge = inside(long * 0.012f) ?: continue
            val further = inside(long * 0.07f) ?: continue
            // A picture printed near the edge of a card also makes the colour change further in.
            if (round.any { apart(edge, it) <= apart(edge, table) }) continue
            if (apart(edge, table) < apart(edge, further) && apart(further, table) > 20) showing++
        }
        if (showing > 4 * PLACES * 0.12f) return null
        return PageEdges.of(
            List(4) { side ->
                val (along, across) = if (side % 2 == 0) w to h else h to w
                FloatArray(PageEdges.SAMPLES) { s ->
                    val at = (s + 0.5f) / PageEdges.SAMPLES * along
                    val fromEnd = radius - min(at, along - at)
                    if (fromEnd <= 0) 0f else (radius - sqrt(radius * radius - fromEnd * fromEnd) + long * SAFETY) / across
                }
            },
        )
    }

    /** The corner (top left, top right, bottom left, bottom right) nearest to a place [k] along a side. */
    private fun cornerNear(side: Int, k: Float): Int = when (side) {
        PageEdges.TOP -> if (k < 0.5f) 0 else 1
        PageEdges.RIGHT -> if (k < 0.5f) 1 else 3
        PageEdges.BOTTOM -> if (k < 0.5f) 2 else 3
        else -> if (k < 0.5f) 0 else 2
    }

    /** What to cover on each side, if everything darker than [notPaperBelow] may be table even without a colour. */
    private fun cover(view: PageView, ratio: FloatArray, notPaperBelow: Float, w: Int, h: Int): List<FloatArray>? {
        val table = followTable(view, ratio, notPaperBelow)
        fillIslands(table, view)
        removePrintedBands(table, view, ratio, w, h)
        val covered = (0 until h).sumOf { y -> (0 until w).count { x -> table[(y + view.margin) * view.w + x + view.margin] } }
        return if (covered == 0 || covered > w * h * MOST_COVERED) null else sides(table, view, w, h)
    }

    /** Red, green and blue of every pixel, where 1 is the paper around that spot. Null if the page isn't paper. */
    private fun comparedToPaper(view: PageView, w: Int, h: Int): FloatArray? {
        val paper = PaperColour.measure(w, h, connectedOnly = true) { y, row ->
            view.pixels.copyInto(row, 0, (y + view.margin) * view.w + view.margin, (y + view.margin) * view.w + view.margin + w)
        } ?: return null
        val out = FloatArray(view.pixels.size * 3)
        for (y in 0 until view.h) {
            paper.loadRow((y - view.margin).coerceIn(0, h - 1))
            for (x in 0 until view.w) {
                val i = y * view.w + x
                val c = view.pixels[i]
                val px = (x - view.margin).coerceIn(0, w - 1)
                out[i * 3] = ((c shr 16) and 0xFF) / paper.red(px).coerceAtLeast(8f)
                out[i * 3 + 1] = ((c shr 8) and 0xFF) / paper.green(px).coerceAtLeast(8f)
                out[i * 3 + 2] = (c and 0xFF) / paper.blue(px).coerceAtLeast(8f)
            }
        }
        return out
    }

    private fun followTable(view: PageView, ratio: FloatArray, notPaperBelow: Float): BooleanArray {
        val (w, h) = view.w to view.h
        val count = w * h
        val table = BooleanArray(count)
        // The table's colour as followed so far: red and blue compared to the average, and the average itself.
        val red = FloatArray(count)
        val blue = FloatArray(count)
        val level = FloatArray(count)
        val darkRun = IntArray(count)
        val queue = IntArray(count)
        var tail = 0
        fun average(i: Int) = ((ratio[i * 3] + ratio[i * 3 + 1] + ratio[i * 3 + 2]) / 3).coerceAtLeast(0.01f)
        fun inPhoto(i: Int) = view.pixels[i] ushr 24 == 0xFF
        fun coloured(i: Int, m: Float) =
            m > 0.10f && (0..2).maxOf { abs(ratio[i * 3 + it] / m - 1) } > COLOURED

        val rim = if (view.margin > 0) (view.margin * 0.55f).roundToInt().coerceAtLeast(1) else 1
        for (y in 0 until h) for (x in 0 until w) {
            if (x in rim until w - rim && y in rim until h - rim) continue
            val i = y * w + x
            if (!inPhoto(i)) continue
            val m = average(i)
            if (!coloured(i, m) && m >= notPaperBelow) continue
            table[i] = true
            red[i] = ratio[i * 3] / m
            blue[i] = ratio[i * 3 + 2] / m
            level[i] = m
            queue[tail++] = i
        }

        val longestDark = (max(w, h) * 0.012f).roundToInt().coerceAtLeast(2)
        var head = 0
        while (head < tail) {
            val from = queue[head++]
            fun visit(i: Int) {
                if (table[i] || !inPhoto(i)) return
                val m = average(i)
                val r = ratio[i * 3] / m
                val b = ratio[i * 3 + 2] / m
                val hasColour = coloured(i, m)
                val notPaper = hasColour || m < notPaperBelow
                // Grey on grey, only the brightness can tell a table from paper in a shadow.
                val sameLevel = m / level[from] in (if (hasColour) 0.5f..2f else 0.7f..1.45f)
                val sameColour = abs(r - red[from]) < SAME_COLOUR && abs(b - blue[from]) < SAME_COLOUR && sameLevel
                if (notPaper && sameColour) {
                    red[i] = red[from] * 0.9f + r * 0.1f
                    blue[i] = blue[from] * 0.9f + b * 0.1f
                    level[i] = level[from] * 0.9f + m * 0.1f
                } else if (fading(r, b, red[from], blue[from]) && m < 0.95f) {
                    // Right beside the paper the table is paler: it catches light from the paper.
                    red[i] = red[from]
                    blue[i] = blue[from]
                    level[i] = level[from]
                } else if (darkRun[from] < longestDark && isShadow(m, r - red[from], b - blue[from])) {
                    // The thin shadow a page casts on the table, right along its edge.
                    red[i] = red[from]
                    blue[i] = blue[from]
                    level[i] = level[from]
                    darkRun[i] = darkRun[from] + 1
                } else {
                    return
                }
                table[i] = true
                queue[tail++] = i
            }
            val x = from % w
            if (x > 0) visit(from - 1)
            if (x < w - 1) visit(from + 1)
            if (from >= w) visit(from - w)
            if (from < count - w) visit(from + w)
        }
        return table
    }

    /** Whether a colour lies at least half-way from the paper's to the table's. */
    private fun fading(r: Float, b: Float, tableR: Float, tableB: Float): Boolean {
        val strength = (tableR - 1) * (tableR - 1) + (tableB - 1) * (tableB - 1)
        return strength > COLOURED * COLOURED && (r - 1) * (tableR - 1) + (b - 1) * (tableB - 1) > strength * 0.45f
    }

    private fun isShadow(level: Float, redChange: Float, blueChange: Float): Boolean =
        level < BLACK || (level < SHADOW && abs(redChange) < SHADOW_COLOUR && abs(blueChange) < SHADOW_COLOUR)
    /** A knot or a glint in the wood doesn't look like the rest of the table, but lies in the middle of it. */
    private fun fillIslands(table: BooleanArray, view: PageView) {
        val seen = table.copyOf()
        val queue = IntArray(table.size)
        for (start in table.indices) {
            if (seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            while (head < tail) {
                val i = queue[head++]
                val x = i % view.w
                fun visit(n: Int) {
                    if (!seen[n]) {
                        seen[n] = true
                        queue[tail++] = n
                    }
                }
                if (x > 0) visit(i - 1)
                if (x < view.w - 1) visit(i + 1)
                if (i >= view.w) visit(i - view.w)
                if (i < table.size - view.w) visit(i + view.w)
            }
            if (tail < table.size * 0.01f) for (k in 0 until tail) table[queue[k]] = true
        }
    }

    /**
     * A band of even width along a whole side is taken for a printed heading: table that shows past the
     * edge of a page is never that regular. Only a page that was cut out too wide has table like that,
     * and then, where the photo around it is known, there is no edge between the two.
     */
    private fun removePrintedBands(table: BooleanArray, view: PageView, ratio: FloatArray, w: Int, h: Int) {
        fun check(along: Int, across: Int, inside: (Int, Int) -> Int) {
            fun at(a: Int, d: Int) = inside(a, d).let { (it / w + view.margin) * view.w + it % w + view.margin }
            val depth = IntArray(along) { a -> (0 until across).firstOrNull { d -> !table[at(a, d)] } ?: across }
            val sorted = depth.sortedArray()
            fun share(k: Float) = sorted[(k * (along - 1)).toInt()]
            if (share(0.03f) == 0 || share(0.95f) - share(0.05f) > max(2f, across * 0.006f)) return
            if (view.margin > 0 && !hasEdge(view, ratio, at(0, 0), at(1, 0) - at(0, 0), at(0, 1) - at(0, 0), along)) return
            for (a in 0 until along) for (d in 0 until depth[a]) table[at(a, d)] = false
        }
        check(w, h) { a, d -> d * w + a }
        check(h, w) { a, d -> a * w + w - 1 - d }
        check(w, h) { a, d -> (h - 1 - d) * w + a }
        check(h, w) { a, d -> a * w + d }
    }

    /** Whether the average colour along a side of the page changes right there, between the photo around it and the page. */
    private fun hasEdge(view: PageView, ratio: FloatArray, start: Int, along: Int, inwards: Int, length: Int): Boolean {
        val rows = (-EDGE_WITHIN..EDGE_WITHIN).map { d ->
            val colour = FloatArray(3)
            var n = 0
            for (a in length / 10 until length * 9 / 10) {
                val i = start + a * along + d * inwards
                if (view.pixels[i] ushr 24 != 0xFF) continue
                for (k in 0..2) colour[k] += ratio[i * 3 + k]
                n++
            }
            if (n < length / 2) return false
            FloatArray(3) { colour[it] / n }
        }
        return (2 until rows.size).any { d -> (0..2).any { k -> abs(rows[d][k] - rows[d - 2][k]) > 0.045f } }
    }

    /** How far the table reaches in from each side. Every piece of it counts for the side it is nearest to. */
    private fun sides(table: BooleanArray, view: PageView, w: Int, h: Int): List<FloatArray> {
        fun isTable(x: Int, y: Int) = table[(y + view.margin) * view.w + x + view.margin]
        // How many pixels of table there are between each pixel and the side, or 0 if there is page in between.
        val runs = List(4) { IntArray(w * h) }
        fun measure(side: Int, along: Int, across: Int, at: (Int, Int) -> Int) {
            for (a in 0 until along) {
                var gap = 0
                for (d in 0 until across) {
                    val i = at(a, d)
                    if (isTable(i % w, i / w)) {
                        runs[side][i] = d + 1
                        gap = 0
                    } else if (++gap > 2) {
                        break
                    }
                }
            }
        }
        measure(PageEdges.TOP, w, h) { a, d -> d * w + a }
        measure(PageEdges.RIGHT, h, w) { a, d -> a * w + w - 1 - d }
        measure(PageEdges.BOTTOM, w, h) { a, d -> (h - 1 - d) * w + a }
        measure(PageEdges.LEFT, h, w) { a, d -> a * w + d }
        val depth = List(4) { IntArray(if (it % 2 == 0) w else h) }
        for (i in 0 until w * h) {
            val side = (0..3).filter { runs[it][i] > 0 }.minByOrNull { runs[it][i] } ?: continue
            val along = if (side % 2 == 0) i % w else i / w
            depth[side][along] = max(depth[side][along], runs[side][i])
        }
        return depth.mapIndexed { side, pixels ->
            val across = if (side % 2 == 0) h else w
            val extra = max(w, h) * SAFETY
            val out = FloatArray(PageEdges.SAMPLES) { s ->
                val first = s * pixels.size / PageEdges.SAMPLES
                val last = ((s + 1) * pixels.size / PageEdges.SAMPLES).coerceAtLeast(first + 1)
                // One more on either side, so nothing shows between two samples.
                val deepest = (max(0, first - 1)..minOf(pixels.size - 1, last)).maxOf { pixels[it] }
                if (deepest == 0) 0f else ((deepest + extra) / across).coerceAtMost(1f)
            }
            val most = out.max()
            if (most == 0f || (view.margin == 0 && most > DEEPEST_ALONE)) return@mapIndexed FloatArray(PageEdges.SAMPLES)
            // Where table shows along part of a side, a thin line of it is likely left along the rest.
            withoutNotches(out).also { depths -> for (i in depths.indices) depths[i] = max(depths[i], extra * 0.6f / across) }
        }
    }

    /** A speck of table that looked like paper would stay behind as a narrow gap in the cover. */
    private fun withoutNotches(depth: FloatArray): FloatArray {
        fun around(values: FloatArray, i: Int) = (max(0, i - NOTCH)..minOf(values.size - 1, i + NOTCH))
        val widest = FloatArray(depth.size) { i -> around(depth, i).maxOf { depth[it] } }
        return FloatArray(depth.size) { i -> around(widest, i).minOf { widest[it] } }
    }

    /** How far from neutral counts as a colour of its own. */
    private const val COLOURED = 0.10f
    private const val SAME_COLOUR = 0.16f
    /** Darker than this compared to the paper is ink or table, not paper in a shadow. */
    private const val DARK = 0.36f
    private const val GREY = 0.78f
    private const val DEEPEST_GREY = 0.12f
    /** Without the photo around the page, anything reaching further in than this is more likely part of it. */
    private const val DEEPEST_ALONE = 0.20f
    private const val SHADOW = 0.45f
    private const val SHADOW_COLOUR = 0.3f
    private const val BLACK = 0.12f
    private const val MOST_COVERED = 0.40f
    private const val NOTCH = 3
    /** The edge of the page lies this close to where it was cut, in pixels. */
    private const val EDGE_WITHIN = 7
    /** Places looked at along each side of a card. */
    private const val PLACES = 14
    private const val CARD_CORNER = 3.18f / 85.6f
    /** Cut a hair into the page: its very edge is blurred, and mixed with the table. */
    private const val SAFETY = 0.0045f
}

/** The shape to cover on a page of [w] x [h]. */
private class Outline(val w: Int, val h: Int, edges: PageEdges) {
    val top = edges.depths(PageEdges.TOP, w, h)
    val right = edges.depths(PageEdges.RIGHT, h, w)
    val bottom = edges.depths(PageEdges.BOTTOM, w, h)
    val left = edges.depths(PageEdges.LEFT, h, w)

    /** How far inside the shape a pixel is; zero or less is page. */
    fun depthAt(x: Int, y: Int): Float =
        max(max(top[x] - y, bottom[x] - (h - 1 - y)), max(left[y] - x, right[y] - (w - 1 - x)))
}

/** Paints over the table around a page in the colour of the paper next to it, or white if it isn't paper. */
internal class TableCover private constructor(private val outline: Outline, private val paper: PaperColour?) : RowFilter {

    private val soft = (max(outline.w, outline.h) * 0.0008f).coerceAtLeast(1f)
    private val top = outline.top.max()
    private val bottom = outline.bottom.max()

    override fun another() = TableCover(outline, paper?.another())

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        val w = outline.w
        for (r in 0 until rowCount) {
            val y = firstRow + r
            if (y < top || outline.h - 1 - y < bottom) {
                cover(pixels, r * w, y, 0, w)
            } else {
                // Most rows have table only at their ends, or none.
                if (outline.left[y] > 0f) cover(pixels, r * w, y, 0, outline.left[y].toInt() + 1)
                if (outline.right[y] > 0f) cover(pixels, r * w, y, w - 1 - outline.right[y].toInt(), w)
            }
        }
    }

    private fun cover(pixels: IntArray, start: Int, y: Int, from: Int, to: Int) {
        paper?.loadRow(y)
        for (x in from.coerceAtLeast(0) until to.coerceAtMost(outline.w)) {
            val depth = outline.depthAt(x, y)
            if (depth <= 0f) continue
            val share = (depth / soft).coerceAtMost(1f)
            val c = pixels[start + x]
            fun mix(old: Int, new: Float) = old * (1 - share) + new * share
            pixels[start + x] = colour(
                mix((c shr 16) and 0xFF, paper?.red(x) ?: 255f),
                mix((c shr 8) and 0xFF, paper?.green(x) ?: 255f),
                mix(c and 0xFF, paper?.blue(x) ?: 255f),
            )
        }
    }

    companion object {
        fun measure(w: Int, h: Int, edges: PageEdges, read: RowReader): TableCover {
            val outline = Outline(w, h, edges)
            return TableCover(outline, PaperColour.measure(w, h, skip = { x, y -> outline.depthAt(x, y) > 0f }, read = read))
        }
    }
}
