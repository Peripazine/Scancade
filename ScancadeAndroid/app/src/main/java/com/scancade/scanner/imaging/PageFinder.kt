package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the page, receipt or card in a photo. First roughly, on a small picture: [PageLines] combines the clearest
 * straight lines into shapes, and areas are cut out in several ways and at many levels (one fixed level isn't enough: a
 * shadow across the page would split it in two). [PageSigns] tells which of them is the page, if there is one at all.
 * Then precisely: each side is laid along the edge seen in the larger picture, and the corners are where the sides
 * meet. That also makes it right for a card, whose own corners are rounded off.
 */
internal object PageFinder {

    /**
     * [colours] are the photo's pixels, row by row. Null when nothing looks like a page. It is rather where it was a
     * moment [before] than somewhere else that is equally likely.
     */
    fun find(colours: IntArray, w: Int, h: Int, before: Corners? = null): Corners? = find(colours, w, h, ROUGH_DIM, LEVELS, before)

    /** The same for what the camera sees right now, several times a second: less thorough, but quick. */
    fun follow(colours: IntArray, w: Int, h: Int, before: Corners?): Corners? = find(colours, w, h, QUICK_DIM, QUICK_LEVELS, before)

    private fun find(colours: IntArray, w: Int, h: Int, roughDim: Int, levels: Int, before: Corners?): Corners? {
        val shrink = max(1, (max(w, h) / roughDim.toFloat()).roundToInt())
        if (min(w, h) / shrink < NARROWEST) return null
        val small = Picture(colours, w, h).shrunk(shrink)
        val rough = roughly(small, levels, before) ?: return null
        // Looked for from just inside: a page may have a thin shadow around it, and its outer edge is no side.
        val (corners, precise) = SideFinder(Picture(colours, w, h)).improve(rough, rough.trimmed(0.004f))
        return corners.trimmed(if (precise) 0.004f else 0.008f).insidePhoto().withRim(rough)
    }

    /**
     * The edge of the paper along each side between [corners], as places in the photo, also where it is
     * curved. Null for a side that is straight, and empty for one that can't be followed.
     */
    fun bentSides(colours: IntArray, w: Int, h: Int, corners: Corners): List<List<Spot>?> =
        SideFinder(Picture(colours, w, h)).bentSides(corners)

    /** Where the page runs off the photo it ends at the photo's own rim: no edge was looked for there, and nothing is trimmed. */
    private fun Corners.withRim(rough: Corners): Corners {
        fun rim(at: Float) = if (at < RIM) 0f else if (at > 1 - RIM) 1f else null
        fun side(a: Float, b: Float) = rim(a)?.takeIf { it == rim(b) }
        val (at, was) = list.toMutableList() to rough.list
        for (i in 0..3) {
            val k = (i + 1) % 4
            side(was[i].x, was[k].x)?.let { x -> for (n in listOf(i, k)) at[n] = at[n].copy(x = x) }
            side(was[i].y, was[k].y)?.let { y -> for (n in listOf(i, k)) at[n] = at[n].copy(y = y) }
        }
        return Corners.of(at)
    }

    private fun Corners.insidePhoto() = Corners.of(list.map { Spot(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) })

    private fun roughly(photo: Picture, levels: Int, before: Corners?): Corners? {
        val signs = PageSigns(photo)
        var best: Corners? = null
        var most = Float.NEGATIVE_INFINITY
        var isPage = false
        for (shape in shapes(photo, levels) + listOfNotNull(before?.fromTopLeft(photo.w, photo.h))) {
            val seen = signs.of(shape)
            val score = signs.score(seen) + if (before != null && shape.isNear(before)) STAYS else 0f
            if (score > most) {
                most = score
                best = shape
                isPage = signs.sure(seen) > LEAST
            }
        }
        return if (isPage) best?.let(signs::toRim)?.fromTopLeft(photo.w, photo.h) else null
    }

