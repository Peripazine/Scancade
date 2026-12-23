package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.ln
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
class PageEdges private constructor(private val sides: List<FloatArray>, private val fingers: Fingers?) {

    /** The same page turned a quarter to the right. */
    fun turned(): PageEdges =
        PageEdges(listOf(sides[LEFT].reversedArray(), sides[TOP], sides[RIGHT].reversedArray(), sides[BOTTOM]), fingers?.turned())

    /** The fingers that hold the page: they lie on it at any angle, so the sides can't describe them. */
    internal fun fingers(): Fingers? = fingers

    /** How far the table reaches in from [side], in pixels, for each of the [along] pixels of that side. */
    internal fun depths(side: Int, along: Int, across: Int): FloatArray = FloatArray(along) { i ->
        val at = ((i + 0.5f) / along * SAMPLES - 0.5f).coerceIn(0f, SAMPLES - 1f)
        val k = at.toInt().coerceAtMost(SAMPLES - 2)
        (sides[side][k] * (1 - (at - k)) + sides[side][k + 1] * (at - k)) * across
    }

    /** For the database. */
    fun asText(): String = sides.joinToString(";", postfix = fingers?.let { ";" + it.asText() }.orEmpty()) { side ->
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
        internal fun of(sides: List<FloatArray>, fingers: Fingers? = null): PageEdges? =
            if (fingers == null && sides.all { side -> side.all { it <= 0f } }) null else PageEdges(sides, fingers)

        fun parse(text: String?): PageEdges? {
            if (text.isNullOrEmpty()) return null
            val parts = text.split(';')
            val fingers = if (parts.size == 5) Fingers.parse(parts[4]) ?: return null else null
            val sides = parts.take(4).map { side ->
                side.split(',').flatMap { part ->
                    val value = part.substringBefore('*').toIntOrNull() ?: return null
                    val times = if ('*' in part) part.substringAfter('*').toIntOrNull() ?: return null else 1
                    if (times !in 1..SAMPLES) return null
                    List(times) { value.coerceIn(0, SCALE) / SCALE.toFloat() }
                }.toFloatArray()
            }
            return if (parts.size in 4..5 && sides.all { it.size == SAMPLES }) of(sides, fingers) else null
        }
    }
}

/** The parts of a page that fingers hide, on a grid of [SIZE] by [SIZE] cells over the page. */
internal class Fingers(private val cells: BooleanArray) {

    fun turned() = Fingers(BooleanArray(cells.size) { i -> cells[(SIZE - 1 - i % SIZE) * SIZE + i / SIZE] })

    /** How much of a finger there is at a place, both from 0 to 1. A half is its outline. */
    fun at(x: Float, y: Float): Float {
        val gx = (x * SIZE - 0.5f).coerceIn(0f, SIZE - 1f)
        val gy = (y * SIZE - 0.5f).coerceIn(0f, SIZE - 1f)
        val (left, top) = gx.toInt().coerceAtMost(SIZE - 2) to gy.toInt().coerceAtMost(SIZE - 2)
        fun cell(column: Int, row: Int) = if (cells[row * SIZE + column]) 1f else 0f
        val upper = cell(left, top) * (1 - (gx - left)) + cell(left + 1, top) * (gx - left)
        val lower = cell(left, top + 1) * (1 - (gx - left)) + cell(left + 1, top + 1) * (gx - left)
        return upper * (1 - (gy - top)) + lower * (gy - top)
    }

    /** Whether there is any at this height of the page. */
    fun inRow(y: Float): Boolean {
        val row = (y * SIZE).toInt()
        return (max(0, row - 1)..min(SIZE - 1, row + 1)).any { r -> (0 until SIZE).any { cells[r * SIZE + it] } }
    }

    /** Each piece of a row as row:first-last. */
    fun asText(): String = buildList {
        for (row in 0 until SIZE) {
            var x = 0
            while (x < SIZE) {
                val first = x
                while (x < SIZE && cells[row * SIZE + x]) x++
                if (x > first) add("$row:$first-${x - 1}") else x++
            }
        }
    }.joinToString(",")

    companion object {
        const val SIZE = 240

        fun parse(text: String): Fingers? {
            val cells = BooleanArray(SIZE * SIZE)
            for (piece in text.split(',')) {
                val row = piece.substringBefore(':').toIntOrNull() ?: return null
                val first = piece.substringAfter(':', "").substringBefore('-').toIntOrNull() ?: return null
                val last = piece.substringAfter('-', "").toIntOrNull() ?: return null
                if (row !in 0 until SIZE || first !in 0 until SIZE || last !in first until SIZE) return null
                cells.fill(true, row * SIZE + first, row * SIZE + last + 1)
            }
            return Fingers(cells)
        }
    }
}

