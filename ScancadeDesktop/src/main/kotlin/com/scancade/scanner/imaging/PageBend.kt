package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/** The way between a place on a page (0 to 1 across and down) and where it is in the photo, for flat paper. */
internal class Perspective(corners: Corners) {

    private val m: DoubleArray

    init {
        val (a, b, c, d) = corners.list
        val (dx1, dy1) = (b.x - c.x).toDouble() to (b.y - c.y).toDouble()
        val (dx2, dy2) = (d.x - c.x).toDouble() to (d.y - c.y).toDouble()
        val sx = (a.x - b.x + c.x - d.x).toDouble()
        val sy = (a.y - b.y + c.y - d.y).toDouble()
        val whole = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / whole
        val h = (dx1 * sy - sx * dy1) / whole
        m = doubleArrayOf(
            b.x - a.x + g * b.x, d.x - a.x + h * d.x, a.x.toDouble(),
            b.y - a.y + g * b.y, d.y - a.y + h * d.y, a.y.toDouble(),
            g, h, 1.0,
        )
    }

    fun toPhoto(page: Spot): Spot = apply(m, page)

    fun toPage(photo: Spot): Spot = apply(inverse, photo)

    private val inverse: DoubleArray by lazy {
        val (a, b, c) = Triple(m[0], m[1], m[2])
        val (d, e, f) = Triple(m[3], m[4], m[5])
        val (g, h, i) = Triple(m[6], m[7], m[8])
        doubleArrayOf(e * i - f * h, c * h - b * i, b * f - c * e, f * g - d * i, a * i - c * g, c * d - a * f, d * h - e * g, b * g - a * h, a * e - b * d)
    }

    private fun apply(k: DoubleArray, p: Spot): Spot {
        val z = k[6] * p.x + k[7] * p.y + k[8]
        return Spot(((k[0] * p.x + k[1] * p.y + k[2]) / z).toFloat(), ((k[3] * p.x + k[4] * p.y + k[5]) / z).toFloat())
    }

    /**
     * How tall the real page is for its width. Seen at an angle a page looks shorter than it is; knowing
     * how wide the camera sees, that can be undone. [focal] is the focal length in pixels of a photo of
     * [w] x [h] pixels.
     */
    fun heightForWidth(w: Int, h: Int, focal: Float): Float {
        fun length(k: Int): Double {
            val x = (m[k] - 0.5 * m[6 + k]) * w / focal
            val y = (m[3 + k] - 0.5 * m[6 + k]) * h / focal
            return kotlin.math.sqrt(x * x + y * y + m[6 + k] * m[6 + k])
        }
        return (length(1) / length(0)).toFloat()
    }
}

/**
 * What to cut out of a photo: the paper between these [corners], flattened if it has a [bend]. If it is
 * known how many times as tall as wide the paper is, [heightForWidth]; otherwise that is found from the corners.
 */
class PageShape(val corners: Corners, val bend: PageBend?, val heightForWidth: Float? = null)

/**
 * How a page that didn't lie flat is bent, so it can be flattened. It is found from what is straight on
 * real paper: its sides and its lines of text. Places are shares of the page's width and height.
 */
class PageBend private constructor(private val down: Field?, private val across: Field?) {

    /** Where in the bent page the content is that belongs at [x], [y] of the flat one. */
    fun source(x: Float, y: Float): Spot = Spot(x + (across?.at(y, x) ?: 0f), y + (down?.at(x, y) ?: 0f))

    /** Something that is straight on paper, as seen in the bent page: a side of it, where [at] is 0 or 1, or a line of text. */
    internal class Line(val points: List<Spot>, val at: Float? = null)

    /** A shift that changes smoothly [along] a line, and evenly from one line to the next. */
    internal class Field(private val terms: DoubleArray, private val fold: Float? = null) {

        fun at(along: Float, line: Float): Float {
            var sum = 0.0
            val shape = shape(along.coerceIn(0f, 1f).toDouble(), fold)
            for (i in shape.indices) sum += shape[i] * (terms[2 * i] + terms[2 * i + 1] * (2 * line - 1))
            return sum.toFloat()
        }

