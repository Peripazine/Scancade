package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * What speaks for and against a shape being the page in a small picture, each as a number from about 0 to 1: how clear its
 * sides are, whether they run on past the corners, how it is inside and outside, how large and how square it is.
 */
internal class PageSigns(private val photo: Picture) {

    private val w = photo.w
    private val h = photo.h

    /** How far past a corner a side is looked for: not as far on a small card. */
    private fun past(length: Float) = max(5f, min(length * 0.12f, max(w, h) * 0.07f))

    private val inner = Array(SIDES * PIECES) { FloatArray(3) }
    private val outer = Array(SIDES * PIECES) { FloatArray(3) }
    private val seen = IntArray(SIDES * PIECES)
    private val one = FloatArray(3)
    private val two = FloatArray(3)

    /** The average colour of a strip along both sides of a line; how many places of it are in the photo. (outX, outY) points to the second. */
    private fun strips(ax: Float, ay: Float, bx: Float, by: Float, outX: Float, outY: Float, first: FloatArray, second: FloatArray): Int {
        first.fill(0f)
        second.fill(0f)
        val length = hypot(bx - ax, by - ay)
        val count = length.toInt().coerceIn(1, 14)
        var n = 0
        var all = 0
        for (k in 0 until count) {
            val t = (k + 0.5f) / count
            val x = ax + (bx - ax) * t
            val y = ay + (by - ay) * t
            // A side may lie close to the photo's rim: then only the pixels right beside it are seen.
            if (x - 1.5f * abs(outX) < 0 || y - 1.5f * abs(outY) < 0 || x + 1.5f * abs(outX) >= w || y + 1.5f * abs(outY) >= h) continue
            n++
            var d = 1.5f
            while (d < 4f && x - d * abs(outX) >= 0 && y - d * abs(outY) >= 0 && x + d * abs(outX) < w && y + d * abs(outY) < h) {
                all++
                val a = photo.colours[(y - outY * d).toInt() * w + (x - outX * d).toInt()]
                val b = photo.colours[(y + outY * d).toInt() * w + (x + outX * d).toInt()]
                for (c in 0..2) {
                    val shift = 16 - 8 * c
                    first[c] += ((a shr shift) and 0xFF).toFloat()
                    second[c] += ((b shr shift) and 0xFF).toFloat()
                }
                d += 1f
            }
        }
        if (n > 0) for (c in 0..2) {
            first[c] /= all
            second[c] /= all
        }
        return if (n * 2 >= count) n else 0
    }

    private fun apart(a: FloatArray, b: FloatArray) = max(abs(a[0] - b[0]), max(abs(a[1] - b[1]), abs(a[2] - b[2])))

    /** How clear a side is so far, from 0 to 1; below 0 if it lies on the photo's rim. */
    private fun clear(s: Int): Float {
        var sum = 0f
        var n = 0
        for (i in s * PIECES until (s + 1) * PIECES) if (seen[i] > 0) {
            n++
            sum += clear(inner[i], outer[i])
        }
        return if (n * 2 < PIECES) -1f else sum / n
    }

    private fun clear(a: FloatArray, b: FloatArray) = ((apart(a, b) - 3f) / 9f).coerceIn(0f, 1f)

    /**
     * Curled paper has a curved edge between two good corners. Where a side can't be seen but both next to it can, it is
     * looked for along curves, too, and the clearest is taken instead. Returns how much that one is curved, from 0 to 1.
     */
    private fun bend(points: List<Spot>, s: Int): Float {
        val straight = clear(s)
        if (straight < 0 || straight > 0.7f || min(clear((s + 3) % 4), clear((s + 1) % 4)) < 0.5f) return 0f
        val ax = points[s].x * w
        val ay = points[s].y * h
        val dx = points[(s + 1) % 4].x * w - ax
        val dy = points[(s + 1) % 4].y * h - ay
        /** Along the curve that is [sag] of the side's length away in its middle. Returns how many pieces are in the photo. */
        fun along(sag: Float, look: (Int, FloatArray, FloatArray, Int) -> Unit): Int {
            var n = 0
            fun x(t: Float) = ax + dx * t + dy * sag * 4 * t * (1 - t)
            fun y(t: Float) = ay + dy * t - dx * sag * 4 * t * (1 - t)
            for (p in 0 until PIECES) {
                val from = 0.06f + 0.88f * p / PIECES
                val to = 0.06f + 0.88f * (p + 1) / PIECES
                val (x1, y1) = x(from) to y(from)
                val (x2, y2) = x(to) to y(to)
                val length = hypot(x2 - x1, y2 - y1).coerceAtLeast(1f)
                val count = strips(x1, y1, x2, y2, (y2 - y1) / length, -(x2 - x1) / length, one, two)
                if (count > 0) n++
                look(p, one, two, count)
            }
            return n
        }
        var best = straight + 0.2f
        var bent = 0
        for (k in -BENDS..BENDS) if (k != 0) {
            var sum = 0f
            val n = along(k * BEND) { _, a, b, count -> if (count > 0) sum += clear(a, b) }
            if (n * 2 >= PIECES && sum / n > best) {
                best = sum / n
                bent = k
            }
        }
        if (bent == 0) return 0f
        along(bent * BEND) { p, a, b, count ->
            val i = s * PIECES + p
            a.copyInto(inner[i])
            b.copyInto(outer[i])
            seen[i] = count
        }
        return abs(bent) / BENDS.toFloat()
    }