    /** Everything with four sides that might be the page. */
    fun shapes(photo: Picture, levels: Int): List<Corners> {
        val light = IntArray(photo.size) { luminance(photo.colours[it]) }
        val steps = steps(photo)
        val lines = PageLines(photo, LINES)
        val areas = areas(photo, light, levels, lighter = true) +
            // A dark book on a light table.
            areas(photo, light, levels, lighter = false) +
            // A coloured cover can be as bright as the background, but not of the same colour.
            areas(photo, unlikeTheEdge(photo), levels, lighter = true) +
            // White paper on a white sheet: only a faint line around it tells them apart.
            walledOff(photo, steps, levels) +
            // On a patterned cloth there are lines everywhere, but none across the page.
            evenAreas(photo, steps, levels)
        return lines.shapes(KEPT).map { it.first } + lines.between(ENDED) + areas.map(lines::snapped)
    }

    private fun Corners.isNear(other: Corners): Boolean {
        val (mine, others) = list to other.list
        return mine.indices.all { abs(mine[it].x - others[it].x) < 0.05f && abs(mine[it].y - others[it].y) < 0.05f }
    }

    private fun areas(photo: Picture, values: IntArray, levels: Int, lighter: Boolean): List<Corners> =
        levels(values, levels).mapAtOnce { level ->
            areas(photo.w, photo.h, BooleanArray(photo.size) { if (lighter) values[it] > level else values[it] < level })
        }.flatten()

    /** Levels to cut at: some share out the pixels evenly, others the range of values, so that a small page gets its own. */
    private fun levels(values: IntArray, count: Int): List<Int> {
        // Counted instead of sorted: they all lie between 0 and 255.
        val often = IntArray(256)
        for (value in values) often[value]++
        fun at(share: Float): Int {
            var left = ((values.size - 1) * share).toInt()
            return often.indices.first { value -> left -= often[value]; left < 0 }
        }
        val (low, high) = at(0.02f) to at(0.98f)
        return (1..count).flatMap { listOf(at(it / (count + 1f)), low + (high - low) * it / (count + 1)) }.distinct()
    }

