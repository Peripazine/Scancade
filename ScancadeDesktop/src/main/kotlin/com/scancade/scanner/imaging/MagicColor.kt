package com.scancade.scanner.imaging

/** Changes some rows of a page, held in [pixels], in place. The first of them is row [firstRow] of the page. */
internal fun interface RowFilter {
    fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int)

    /** One that can work on other rows at the same time as this one: a step with notes of its own needs a copy of itself. */
    fun another(): RowFilter = this
}

/**
 * The "Magic color" clean-up: evens out shadows, makes the paper white and the ink dark. Stamps,
 * highlighter and signatures keep their colour. On cards and pictures only the light is corrected, so
 * that faces and printed colours stay true, and a dark screen with light writing stays dark.
 *
 * [measure] looks at the whole page once; [cleanRows] then works on a few rows at a time, so
 * a high-definition page never has to be in memory twice as plain pixels.
 */
internal class MagicColor private constructor(
    private val w: Int,
    private val light: EvenLight,
    /** What red, green and blue are multiplied by to take the colour of the lamp away. */
    private val balance: FloatArray,
    /** The new brightness is the old one times [scale], less [offset]. */
    private val scale: SmoothGrid,
    private val offset: SmoothGrid,
    private val colourfulness: Float,
    /** Colours paler than this are only what is left of the stripes of a photographed screen. */
    private val pale: Float = 0f,
) : RowFilter {

    override fun another() = MagicColor(w, light.another(), balance, scale.another(), offset.another(), colourfulness, pale)

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (r in 0 until rowCount) {
            light.loadRow(firstRow + r)
            scale.loadRow(firstRow + r)
            offset.loadRow(firstRow + r)
            for (x in 0 until w) {
                val i = r * w + x
                val c = pixels[i]
                val red = ((c shr 16) and 0xFF) * light.red(x) * balance[0]
                val green = ((c shr 8) and 0xFF) * light.green(x) * balance[1]
                val blue = (c and 0xFF) * light.blue(x) * balance[2]
                val grey = 0.213f * red + 0.715f * green + 0.072f * blue
                // Only the brightness gets more contrast. Doing the same to the colours would make them glaring.
                val level = grey * scale.at(x) - offset.at(x)
                val strength = if (pale == 0f) colourfulness else {
                    val difference = maxOf(red, green, blue) - minOf(red, green, blue)
                    colourfulness * ((difference - pale) / pale).coerceIn(0f, 1f)
                }
                pixels[i] = colour(level + (red - grey) * strength, level + (green - grey) * strength, level + (blue - grey) * strength)
            }
        }
    }

    companion object {
        private val UNCHANGED = floatArrayOf(1f, 1f, 1f)

        /** [stripes] is how strong the pattern of a photographed screen is, see [ScreenSmoother]. */
        fun measure(w: Int, h: Int, tones: PageTones, stripes: Float, read: RowReader): MagicColor {
            val light = EvenLight.measure(w, h, tones, read)
            // Black and white points, from a sample of the evened-out page.
            val histogram = Histogram()
            val row = IntArray(w)
            for (y in 0 until h step SmoothGrid.sampleStep(h)) {
                read.read(y, row)
                light.loadRow(y)
                for (x in 0 until w step SmoothGrid.sampleStep(w)) {
                    val c = row[x]
                    val red = ((c shr 16) and 0xFF) * light.red(x)
                    val green = ((c shr 8) and 0xFF) * light.green(x)
                    val blue = (c and 0xFF) * light.blue(x)
                    histogram.add((0.3f * red + 0.59f * green + 0.11f * blue).toInt())
                }
            }
            fun even(black: Float, white: Float, top: Float, balance: FloatArray, colourfulness: Float): MagicColor {
                val scale = top / (white - black).coerceAtLeast(40f)
                fun flat(value: Float) = SmoothGrid(2, 1, floatArrayOf(value, value), w, h)
                return MagicColor(w, light, balance, flat(scale), flat(black * scale), colourfulness * scale)
            }
            if (light.isCard) {
                val white = histogram.below(0.975f).toFloat()
                val black = (histogram.below(0.005f) * 0.7f).coerceAtMost(white * 0.10f)
                return even(black, white, 252f, tones.balance, 0.92f)
            }
            if (tones.isDark) {
                val ground = histogram.below(0.5f) * (1 + 1.5f * stripes)
                val white = histogram.below(0.99f).toFloat().coerceAtLeast(ground + 60)
                // The ground becomes nearly black, not quite: it was a dark screen, not a hole.
                val scale = 225f / (white - ground)
                val black = ground - 20f / scale
                return even(black, black + 245f / scale, 245f, UNCHANGED, 0.8f)
            }
            if (light.paperTint == null) {
                val black = histogram.below(0.02f).toFloat()
                return even(black, histogram.below(0.97f).toFloat(), 250f, UNCHANGED, 1f)
            }
            // The level of the paper is known, so all of it can go fully white, grain and all.
            val black = histogram.below(0.015f).toFloat().coerceAtMost(EvenLight.PAPER * 0.45f)
            val white = EvenLight.PAPER * ScreenSmoother.cleanWhite(stripes)
            val pictures = light.pictures ?: EvenLight.Pictures(2, 1, floatArrayOf(0f, 0f))
            fun scaleAt(picture: Float) = 255f / (white * (1 - picture) + EvenLight.PAPER * picture - black * (1 - 0.85f * picture))
            val scale = FloatArray(pictures.share.size) { scaleAt(pictures.share[it]) }
            val offset = FloatArray(scale.size) { scale[it] * black * (1 - 0.85f * pictures.share[it]) }
            fun grid(values: FloatArray) = SmoothGrid(pictures.cols, pictures.rows, values, w, h)
            return MagicColor(w, light, UNCHANGED, grid(scale), grid(offset), COLOURFULNESS, pale = stripes * EvenLight.PAPER)
        }

        private const val COLOURFULNESS = 1.15f

        /** Cleans up a whole page held in [pixels] (row by row, [w] x [h]) in place. */
        fun apply(pixels: IntArray, w: Int, h: Int) {
            val read = RowReader { y, row -> pixels.copyInto(row, 0, y * w, (y + 1) * w) }
            measure(w, h, PageTones.measure(w, h, read), 0f, read).cleanRows(pixels, 0, h)
        }
    }
}

/** Counts how often each brightness occurs. */
internal class Histogram {
    private val counts = IntArray(256)
    private var total = 0

    fun add(level: Int) {
        counts[level.coerceIn(0, 255)]++
        total++
    }

    /** The level that [share] of the pixels stay at or below. */
    fun below(share: Float): Int {
        val target = (total * share).toInt()
        var seen = 0
        for (level in counts.indices) {
            seen += counts[level]
            if (seen >= target) return level
        }
        return 255
    }

    companion object {
        fun of(w: Int, h: Int, read: RowReader) = Histogram().also { histogram ->
            val row = IntArray(w)
            for (y in 0 until h step SmoothGrid.sampleStep(h)) {
                read.read(y, row)
                for (x in 0 until w step SmoothGrid.sampleStep(w)) histogram.add(luminance(row[x]))
            }
        }
    }
}

internal fun colour(red: Float, green: Float, blue: Float): Int =
    (0xFF shl 24) or (red.toInt().coerceIn(0, 255) shl 16) or (green.toInt().coerceIn(0, 255) shl 8) or blue.toInt().coerceIn(0, 255)