        /** The same bend, moved so that nothing shifts at the two ends of the side at [along]. Every line stays as straight as it was. */
        fun pinned(along: Float): Field {
            val (first, last) = at(along, 0f) to at(along, 1f)
            val moved = terms.copyOf()
            moved[0] -= (first + last) / 2.0
            moved[1] -= (last - first) / 2.0
            return Field(moved, fold)
        }

        /** The largest shift anywhere on the page. */
        val most: Float get() = (0..20).maxOf { i -> max(abs(at(i / 20f, 0f)), abs(at(i / 20f, 1f))) }
    }

    companion object {
        /**
         * Where the corners of the paper really are, and how it is bent between them. [corners] are a first
         * guess, [sides] what [PageFinder.bentSides] saw along them, and [text] places along each line of text,
         * all in the photo. [heightForWidth] tells the shape of the paper between some corners.
         */
        internal fun find(corners: Corners, sides: List<List<Spot>?>, text: List<List<Spot>>, heightForWidth: (Corners) -> Float): PageShape {
            val asItIs = PageShape(corners, null)
            // Cards are stiff. A line printed near the edge of one can look like a side of it that is bent.
            fun isCard(at: Corners): Boolean {
                val tall = heightForWidth(at)
                return sides.count { it == null } >= 3 && abs(max(tall, 1 / tall) / CARD_SHAPE - 1) < 0.03f
            }
            if (sides.all { it == null } && (isCard(corners) || waviness(asItIs, text, level = false) < CURVED_TEXT)) return asItIs
            val before = waviness(asItIs, text)
            if (sides.any { !it.isNullOrEmpty() }) {
                val shape = anchored(corners, sides, text)
                if (isCard(shape.corners)) return asItIs
                if (shape.bend != null && waviness(shape, text) < before + 0.002f) return shape
            }
            // No side that can be followed, or one that is torn rather than bent: the text was straighter before.
            val byText = anchored(corners, sides.mapIndexed { i, side -> if (side == null && i % 2 == 1) null else emptyList() }, text)
            return if (waviness(byText, text) < before * 0.6f) byText else asItIs
        }
        /**
         * The same for one page of an open book, whose [fold] is at its left (0) or right side (1). There the paper is
         * steep and further out nearly flat, so its upper and lower side can look straight although they aren't.
         */
        internal fun findInBook(corners: Corners, fold: Float, sides: List<List<Spot>?>, text: List<List<Spot>>): PageShape {
            val asItIs = PageShape(corners, null)
            val upright = sides.mapIndexed { i, side -> if (i % 2 == 1) null else side ?: emptyList() }
            val tries = listOf(upright, upright.map { side -> side?.let { emptyList() } }).map { anchored(corners, it, text, fold) }
            return (listOf(asItIs) + tries).minBy { waviness(it, text) + if (it === asItIs) 0.0005f else 0f }
        }

        /**
         * How far the words of a usual line of text are from lying level, as a share of the page's height; or if
         * it needn't be [level], from lying on any straight line.
         */
        private fun waviness(shape: PageShape, text: List<List<Spot>>, level: Boolean = true): Float {
            val page = Perspective(shape.corners)
            val lines = text.filter { it.size >= FEWEST_PLACES }.map { line ->
                val places = line.map { place ->
                    val at = page.toPage(place)
                    var y = at.y
                    if (shape.bend != null) repeat(4) { y += at.y - shape.bend.source(at.x, y).y }
                    Spot(at.x, y)
                }
                val (first, last) = places.first() to places.last()
                val slope = if (level) 0f else (last.y - first.y) / (last.x - first.x).coerceAtLeast(0.01f)
                val heights = places.map { it.y - slope * (it.x - first.x) }.sorted()
                heights[heights.size * 9 / 10] - heights[heights.size / 10]
            }.sorted()
            return if (lines.size < FEWEST_LINES) 0f else lines[lines.size / 2]
        }

        /** Finds the bend, puts the corners where it says they are, and finds it again from there. */
        private fun anchored(corners: Corners, sides: List<List<Spot>?>, text: List<List<Spot>>, fold: Float? = null): PageShape {
            val asItIs = PageShape(corners, null)
            val edges = List(4) { i ->
                val (a, b) = corners.list[i] to corners.list[(i + 1) % 4]
                sides[i] ?: List(24) { n -> Spot(a.x + (b.x - a.x) * n / 23, a.y + (b.y - a.y) * n / 23) }
            }
            var at = corners
            repeat(ANCHORINGS) {
                val page = Perspective(at)
                fun line(side: Int): Line? {
                    if (edges[side].isEmpty()) return null
                    val places = edges[side].map(page::toPage)
                    val (near, inside) = if (side == 0 || side == 3) 0f to INSIDE else 1f to -INSIDE
                    // Straight sides were already trimmed together with the corners.
                    val trim = if (sides[side] == null) 0f else inside
                    return Line(places.map { if (side % 2 == 0) Spot(it.x, it.y + trim) else Spot(it.y, it.x + trim) }, near)
                }
                val bend = fit(listOfNotNull(line(0), line(2)) + text.map { Line(it.map(page::toPage)) }, listOfNotNull(line(1), line(3)), fold)
                    ?: return PageShape(at, null)
                if (it == ANCHORINGS - 1) return PageShape(at, bend)
                at = Corners.of(listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f).map { (x, y) -> page.toPhoto(bend.source(x, y)) })
                if (!at.isUsable() || at.area() / corners.area() !in 0.65f..1.4f) return asItIs
            }
            return asItIs
        }