/** How much longer than wide bank cards and IDs are. */
internal const val CARD_SHAPE = 85.6f / 54f

/** A small picture of a page, with [margin] pixels of the photo around it on every side. See-through pixels lie outside the photo. */
internal class PageView(val pixels: IntArray, val w: Int, val h: Int, val margin: Int) {
    /** Whether the photo ends at this pixel. */
    fun isAtRim(x: Int, y: Int): Boolean = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
        pixels[y * w + x - 1] ushr 24 != 0xFF || pixels[y * w + x + 1] ushr 24 != 0xFF ||
        pixels[(y - 1) * w + x] ushr 24 != 0xFF || pixels[(y + 1) * w + x] ushr 24 != 0xFF
}

/**
 * Tells table from page. Starting from the photo around the page, it follows the table's own colour
 * inwards for as long as that isn't the colour of the paper. A coloured band printed along the edge
 * is therefore left alone: it is not paper, but not the table either. Fingers that hold the page are
 * looked for on their own, because they reach over it.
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
        val areas = Areas.of(view)
        // With the photo around it to go by, a grey table can be told from paper too. But paper in the
        // shadow of a hand can be just as grey, and unlike the table it reaches far into the page.
        if (view.margin > 0) {
            val grey = cover(view, ratio, areas, GREY, w, h)
            if (grey != null && grey.sides.all { withoutSpikes(it, DEEPEST_GREY) }) return PageEdges.of(grey.sides, grey.fingers)
        }
        return cover(view, ratio, areas, DARK, w, h)?.let { PageEdges.of(it.sides, it.fingers) }
    }

    /**
     * Takes narrow places that reach in further than [deepest] out of the [depths] of a side: they are the
     * shadow beside a finger. False if it is more than that.
     */
    private fun withoutSpikes(depths: FloatArray, deepest: Float): Boolean {
        val deep = depths.indices.filter { depths[it] >= deepest }
        if (deep.size > depths.size * 0.08f) return false
        for (i in deep) {
            val before = (i downTo 0).firstOrNull { it !in deep }
            val after = (i until depths.size).firstOrNull { it !in deep }
            depths[i] = max(before?.let { depths[it] } ?: 0f, after?.let { depths[it] } ?: 0f)
        }
        return true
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

    private class Cover(val sides: List<FloatArray>, val fingers: Fingers?)

    /**
     * What to cover, if everything darker than [notPaperBelow] may be table even without a colour.
     * Null if that would be so much that it can't be right.
     */
    private fun cover(view: PageView, ratio: FloatArray, areas: Areas, notPaperBelow: Float, w: Int, h: Int): Cover? {
        val pieces = followTable(view, ratio, areas, notPaperBelow)
        val table = BooleanArray(pieces.of.size) { pieces.of[it] > 0 }
        val printed = printedPieces(pieces, view, ratio, w, h)
        for (i in table.indices) if (table[i] && printed[pieces.of[i]]) table[i] = false
        val fingers = FingerFinder.find(view, ratio, table, pieces.of)
        if (fingers != null) for (i in table.indices) if (fingers[i]) table[i] = false
        addThingsOnTable(table, printed, fingers, pieces, view)
        fillIslands(table, view)
        removePrintedBands(table, view, ratio, w, h)
        val covered = (0 until h).sumOf { y -> (0 until w).count { x -> table[(y + view.margin) * view.w + x + view.margin] } }
        return if (covered > w * h * MOST_COVERED) null else Cover(sides(table, fingers, view, w, h), fingers?.let { onGrid(it, view, w, h) })
    }

    private fun onGrid(mask: BooleanArray, view: PageView, w: Int, h: Int): Fingers? {
        val cells = BooleanArray(Fingers.SIZE * Fingers.SIZE) { i ->
            val x = ((i % Fingers.SIZE + 0.5f) / Fingers.SIZE * w).toInt() + view.margin
            val y = ((i / Fingers.SIZE + 0.5f) / Fingers.SIZE * h).toInt() + view.margin
            mask[y * view.w + x]
        }
        return if (cells.any { it }) Fingers(cells) else null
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

    /** What was followed from the rim: the number of the piece each pixel belongs to, from 1, or 0 for the page. */
    private class Pieces(val of: IntArray, val count: Int, val areas: Areas)

    private fun followTable(view: PageView, ratio: FloatArray, areas: Areas, notPaperBelow: Float): Pieces {
        val (w, h) = view.w to view.h
        val n = areas.count
        val size = IntArray(n)
        val atRim = IntArray(n)
        val colour = Array(n) { FloatArray(3) }
        val beside = Array(n) { HashMap<Int, Int>() }
        val rim = if (view.margin > 0) (view.margin * 0.55f).roundToInt().coerceAtLeast(1) else 1
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val a = areas.of[i]
            if (a < 0) continue
            size[a]++
            for (k in 0..2) colour[a][k] += ratio[i * 3 + k]
            // The photo itself may end closer to the page than that.
            if (x < rim || y < rim || x >= w - rim || y >= h - rim || view.isAtRim(x, y)) atRim[a]++
            fun meets(b: Int) {
                if (b == a || b < 0) return
                beside[a].merge(b, 1, Int::plus)
                beside[b].merge(a, 1, Int::plus)
            }
            if (x < w - 1) meets(areas.of[i + 1])
            if (y < h - 1) meets(areas.of[i + w])
        }
        for (a in 0 until n) for (k in 0..2) colour[a][k] /= size[a].toFloat()
        val level = FloatArray(n) { colour[it].average().toFloat().coerceAtLeast(0.01f) }
        fun coloured(a: Int) = level[a] > 0.10f && colour[a].maxOf { abs(it / level[a] - 1) } > COLOURED

        /** Whether [b] is more of the same material as [a], perhaps in another light. */
        fun sameMaterial(a: Int, b: Int): Boolean {
            val light = level[b] / level[a]
            val between = if (coloured(b)) 0.4f..2.2f else 0.35f..1.45f
            return light in between && (0..2).all { abs(colour[b][it] - colour[a][it] * light) < 0.03f + 0.08f * level[b] }
        }
        /** The blurred line between two materials can look like either of them, so it leads nowhere. */
        val small = w * h * 0.0004f

        val number = IntArray(n)
        var count = 0
        for (start in (0 until n).filter { atRim[it] > 0 }.sortedByDescending { atRim[it] }) {
            if (number[start] != 0 || (!coloured(start) && level[start] >= notPaperBelow)) continue
            number[start] = ++count
            val queue = ArrayDeque(listOf(start))
            while (queue.isNotEmpty()) {
                val from = queue.removeFirst()
                for ((next, border) in beside[from]) {
                    if (number[next] != 0 || (!coloured(next) && level[next] >= notPaperBelow)) continue
                    // Two areas that hardly touch each other have little to do with each other.
                    if (border * border * 4 < min(size[from], size[next]) || !sameMaterial(from, next) || !sameMaterial(start, next)) continue
                    number[next] = count
                    if (size[next] > small) queue += next
                }
            }
        }
        return Pieces(IntArray(w * h) { if (areas.of[it] < 0) 0 else number[areas.of[it]] }, count, areas)
    }

    /**
     * Small things that lie on the table, such as a key of a keyboard, have a colour of their own. They are
     * told by what is around them: more table than page, up to where the photo ends. Print can lie beside
     * either, and so can specks such as the letter on a key.
     */
    private fun addThingsOnTable(table: BooleanArray, printed: BooleanArray, fingers: BooleanArray?, pieces: Pieces, view: PageView) {
        val (w, h) = view.w to view.h
        val areas = pieces.areas
        val size = IntArray(areas.count)
        val speck = w * h * 0.0005f
        val atRim = IntArray(areas.count)
        for (i in table.indices) {
            val a = areas.of[i]
            if (a < 0) continue
            size[a]++
            if (view.isAtRim(i % w, i / w)) atRim[a]++
        }
        val open = BooleanArray(areas.count) { atRim[it] > 0 && size[it] < w * h * 0.005f }
        for (i in table.indices) if (areas.of[i] >= 0 && (table[i] || printed[pieces.of[i]] || fingers?.get(i) == true)) open[areas.of[i]] = false
        repeat(3) {
            val toTable = IntArray(areas.count)
            val toPage = IntArray(areas.count)
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                val a = areas.of[i]
                if (a < 0 || !open[a]) continue
                for (n in intArrayOf(i - 1, i + 1, i - w, i + w)) {
                    if (areas.of[n] < 0 || areas.of[n] == a) continue
                    if (table[n]) toTable[a]++ else if (!printed[pieces.of[n]] && size[areas.of[n]] > speck) toPage[a]++
                }
            }
            // Where the photo ends there is likely more table, but that alone isn't enough.
            val isThing = BooleanArray(areas.count) { open[it] && toTable[it] * 3 > toPage[it] && toTable[it] + atRim[it] / 2 > toPage[it] }
            for (i in table.indices) if (areas.of[i] >= 0 && isThing[areas.of[i]]) table[i] = true
            for (a in open.indices) if (isThing[a]) open[a] = false
        }
    }

    /**
     * Which of the [pieces] are printed on the page, by number. A heading in colour is often cut off by the
     * side of the photo, just as a table is. But the same colour is then found elsewhere on the page too, or
     * the heading lies between the paper and the real table for a good part of a side.
     */
    private fun printedPieces(pieces: Pieces, view: PageView, ratio: FloatArray, w: Int, h: Int): BooleanArray {
        val printed = BooleanArray(pieces.count + 1)
        if (pieces.count == 0) return printed
        val area = IntArray(pieces.count + 1)
        val atRim = IntArray(pieces.count + 1)
        val colour = Array(pieces.count + 1) { FloatArray(3) }
        val inPieces = ColourCount()
        val onPage = ColourCount()
        fun isAlike(i: Int, n: Int) = pieces.of[n] == 0 && abs(ratio[n * 3] - ratio[i * 3]) < 0.08f &&
            abs(ratio[n * 3 + 1] - ratio[i * 3 + 1]) < 0.08f && abs(ratio[n * 3 + 2] - ratio[i * 3 + 2]) < 0.08f
        for (y in 0 until view.h) for (x in 0 until view.w) {
            val i = y * view.w + x
            if (view.pixels[i] ushr 24 != 0xFF) continue
            val piece = pieces.of[i]
            if (piece > 0) {
                area[piece]++
                for (k in 0..2) colour[piece][k] += ratio[i * 3 + k]
                if (view.isAtRim(x, y)) atRim[piece]++
                inPieces.add(ratio, i)
            } else if (x in 2 until view.w - 2 && y in 2 until view.h - 2) {
                // Only areas of one colour: text can be as dark as a table.
                if (isAlike(i, i - 2) && isAlike(i, i + 2) && isAlike(i, i - 2 * view.w) && isAlike(i, i + 2 * view.w)) onPage.add(ratio, i)
            }
        }
        for (p in 1..pieces.count) for (k in 0..2) colour[p][k] /= area[p].toFloat()
        val around = 2 * (view.w + view.h)
        for (p in 1..pieces.count) {
            if (area[p] < w * h * 0.0004f) continue
            val elsewhere = onPage.near(colour[p]).toFloat() / inPieces.near(colour[p]).coerceAtLeast(1)
            printed[p] = elsewhere > (if (atRim[p] < around * 0.10f) 0.25f else 0.6f)
        }

        // What lies on either side of a piece, a little way off: the edge between two colours is blurred.
        val step = 4
        val paperBeside = IntArray(pieces.count + 1)
        val unknownBeside = IntArray(pieces.count + 1)
        val otherBeside = Array(pieces.count + 1) { HashMap<Int, Int>() }
        for (y in step until view.h - step) for (x in step until view.w - step) {
            val i = y * view.w + x
            val p = pieces.of[i]
            if (p == 0) continue
            for (move in intArrayOf(-1, 1, -view.w, view.w)) {
                if (pieces.of[i + move] == p) continue
                val n = i + move * step
                val other = pieces.of[n]
                if (other != 0 && other != p) otherBeside[p].merge(other, 1, Int::plus)
                else if (other == 0 && (0..2).all { ratio[n * 3 + it] > 0.8f }) paperBeside[p]++
                else if (other == 0 && view.pixels[n] ushr 24 == 0xFF) unknownBeside[p]++
            }
        }
        for (p in 1..pieces.count) {
            if (printed[p] || paperBeside[p] < min(w, h) * 0.12f || atRim[p] > paperBeside[p] * 0.5f) continue
            // Paper on both sides of it, or a table as white as paper.
            if (atRim[p] < paperBeside[p] * 0.12f) printed[p] = true
            val table = otherBeside[p].filterKeys { o -> atRim[o] > atRim[p] && !printed[o] && (0..2).any { abs(colour[o][it] - colour[p][it]) > 0.15f } }
            // A grey table isn't always recognized. Its shadow beside the page is no heading, but that is narrow.
            val unknown = if (area[p] > paperBeside[p] * max(w, h) * 0.012f) unknownBeside[p] else 0
            if (table.values.sum() + unknown > paperBeside[p] * 0.4f) printed[p] = true
        }
        return printed
    }

    /** How many pixels there are of each colour, compared to the paper. */
    private class ColourCount {
        private val counts = IntArray(BINS * BINS * BINS)

        private fun bin(share: Float) = (share * PER_ONE).toInt().coerceIn(0, BINS - 1)

        fun add(ratio: FloatArray, i: Int) {
            counts[(bin(ratio[i * 3]) * BINS + bin(ratio[i * 3 + 1])) * BINS + bin(ratio[i * 3 + 2])]++
        }

        /** Those within a step or so of [colour]. */
        fun near(colour: FloatArray): Int {
            val (r, g, b) = colour.map(::bin)
            var sum = 0
            for (x in max(0, r - 1)..min(BINS - 1, r + 1)) for (y in max(0, g - 1)..min(BINS - 1, g + 1)) for (z in max(0, b - 1)..min(BINS - 1, b + 1)) {
                sum += counts[(x * BINS + y) * BINS + z]
            }
            return sum
        }

        private companion object {
            const val PER_ONE = 16
            const val BINS = 20
        }
    }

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
     * edge of a page is rarely that regular. Only a page that was cut out too wide has table like that.
     * Then the same table often shows along another side less evenly, and where the photo around the page
     * is known, there is no edge between the two.
     */
    private fun removePrintedBands(table: BooleanArray, view: PageView, ratio: FloatArray, w: Int, h: Int) {
        class Side(val along: Int, val across: Int, val inside: (Int, Int) -> Int) {
            fun at(a: Int, d: Int) = inside(a, d).let { (it / w + view.margin) * view.w + it % w + view.margin }
            val depth = IntArray(along) { a -> (0 until across).firstOrNull { d -> !table[at(a, d)] } ?: across }
            private val sorted = depth.sortedArray()
            private fun share(k: Float) = sorted[(k * (along - 1)).toInt()]
            val isEven = share(0.03f) > 0 && share(0.95f) - share(0.05f) <= max(2f, across * 0.006f)
            val width = share(0.5f)

            /** Average colour of what shows along this side, apart from [before] and [after] at its ends. Null if that is next to nothing. */
            fun colour(before: Int, after: Int): FloatArray? {
                val sum = FloatArray(3)
                var n = 0
                // The last pixels before the page are blurred.
                for (a in before until along - after) for (d in 0 until depth[a] - 2) {
                    for (k in 0..2) sum[k] += ratio[at(a, d) * 3 + k]
                    n++
                }
                return if (n < along / 4) null else FloatArray(3) { sum[it] / n }
            }
        }
        val sides = listOf(
            Side(w, h) { a, d -> d * w + a },
            Side(h, w) { a, d -> a * w + w - 1 - d },
            Side(w, h) { a, d -> (h - 1 - d) * w + a },
            Side(h, w) { a, d -> a * w + d },
        )
        val tables = sides.indices.filter { !sides[it].isEven }.mapNotNull { i ->
            // A band along one side also ends at the two sides next to it.
            fun band(side: Int) = sides[side].let { if (it.isEven) it.width + 3 else 0 }
            sides[i].colour(if (i % 2 == 0) band(3) else band(0), if (i % 2 == 0) band(1) else band(2))
        }
        for (side in sides) {
            if (!side.isEven) continue
            val colour = side.colour(0, 0)
            if (colour != null && tables.any { table -> (0..2).all { abs(table[it] - colour[it]) < 0.09f } }) continue
            if (view.margin > 0 && !hasEdge(view, ratio, side.at(0, 0), side.at(1, 0) - side.at(0, 0), side.at(0, 1) - side.at(0, 0), side.along, side.width)) continue
            for (a in 0 until side.along) for (d in 0 until side.depth[a]) table[side.at(a, d)] = false
        }
    }

    /**
     * Whether the average colour along a side of the page changes right there, between the photo around it and
     * the page. The edge of the band itself, which is [width] pixels wide, doesn't count.
     */
    private fun hasEdge(view: PageView, ratio: FloatArray, start: Int, along: Int, inwards: Int, length: Int, width: Int): Boolean {
        val rows = (-EDGE_WITHIN..min(EDGE_WITHIN, width - 3)).map { d ->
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

    /** How far the table reaches in from each side. Every piece of it counts for the side it is nearest to, also behind [fingers]. */
    private fun sides(table: BooleanArray, fingers: BooleanArray?, view: PageView, w: Int, h: Int): List<FloatArray> {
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
                    } else if (fingers?.get((i / w + view.margin) * view.w + i % w + view.margin) != true && ++gap > 2) {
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
            if (most == 0f || (view.margin == 0 && !withoutSpikes(out, DEEPEST_ALONE))) return@mapIndexed FloatArray(PageEdges.SAMPLES)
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
    /** Darker than this compared to the paper is ink or table, not paper in a shadow. */
    private const val DARK = 0.36f
    private const val GREY = 0.78f
    private const val DEEPEST_GREY = 0.12f
    /** Without the photo around the page, anything reaching further in than this is more likely part of it. */
    private const val DEEPEST_ALONE = 0.20f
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

/**
 * A picture divided into areas of one colour each. Neighbours are joined in the order of how alike they
 * are, and only as long as the averages of the two areas are alike too. The larger the areas, the more is
 * known about their colour and the more alike they have to be, so that a blurred spot between two areas
 * doesn't join them. (Nock and Nielsen, Statistical Region Merging.)
 */
internal class Areas private constructor(val of: IntArray, val count: Int) {
    companion object {
        fun of(view: PageView): Areas {
            val (w, h) = view.w to view.h
            val n = w * h
            fun channel(i: Int, k: Int) = (view.pixels[i] shr (16 - 8 * k)) and 0xFF
            fun inPhoto(i: Int) = view.pixels[i] ushr 24 == 0xFF
            val into = IntArray(n) { it }
            val size = IntArray(n) { 1 }
            val mean = FloatArray(n * 3) { channel(it / 3, it % 3).toFloat() }
            fun find(i: Int): Int {
                var a = i
                while (into[a] != a) {
                    into[a] = into[into[a]]
                    a = into[a]
                }
                return a
            }

            // Pairs of neighbours, the most alike first: number i * 2 is the pair to the right, i * 2 + 1 the one below.
            fun other(pair: Int) = if (pair % 2 == 0) pair / 2 + 1 else pair / 2 + w
            fun valid(pair: Int): Boolean {
                val i = pair / 2
                return (if (pair % 2 == 0) i % w < w - 1 else i < n - w) && inPhoto(i) && inPhoto(other(pair))
            }
            val difference = ShortArray(n * 2) { pair ->
                if (!valid(pair)) return@ShortArray -1
                val a = view.pixels[pair / 2]
                val b = view.pixels[other(pair)]
                val red = abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF))
                val green = abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF))
                max(red, max(green, abs((a and 0xFF) - (b and 0xFF)))).toShort()
            }
            val first = IntArray(257)
            for (d in difference) if (d >= 0) first[d + 1]++
            for (d in 1..256) first[d] += first[d - 1]
            val pairs = IntArray(first[256])
            for (pair in difference.indices) if (difference[pair] >= 0) pairs[first[difference[pair].toInt()]++] = pair

            /** How far, squared, the average of an area may still be from its real colour. */
            val known = 2 * ln(6f * n)
            fun doubt(size: Int) = 65536f / (2 * STRICT * size) * (min(256, size) * ln(1f + size) + known)
            val doubts = FloatArray(4096) { doubt(max(1, it)) }
            fun apart(a: Int, b: Int, k: Int) = (mean[a * 3 + k] - mean[b * 3 + k]).let { it * it }
            for (pair in pairs) {
                val a = find(pair / 2)
                val b = find(other(pair))
                if (a == b) continue
                val most = (if (size[a] < 4096) doubts[size[a]] else doubt(size[a])) + (if (size[b] < 4096) doubts[size[b]] else doubt(size[b]))
                if (apart(a, b, 0) > most || apart(a, b, 1) > most || apart(a, b, 2) > most) continue
                val total = size[a] + size[b]
                for (k in 0..2) mean[a * 3 + k] = (mean[a * 3 + k] * size[a] + mean[b * 3 + k] * size[b]) / total
                size[a] = total
                into[b] = a
            }

            val names = IntArray(n) { -1 }
            var count = 0
            val of = IntArray(n) { i ->
                if (!inPhoto(i)) return@IntArray -1
                val a = find(i)
                if (names[a] < 0) names[a] = count++
                names[a]
            }
            return Areas(of, count)
        }

        /** More of it makes more and smaller areas. */
        private const val STRICT = 256f
    }
}

