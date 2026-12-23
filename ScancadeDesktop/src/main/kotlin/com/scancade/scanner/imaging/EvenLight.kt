package com.scancade.scanner.imaging

/**
 * How much to brighten each spot so that the whole page looks equally well lit.
 *
 * On a page of paper this follows the paper itself, per colour: shadows go away and paper under a
 * warm lamp turns white again. A book cover or a photo has no paper to go by, so there only the
 * brightness is evened out, and gently, to keep its own colours.
 */
internal class EvenLight private constructor(
    private val red: SmoothGrid,
    private val green: SmoothGrid,
    private val blue: SmoothGrid,
    /** Colour of the paper in the light it was photographed in (largest part 1), or null if it isn't paper. */
    val paperTint: FloatArray?,
    /** Where pictures are, from 0 to 1 in each cell of a coarse grid. */
    val pictures: Pictures? = null,
    /** A card with colours of its own, which were left alone. */
    val isCard: Boolean = false,
) {
    class Pictures(val cols: Int, val rows: Int, val share: FloatArray)

    /** The same light for another thread, which is on another row. */
    fun another(): EvenLight {
        val first = red.another()
        return EvenLight(first, if (green === red) first else green.another(), if (blue === red) first else blue.another(), paperTint, pictures, isCard)
    }

    fun loadRow(y: Int) {
        red.loadRow(y)
        if (green !== red) green.loadRow(y)
        if (blue !== red) blue.loadRow(y)
    }

    fun red(x: Int) = red.at(x)
    fun green(x: Int) = green.at(x)
    fun blue(x: Int) = blue.at(x)

    companion object {
        /** The level all paper is brought to. */
        const val PAPER = 240f

        private const val CARD_SMOOTHING = 3
        /** Plain paper that is shaped like a card, such as a receipt, has the same tint all over. */
        private const val ONE_TINT = 0.03f

        /** Wide enough cells that lines of text average out. */
        private const val PLAIN_GRID = 12
        /** More than this would start to wash out dark pictures. */
        private const val MAX_PLAIN_GAIN = 1.6f

        fun measure(w: Int, h: Int, tones: PageTones, read: RowReader): EvenLight = when {
            // A dark page or card isn't paper in a shadow.
            tones.isDark -> asItIs(w, h, tones)
            else -> onPaper(w, h, tones, read) ?: if (tones.isCard) asItIs(w, h, tones) else plain(w, h, read)
        }

        private fun asItIs(w: Int, h: Int, tones: PageTones): EvenLight {
            val one = SmoothGrid(2, 1, floatArrayOf(1f, 1f), w, h)
            return EvenLight(one, one, one, tones.balance.takeIf { tones.isCard }, isCard = tones.isCard)
        }

        private fun plain(w: Int, h: Int, read: RowReader): EvenLight {
            val cols = SmoothGrid.columnsFor(w, PLAIN_GRID)
            val rows = SmoothGrid.rowsFor(w, h, cols)
            val light = SmoothGrid.brightness(w, h, cols, rows, read)
            val wellLit = light.sortedArray()[(light.size * 0.8f).toInt().coerceAtMost(light.size - 1)]
            val gain = FloatArray(light.size) { (wellLit / light[it].coerceAtLeast(1f)).coerceIn(1f, MAX_PLAIN_GAIN) }
            val grid = SmoothGrid(cols, rows, gain, w, h)
            return EvenLight(grid, grid, grid, null)
        }

        private fun onPaper(w: Int, h: Int, tones: PageTones, read: RowReader): EvenLight? {
            val cells = PaperColour.cells(w, h, skip = null, read = read) ?: return null
            for (i in cells.isPaper.indices) if (tones.isPanel[i]) cells.isPaper[i] = false
            cells.dropPictures()
            if (cells.isPaper.none { it }) return null
            val pictures = Pictures(cells.cols, cells.rows, FloatArray(cells.isPaper.size) { if (cells.isPaper[it] || tones.isPanel[it]) 0f else 1f })
            val tintSpread = cells.tintSpread()
            cells.fillGaps()
            if (tones.isCard && (pictures.share.average() > 0.05 || tintSpread > ONE_TINT)) {
                // One gain for all colours: a card that is pale blue on the left and yellow on the right stays so.
                // And only wide changes are light. A white photo on a cream card is brighter than what is around it.
                var level = FloatArray(cells.isPaper.size) { i -> (0..2).maxOf { cells.colour[i * 3 + it] * tones.balance[it] } }
                repeat(CARD_SMOOTHING) {
                    val before = level
                    level = FloatArray(before.size) { i -> (cells.around(i) + i).map { before[it] }.average().toFloat() }
                }
                val grid = SmoothGrid(cells.cols, cells.rows, FloatArray(level.size) { PAPER / level[it].coerceAtLeast(8f) }, w, h)
                return EvenLight(grid, grid, grid, tones.balance, pictures, isCard = true)
            }
            fun gains(channel: Int) = cells.grid(channel, w, h) { PAPER / it.coerceAtLeast(8f) }
            return EvenLight(gains(0), gains(1), gains(2), cells.tint, pictures)
        }
    }
}