    /**
     * What can't be reached from the edge of the photo without crossing a line. This keeps a card with
     * pictures in many colours in one piece, even if some of them look like the background.
     */
    private fun walledOff(photo: Picture, steps: IntArray, levels: Int): List<Corners> {
        val (w, h) = photo.w to photo.h
        return levels(steps, levels).mapAtOnce { level ->
            val outside = BooleanArray(photo.size)
            val queue = queue(photo.size)
            var tail = 0
            fun visit(i: Int) {
                if (!outside[i] && steps[i] <= level) {
                    outside[i] = true
                    queue[tail++] = i
                }
            }
            for (x in 0 until w) { visit(x); visit((h - 1) * w + x) }
            for (y in 0 until h) { visit(y * w); visit(y * w + w - 1) }
            var head = 0
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                if (x > 0) visit(i - 1)
                if (x < w - 1) visit(i + 1)
                if (i >= w) visit(i - w)
                if (i < photo.size - w) visit(i + w)
            }
            for (i in outside.indices) outside[i] = !outside[i]
            areas(w, h, outside)
        }.flatten()
    }

    /** Areas without a line through them, print aside. */
    private fun evenAreas(photo: Picture, steps: IntArray, levels: Int): List<Corners> =
        levels(steps, levels).mapAtOnce { level ->
            areas(photo.w, photo.h, BooleanArray(photo.size) { steps[it] <= level })
        }.flatten()

    /** How alike opposite sides are, from 0 to 1. Seen at an angle the far side of a page is shorter, but not by half. */
    private fun evenness(shape: Corners, w: Int, h: Int): Float {
        val sides = List(4) { i ->
            val a = shape.list[i]
            val b = shape.list[(i + 1) % 4]
            hypot((a.x - b.x) * w, (a.y - b.y) * h).coerceAtLeast(1f)
        }
        fun alike(a: Float, b: Float) = min(a, b) / max(a, b)
        return min(alike(sides[0], sides[2]), alike(sides[1], sides[3]))
    }

    /** How far each pixel's colour is from the colour along the edge of the photo, which is usually the background. */
    private fun unlikeTheEdge(photo: Picture): IntArray {
        val edge = rim(photo)
        val usual = IntArray(3) { k -> edge.map { photo.channel(it, k) }.sorted()[edge.size / 2] }
        return IntArray(photo.size) { i -> (0..2).sumOf { k -> abs(photo.channel(i, k) - usual[k]) } / 3 }
    }

    private fun rim(photo: Picture): List<Int> {
        val (w, h) = photo.w to photo.h
        val rim = max(1, min(w, h) / 40)
        return (0 until photo.size).filter { i -> i % w < rim || i % w >= w - rim || i / w < rim || i / w >= h - rim }
    }

    /** How much the colour changes around each pixel; nothing at the very edge of the photo. */
    private fun steps(photo: Picture): IntArray {
        val (w, h) = photo.w to photo.h
        val step = IntArray(photo.size) { i ->
            val x = i % w
            val y = i / w
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) 0 else {
                (0..2).maxOf { k ->
                    val across = abs(photo.channel(i + 1, k) - photo.channel(i - 1, k))
                    val down = abs(photo.channel(i + w, k) - photo.channel(i - w, k))
                    max(across, down)
                }
            }
        }
        // A line one pixel thin could be slipped through diagonally.
        return IntArray(photo.size) { i ->
            val x = i % w
            max(step[i], max(if (x < w - 1) step[i + 1] else 0, if (i < photo.size - w) step[i + w] else 0))
        }
    }

    /** A list of pixels to work through, one for each thread: it would be a new one for every level otherwise. */
    private val queues = ThreadLocal<IntArray>()

    private fun queue(size: Int): IntArray = queues.get()?.takeIf { it.size >= size } ?: IntArray(size).also(queues::set)

    /** The largest areas with a page's shape, made of the pixels that are [left]. Each is crossed off when it has been seen. */
    private fun areas(w: Int, h: Int, left: BooleanArray): List<Corners> {
        val queue = queue(w * h)
        val found = ArrayList<Pair<Corners, Int>>()
        for (start in left.indices) {
            if (!left[start]) continue
            var count = 0
            var tail = 0
            queue[tail++] = start
            left[start] = false
            while (count < tail) {
                val i = queue[count++]
                val x = i % w
                fun visit(n: Int) {
                    if (left[n]) {
                        left[n] = false
                        queue[tail++] = n
                    }
                }
                if (x > 0) visit(i - 1)
                if (x < w - 1) visit(i + 1)
                if (i >= w) visit(i - w)
                if (i < left.size - w) visit(i + w)
            }
            if (count < left.size * SMALLEST) continue
            val corners = fourSides(queue, count, w, h) ?: continue
            // A real page fills most of the shape between its corners; a lamp's glow doesn't.
            val filled = count / (corners.area() * w * h).coerceAtLeast(1f)
            if (corners.isUsable() && corners.area() in SMALLEST..0.97f && filled > 0.55f && evenness(corners, w, h) > 0.5f) found += corners to count
        }
        return found.sortedByDescending { it.second }.take(2).map { it.first }
    }

    /**
     * The four-sided shape that fits most closely around an area: its outline without dents, of which
     * the side that matters least is taken away until four are left, its neighbours then running on
     * until they meet. Cut-off and rounded corners are completed that way.
     */
    private fun fourSides(pixels: IntArray, count: Int, w: Int, h: Int): Corners? {
        val first = IntArray(h) { w }
        val last = IntArray(h) { -1 }
        for (k in 0 until count) {
            val y = pixels[k] / w
            val x = pixels[k] % w
            if (x < first[y]) first[y] = x
            if (x > last[y]) last[y] = x
        }
        val points = ArrayList<Point>()
        for (y in 0 until h) if (last[y] >= 0) {
            for (edge in y..y + 1) {
                points += Point(first[y].toDouble(), edge.toDouble())
                points += Point(last[y] + 1.0, edge.toDouble())
            }
        }
        val shape = outline(points).toMutableList()
        while (shape.size > 4) {
            var best = -1
            var bestArea = Double.MAX_VALUE
            var bestPoint: Point? = null
            for (i in shape.indices) {
                val a = shape[(i - 1).mod(shape.size)]
                val b = shape[i]
                val c = shape[(i + 1) % shape.size]
                val d = shape[(i + 2) % shape.size]
                val meet = beyond(a, b, d, c) ?: continue
                val area = abs(turn(b, meet, c)) / 2
                if (area < bestArea) {
                    best = i
                    bestArea = area
                    bestPoint = meet
                }
            }
            val point = bestPoint ?: return null
            shape[best] = point
            shape.removeAt((best + 1) % shape.size)
        }
        if (shape.size < 4) return null
        return Corners.of(shape.map { Spot((it.x / w).toFloat(), (it.y / h).toFloat()) }).fromTopLeft(w, h)
    }

    /** The same shape, beginning with the corner nearest the top left of a photo of [w] x [h]. */
    private fun Corners.fromTopLeft(w: Int, h: Int): Corners = turned(-list.indices.minBy { list[it].x * w + list[it].y * h })

    /** Clockwise on the screen, without points that lie on a straight side. */
    private fun outline(points: List<Point>): List<Point> {
        val sorted = points.sortedWith { a, b -> if (a.x != b.x) a.x.compareTo(b.x) else a.y.compareTo(b.y) }
        fun half(from: List<Point>): List<Point> {
            val out = ArrayList<Point>()
            for (p in from) {
                while (out.size >= 2 && turn(out[out.size - 2], out.last(), p) <= 0) out.removeAt(out.lastIndex)
                out += p
            }
            return out.dropLast(1)
        }
        return half(sorted) + half(sorted.asReversed())
    }

    private const val ROUGH_DIM = 240
    private const val LEVELS = 4
    /** The same for what the camera sees right now. */
    private const val QUICK_DIM = 200
    private const val QUICK_LEVELS = 3
    /** So many of the clearest lines are combined, and so many of the shapes they make are looked at more closely. */
    private const val LINES = 30
    private const val KEPT = 30
    /** The same for shapes with only two straight sides. */
    private const val ENDED = 8
    /** Below this a shape is more likely something else, and a frame to drag is better. */
    private const val LEAST = -1f
    /** How much better another shape has to be than the one where the page was a moment before. */
    private const val STAYS = 0.6f
    /** Closer to the photo's own rim than this, a side lies on it. */
    private const val RIM = 0.006f
    /** Fewer pixels than this across the small picture show no page. */
    private const val NARROWEST = 8
    /** Share of the photo that a page or card takes up at least. */
    private const val SMALLEST = 0.05f
}

