package com.scancade.scanner.imaging

import java.util.stream.IntStream
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Pixels that are read and written a rectangle at a time, row by row. */
interface PixelBoard {
    val w: Int
    val h: Int
    fun read(into: IntArray, x: Int, y: Int, w: Int, h: Int)
    fun write(from: IntArray, x: Int, y: Int, w: Int, h: Int)
}

/**
 * Paints the photos of a large sheet into one picture. Every part of it comes from the photo that saw it furthest
 * from its own edge, so that letters stay as sharp as they were photographed; only along the seams two are mixed.
 * Their light is made alike, slowly from one photo to the next.
 *
 * The photos are opened one after another, as there may not be memory for all of them at once.
 */
class SheetPainter(
    private val pieces: List<SheetPiece>,
    private val layout: SheetLayout,
    /** Width and height of each photo as it will be painted, the right way up. */
    sizes: List<Pair<Int, Int>>,
    mostPixels: Int,
    longestSide: Int,
) {
    /** Pixels of the joined picture for one unit on the sheet, and where that begins. */
    private val zoom: Double
    private val left: Double
    private val top: Double

    val w: Int
    val h: Int

    init {
        val rim = layout.placed.flatMap { piece ->
            (0..8).flatMap { k ->
                val t = k / 8.0
                listOf(t to 0.0, t to piece.tall, 0.0 to t * piece.tall, 1.0 to t * piece.tall).map { (x, y) -> piece.onSheet(x, y) { u, v -> u to v } }
            }
        }
        left = rim.minOf { it.first }
        top = rim.minOf { it.second }
        val wide = rim.maxOf { it.first } - left
        val high = rim.maxOf { it.second } - top
        // As large as most photos show it. A single one from very near would only make the others larger, not sharper.
        val shown = layout.placed.map { sizes[it.index].first / it.scale }.sorted()
        val detail = min(shown.last(), shown[shown.size / 2] * 1.2)
        zoom = min(detail, min(sqrt(mostPixels / (wide * high)), longestSide / max(wide, high)))
        w = ceil(wide * zoom).toInt().coerceAtLeast(1)
        h = ceil(high * zoom).toInt().coerceAtLeast(1)
    }

    // Everything that changes slowly is worked out for knots this many pixels apart, and is in between them.
    private val columns = (w + CELL - 1) / CELL + 1
    private val rows = (h + CELL - 1) / CELL + 1

    /** What a photo adds to the sheet. */
    private class Share(knots: Int) {
        /** Where each knot is in the photo, as shares of its width and height. */
        val x = FloatArray(knots)
        val y = FloatArray(knots)
        /** How far that is from the photo's edge, in pixels of the joined picture; not above 0 outside. */
        val inside = FloatArray(knots)
        val weight = FloatArray(knots)
        /** The weights of all photos painted before this one. */
        val before = FloatArray(knots)
        val light = FloatArray(knots * 3)
    }

    private val shares = layout.placed.mapAtOnce { piece ->
        val share = Share(columns * rows)
        val at = DoubleArray(2)
        val size = piece.scale * zoom
        for (knot in 0 until columns * rows) {
            piece.inPhoto(left + (knot % columns) * CELL / zoom, top + (knot / columns) * CELL / zoom, at)
            val (x, y) = at
            share.x[knot] = x.toFloat()
            share.y[knot] = (y / piece.tall).toFloat()
            share.inside[knot] = (min(min(x, 1 - x), min(y, piece.tall - y)) * size).toFloat() - 3
        }
        share
    }

    /** How much brighter or darker each photo is made as a whole, for red, green and blue: one may have been taken in the shade. */
    private val brighter: List<FloatArray> = run {
        val n = shares.size
        val seen = shares.mapIndexed { k, share ->
            FloatArray(columns * rows * 3).also { for (knot in 0 until columns * rows) if (share.inside[knot] > 0) colourAt(pieces[layout.placed[k].index].colours, share.x[knot], share.y[knot], it, knot * 3) }
        }
        val gains = List(n) { FloatArray(3) }
        for (c in 0..2) {
            val left = Array(n) { DoubleArray(n) }
            val right = DoubleArray(n)
            for (i in 0 until n) {
                left[i][i] += columns * rows * 0.02
                for (j in 0 until i) {
                    var both = 0
                    var (mine, theirs) = 0.0 to 0.0
                    for (knot in 0 until columns * rows) if (shares[i].inside[knot] > 0 && shares[j].inside[knot] > 0) {
                        both++
                        mine += seen[i][knot * 3 + c]
                        theirs += seen[j][knot * 3 + c]
                    }
                    if (both == 0) continue
                    val apart = ln((theirs + both) / (mine + both))
                    left[i][i] += both.toDouble()
                    left[j][j] += both.toDouble()
                    left[i][j] -= both.toDouble()
                    left[j][i] -= both.toDouble()
                    right[i] += both * apart
                    right[j] -= both * apart
                }
            }
            solve(left, right)?.forEachIndexed { k, gain -> gains[k][c] = exp(gain).toFloat() } ?: gains.forEach { it[c] = 1f }
        }
        gains
    }

    /** The colour of the sheet around each knot; negative where no photo shows it. */
    private val colours = FloatArray(columns * rows * 3) { -1f }

    init {
        IntStream.range(0, rows).parallel().forEach { row ->
            val seen = FloatArray(shares.size * 3)
            for (knot in row * columns until (row + 1) * columns) {
                val most = shares.maxOf { it.inside[knot] }
                if (most <= 0) continue
                var trust = 0f
                val mean = FloatArray(3)
                var before = 0f
                for ((k, share) in shares.withIndex()) {
                    val inside = share.inside[knot]
                    if (inside <= 0) continue
                    share.weight[knot] = max(0f, 1 - (most - inside) / SEAM)
                    share.before[knot] = before
                    before += share.weight[knot]
                    colourAt(pieces[layout.placed[k].index].colours, share.x[knot], share.y[knot], seen, k * 3)
                    val own = inside * inside
                    for (c in 0..2) mean[c] += own * seen[k * 3 + c] * brighter[k][c]
                    trust += own
                }
                for (c in 0..2) colours[knot * 3 + c] = mean[c] / trust
                for ((k, share) in shares.withIndex()) if (share.inside[knot] > 0) {
                    for (c in 0..2) share.light[knot * 3 + c] = ((colours[knot * 3 + c] + 4) / (seen[k * 3 + c] + 4)).coerceIn(0.4f, 2.5f)
                }
            }
        }
        // Just outside a photo, its own numbers go on: pixels between such a knot and one inside need both.
        for (share in shares) for (knot in share.weight.indices) if (share.inside[knot] <= 0) {
            val (x, y) = knot % columns to knot / columns
            var n = 0
            for (dy in -1..1) for (dx in -1..1) if (x + dx in 0 until columns && y + dy in 0 until rows) {
                val other = knot + dy * columns + dx
                if (share.inside[other] > 0) {
                    n++
                    for (c in 0..2) share.light[knot * 3 + c] += share.light[other * 3 + c]
                }
            }
            for (c in 0..2) share.light[knot * 3 + c] = if (n == 0) 1f else share.light[knot * 3 + c] / n
        }
    }

    private fun colourAt(from: SheetPiece.SoftColours, x: Float, y: Float, out: FloatArray, at: Int) {
        val px = (x * from.w - 0.5f).coerceIn(0f, from.w - 1.001f)
        val py = (y * from.h - 0.5f).coerceIn(0f, from.h - 1.001f)
        val (ix, iy) = px.toInt() to py.toInt()
        val (fx, fy) = px - ix to py - iy
        val i = (iy * from.w + ix) * 3
        val below = from.w * 3
        for (c in 0..2) {
            out[at + c] = (from.values[i + c] * (1 - fx) + from.values[i + 3 + c] * fx) * (1 - fy) + (from.values[i + below + c] * (1 - fx) + from.values[i + below + 3 + c] * fx) * fy
        }
    }

    private fun isSeen(knot: Int) = colours[knot * 3] >= 0

    /** Whether some part in the middle of the sheet isn't on any photo. */
    val hasGap: Boolean by lazy {
        val open = BooleanArray(columns * rows)
        val queue = ArrayDeque<Int>()
        fun visit(knot: Int) {
            if (!open[knot] && !isSeen(knot)) {
                open[knot] = true
                queue += knot
            }
        }
        for (x in 0 until columns) { visit(x); visit((rows - 1) * columns + x) }
        for (y in 0 until rows) { visit(y * columns); visit(y * columns + columns - 1) }
        while (queue.isNotEmpty()) {
            val knot = queue.removeFirst()
            if (knot % columns > 0) visit(knot - 1)
            if (knot % columns < columns - 1) visit(knot + 1)
            if (knot >= columns) visit(knot - columns)
            if (knot < columns * (rows - 1)) visit(knot + columns)
        }
        open.indices.count { !isSeen(it) && !open[it] } > columns * rows / 2000
    }

    /** A straight frame as large as possible with nothing but photos in it, for when the sheet's own edges can't be seen. */
    val frame: Corners by lazy {
        var (x1, y1) = 0 to 0
        var (x2, y2) = columns - 2 to rows - 2
        fun missing(xs: IntRange, ys: IntRange) = ys.sumOf { y -> xs.count { x -> !isSeen(y * columns + x) } } / (xs.count() * ys.count()).toFloat()
        while (x2 - x1 > 2 && y2 - y1 > 2) {
            val sides = floatArrayOf(missing(x1..x1, y1..y2), missing(x2..x2, y1..y2), missing(x1..x2, y1..y1), missing(x1..x2, y2..y2))
            when (sides.indices.maxBy { sides[it] }.takeIf { sides[it] > 0 } ?: break) {
                0 -> x1++
                1 -> x2--
                2 -> y1++
                else -> y2--
            }
        }
        fun spot(x: Int, y: Int) = Spot((x * CELL / w.toFloat()).coerceIn(0f, 1f), (y * CELL / h.toFloat()).coerceIn(0f, 1f))
        Corners(spot(x1, y1), spot(x2, y1), spot(x2, y2), spot(x1, y2))
    }

    /** Where the corners of a photo are on the joined picture, clockwise, to show what it adds. */
    fun outline(index: Int): List<Spot>? = layout.placed.firstOrNull { it.index == index }?.let { piece ->
        listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to piece.tall, 0.0 to piece.tall).map { (x, y) ->
            piece.onSheet(x, y) { u, v -> Spot(((u - left) * zoom / w).toFloat(), ((v - top) * zoom / h).toFloat()) }
        }
    }

    // ------------------------------------------------------------------ painting

    /**
     * Paints everything onto [canvas], which is [w] x [h]. [open] gives a photo by its number, with the note on how to
     * turn it (EXIF orientation) if its pixels aren't stored the right way up, and closes it after use.
     */
    fun paint(canvas: PixelBoard, open: (index: Int, use: (PixelBoard, orientation: Int) -> Unit) -> Unit) {
        paintGround(canvas)
        for ((k, piece) in layout.placed.withIndex()) open(piece.index) { photo, orientation -> paint(canvas, shares[k], photo, orientation) }
    }

    /** Around the photos the colour of the nearest goes on, so that nothing there looks like an edge of the sheet. */
    private fun paintGround(canvas: PixelBoard) {
        val ground = colours.copyOf()
        var open = (0 until columns * rows).filter { !isSeen(it) }
        val wasOpen = open
        while (open.isNotEmpty()) {
            val next = open.mapNotNull { knot -> around(ground, knot)?.let { knot to it } }
            if (next.isEmpty()) break
            for ((knot, colour) in next) for (c in 0..2) ground[knot * 3 + c] = colour[c]
            open = open.filter { ground[it * 3] < 0 }
        }
        repeat(8) { for (knot in wasOpen) around(ground, knot)?.let { colour -> for (c in 0..2) ground[knot * 3 + c] = colour[c] } }
        inTiles { x0, y0, wide, high, tile ->
            val (c0, r0) = x0 / CELL to y0 / CELL
            val needed = (r0..(y0 + high - 1) / CELL + 1).any { r -> (c0..(x0 + wide - 1) / CELL + 1).any { c -> !isSeen(r * columns + c) } }
            if (needed) {
                for (y in 0 until high) for (x in 0 until wide) {
                    val (cx, cy) = (x0 + x) / CELL to (y0 + y) / CELL
                    val (fx, fy) = ((x0 + x) % CELL) / CELL.toFloat() to ((y0 + y) % CELL) / CELL.toFloat()
                    val i = (cy * columns + cx) * 3
                    val below = columns * 3
                    fun value(c: Int) = (ground[i + c] * (1 - fx) + ground[i + 3 + c] * fx) * (1 - fy) + (ground[i + below + c] * (1 - fx) + ground[i + below + 3 + c] * fx) * fy
                    tile[y * wide + x] = colour(value(0), value(1), value(2))
                }
                canvas.write(tile, x0, y0, wide, high)
            }
        }
    }

    /** The average of the neighbours that have a colour. */
    private fun around(ground: FloatArray, knot: Int): FloatArray? {
        val sum = FloatArray(3)
        var n = 0
        val (x, y) = knot % columns to knot / columns
        for (dy in -1..1) for (dx in -1..1) if ((dx != 0 || dy != 0) && x + dx in 0 until columns && y + dy in 0 until rows) {
            val other = (knot + dy * columns + dx) * 3
            if (ground[other] < 0) continue
            for (c in 0..2) sum[c] += ground[other + c]
            n++
        }
        return if (n == 0) null else FloatArray(3) { sum[it] / n }
    }

    /** Every tile on all cores at once: its place, its size and room for its pixels. */
    private fun inTiles(work: (x: Int, y: Int, w: Int, h: Int, tile: IntArray) -> Unit) {
        IntStream.range(0, (h + TILE - 1) / TILE).parallel().forEach { row ->
            val tile = IntArray(TILE * TILE)
            for (x in 0 until w step TILE) work(x, row * TILE, min(TILE, w - x), min(TILE, h - row * TILE), tile)
        }
    }

    private fun paint(canvas: PixelBoard, share: Share, photo: PixelBoard, orientation: Int) {
        // Where each knot is in the pixels as they are stored.
        val px = FloatArray(share.x.size)
        val py = FloatArray(share.x.size)
        for (knot in px.indices) {
            val stored = storedSpot(Spot(share.x[knot], share.y[knot]), orientation)
            px[knot] = stored.x * photo.w - 0.5f
            py[knot] = stored.y * photo.h - 0.5f
        }
        val blocks = ThreadLocal<IntArray>()
        inTiles { x0, y0, wide, high, tile ->
            var (x1, y1) = Float.MAX_VALUE to Float.MAX_VALUE
            var (x2, y2) = -1f to -1f
            var any = false
            val (c1, r1) = x0 / CELL to y0 / CELL
            val (c2, r2) = (x0 + wide - 1) / CELL + 1 to (y0 + high - 1) / CELL + 1
            for (r in r1..r2) for (c in c1..c2) {
                val knot = r * columns + c
                if (share.weight[knot] > 0) any = true
                x1 = min(x1, px[knot])
                y1 = min(y1, py[knot])
                x2 = max(x2, px[knot])
                y2 = max(y2, py[knot])
            }
            val left = x1.toInt().coerceIn(0, photo.w - 1)
            val top = y1.toInt().coerceIn(0, photo.h - 1)
            val bw = (x2.toInt() + 2).coerceIn(0, photo.w) - left
            val bh = (y2.toInt() + 2).coerceIn(0, photo.h) - top
            if (any && bw > 1 && bh > 1) {
                val block = blocks.get()?.takeIf { it.size >= bw * bh } ?: IntArray(bw * bh + bw * bh / 4).also(blocks::set)
                photo.read(block, left, top, bw, bh)
                canvas.read(tile, x0, y0, wide, high)
                for (r in r1 until r2) for (c in c1 until c2) {
                    cell(share, px, py, r * columns + c, tile, wide, c * CELL - x0, r * CELL - y0, min(CELL, w - c * CELL), min(CELL, h - r * CELL), block, bw, bh, left, top)
                }
                canvas.write(tile, x0, y0, wide, high)
            }
        }
    }

    /** One cell between four knots: [knot] is the one at its top left. */
    private fun cell(
        share: Share, px: FloatArray, py: FloatArray, knot: Int,
        tile: IntArray, tileW: Int, atX: Int, atY: Int, cellW: Int, cellH: Int,
        block: IntArray, bw: Int, bh: Int, left: Int, top: Int,
    ) {
        val below = knot + columns
        if (share.weight[knot] <= 0 && share.weight[knot + 1] <= 0 && share.weight[below] <= 0 && share.weight[below + 1] <= 0) return
        for (y in 0 until cellH) {
            val fy = y / CELL.toFloat()
            fun start(values: FloatArray, step: Int = 1, c: Int = 0) = values[knot * step + c] * (1 - fy) + values[below * step + c] * fy
            fun end(values: FloatArray, step: Int = 1, c: Int = 0) = values[(knot + 1) * step + c] * (1 - fy) + values[(below + 1) * step + c] * fy
            var sx = start(px) - left
            var sy = start(py) - top
            val dx = (end(px) - left - sx) / CELL
            val dy = (end(py) - top - sy) / CELL
            var weight = start(share.weight)
            val dWeight = (end(share.weight) - weight) / CELL
            var before = start(share.before)
            val dBefore = (end(share.before) - before) / CELL
            var red = start(share.light, 3, 0)
            var green = start(share.light, 3, 1)
            var blue = start(share.light, 3, 2)
            val dRed = (end(share.light, 3, 0) - red) / CELL
            val dGreen = (end(share.light, 3, 1) - green) / CELL
            val dBlue = (end(share.light, 3, 2) - blue) / CELL
            var to = (atY + y) * tileW + atX
            for (x in 0 until cellW) {
                if (weight > 0.002f && sx >= 0 && sy >= 0 && sx < bw - 1 && sy < bh - 1) {
                    val ix = sx.toInt()
                    val iy = sy.toInt()
                    val ax = ((sx - ix) * 256).toInt()
                    val ay = ((sy - iy) * 256).toInt()
                    val i = iy * bw + ix
                    val a = block[i]
                    val b = block[i + 1]
                    val c = block[i + bw]
                    val d = block[i + bw + 1]
                    fun mixed(shift: Int): Int {
                        val upper = (a ushr shift and 0xFF) * (256 - ax) + (b ushr shift and 0xFF) * ax
                        val lower = (c ushr shift and 0xFF) * (256 - ax) + (d ushr shift and 0xFF) * ax
                        return upper * (256 - ay) + lower * ay
                    }
                    var r = mixed(16) * red / 65536f
                    var g = mixed(8) * green / 65536f
                    var bl = mixed(0) * blue / 65536f
                    if (before > 0.002f) {
                        val part = weight / (weight + before)
                        val old = tile[to]
                        r = (old shr 16 and 0xFF) * (1 - part) + r * part
                        g = (old shr 8 and 0xFF) * (1 - part) + g * part
                        bl = (old and 0xFF) * (1 - part) + bl * part
                    }
                    tile[to] = colour(r + 0.5f, g + 0.5f, bl + 0.5f)
                }
                to++
                sx += dx
                sy += dy
                weight += dWeight
                before += dBefore
                red += dRed
                green += dGreen
                blue += dBlue
            }
        }
    }

    private companion object {
        /** Pixels from one knot to the next. */
        const val CELL = 32
        const val TILE = 4 * CELL
        /** How much closer to its edge a photo may see something and still be mixed in, in pixels. */
        const val SEAM = 12f
    }
}