/**
 * Finds the fingers that hold a page down. They come in from the side, have the colour of skin in any
 * shade, and are rounded and shaded, unlike something printed.
 */
internal object FingerFinder {
    /**
     * The pixels of [view] that fingers cover, or null if there are none. The [table] has been found already,
     * and so have [pieces] of one colour that come in from the side, by number.
     */
    fun find(view: PageView, ratio: FloatArray, table: BooleanArray, pieces: IntArray): BooleanArray? {
        val (w, h) = view.w to view.h
        val longest = max(w, h) - 2 * view.margin
        val whole = longest.toFloat() * longest
        val skin = withoutLines(BooleanArray(w * h) { view.pixels[it] ushr 24 == 0xFF && isSkin(ratio[it * 3], ratio[it * 3 + 1], ratio[it * 3 + 2]) }, view)
        val found = BooleanArray(w * h)
        // A rough carpet has thousands of small shapes, so they all share these.
        val queue = IntArray(w * h)
        val part = BooleanArray(w * h)
        fun atSide(i: Int) = view.isAtRim(i % w, i / w)
        fun shapes(skin: BooleanArray, entry: (Int) -> Boolean): List<IntArray> {
            val seen = BooleanArray(w * h)
            return skin.indices.mapNotNull {
                if (!skin[it] || seen[it] || !entry(it)) return@mapNotNull null
                val pixels = follow(it, skin, seen, queue, ratio, w, h)
                if (pixels < whole * SMALLEST) null else queue.copyOf(pixels)
            }
        }
        fun judge(shapes: List<IntArray>, entry: (Int) -> Boolean) {
            val (fingers, others) = shapes.partition { looksLikeFinger(it, part, ratio, w, h, longest, entry) }
            // Wood can have the colour of skin. Then there is more of it than any finger could cover.
            val wood = others.filter { it.size > whole * 0.01f }.map { averageOf(it, ratio) }
            for (finger in fingers) {
                val colour = averageOf(finger, ratio)
                if (wood.none { other -> (0..2).all { abs(other[it] - colour[it]) < 0.06f } }) for (i in finger) found[i] = true
            }
        }
        // Straight from the side of the picture, and over a table of another colour.
        judge(shapes(skin, ::atSide), ::atSide)
        val besideTable = grown(table, w, h, 2)
        val entry = { i: Int -> atSide(i) || besideTable[i] }
        judge(shapes(BooleanArray(w * h) { skin[it] && !table[it] && !found[it] }, entry), entry)
        // Over a table of much the same colour the outline is only clear from the finger as a whole.
        judge(eachPiece(pieces) { it > whole * SMALLEST && it < whole * LARGEST * 2 }.filter { piece -> averageOf(piece, ratio).let { isSkin(it[0], it[1], it[2]) } }
            .map { withoutLines(it, part, view) }, ::atSide)
        if (found.none { it }) return null
        fillHoles(found, w, h)
        // The blurred outline and the narrow shadow around a finger go with it.
        return grown(found, w, h, (longest * 0.007f).roundToInt().coerceAtLeast(2))
    }

