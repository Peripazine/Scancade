package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Evens out the light and nothing more: the paper keeps its own colour and pencil stays soft. */
internal class NoShadows(private val w: Int, private val light: EvenLight) : RowFilter {
    private val tint = light.paperTint ?: floatArrayOf(1f, 1f, 1f)

    override fun another() = NoShadows(w, light.another())

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (r in 0 until rowCount) {
            light.loadRow(firstRow + r)
            for (x in 0 until w) {
                val i = r * w + x
                val c = pixels[i]
                pixels[i] = colour(
                    ((c shr 16) and 0xFF) * light.red(x) * tint[0],
                    ((c shr 8) and 0xFF) * light.green(x) * tint[1],
                    (c and 0xFF) * light.blue(x) * tint[2],
                )
            }
        }
    }
}

/** Brings out a photo taken in too little light. The darker the page, the more it is lifted, unless it [isDark] itself. */
internal class Lighten(histogram: Histogram, isDark: Boolean = false) : RowFilter {
    private val table: IntArray

    init {
        val white = histogram.below(if (isDark) 0.99f else 0.97f).coerceIn(60, 255)
        val middle = (histogram.below(0.5f).toFloat() / white).coerceIn(0.02f, 0.98f)
        val power = if (isDark) 0.95f else (ln(0.80f) / ln(middle)).coerceIn(0.40f, 0.85f)
        table = IntArray(256) { ((it.toFloat() / white).coerceAtMost(1f).pow(power) * 255).roundToInt() }
    }

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (i in pixels.indices) {
            val c = pixels[i]
            pixels[i] = (0xFF shl 24) or (table[(c shr 16) and 0xFF] shl 16) or (table[(c shr 8) and 0xFF] shl 8) or table[c and 0xFF]
        }
    }
}

/** Makes faint or slightly blurred text crisper, by exaggerating each pixel's difference from those around it. */
internal class Sharpen(private val w: Int, private val h: Int, private val stripes: Float, private val read: RowReader) : RowFilter {
    private val reach = (w / 900).coerceIn(1, 5)

    override fun another() = Sharpen(w, h, stripes, read.another())

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        // The rows just above and below are needed too; at the page's edge the last row stands in.
        val span = 2 * reach + 1
        val light = Array(rowCount + 2 * reach) { IntArray(w) }
        val row = IntArray(w)
        for (n in light.indices) {
            read.read((firstRow - reach + n).coerceIn(0, h - 1), row)
            for (x in 0 until w) light[n][x] = luminance(row[x])
        }
        val column = IntArray(w)
        for (n in 0 until span) for (x in 0 until w) column[x] += light[n][x]
        for (r in 0 until rowCount) {
            var around = 0
            for (x in -reach..reach) around += column[x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                val difference = light[r + reach][x] - around.toFloat() / (span * span)
                // Small differences are the grain of the paper, and stay as they are.
                // On a photographed screen only what stands out above its stripes.
                val above = 1 - 1.5f * stripes * light[r + reach][x] / abs(difference).coerceAtLeast(1f)
                val push = if (abs(difference) < 4f || above <= 0f) 0f else difference * above * STRENGTH
                val c = pixels[r * w + x]
                pixels[r * w + x] = colour(((c shr 16) and 0xFF) + push, ((c shr 8) and 0xFF) + push, (c and 0xFF) + push)
                around += column[(x + reach + 1).coerceAtMost(w - 1)] - column[(x - reach).coerceAtLeast(0)]
            }
            if (r < rowCount - 1) for (x in 0 until w) column[x] += light[r + span][x] - light[r][x]
        }
    }

    private companion object {
        const val STRENGTH = 1.5f
    }
}

/** Cleans the page up, then redraws it in shades between two colours. */
internal class TwoTone private constructor(private val clean: RowFilter, private val table: IntArray) : RowFilter {

    constructor(clean: RowFilter, ink: Int, paper: Int) : this(clean, IntArray(256) { level ->
        val k = level / 255f
        fun part(shift: Int) = ((ink shr shift) and 0xFF) * (1 - k) + ((paper shr shift) and 0xFF) * k
        colour(part(16), part(8), part(0))
    })

    override fun another() = TwoTone(clean.another(), table)

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        clean.cleanRows(pixels, firstRow, rowCount)
        for (i in pixels.indices) pixels[i] = table[luminance(pixels[i])]
    }

    companion object {
        /** Easy on the eyes, like a paperback. */
        fun warmPaper(clean: RowFilter) = TwoTone(clean, ink = 0x3A2A1E, paper = 0xF7EBD3)

        /** White text on black, for reading in the dark. */
        fun inverted(clean: RowFilter) = TwoTone(clean, ink = 0xFFFFFF, paper = 0x000000)
    }
}

/** Big square pixels in a small set of colours, to match the app. For pictures; text gets too coarse to read. */
internal class PixelArtFilter private constructor(private val w: Int, private val h: Int, private val cols: Int, private val rows: Int, private val blocks: IntArray) : RowFilter {

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (r in 0 until rowCount) {
            val first = ((firstRow + r).toLong() * rows / h).toInt() * cols
            for (x in 0 until w) pixels[r * w + x] = blocks[first + (x.toLong() * cols / w).toInt()]
        }
    }

    companion object {
        private const val COLUMNS = 120
        private const val SHADES = 5
        private val dither = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

        fun measure(w: Int, h: Int, clean: RowFilter, read: RowReader): PixelArtFilter {
            val cols = COLUMNS.coerceAtMost(w)
            val rows = (h.toLong() * cols / w).toInt().coerceIn(1, h)
            val sum = LongArray(cols * rows * 3)
            val count = IntArray(cols * rows)
            val row = IntArray(w)
            for (y in 0 until h) {
                read.read(y, row)
                clean.cleanRows(row, y, 1)
                val first = (y.toLong() * rows / h).toInt() * cols
                for (x in 0 until w) {
                    val i = first + (x.toLong() * cols / w).toInt()
                    count[i]++
                    for (k in 0..2) sum[i * 3 + k] += ((row[x] shr (16 - 8 * k)) and 0xFF).toLong()
                }
            }
            val blocks = IntArray(cols * rows) { i ->
                // A checker pattern stands in for the shades between two colours, as old games did.
                val nudge = 0.5f + ((dither[(i / cols and 3) * 4 + (i % cols and 3)] + 0.5f) / 16f - 0.5f) * 0.45f
                fun shade(k: Int): Float {
                    val level = sum[i * 3 + k].toFloat() / count[i].coerceAtLeast(1) / 255f * (SHADES - 1)
                    return (level + nudge).toInt().coerceAtMost(SHADES - 1) * 255f / (SHADES - 1)
                }
                colour(shade(0), shade(1), shade(2))
            }
            return PixelArtFilter(w, h, cols, rows, blocks)
        }
    }
}

/** Only light and dark, no colour. */
internal class Greys(private val w: Int) : RowFilter {
    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (i in 0 until rowCount * w) {
            val c = pixels[i]
            val grey = 0.213f * ((c shr 16) and 0xFF) + 0.715f * ((c shr 8) and 0xFF) + 0.072f * (c and 0xFF) + 0.5f
            pixels[i] = colour(grey, grey, grey)
        }
    }
}