/** Lays each side of a page exactly along the edge it roughly follows. */
private class SideFinder(private val photo: Picture) {

    private class Line(val a: Point, val b: Point)

    /** The corners, and whether every side was found precisely. */
    fun improve(rough: Corners, start: Corners): Pair<Corners, Boolean> {
        val points = start.list.map { Point(it.x.toDouble() * photo.w, it.y.toDouble() * photo.h) }
        var precise = true
        val sides = List(4) { i ->
            val side = Line(points[i], points[(i + 1) % 4])
            if (isRim(rough.list[i], rough.list[(i + 1) % 4])) side else along(side, NEAR) ?: along(side, FAR) ?: side.also { precise = false }
        }
        val corners = List(4) { i ->
            val before = sides[(i + 3) % 4]
            val meet = crossing(before.a, before.b, sides[i].a, sides[i].b) ?: return rough to false
            Spot((meet.x / photo.w).toFloat(), (meet.y / photo.h).toFloat())
        }
        val better = Corners.of(corners)
        val change = better.area() / rough.area()
        return if (better.isUsable() && change in 0.8f..1.2f) better to precise else rough to false
    }

    private fun isRim(a: Spot, b: Spot) = max(a.x, b.x) < 0.006f || max(a.y, b.y) < 0.006f || min(a.x, b.x) > 0.994f || min(a.y, b.y) > 0.994f

    fun bentSides(corners: Corners): List<List<Spot>?> {
        val points = corners.list.map { Point(it.x.toDouble() * photo.w, it.y.toDouble() * photo.h) }
        return listOf(0, 1, 2, 3).mapAtOnce { i ->
            val side = Line(points[i], points[(i + 1) % 4])
            val line = along(side, NEAR)
            val edge = if (line != null && isClear(line)) emptyList() else follow(side)
            if (if (edge.isEmpty()) line != null else isStraight(edge)) null else edge.takeIf { it.isNotEmpty() && bendsOneWay(it) }.orEmpty().map { Spot((it.x / photo.w).toFloat(), (it.y / photo.h).toFloat()) }
        }
    }