    /** The pixels of each piece that has a number and a size that [isWanted]. */
    private fun eachPiece(pieces: IntArray, isWanted: (Int) -> Boolean): List<IntArray> {
        val size = IntArray(pieces.max() + 1)
        for (piece in pieces) size[piece]++
        val pixels = Array(size.size) { if (it > 0 && isWanted(size[it])) IntArray(size[it]) else null }
        size.fill(0)
        for (i in pieces.indices) pixels[pieces[i]]?.let { it[size[pieces[i]]++] = i }
        return pixels.filterNotNull()
    }

    private fun isSkin(r: Float, g: Float, b: Float): Boolean {
        val m = (r + g + b) / 3
        return m in 0.10f..1.05f && r / m in 1.07f..1.75f && g / m in 0.76f..1.06f && b / m in 0.35f..0.98f && r > g * 1.06f && g > b * 0.93f
    }

    /** Puts the shape that [start] is part of into [queue], and tells how many pixels it has. */
    private fun follow(start: Int, skin: BooleanArray, seen: BooleanArray, queue: IntArray, ratio: FloatArray, w: Int, h: Int): Int {
        var tail = 0
        var head = 0
        queue[tail++] = start
        seen[start] = true
        while (head < tail) {
            val from = queue[head++]
            fun visit(i: Int) {
                if (seen[i] || !skin[i]) return
                for (k in 0..2) if (abs(ratio[i * 3 + k] - ratio[from * 3 + k]) > 0.14f) return
                seen[i] = true
                queue[tail++] = i
            }
            if (from % w > 0) visit(from - 1)
            if (from % w < w - 1) visit(from + 1)
            if (from >= w) visit(from - w)
            if (from < w * (h - 1)) visit(from + w)
        }
        return tail
    }