    private val bends = FloatArray(SIDES)

    fun of(shape: Corners): FloatArray {
        val points = shape.list
        val ends = FloatArray(8)
        val faint = FloatArray(8)
        val out = FloatArray(COUNT)
        for (s in 0 until SIDES) {
            val ax = points[s].x * w
            val ay = points[s].y * h
            val bx = points[(s + 1) % 4].x * w
            val by = points[(s + 1) % 4].y * h
            val length = hypot(bx - ax, by - ay).coerceAtLeast(1f)
            val ux = (bx - ax) / length
            val uy = (by - ay) / length
            val margin = length * 0.06f
            val part = (length - 2 * margin) / PIECES
            for (p in 0 until PIECES) {
                val i = s * PIECES + p
                val a = margin + part * p
                seen[i] = strips(ax + ux * a, ay + uy * a, ax + ux * (a + part), ay + uy * (a + part), uy, -ux, inner[i], outer[i])
            }
        }
        for (s in 0 until SIDES) bends[s] = bend(points, s)
        for (s in 0 until SIDES) {
            val ax = points[s].x * w
            val ay = points[s].y * h
            val bx = points[(s + 1) % 4].x * w
            val by = points[(s + 1) % 4].y * h
            val length = hypot(bx - ax, by - ay).coerceAtLeast(1f)
            val ux = (bx - ax) / length
            val uy = (by - ay) / length
            val gap = 2f + length * 0.02f
            val past = past(length)
            for (end in 0..1) {
                // Compared with the side right before the corner: along a picture it is clearer than along white paper.
                val last = s * PIECES + if (end == 0) 0 else PIECES - 1
                val there = if (seen[last] == 0) 0f else apart(inner[last], outer[last])
                fun further(from: Float, to: Float) {
                    val (a, b) = if (end == 0) -to to -from else length + from to length + to
                    val n = strips(ax + ux * a, ay + uy * a, ax + ux * b, ay + uy * b, uy, -ux, one, two)
                    if (n == 0) return
                    val seen = apart(one, two) - 2f
                    val at = s * 2 + end
                    ends[at] = max(ends[at], (seen / max(3f, there * 0.5f - 2f)).coerceIn(0f, 1f))
                    // Beside a dark picture the white rest of the page is faint, but still there.
                    faint[at] = max(faint[at], (seen / (there * 0.5f - 2f).coerceIn(3f, 10f)).coerceIn(0f, 1f))
                }
                // Right behind the corner as well: the real one may be only a line of text further.
                further(gap, gap + past)
                further(NEAR, NEAR + 5f)
            }
        }
        // The page's usual colour along its rim, and what is usual outside of it.
        val paper = FloatArray(3)
        val table = FloatArray(3)
        for (c in 0..2) {
            paper[c] = middle(inner, c)
            table[c] = middle(outer, c)
        }
        val contrast = apart(paper, table)
        var square = 1f
        for (c in 0..2) square += (paper[c] - table[c]) * (paper[c] - table[c])
        var weakest = 1f
        var oddest = 1f
        var all = 0
        var rims = 0
        for (s in 0 until SIDES) {
            var clear = 0f
            var usual = 0f
            var like = 0f
            var n = 0
            for (p in 0 until PIECES) {
                val i = s * PIECES + p
                if (seen[i] == 0) continue // Along the photo's own rim there is nothing to see.
                n++
                clear += clear(inner[i], outer[i])
                var along = 0f
                for (c in 0..2) along += (inner[i][c] - outer[i][c]) * (paper[c] - table[c])
                usual += (along / (0.5f * square)).coerceIn(0f, 1f)
                // As much like the table as like the paper, or more.
                like += (1f - apart(inner[i], table) / max(4f, contrast * 0.5f)).coerceIn(0f, 1f)
            }
            all += n
            out[CLEAR] += clear
            out[USUAL] += usual
            out[TABLE_INSIDE] += like
            if (n * 2 >= PIECES) {
                weakest = min(weakest, clear / n)
                oddest = min(oddest, usual / n)
            } else rims++
        }
        for (sign in intArrayOf(CLEAR, USUAL, TABLE_INSIDE)) out[sign] /= max(1, all).toFloat()
        // One side is often off the photo, more than one rarely.
        out[RIM] = min(rims, 1).toFloat()
        out[RIMS] = max(rims - 1, 0).toFloat()
        out[WEAKEST] = weakest
        out[ODDEST] = oddest
        out[RUNS_ON] = ends.sum() / 8
        // Where the sides next to one both run on past it, it cuts the page short. A single one may be chance.
        for (s in 0 until SIDES) out[CUT_SHORT] = max(out[CUT_SHORT], min(faint[(s + 3) % 4 * 2 + 1], faint[(s + 1) % 4 * 2]))
        ends.sort()
        out[RUNS_ON_TWICE] = ends[6]
        out[BENT] = bends.max()
        out[AREA] = shape.area().coerceIn(0f, 1f)
        out[ROOT_AREA] = sqrt(out[AREA])
        out[CONTRAST] = (contrast / 60f).coerceIn(0f, 1f)
        // Inside, away from the sides: how much of it is rather the paper than the table. And the other way round just outside.
        var inside = 0
        var paperInside = 0
        var outside = 0
        var paperOutside = 0
        for (i in -1..GRID) for (j in -1..GRID) {
            val (u, v) = (i + 0.5f) / GRID to (j + 0.5f) / GRID
            val x = ((points[0].x * (1 - u) + points[1].x * u) * (1 - v) + (points[3].x * (1 - u) + points[2].x * u) * v) * w
            val y = ((points[0].y * (1 - u) + points[1].y * u) * (1 - v) + (points[3].y * (1 - u) + points[2].y * u) * v) * h
            if (x < 0 || y < 0 || x >= w || y >= h) continue
            val pixel = photo.colours[y.toInt() * w + x.toInt()]
            for (c in 0..2) one[c] = ((pixel shr (16 - 8 * c)) and 0xFF).toFloat()
            val isPaper = apart(one, paper) < apart(one, table)
            if (i in 0 until GRID && j in 0 until GRID) { inside++; if (isPaper) paperInside++ } else { outside++; if (isPaper) paperOutside++ }
        }
        out[PAPER_INSIDE] = if (inside == 0) 0f else paperInside / inside.toFloat()
        out[PAPER_OUTSIDE] = if (outside == 0) 0f else paperOutside / outside.toFloat()
        // How far its corners are from right angles, and its opposite sides from the same length.
        var worst = 0f
        val lengths = FloatArray(4)
        for (s in 0..3) {
            val (a, b, c) = Triple(points[(s + 3) % 4], points[s], points[(s + 1) % 4])
            val x1 = (a.x - b.x) * w; val y1 = (a.y - b.y) * h; val x2 = (c.x - b.x) * w; val y2 = (c.y - b.y) * h
            lengths[s] = hypot(x2, y2).coerceAtLeast(1f)
            val cos = (x1 * x2 + y1 * y2) / (hypot(x1, y1) * hypot(x2, y2)).coerceAtLeast(1f)
            worst = max(worst, abs(cos))
        }
        out[SKEWED] = worst
        out[UNEVEN] = 1 - min(min(lengths[0], lengths[2]) / max(lengths[0], lengths[2]), min(lengths[1], lengths[3]) / max(lengths[1], lengths[3]))
        return out
    }