    /**
     * The edge of the paper near [side], which may be curved: the clearest way from one end to the other
     * that never jumps, smoothed. Empty if that isn't an edge nearly all along, as with torn paper.
     */
    private fun follow(side: Line): List<Point> {
        val dx = side.b.x - side.a.x
        val dy = side.b.y - side.a.y
        val length = hypot(dx, dy)
        if (length < 40) return emptyList()
        val (ux, uy) = dx / length to dy / length
        val (outX, outY) = uy to -ux
        val reach = (max(photo.w, photo.h) * CURVED).roundToInt()
        val width = 2 * reach + 1
        fun share(n: Int) = 0.02f + 0.96f * n / (SAMPLES - 1)
        val seen = Array(SAMPLES) { n ->
            val x = side.a.x + dx * share(n)
            val y = side.a.y + dy * share(n)
            FloatArray(width) { k ->
                var step = 0f
                for (s in -2..2 step 2) {
                    val px = x + ux * s + outX * (k - reach)
                    val py = y + uy * s + outY * (k - reach)
                    step += photo.difference((px - outX * 1.5).toFloat(), (py - outY * 1.5).toFloat(), (px + outX * 1.5).toFloat(), (py + outY * 1.5).toFloat())
                }
                step / 3
            }
        }
        val usual = seen.flatMap { it.asIterable() }.sorted().let { it[it.size / 2] }
        fun strength(n: Int, k: Int) = (seen[n][k] - usual * 1.5f - 2f).coerceIn(0f, STRONG) * (1 - 0.15f * abs(k - reach) / reach)

        val best = Array(SAMPLES) { FloatArray(width) }
        val from = Array(SAMPLES) { IntArray(width) }
        for (n in 0 until SAMPLES) for (k in 0 until width) {
            var most = if (n == 0) 0f else Float.NEGATIVE_INFINITY
            if (n > 0) for (j in max(0, k - STEEPEST)..min(width - 1, k + STEEPEST)) {
                val score = best[n - 1][j] - abs(j - k) * 1.5f
                if (score > most) {
                    most = score
                    from[n][k] = j
                }
            }
            best[n][k] = most + strength(n, k)
        }
        val way = IntArray(SAMPLES)
        way[SAMPLES - 1] = (0 until width).maxBy { best[SAMPLES - 1][it] }
        for (n in SAMPLES - 1 downTo 1) way[n - 1] = from[n][way[n]]

        val clear = (0 until SAMPLES).filter { strength(it, way[it]) > 1f }
        if (clear.size < SAMPLES * 0.75f) return emptyList()
        val places = clear.map { share(it).toDouble() to way[it] - reach + middle(seen[it], way[it], 3) }
        val curve = smooth(places) ?: return emptyList()
        if (places.count { (t, d) -> abs(curve(t) - d) < 2 } < SAMPLES * 0.7f) return emptyList()
        // What lies between the straight line and the curve has to be background if the curve runs inside, and paper if outside.
        fun colour(n: Int, d: Double) = photo.around(side.a.x + dx * share(n) + outX * d, side.a.y + dy * share(n) + outY * d)
        var wrong = 0
        var asked = 0
        for (n in 0 until SAMPLES) {
            val at = curve(share(n).toDouble())
            if (abs(at) < 4) continue
            val between = colour(n, at / 2) ?: continue
            val paper = colour(n, min(at, 0.0) - 6) ?: continue
            val background = colour(n, max(at, 0.0) + 12) ?: continue
            fun apart(a: IntArray, b: IntArray) = (0..2).sumOf { abs(a[it] - b[it]) }
            asked++
            if ((apart(between, background) > apart(between, paper)) == (at < 0)) wrong++
        }
        if (wrong > asked * 0.35f) return emptyList()
        val shadow = shadowWidth { n, d ->
            val at = curve(share(n).toDouble()) + d
            photo.brightness((side.a.x + dx * share(n) + outX * at).toFloat(), (side.a.y + dy * share(n) + outY * at).toFloat())
        }
        return List(SAMPLES) { n ->
            val at = curve(share(n).toDouble()) - shadow
            Point(side.a.x + dx * share(n) + outX * at, side.a.y + dy * share(n) + outY * at)
        }
    }