    private fun averageOf(shape: IntArray, ratio: FloatArray) = FloatArray(3) { k -> shape.sumOf { ratio[it * 3 + k].toDouble() }.toFloat() / shape.size }

    /** [part] is all false, and is left like that. */
    private fun looksLikeFinger(finger: IntArray, part: BooleanArray, ratio: FloatArray, w: Int, h: Int, longest: Int, entry: (Int) -> Boolean): Boolean {
        val whole = longest.toFloat() * longest
        if (finger.size < whole * SMALLEST || finger.size > whole * LARGEST) return false
        for (i in finger) part[i] = true
        var outline = 0
        var cut = 0
        for (i in finger) {
            if (entry(i)) cut++
            if (i % w > 0 && !part[i - 1]) outline++
            if (i % w < w - 1 && !part[i + 1]) outline++
            if (i >= w && !part[i - w]) outline++
            if (i < w * (h - 1) && !part[i + w]) outline++
        }
        for (i in finger) part[i] = false
        // Print has a ragged or a square outline, and letters in it. A finger is one plump shape, longer than its cut.
        val ragged = outline.toFloat() * outline / finger.size
        val wide = (finger.maxOf { it % w } - finger.minOf { it % w } + 1).toFloat() * (finger.maxOf { it / w } - finger.minOf { it / w } + 1)
        val light = FloatArray(finger.size) { ratio[finger[it] * 3] + ratio[finger[it] * 3 + 1] + ratio[finger[it] * 3 + 2] }.apply { sort() }
        val shading = light[light.size * 85 / 100] / light[light.size * 15 / 100].coerceAtLeast(0.01f)
        return cut < longest * 0.3f && ragged < 40 && finger.size / wide < 0.94f && shading > 1.1f
    }