    /**
     * The same shape, but where a side lies close to the photo's rim and the ones next to it run on beyond it, it ends at
     * the rim: the last line of text on a page that is too large for the photo looks much like the page's end.
     */
    fun toRim(shape: Corners): Corners {
        of(shape)
        val at = shape.list.toMutableList()
        for (s in 0 until SIDES) {
            val (a, b) = shape.list[s] to shape.list[(s + 1) % 4]
            val down = rim(a.y, b.y)
            val across = if (down == null) rim(a.x, b.x) else null
            if (down == null && across == null) continue
            /** Where the side from [back] to [corner] meets the rim, if it can be seen to go on until there; [piece] is its last part. */
            fun further(back: Spot, corner: Spot, piece: Int): Spot? {
                val (dx, dy) = corner.x - back.x to corner.y - back.y
                if (abs(if (down != null) dy else dx) < 0.1f) return null
                val t = if (down != null) (down - corner.y) / dy else (across!! - corner.x) / dx
                val end = Spot((corner.x + dx * t).coerceIn(0f, 1f), (corner.y + dy * t).coerceIn(0f, 1f))
                val length = hypot((end.x - corner.x) * w, (end.y - corner.y) * h)
                if (length < 3f) return end
                val whole = hypot(dx * w, dy * h)
                val n = strips(corner.x * w, corner.y * h, end.x * w, end.y * h, dy * h / whole, -dx * w / whole, one, two)
                return end.takeIf { n > 0 && apart(one, two) > max(4f, apart(inner[piece], outer[piece]) * 0.5f) }
            }
            val from = further(shape.list[(s + 3) % 4], a, (s + 3) % 4 * PIECES + PIECES - 1) ?: continue
            val to = further(shape.list[(s + 2) % 4], b, (s + 1) % 4 * PIECES) ?: continue
            at[s] = from
            at[(s + 1) % 4] = to
        }
        return Corners.of(at).takeIf { it.isUsable() } ?: shape
    }