    /** Whether there is an edge right on this line nearly all along. Beside a bent side there is one only here and there. */
    private fun isClear(line: Line): Boolean {
        val dx = line.b.x - line.a.x
        val dy = line.b.y - line.a.y
        val length = hypot(dx, dy)
        val (outX, outY) = dy / length to -dx / length
        return (0 until SAMPLES).count { n ->
            val t = FIRST + (1 - 2 * FIRST) * n / (SAMPLES - 1)
            val steps = FloatArray(13) { k -> step(line.a.x + dx * t + outX * (k - 6), line.a.y + dy * t + outY * (k - 6), outX, outY) }
            steps.max() > 8 && abs(middle(steps, 6, 5)) < 1.2
        } > SAMPLES * 0.8f
    }

    /** How much the colour changes from just inside a place to just outside of it. */
    private fun step(x: Double, y: Double, outX: Double, outY: Double): Float =
        photo.difference((x - outX * 1.5).toFloat(), (y - outY * 1.5).toFloat(), (x + outX * 1.5).toFloat(), (y + outY * 1.5).toFloat())

    /** How far the middle of an edge is from [at], looking [within] so many pixels on both sides. */
    private fun middle(steps: FloatArray, at: Int, within: Int): Double {
        val near = max(0, at - within)..min(steps.size - 1, at + within)
        val faint = near.maxOf { steps[it] } * 0.4f
        var sum = 0.0
        var all = 1e-6
        for (k in near) {
            val weight = (steps[k] - faint).coerceAtLeast(0f).toDouble()
            sum += weight * (k - at)
            all += weight
        }
        return sum / all
    }
    /** How far each of these places is beside the line from the first to the last of them. */
    private fun beside(edge: List<Point>): List<Double> {
        val (a, b) = edge.first() to edge.last()
        val length = hypot(b.x - a.x, b.y - a.y)
        return edge.map { ((it.x - a.x) * (b.y - a.y) - (it.y - a.y) * (b.x - a.x)) / length }
    }

    /** Whether none of these places is more than a pixel or two beside the line through them. The ends of a card are round. */
    private fun isStraight(edge: List<Point>): Boolean {
        val middle = beside(edge.subList(edge.size / 12, edge.size - edge.size / 12))
        return middle.max() - middle.min() < max(STRAIGHT, hypot(edge.last().x - edge.first().x, edge.last().y - edge.first().y) * 0.004)
    }

    /** Paper that curls up forms one arch. An edge that goes in and out is more likely torn. */
    private fun bendsOneWay(edge: List<Point>): Boolean {
        val beside = beside(edge)
        return min(abs(beside.max()), abs(beside.min())) < 0.2 * max(abs(beside.max()), abs(beside.min()))
    }

    /** A smooth curve through most of the points: a polynomial of the fourth degree. */
    private fun smooth(points: List<Pair<Double, Double>>): ((Double) -> Double)? {
        var terms = DoubleArray(5)
        fun at(t: Double): Double = terms.foldRight(0.0) { term, sum -> sum * (2 * t - 1) + term }
        repeat(6) { round ->
            val left = Array(5) { DoubleArray(5) }
            val right = DoubleArray(5)
            for ((t, d) in points) {
                val off = if (round == 0) 0.0 else (d - at(t)) / 2
                val trust = 1 / (1 + off * off)
                val powers = DoubleArray(5).also { it[0] = 1.0; for (k in 1..4) it[k] = it[k - 1] * (2 * t - 1) }
                for (a in 0..4) {
                    right[a] += trust * powers[a] * d
                    for (b in 0..4) left[a][b] += trust * powers[a] * powers[b]
                }
            }
            for (k in 0..4) left[k][k] += 1e-6 * points.size
            terms = solve(left, right) ?: return null
        }
        return ::at
    }

