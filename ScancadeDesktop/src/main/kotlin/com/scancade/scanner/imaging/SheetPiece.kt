package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** Where something is seen from another place: straight lines stay straight. Row by row, and the last number is 1. */
internal class View(val m: DoubleArray) {

    inline fun <T> at(x: Double, y: Double, use: (Double, Double) -> T): T {
        val z = m[6] * x + m[7] * y + m[8]
        return use((m[0] * x + m[1] * y + m[2]) / z, (m[3] * x + m[4] * y + m[5]) / z)
    }

    /** First [other], then this. */
    operator fun times(other: View): View {
        val n = DoubleArray(9) { i -> (0..2).sumOf { k -> m[i / 3 * 3 + k] * other.m[k * 3 + i % 3] } }
        return View(n).even()
    }

    fun back(): View {
        val (a, b, c) = Triple(m[0], m[1], m[2])
        val (d, e, f) = Triple(m[3], m[4], m[5])
        val (g, h, i) = Triple(m[6], m[7], m[8])
        return View(doubleArrayOf(e * i - f * h, c * h - b * i, b * f - c * e, f * g - d * i, a * i - c * g, c * d - a * f, d * h - e * g, b * g - a * h, a * e - b * d)).even()
    }

    private fun even(): View {
        val last = m[8]
        if (abs(last) > 1e-12) for (k in m.indices) m[k] /= last
        return this
    }

    /** Whether a picture of 1 x [tall] stays a sensible shape: not folded over, squashed or blown up. */
    fun isSensible(tall: Double): Boolean {
        val corners = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to tall, 0.0 to tall)
        if (corners.any { (x, y) -> m[6] * x + m[7] * y + m[8] < 0.3 }) return false
        val seen = corners.map { (x, y) -> at(x, y) { u, v -> u to v } }
        val turns = seen.indices.map { i ->
            val (a, b, c) = Triple(seen[i], seen[(i + 1) % 4], seen[(i + 2) % 4])
            (b.first - a.first) * (c.second - b.second) - (b.second - a.second) * (c.first - b.first)
        }
        return turns.all { it > tall * 0.15 && it < tall * 7 }
    }

    companion object {
        val SAME get() = View(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        /**
         * The view that brings the places [from] onto the places [to] (x and y in turn), as well as possible, trusting
         * some more than others. If it is [flat], lines that are parallel stay so: that needs fewer places to be sure of.
         */
        fun through(from: DoubleArray, to: DoubleArray, flat: Boolean = false, trust: (Int) -> Double = { 1.0 }): View? {
            var view: View? = null
            // The second time, places far off weigh as much as those nearby.
            repeat(2) {
                val left = Array(8) { DoubleArray(8) }
                val right = DoubleArray(8)
                val line = DoubleArray(8)
                val last = view
                for (i in 0 until from.size / 2) {
                    val (x, y) = from[2 * i] to from[2 * i + 1]
                    val z = if (last == null) 1.0 else last.m[6] * x + last.m[7] * y + 1
                    val weight = trust(i) / (z * z)
                    if (weight <= 0) continue
                    for (k in 0..1) {
                        val goal = to[2 * i + k]
                        line.fill(0.0)
                        line[3 * k] = x
                        line[3 * k + 1] = y
                        line[3 * k + 2] = 1.0
                        if (!flat) {
                            line[6] = -goal * x
                            line[7] = -goal * y
                        }
                        for (a in 0..7) if (line[a] != 0.0) {
                            for (b in 0..7) left[a][b] += weight * line[a] * line[b]
                            right[a] += weight * line[a] * goal
                        }
                    }
                }
                for (k in 0..7) left[k][k] += 1e-9
                view = View((solve(left, right) ?: return null) + 1.0)
            }
            return view
        }
    }
}

/**
 * A photo of a part of a sheet, as far as it is needed to find out where that part belongs: its brightness, places
 * that can be told apart, and its colours. Coordinates in it are shares of its width, down as well as across.
 */