    /** Takes out what is no more than a few pixels wide: between a red table and the paper there is a line in the colour of skin. */
    private fun withoutLines(mask: BooleanArray, view: PageView): BooleanArray {
        val rest = BooleanArray(mask.size) { mask[it] && isWide(it, mask, view) }
        val back = grown(rest, view.w, view.h, LINE + 1)
        return BooleanArray(mask.size) { mask[it] && back[it] }
    }

    /** The same for the pixels of one shape. [part] is all false, and is left like that. */
    private fun withoutLines(shape: IntArray, part: BooleanArray, view: PageView): IntArray {
        for (i in shape) part[i] = true
        val rest = shape.filter { isWide(it, part, view) }
        for (i in shape) part[i] = false
        for (i in rest) part[i] = true
        val by = LINE + 1
        val back = shape.filter { i ->
            part[i] || (-by..by).any { dy ->
                (-by..by).any { dx -> dx * dx + dy * dy <= by * by && i % view.w + dx in 0 until view.w && i / view.w + dy in 0 until view.h && part[i + dy * view.w + dx] }
            }
        }
        for (i in rest) part[i] = false
        return back.toIntArray()
    }

    private fun isWide(i: Int, mask: BooleanArray, view: PageView): Boolean {
        val x = i % view.w
        val y = i / view.w
        // Beyond the end of the photo it may well go on.
        for (ny in max(0, y - LINE)..min(view.h - 1, y + LINE)) for (nx in max(0, x - LINE)..min(view.w - 1, x + LINE)) {
            val n = ny * view.w + nx
            if (!mask[n] && view.pixels[n] ushr 24 == 0xFF) return false
        }
        return true
    }