    /**
     * The straight edge close to [side], or null if there isn't one, as along curled or torn paper.
     * [within] says how far to look, as a share of the photo.
     */
    private fun along(side: Line, within: Float): Line? {
        val dx = side.b.x - side.a.x
        val dy = side.b.y - side.a.y
        val length = hypot(dx, dy)
        if (length < 40) return null
        val (ux, uy) = dx / length to dy / length
        // The corners go clockwise, so this points out of the page.
        val (outX, outY) = uy to -ux
        val reach = (max(photo.w, photo.h) * within).roundToInt().coerceAtLeast(4)
        val width = 2 * reach + 1
        fun share(n: Int) = FIRST + (1 - 2 * FIRST) * n / (SAMPLES - 1)

        /** How clear an edge each sample sees at each distance from the rough side. */
        val seen = Array(SAMPLES) { n ->
            val x = side.a.x + dx * share(n)
            val y = side.a.y + dy * share(n)
            FloatArray(width) { k ->
                val d = k - reach
                var step = 0f
                for (s in -2..2 step 2) {
                    val px = x + ux * s + outX * d
                    val py = y + uy * s + outY * d
                    step += photo.difference((px - outX * 1.5).toFloat(), (py - outY * 1.5).toFloat(), (px + outX * 1.5).toFloat(), (py + outY * 1.5).toFloat())
                }
                step / 3
            }
        }
        val usual = seen.flatMap { it.asIterable() }.sorted().let { it[it.size / 2] }
        fun strength(n: Int, at: Double): Float {
            val k = at.roundToInt() + reach
            return if (k !in 0 until width) 0f else (seen[n][k] - usual * 1.5f - 2f).coerceIn(0f, STRONG)
        }

        var best = 0f
        var from = 0
        var to = 0
        for (i in -reach..reach) for (j in -reach..reach) {
            var sum = 0f
            for (n in 0 until SAMPLES) sum += strength(n, i + (j - i) * n / (SAMPLES - 1.0))
            // Of edges that are equally clear, one close to the rough side; rather a bit inside than a shadow outside.
            sum *= 1 - (if (i + j > 0) 0.25f else 0.1f) * (abs(i) + abs(j)) / (2 * reach)
            if (sum > best) {
                best = sum
                from = i
                to = j
            }
        }

        val shadow = shadowWidth { n, d ->
            val at = from + (to - from) * n / (SAMPLES - 1.0) + d
            photo.brightness((side.a.x + dx * share(n) + outX * at).toFloat(), (side.a.y + dy * share(n) + outY * at).toFloat())
        }
        from -= shadow
        to -= shadow

        // A straight line through what the samples see right there, to a fraction of a pixel.
        val places = (0 until SAMPLES).mapNotNull { n ->
            val at = from + (to - from) * n / (SAMPLES - 1.0)
            val near = at.roundToInt() - 2..at.roundToInt() + 2
            val weight = near.sumOf { strength(n, it.toDouble()).toDouble() }
            // Not if this sample sees a clearer edge somewhere else: then the side isn't straight here.
            val clearest = (-reach..reach).maxOf { strength(n, it.toDouble()) }
            if (near.maxOf { strength(n, it.toDouble()) } < max(1f, clearest * 0.6f)) null
            else n to near.sumOf { it * strength(n, it.toDouble()).toDouble() } / weight
        }
        // All along the side: a curve touches a straight line too, but only in one part.
        if ((0 until PARTS).any { part -> places.count { it.first * PARTS / SAMPLES == part } < SAMPLES / PARTS * ENOUGH }) return null
        val meanT = places.sumOf { share(it.first).toDouble() } / places.size
        val meanD = places.sumOf { it.second } / places.size
        val slope = places.sumOf { (share(it.first) - meanT) * (it.second - meanD) } / places.sumOf { (share(it.first) - meanT) * (share(it.first) - meanT) }
        fun end(t: Double): Point {
            val d = meanD + slope * (t - meanT)
            return Point(side.a.x + dx * t + outX * d, side.a.y + dy * t + outY * d)
        }
        return Line(end(0.0), end(1.0))
    }

    /**
     * A page that lies a little above the table has a thin shadow beside it, and its outer edge can be as
     * clear as that of the page. This is how far the page's own edge is further in, or 0 if there is no such
     * shadow. [brightness] is asked for a sample and a distance from the edge that was found.
     */
    private fun shadowWidth(brightness: (Int, Int) -> Float?): Int {
        val widest = (max(photo.w, photo.h) * 0.016f).roundToInt()
        fun usual(d: Int): Float? = (0 until SAMPLES).mapNotNull { brightness(it, d) }.sorted().let { if (it.size < SAMPLES / 2) null else it[it.size / 2] }
        val table = usual(4) ?: return 0
        val across = (1..widest + 4).map { usual(-it) ?: return 0 }
        val darkest = (0 until widest).minBy { across[it] }
        if (across[darkest] > table * 0.85f) return 0
        // It begins right at the edge. Where there is paper first, it is a line of text or the picture on a card.
        if ((0 until darkest).any { across[it] > table * if (it < 4) 1.1f else 0.95f }) return 0
        val end = (darkest until widest).maxBy { across[it + 2] - across[it] }
        return if (across[end + 3] > across[darkest] * 1.3f) end + 2 else 0
    }