        /**
         * [rows] run from left to right and [columns] from top to bottom; their places are given as
         * (along the line, across it). Null if the page is as good as flat or it can't be told.
         */
        internal fun fit(rows: List<Line>, columns: List<Line>, fold: Float? = null): PageBend? {
            fun useful(lines: List<Line>) = field(lines, null)?.takeIf { it.most in LEAST..MOST }
            // Text doesn't tell where the paper ends, but the outer corners of a book are known.
            val down = field(rows, fold)?.let { if (fold != null && rows.all { row -> row.at == null }) it.pinned(1 - fold) else it }?.takeIf { it.most in LEAST..MOST }
            val across = useful(columns)
            return if (down == null && across == null) null else PageBend(down, across)
        }

        /** The field that makes all these [lines] straight and level, or comes closest. */
        private fun field(lines: List<Line>, fold: Float?): Field? {
            val stiff = if (fold == null) STIFF else STIFF + FOLD_STIFF
            val count = 2 * stiff.size
            val sides = lines.filter { it.at != null }
            val text = lines.filter { it.at == null && it.points.size >= FEWEST_PLACES && it.points.maxOf(Spot::x) - it.points.minOf(Spot::x) > SHORTEST }
            val used = sides + if (text.size >= FEWEST_LINES) text else emptyList()
            if (used.isEmpty()) return null
            // Without sides, text on a part of the page doesn't tell how the rest of it is bent, only how it slopes.
            val reach = used.flatMap { it.points }.map { it.x }.sorted()
            val onlySloping = sides.isEmpty() && reach[reach.size * 19 / 20] - reach[reach.size / 20] < WIDE_TEXT
            val terms = DoubleArray(count)
            val heights = DoubleArray(used.size) { i -> used[i].at?.toDouble() ?: used[i].points.map { it.y }.average() }
            val shapes = used.map { line -> line.points.map { shape(it.x.toDouble(), fold) } }
            val trust = used.map { DoubleArray(it.points.size) { 1.0 } }
            repeat(ROUNDS) {
                val left = Array(count) { DoubleArray(count) }
                val right = DoubleArray(count)
                for ((i, line) in used.withIndex()) {
                    // A side counts as much as several lines of text, however many points it was given in.
                    val weight = if (line.at != null) SIDE_WEIGHT / line.points.size else 1.0 / line.points.size
                    val rows = shapes[i].map { s -> DoubleArray(count) { k -> s[k / 2] * if (k % 2 == 0) 1.0 else 2 * heights[i] - 1 } }
                    val total = trust[i].sum().coerceAtLeast(1e-9)
                    // Where a line of text belongs isn't known, only that all of it belongs at the same height.
                    val mean = DoubleArray(count)
                    var middle = line.at?.toDouble() ?: 0.0
                    if (line.at == null) {
                        for ((n, row) in rows.withIndex()) {
                            for (k in 0 until count) mean[k] += row[k] * trust[i][n] / total
                            middle += line.points[n].y * trust[i][n] / total
                        }
                    }
                    for ((n, row) in rows.withIndex()) {
                        val w = weight * trust[i][n]
                        val off = line.points[n].y - middle
                        for (a in 0 until count) {
                            val ra = row[a] - mean[a]
                            right[a] += w * ra * off
                            for (b in 0 until count) left[a][b] += w * ra * (row[b] - mean[b])
                        }
                    }
                }
                // What nothing is known about stays as it is, and the more wavy a term the less it is believed.
                val all = used.sumOf { if (it.at != null) SIDE_WEIGHT else 1.0 }
                for (k in 0 until count) left[k][k] += all * if (onlySloping && k / 2 >= 2) 1e3 else stiff[k / 2]
                (solve(left, right) ?: return null).copyInto(terms)

                val field = Field(terms, fold)
                for ((i, line) in used.withIndex()) {
                    fun flat(p: Spot) = p.y - field.at(p.x, heights[i].toFloat())
                    val total = trust[i].sum().coerceAtLeast(1e-9)
                    if (line.at == null) heights[i] = line.points.indices.sumOf { flat(line.points[it]) * trust[i][it] } / total
                    for (n in line.points.indices) {
                        val off = (flat(line.points[n]) - heights[i]) / OFF
                        trust[i][n] = 1 / (1 + off * off)
                    }
                }
            }
            return Field(terms, fold)
        }