    /** The rim that two corners both lie close to. */
    private fun rim(p: Float, q: Float): Float? = if (max(p, q) < CLOSE) 0f else if (min(p, q) > 1 - CLOSE) 1f else null

    /** How much these signs speak for a shape, compared with others in the same photo. */
    fun score(signs: FloatArray): Float = weighed(signs, BEST)

    /** Whether a shape with these signs is likely to be a page at all: above 0 it rather is than not. */
    fun sure(signs: FloatArray): Float = weighed(signs, PAGE)

    /** The sum of the signs by their weights, and of a few combinations of them: running on past a corner says less where the cloth has stripes. */
    private fun weighed(signs: FloatArray, weights: FloatArray): Float {
        var sum = weights[weights.size - 1]
        val plain = MIXED * (COUNT + 2)
        for (i in 0 until COUNT) sum += weights[plain + i] * signs[i]
        for (n in 0 until MIXED) {
            val from = n * (COUNT + 1)
            var mix = weights[from + COUNT]
            for (i in 0 until COUNT) mix += weights[from + i] * signs[i]
            sum += tanh(mix) * weights[MIXED * (COUNT + 1) + n]
        }
        return sum
    }

    private val sorted = FloatArray(SIDES * PIECES)

    private fun middle(of: Array<FloatArray>, c: Int): Float {
        var n = 0
        for (i in of.indices) if (seen[i] > 0) sorted[n++] = of[i][c]
        if (n == 0) return 0f
        sorted.sort(0, n)
        return sorted[n / 2]
    }