    private companion object {
        const val NEAR = 0.02f
        const val FAR = 0.03f
        /** How far a curved edge may lie from the straight line between its ends. */
        const val CURVED = 0.08f
        /** Pixels that a straight edge may seem to bend, from noise alone. */
        const val STRAIGHT = 2.0
        /** How many pixels it may move from one sample to the next. */
        const val STEEPEST = 4
        const val SAMPLES = 48
        /** The ends are left out: a card is round there, and paper often bent. */
        const val FIRST = 0.1f
        const val STRONG = 24f
        /** The side is checked in this many parts, and each needs this share of its samples on the line. */
        const val PARTS = 4
        const val ENOUGH = 0.5f
    }
}

/** A photo's pixels, row by row. */
internal class Picture(val colours: IntArray, val w: Int, val h: Int) {

    val size get() = w * h

    /** Red (0), green (1) or blue (2) of a pixel. */
    fun channel(i: Int, k: Int): Int = (colours[i] shr (16 - 8 * k)) and 0xFF

    /** The largest difference in red, green or blue between two places; 0 outside the photo. */
    fun difference(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        if (!holds(x1, y1) || !holds(x2, y2)) return 0f
        val a = y1.toInt() * w + x1.toInt()
        val b = y2.toInt() * w + x2.toInt()
        return max(abs(channel(a, 0) - channel(b, 0)), max(abs(channel(a, 1) - channel(b, 1)), abs(channel(a, 2) - channel(b, 2)))).toFloat()
    }

    /** The average colour of a small square, or null where that isn't all in the photo. */
    fun around(x: Double, y: Double): IntArray? {
        val (cx, cy) = x.toInt() to y.toInt()
        if (cx < 1 || cy < 1 || cx >= w - 1 || cy >= h - 1) return null
        return IntArray(3) { k -> (-1..1).sumOf { dy -> (-1..1).sumOf { dx -> channel((cy + dy) * w + cx + dx, k) } } / 9 }
    }

    /** Null outside the photo. */
    fun brightness(x: Float, y: Float): Float? = if (holds(x, y)) luminance(colours[y.toInt() * w + x.toInt()]).toFloat() else null

    private fun holds(x: Float, y: Float) = x >= 0 && y >= 0 && x < w && y < h

    /** [times] smaller, with every new pixel the average of the ones it replaces. */
    fun shrunk(times: Int): Picture {
        if (times == 1) return this
        val (sw, sh) = w / times to h / times
        val n = (times * times).toFloat()
        val out = IntArray(sw * sh) { i ->
            var red = 0
            var green = 0
            var blue = 0
            for (y in i / sw * times until (i / sw + 1) * times) for (x in i % sw * times until (i % sw + 1) * times) {
                val pixel = colours[y * w + x]
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
            }
            colour(red / n, green / n, blue / n)
        }
        return Picture(out, sw, sh)
    }
}

private class Point(val x: Double, val y: Double)

/** More than zero when the way from [a] over [b] to [c] turns right on the screen. */
private fun turn(a: Point, b: Point, c: Point): Double = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)

/** Where the lines through two pairs of points cross, or null if they are as good as parallel. */
private fun crossing(a: Point, b: Point, c: Point, d: Point): Point? {
    val (rx, ry) = b.x - a.x to b.y - a.y
    val (sx, sy) = d.x - c.x to d.y - c.y
    val cross = rx * sy - ry * sx
    if (abs(cross) < 1e-3 * hypot(rx, ry) * hypot(sx, sy)) return null
    val t = ((c.x - a.x) * sy - (c.y - a.y) * sx) / cross
    return Point(a.x + rx * t, a.y + ry * t)
}

/** The same, but only if they meet past [b] and past [d]. */
private fun beyond(a: Point, b: Point, c: Point, d: Point): Point? = crossing(a, b, c, d)?.takeIf { p ->
    (p.x - b.x) * (b.x - a.x) + (p.y - b.y) * (b.y - a.y) >= 0 && (p.x - d.x) * (d.x - c.x) + (p.y - d.y) * (d.y - c.y) >= 0
}