        /** The first Legendre polynomials on 0..1: level, sloping, arched, and two waves; and how the paper dips into the [fold] of a book. */
        private fun shape(along: Double, fold: Float?): DoubleArray {
            val t = 2 * along - 1
            val waves = doubleArrayOf(1.0, t, (3 * t * t - 1) / 2, (5 * t * t * t - 3 * t) / 2, (35 * t * t * t * t - 30 * t * t + 3) / 8)
            return if (fold == null) waves else waves + exp(-abs(along - fold) / DIP)
        }

        /** How far from the fold the pages of a book rise steeply, as a share of a page. */
        private const val DIP = 0.12
        private const val FOLD_STIFF = 1e-3
        private val STIFF = doubleArrayOf(1e-6, 1e-6, 1e-4, 1e-3, 3e-3)
        /** How often the corners are put where the bend says they are. */
        private const val ANCHORINGS = 4
        /** A hair inside a curved side, so nothing of the background shows. */
        private const val INSIDE = 0.003f
        private const val ROUNDS = 8
        private const val SIDE_WEIGHT = 6.0
        /** Points further off than this are believed less and less: a word read into the wrong line. */
        private const val OFF = 0.003
        private const val FEWEST_LINES = 4
        private const val FEWEST_PLACES = 3
        /** Lines of text that curve more than this share of the page's height are on bent paper. */
        private const val CURVED_TEXT = 0.006f
        /** A line of text shorter than this share of the page says little about its bend. */
        private const val SHORTEST = 0.15f
        /** Text over less than this share of the page's width doesn't tell how all of it is bent. */
        private const val WIDE_TEXT = 0.6f
        private const val LEAST = 0.0025f
        private const val MOST = 0.2f
    }
}

/** Solves [a] x = [b] by elimination, using up both. Null if there is no single answer. */
internal fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
    val n = b.size
    for (c in 0 until n) {
        val pivot = (c until n).maxBy { abs(a[it][c]) }
        if (abs(a[pivot][c]) < 1e-12) return null
        a[c] = a[pivot].also { a[pivot] = a[c] }
        b[c] = b[pivot].also { b[pivot] = b[c] }
        for (r in c + 1 until n) {
            val k = a[r][c] / a[c][c]
            for (j in c until n) a[r][j] -= k * a[c][j]
            b[r] -= k * b[c]
        }
    }
    for (c in n - 1 downTo 0) {
        for (j in c + 1 until n) b[c] -= a[c][j] * b[j]
        b[c] /= a[c][c]
    }
    return b
}