    companion object {
        const val SIDES = 4
        const val PIECES = 6
        const val GRID = 12
        /** This close to the photo's rim, a side may be a line of text and the page go on. */
        private const val CLOSE = 0.08f
        /** Right behind a corner, in pixels. */
        private const val NEAR = 1.5f
        const val CLEAR = 0
        const val WEAKEST = 1
        const val USUAL = 2
        const val ODDEST = 3
        const val TABLE_INSIDE = 4
        const val RIM = 5
        const val RUNS_ON = 6
        const val RUNS_ON_TWICE = 7
        const val AREA = 8
        const val ROOT_AREA = 9
        const val CONTRAST = 10
        const val PAPER_INSIDE = 11
        const val PAPER_OUTSIDE = 12
        const val SKEWED = 13
        const val UNEVEN = 14
        const val RIMS = 15
        const val CUT_SHORT = 16
        const val BENT = 17
        const val COUNT = 18
        /** Curves with up to so many steps of this share of a side's length to either side are tried. */
        private const val BENDS = 7
        private const val BEND = 0.02f
        private const val MIXED = 6

        /*
         * How much each sign counts was not set by hand, but learned from thousands of made-up photos of pages on all
         * sorts of tables, with the right corners known: BEST so that the right shape comes before all others of its
         * photo, PAGE so that it is above 0 when the best one is right. A new sign means learning them again.
         */
        private val BEST = floatArrayOf(
            -0.076f, 0.975f, -0.576f, -0.231f, -1.587f, 0.377f, -0.337f, 0.618f, -0.361f, -0.295f, 1.614f, 0.983f,
            -1.714f, -1.016f, 0.614f, -0.159f, 0.522f, 0.282f, -1.868f, -0.118f, 1.524f, 0.372f, -0.182f, 0.449f,
            -0.093f, -3.488f, -0.819f, 0.342f, 0.492f, -0.410f, -0.085f, -1.164f, -2.167f, -0.029f, -0.663f, -0.218f,
            -0.172f, -1.054f, 0.054f, 1.664f, -0.433f, -0.662f, 0.108f, -1.729f, -0.187f, 1.355f, 0.186f, 0.550f,
            -0.792f, -0.458f, 1.513f, -2.038f, 0.346f, -0.307f, -0.160f, -1.353f, -0.650f, 0.876f, 0.200f, 0.147f,
            0.452f, 1.288f, 0.688f, -0.745f, 0.027f, -3.526f, -2.697f, -0.532f, -0.072f, 0.462f, 2.881f, 0.970f,
            -0.473f, 0.052f, 0.063f, 1.029f, 0.071f, -1.044f, -1.553f, -1.928f, 1.358f, -0.125f, 0.592f, -0.113f,
            2.012f, 1.968f, 0.427f, -0.428f, -0.632f, 0.661f, -0.592f, 0.018f, -0.500f, 0.548f, 1.446f, 0.282f,
            0.434f, 0.445f, 0.353f, -2.021f, -1.492f, 0.352f, -1.810f, -0.171f, 0.740f, 0.090f, -0.155f, -0.842f,
            -1.090f, 0.370f, -0.307f, -0.673f, 0.312f, 0.243f, 3.174f, 4.480f, 4.123f, -6.209f, -3.349f, 3.592f,
            0.242f, 0.758f, 0.118f, -0.119f, -0.308f, -0.528f, -0.333f, -0.532f, 0.292f, 0.565f, -0.090f, 0.291f,
            0.193f, -0.870f, 0.103f, -0.425f, -0.220f, -0.032f, 0.022f,
        )
        private val PAGE = floatArrayOf(
            0.110f, -0.644f, -0.880f, -0.995f, 0.704f, -1.107f, 0.001f, -0.414f, 2.490f, 1.393f, 1.205f, -1.467f,
            -1.046f, 0.980f, -0.804f, 0.560f, -0.493f, -0.330f, 0.134f, 0.082f, -0.231f, -0.260f, 0.385f, -0.524f,
            0.916f, 0.356f, 0.776f, -0.194f, -0.322f, 1.538f, 0.978f, -0.667f, 0.342f, -0.235f, 0.329f, 0.120f,
            1.324f, -0.396f, -0.189f, 0.485f, -0.637f, -0.747f, -0.512f, 0.420f, -0.938f, 0.186f, -0.373f, 0.163f,
            0.577f, 0.596f, -1.801f, -1.411f, -0.100f, 0.185f, 0.157f, 1.151f, -0.379f, -0.806f, 0.653f, -0.420f,
            -0.489f, -0.484f, -0.481f, -0.330f, 0.040f, 2.138f, 1.785f, 0.659f, 0.474f, 0.613f, -0.483f, 0.519f,
            0.604f, 0.463f, 0.231f, -1.272f, -0.249f, 0.590f, -0.268f, 0.054f, -0.035f, -0.644f, 0.299f, -0.226f,
            -0.047f, 0.447f, 0.869f, -0.286f, -0.225f, -0.799f, 0.943f, -0.196f, -0.245f, -2.867f, -0.572f, 0.128f,
            0.877f, 0.718f, 0.675f, -0.867f, -1.056f, -0.952f, -0.982f, -1.262f, -0.116f, -0.744f, 0.999f, -1.400f,
            -0.960f, 0.128f, -0.540f, -0.654f, -0.356f, 0.143f, -3.584f, -2.402f, 2.818f, 3.862f, 3.109f, 3.022f,
            -0.094f, 0.500f, -0.044f, 0.131f, -0.155f, -1.001f, 0.041f, 0.295f, -0.013f, 0.248f, 0.609f, -0.078f,
            -0.433f, -0.491f, 0.196f, -0.538f, 0.309f, 0.365f, -0.500f,
        )
    }
}