    private fun fillHoles(mask: BooleanArray, w: Int, h: Int) {
        val outside = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var tail = 0
        fun visit(i: Int) {
            if (outside[i] || mask[i]) return
            outside[i] = true
            queue[tail++] = i
        }
        for (x in 0 until w) { visit(x); visit((h - 1) * w + x) }
        for (y in 0 until h) { visit(y * w); visit(y * w + w - 1) }
        var head = 0
        while (head < tail) {
            val i = queue[head++]
            if (i % w > 0) visit(i - 1)
            if (i % w < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < w * (h - 1)) visit(i + w)
        }
        for (i in mask.indices) if (!outside[i]) mask[i] = true
    }

    private const val LINE = 2
    /** What a finger covers, as a share of a square as long as the page. */
    private const val SMALLEST = 0.0006f
    private const val LARGEST = 0.06f

    private fun grown(mask: BooleanArray, w: Int, h: Int, by: Int): BooleanArray {
        val out = BooleanArray(mask.size)
        for (i in mask.indices) {
            if (!mask[i]) continue
            val x = i % w
            val y = i / w
            // In the middle of a shape there is nothing to add.
            if (x > 0 && x < w - 1 && y > 0 && y < h - 1 && mask[i - 1] && mask[i + 1] && mask[i - w] && mask[i + w]) {
                out[i] = true
                continue
            }
            for (dy in -by..by) for (dx in -by..by) {
                if (dx * dx + dy * dy <= by * by && x + dx in 0 until w && y + dy in 0 until h) out[i + dy * w + dx] = true
            }
        }
        return out
    }
}

/** The shape to cover on a page of [w] x [h]. */
private class Outline(val w: Int, val h: Int, edges: PageEdges) {
    val top = edges.depths(PageEdges.TOP, w, h)
    val right = edges.depths(PageEdges.RIGHT, h, w)
    val bottom = edges.depths(PageEdges.BOTTOM, w, h)
    val left = edges.depths(PageEdges.LEFT, h, w)
    private val fingers = edges.fingers()
    /** Rows with a finger on them. */
    val held = BooleanArray(h) { fingers?.inRow((it + 0.5f) / h) == true }
    private val cell = max(w, h).toFloat() / Fingers.SIZE

    /** How far inside the shape a pixel is; zero or less is page. */
    fun depthAt(x: Int, y: Int): Float {
        val fromSide = max(max(top[x] - y, bottom[x] - (h - 1 - y)), max(left[y] - x, right[y] - (w - 1 - x)))
        return if (held[y]) max(fromSide, (fingers!!.at((x + 0.5f) / w, (y + 0.5f) / h) - 0.5f) * cell) else fromSide
    }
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
            if (y < top || outline.h - 1 - y < bottom || outline.held[y]) {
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