class SheetPiece private constructor(
    /** The size it was looked at in. */
    internal val w: Int,
    internal val h: Int,
    internal val light: ByteArray,
    internal val marks: Marks,
    /** The same picture, very small and soft, as red, green and blue. */
    internal val colours: SoftColours,
) {
    /** Height for a width of 1. */
    val tall: Double get() = h / w.toDouble()

    /** Whether there is enough to see on it to find its place. */
    val saysMuch: Boolean get() = marks.size >= FEW_MARKS

    internal class SoftColours(val w: Int, val h: Int, val values: FloatArray)

    /** Places with corners or ends of lines, and what is around each: 256 answers to "is it darker here than there?". */
    internal class Marks(val x: FloatArray, val y: FloatArray, val level: ByteArray, private val answers: Array<LongArray>) {
        val size get() = x.size

        /** As seen when this photo is turned back by so many quarters. */
        fun answers(quarters: Int): LongArray = answers[quarters]
    }

    companion object {
        /** The longer side of a photo to look at. */
        const val LOOK_DIM = 1600
        private const val FEW_MARKS = 30

        /** [colours] are the pixels of a photo the right way up, row by row, its longer side about [LOOK_DIM]. */
        fun of(colours: IntArray, w: Int, h: Int): SheetPiece {
            val light = ByteArray(w * h) { luminance(colours[it]).toByte() }
            return SheetPiece(w, h, light, findMarks(light, w, h), soften(colours, w, h))
        }

        // ------------------------------------------------------------------ marks

        private class Level(val pixels: ByteArray, val w: Int, val h: Int, val times: Float)

        /** How many times smaller the photo is looked at, so that one taken from further away still looks alike. */
        internal val LEVELS = floatArrayOf(1.6f, 2f, 2.5f, 3.2f)
        private val MARKS = intArrayOf(800, 560, 380, 260)

        private fun findMarks(light: ByteArray, w: Int, h: Int): Marks {
            val found = LEVELS.indices.toList().mapAtOnce { l ->
                val k = LEVELS[l] * max(w, h) / LOOK_DIM
                val level = shrink(light, w, h, (w / k).roundToInt().coerceAtLeast(1), (h / k).roundToInt().coerceAtLeast(1))
                val places = corners(level, MARKS[l])
                val soft = softened(level)
                level to (places to Array(4) { quarters -> describe(soft, level, places, quarters) })
            }
            val x = found.flatMap { (level, seen) -> seen.first.map { (it % level.w + 0.5f) * level.times } }
            val y = found.flatMap { (level, seen) -> seen.first.map { (it / level.w + 0.5f) * level.times } }
            val levels = found.flatMapIndexed { l, (_, seen) -> seen.first.map { l.toByte() } }
            val answers = Array(4) { quarters -> found.map { it.second.second[quarters] }.fold(LongArray(0)) { all, some -> all + some } }
            return Marks(x.toFloatArray(), y.toFloatArray(), levels.toByteArray(), answers)
        }

        private fun shrink(from: ByteArray, w: Int, h: Int, toW: Int, toH: Int): Level {
            val (kx, ky) = w / toW.toFloat() to h / toH.toFloat()
            // Sums over whole rows first, then over what each new pixel covers of them.
            val rows = Array(toH) { FloatArray(toW) }
            for (ty in 0 until toH) {
                val sum = FloatArray(w)
                val (top, bottom) = ty * ky to min(h.toFloat(), (ty + 1) * ky)
                var y = top.toInt()
                while (y < bottom) {
                    val part = min(bottom, y + 1f) - max(top, y.toFloat())
                    for (x in 0 until w) sum[x] += (from[y * w + x].toInt() and 0xFF) * part
                    y++
                }
                for (tx in 0 until toW) {
                    val (left, right) = tx * kx to min(w.toFloat(), (tx + 1) * kx)
                    var x = left.toInt()
                    var all = 0f
                    while (x < right) {
                        all += sum[x] * (min(right, x + 1f) - max(left, x.toFloat()))
                        x++
                    }
                    rows[ty][tx] = all / ((right - left) * (bottom - top))
                }
            }
            return Level(ByteArray(toW * toH) { rows[it / toW][it % toW].roundToInt().toByte() }, toW, toH, kx)
        }

        /** Places where the brightness changes in both directions, the clearest first, but from all over the picture. */
        private fun corners(level: Level, most: Int): IntArray {
            val (w, h) = level.w to level.h
            val p = level.pixels
            fun at(i: Int) = p[i].toInt() and 0xFF
            val xx = FloatArray(w * h)
            val yy = FloatArray(w * h)
            val xy = FloatArray(w * h)
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                val dx = (at(i + 1 - w) + 2 * at(i + 1) + at(i + 1 + w) - at(i - 1 - w) - 2 * at(i - 1) - at(i - 1 + w)) / 8f
                val dy = (at(i + w - 1) + 2 * at(i + w) + at(i + w + 1) - at(i - w - 1) - 2 * at(i - w) - at(i - w + 1)) / 8f
                xx[i] = dx * dx
                yy[i] = dy * dy
                xy[i] = dx * dy
            }
            for (grid in listOf(xx, yy, xy)) boxed(grid, w, h, 2)
            val clear = FloatArray(w * h)
            for (i in clear.indices) {
                val (a, b, c) = Triple(xx[i], yy[i], xy[i])
                clear[i] = (a + b) / 2 - sqrt((a - b) * (a - b) / 4 + c * c)
            }
            val cells = Array(CELLS * CELLS) { ArrayList<Int>() }
            for (y in RIM until h - RIM) for (x in RIM until w - RIM) {
                val i = y * w + x
                val here = clear[i]
                if (here < FAINTEST) continue
                var highest = true
                look@ for (dy in -2..2) for (dx in -2..2) if (clear[i + dy * w + dx] > here || (clear[i + dy * w + dx] == here && dy * w + dx < 0)) {
                    highest = false
                    break@look
                }
                if (highest) cells[(y - RIM) * CELLS / (h - 2 * RIM) * CELLS + (x - RIM) * CELLS / (w - 2 * RIM)] += i
            }
            for (cell in cells) cell.sortByDescending { clear[it] }
            // In turns, so that a dense table doesn't take the places of everything else.
            val chosen = ArrayList<Int>(most)
            var turn = 0
            while (chosen.size < most) {
                val left = cells.filter { it.size > turn }
                if (left.isEmpty()) break
                for (cell in left) if (chosen.size < most) chosen += cell[turn]
                turn++
            }
            return chosen.toIntArray()
        }

        /** Every value becomes the average of those up to [reach] places away. */
        private fun boxed(grid: FloatArray, w: Int, h: Int, reach: Int) {
            val line = FloatArray(max(w, h))
            fun pass(first: Int, step: Int, n: Int) {
                for (k in 0 until n) line[k] = grid[first + k * step]
                var sum = 0f
                for (k in -reach..reach) sum += line[k.coerceIn(0, n - 1)]
                for (k in 0 until n) {
                    grid[first + k * step] = sum / (2 * reach + 1)
                    sum += line[min(n - 1, k + reach + 1)] - line[max(0, k - reach)]
                }
            }
            for (y in 0 until h) pass(y * w, 1, w)
            for (x in 0 until w) pass(x, w, h)
        }

        private fun softened(level: Level): FloatArray = FloatArray(level.pixels.size) { (level.pixels[it].toInt() and 0xFF).toFloat() }.also { boxed(it, level.w, level.h, 2) }

        private fun describe(soft: FloatArray, level: Level, places: IntArray, quarters: Int): LongArray {
            val out = LongArray(places.size * 4)
            val (first, second) = List(2) { end ->
                IntArray(256) { n ->
                    var (dx, dy) = PAIRS[n * 4 + 2 * end] to PAIRS[n * 4 + 2 * end + 1]
                    repeat(quarters) { val old = dx; dx = -dy; dy = old }
                    dy * level.w + dx
                }
            }
            for (n in places.indices) for (word in 0..3) {
                var bits = 0L
                for (k in 0..63) if (soft[places[n] + first[word * 64 + k]] + CLEARLY < soft[places[n] + second[word * 64 + k]]) bits = bits or (1L shl k)
                out[n * 4 + word] = bits
            }
            return out
        }

        /** Always the same places to compare, close to the middle more often than further away. */
        private val PAIRS: IntArray = Random(20).let { random ->
            fun near(): Int {
                while (true) {
                    val u = random.nextDouble(-1.0, 1.0)
                    val v = random.nextDouble(-1.0, 1.0)
                    val s = u * u + v * v
                    if (s <= 0 || s >= 1) continue
                    val far = (u * sqrt(-2 * kotlin.math.ln(s) / s) * REACH / 2.2).roundToInt()
                    if (abs(far) <= REACH) return far
                }
            }
            IntArray(256 * 4) { near() }
        }

        /** Blank paper has grain, which says nothing. */
        private const val CLEARLY = 3f
        /** How far around a mark is looked, on its level. */
        private const val REACH = 20
        private const val RIM = REACH + 2
        private const val CELLS = 9
        /** Changes less clear than this are grain. */
        private const val FAINTEST = 6f

        // ------------------------------------------------------------------ colours

        private const val SOFT_DIM = 72

        private fun soften(colours: IntArray, w: Int, h: Int): SoftColours {
            val k = SOFT_DIM / max(w, h).toFloat()
            val (sw, sh) = (w * k).roundToInt().coerceAtLeast(2) to (h * k).roundToInt().coerceAtLeast(2)
            val sums = Array(3) { FloatArray(sw * sh) }
            val count = FloatArray(sw * sh)
            // Every third pixel says enough.
            for (y in 0 until h step 3) for (x in 0 until w step 3) {
                val to = y * sh / h * sw + x * sw / w
                val c = colours[y * w + x]
                sums[0][to] += (c shr 16 and 0xFF).toFloat()
                sums[1][to] += (c shr 8 and 0xFF).toFloat()
                sums[2][to] += (c and 0xFF).toFloat()
                count[to]++
            }
            for (channel in sums) {
                for (i in channel.indices) channel[i] /= max(1f, count[i])
                repeat(2) { boxed(channel, sw, sh, 2) }
            }
            return SoftColours(sw, sh, FloatArray(sw * sh * 3) { sums[it % 3][it / 3] })
        }
    }
}
