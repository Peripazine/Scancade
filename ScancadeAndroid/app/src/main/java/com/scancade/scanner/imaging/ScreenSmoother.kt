package com.scancade.scanner.imaging

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Takes the stripes and rainbow colours out of a photo of a screen. They come from the screen's own
 * dots, and every filter that brightens or sharpens would make them worse.
 *
 * Around each spot it works out how the colours follow the brightness. Where the brightness changes
 * much more than the stripes do there is text, which stays sharp; elsewhere only the average is left.
 */
internal class ScreenSmoother private constructor(
    private val w: Int,
    /** For red, green and blue: how much it follows the brightness, and what is added to that. */
    private val parts: List<SmoothGrid>,
    /** How strong the stripes are, as a share of the brightness. */
    val strength: Float,
) : RowFilter {

    override fun another() = ScreenSmoother(w, parts.map { it.another() }, strength)

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (r in 0 until rowCount) {
            for (part in parts) part.loadRow(firstRow + r)
            for (x in 0 until w) {
                val i = r * w + x
                val light = luminance(pixels[i])
                pixels[i] = colour(
                    parts[0].at(x) * light + parts[1].at(x),
                    parts[2].at(x) * light + parts[3].at(x),
                    parts[4].at(x) * light + parts[5].at(x),
                )
            }
        }
    }

    companion object {
        private const val COLUMNS = 480
        /** Changes of brightness this many times as strong as the stripes are kept. */
        private const val KEEP = 0.85f
        /** Weaker than this it is only the grain of the photo, or fine lines printed on a card. */
        private const val WEAKEST = 0.055f

        /** What has to become white so nothing is left of the stripes, as a share of the paper's brightness. */
        fun cleanWhite(stripes: Float): Float = (0.94f - 1.2f * stripes).coerceAtLeast(0.70f)

        /** Null if there are no such stripes: paper and cards stay as sharp as they are. */
        fun measure(w: Int, h: Int, read: RowReader): ScreenSmoother? {
            val (light, colour) = stripes(w, h, read) ?: return null
            if (colour < WEAKEST) return null
            val cols = SmoothGrid.columnsFor(w, COLUMNS)
            val rows = SmoothGrid.rowsFor(w, h, cols)
            // In each cell the averages of the brightness, its square, the colours, and each times the brightness.
            val sums = Array(8) { FloatArray(cols * rows) }
            val count = IntArray(cols * rows)
            val row = IntArray(w)
            for (y in 0 until h) {
                read.read(y, row)
                val first = (y.toLong() * rows / h).toInt() * cols
                for (x in 0 until w) {
                    val c = row[x]
                    val cell = first + (x.toLong() * cols / w).toInt()
                    val l = luminance(c).toFloat()
                    count[cell]++
                    sums[0][cell] += l
                    sums[1][cell] += l * l
                    for (k in 0..2) {
                        val v = ((c shr (16 - 8 * k)) and 0xFF).toFloat()
                        sums[2 + k][cell] += v
                        sums[5 + k][cell] += v * l
                    }
                }
            }
            for (sum in sums) for (i in sum.indices) sum[i] /= count[i].coerceAtLeast(1)
            // Far enough to see several stripes at once.
            val reach = (w / 130f * cols / w).toInt().coerceAtLeast(2)
            for (i in sums.indices) sums[i] = average(sums[i], cols, rows, reach)
            val parts = (0..2).flatMap { k ->
                val follows = FloatArray(cols * rows) { i ->
                    val mean = sums[0][i]
                    val stripes = KEEP * light * (mean + DARK)
                    (sums[5 + k][i] - mean * sums[2 + k][i]) / (max(0f, sums[1][i] - mean * mean) + stripes * stripes)
                }
                val added = FloatArray(cols * rows) { i -> sums[2 + k][i] - follows[i] * sums[0][i] }
                listOf(follows, added).map { SmoothGrid(cols, rows, average(it, cols, rows, reach / 2), w, h) }
            }
            return ScreenSmoother(w, parts, light)
        }

        private const val DARK = 20f

        /** How strong the pattern of light and of colour is where nothing else is to be seen, as shares of the brightness. */
        private fun stripes(w: Int, h: Int, read: RowReader): Pair<Float, Float>? {
            val size = (w / 90).coerceIn(8, 40)
            val across = w / size
            val down = h / size
            if (across < 6 || down < 6) return null
            val light = ArrayList<Float>()
            val colour = ArrayList<Float>()
            val row = IntArray(w)
            // Every third row of blocks, without those at the page's edge.
            for (by in 1 until down - 1 step 3) {
                val sums = Array(across) { FloatArray(6) }
                for (y in by * size until (by + 1) * size) {
                    read.read(y, row)
                    for (bx in 1 until across - 1) {
                        val s = sums[bx]
                        for (x in bx * size until (bx + 1) * size) {
                            val c = row[x]
                            val green = (c shr 8) and 0xFF
                            val l = luminance(c).toFloat()
                            val red = (((c shr 16) and 0xFF) - green).toFloat()
                            val blue = ((c and 0xFF) - green).toFloat()
                            s[0] += l
                            s[1] += l * l
                            s[2] += red
                            s[3] += red * red
                            s[4] += blue
                            s[5] += blue * blue
                        }
                    }
                }
                val n = size * size.toFloat()
                for (bx in 1 until across - 1) {
                    val s = sums[bx]
                    fun spread(k: Int) = max(0f, s[k + 1] / n - (s[k] / n) * (s[k] / n))
                    val level = s[0] / n + DARK
                    light += sqrt(spread(0)) / level
                    colour += sqrt(spread(2) + spread(4)) / level
                }
            }
            light.sort()
            colour.sort()
            return light[light.size / 4] to colour[colour.size / 4]
        }

        /** The average of everything up to [reach] cells away, for each cell. */
        private fun average(values: FloatArray, cols: Int, rows: Int, reach: Int): FloatArray {
            if (reach == 0) return values
            val across = FloatArray(values.size)
            for (y in 0 until rows) {
                var sum = 0.0
                for (x in 0 until min(reach, cols)) sum += values[y * cols + x]
                for (x in 0 until cols) {
                    if (x + reach < cols) sum += values[y * cols + x + reach]
                    if (x - reach - 1 >= 0) sum -= values[y * cols + x - reach - 1]
                    across[y * cols + x] = (sum / (min(cols - 1, x + reach) - max(0, x - reach) + 1)).toFloat()
                }
            }
            val result = FloatArray(values.size)
            for (x in 0 until cols) {
                var sum = 0.0
                for (y in 0 until min(reach, rows)) sum += across[y * cols + x]
                for (y in 0 until rows) {
                    if (y + reach < rows) sum += across[(y + reach) * cols + x]
                    if (y - reach - 1 >= 0) sum -= across[(y - reach - 1) * cols + x]
                    result[y * cols + x] = (sum / (min(rows - 1, y + reach) - max(0, y - reach) + 1)).toFloat()
                }
            }
            return result
        }
    }
}