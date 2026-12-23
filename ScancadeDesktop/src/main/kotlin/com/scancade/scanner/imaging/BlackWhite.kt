package com.scancade.scanner.imaging

/**
 * Adaptive threshold: each pixel is compared with the local paper brightness around it,
 * so shadows and uneven light do not turn into black blotches. A page with light writing on a dark
 * ground comes out as black on white too, as if it was printed.
 */
internal class BlackWhite private constructor(
    private val w: Int,
    private val border: SmoothGrid,
    private val flipped: Boolean,
    /** How far around the border there are greys, as a share of it; 0 for only black and white. */
    private val softness: Float,
) : RowFilter {

    override fun another() = BlackWhite(w, border.another(), flipped, softness)

    override fun cleanRows(pixels: IntArray, firstRow: Int, rowCount: Int) {
        for (r in 0 until rowCount) {
            border.loadRow(firstRow + r)
            for (x in 0 until w) {
                val i = r * w + x
                val light = luminance(pixels[i])
                val middle = border.at(x)
                pixels[i] = if (softness == 0f) {
                    if ((light < middle) != flipped) BLACK else WHITE
                } else {
                    val white = ((light - middle) / (2 * softness * middle.coerceAtLeast(1f)) + 0.5f).coerceIn(0f, 1f) * 255
                    (if (flipped) 255 - white else white).let { colour(it, it, it) }
                }
            }
        }
    }

    companion object {
        /** Cells across the page, whatever its resolution, so a sharper scan gives the same look. */
        private const val GRID = 32
        private const val BLACK = 0xFF000000.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()

        private const val BORDER = 0.80f
        /** The letters of a photographed screen are often only a few dots high, so they need their soft edges. */
        private const val SCREEN_SOFTNESS = 0.2f

        /** [stripes] is how strong the pattern of a photographed screen is, see [ScreenSmoother]. */
        fun measure(w: Int, h: Int, tones: PageTones, stripes: Float, read: RowReader): BlackWhite {
            val softness = if (stripes > 0f) SCREEN_SOFTNESS else 0f
            val cols = SmoothGrid.columnsFor(w, GRID)
            val rows = SmoothGrid.rowsFor(w, h, cols)
            val border = SmoothGrid.brightness(w, h, cols, rows, read)
            for (i in border.indices) border[i] *= if (stripes > 0f) ScreenSmoother.cleanWhite(stripes) / (1 + softness) else BORDER
            // Light writing on a dark ground: the border is half-way between the two.
            tones.betweenLightWriting()?.forEachIndexed { i, level -> if (level > 0f) border[i] = level }
            return BlackWhite(w, SmoothGrid(cols, rows, border, w, h), flipped = tones.isDark && !tones.isCard, softness)
        }
    }
}
