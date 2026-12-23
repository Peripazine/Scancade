package com.scancade.scanner.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where a page has dark writing on a light ground and where light writing on a dark one, as screens often do. */
internal class PageTones private constructor(
    val cols: Int,
    val rows: Int,
    /** The darkest, usual and brightest level in each cell of a coarse grid. */
    private val dark: FloatArray,
    private val usual: FloatArray,
    private val bright: FloatArray,
    /** What red, green and blue are multiplied by to take the colour of the lamp away from a card; null if it isn't one. */
    private val lamp: FloatArray?,
) {
    /** A plastic card, such as an ID. It isn't white like paper, and its own colours should stay as they are. */
    val isCard get() = lamp != null
    val balance get() = lamp ?: floatArrayOf(1f, 1f, 1f)

    private fun isLightOnDark(i: Int) = bright[i] - usual[i] > max(20f, 1.6f * (usual[i] - dark[i])) && bright[i] > usual[i] * 1.5f
    private fun isDarkOnLight(i: Int) = usual[i] - dark[i] > max(20f, 1.6f * (bright[i] - usual[i]))

    /** The whole page is light writing on a dark ground. */
    val isDark: Boolean

    /** Dark parts of a light page with light writing on them: a title bar, or a menu beside the text. */
    val isPanel = BooleanArray(usual.size)

    init {
        val cells = usual.indices
        val light = cells.filter(::isLightOnDark)
        isDark = light.size >= max(3f, cells.count() * 0.06f) && light.size >= 3 * cells.count(::isDarkOnLight) &&
            usual.sorted()[usual.size / 2] < light.map { bright[it] }.average() * 0.55f
        if (!isDark) {
            val paper = usual.sorted()[usual.size * 4 / 5]
            val seen = BooleanArray(usual.size)
            for (start in light) {
                if (seen[start] || usual[start] > paper * DARKER) continue
                val part = mutableListOf(start)
                seen[start] = true
                var next = 0
                while (next < part.size) {
                    val from = part[next++]
                    for (cell in around(from)) {
                        if (seen[cell] || usual[cell] > paper * DARKER || abs(usual[cell] - usual[from]) > max(14f, usual[from] * 0.4f)) continue
                        seen[cell] = true
                        part += cell
                    }
                }
                // Paper in a deep shadow is dark too, but the writing on it is darker still.
                if (part.count(::isLightOnDark) > 2 * part.count(::isDarkOnLight)) part.forEach { isPanel[it] = true }
            }
        }
    }

    private fun around(cell: Int) = buildList {
        val x = cell % cols
        if (x > 0) add(cell - 1)
        if (x < cols - 1) add(cell + 1)
        if (cell >= cols) add(cell - cols)
        if (cell < usual.size - cols) add(cell + cols)
    }

    /** Half-way between the ground and light writing on it; null where there is none. */
    fun betweenLightWriting(): FloatArray? {
        val levels = FloatArray(usual.size) { if ((isDark || isPanel[it]) && isLightOnDark(it)) (usual[it] + bright[it]) / 2 else 0f }
        if (levels.all { it == 0f }) return null
        // Empty places between the writing get the level of what is around them.
        while (levels.indices.any { (isDark || isPanel[it]) && levels[it] == 0f }) {
            val before = levels.copyOf()
            for (i in levels.indices) {
                if (before[i] > 0f || !(isDark || isPanel[i])) continue
                val near = around(i).map { before[it] }.filter { it > 0f }
                if (near.isNotEmpty()) levels[i] = near.average().toFloat()
            }
        }
        return levels
    }

    companion object {
        private const val GRID = 32
        private const val DARKER = 0.6f
        /** Long bond paper is only 3.5 percent less tall than a card. */
        private const val CARD_MARGIN = 0.03f

        fun measure(w: Int, h: Int, read: RowReader): PageTones {
            val cols = SmoothGrid.columnsFor(w, GRID)
            val rows = SmoothGrid.rowsFor(w, h, cols)
            val counts = Array(cols * rows) { IntArray(64) }
            val shape = max(w, h) / min(w, h).toFloat()
            val whites = if (abs(shape / CARD_SHAPE - 1) < CARD_MARGIN) Whites() else null
            val row = IntArray(w)
            for (y in 0 until h step SmoothGrid.sampleStep(h)) {
                read.read(y, row)
                val first = (y.toLong() * rows / h).toInt() * cols
                for (x in 0 until w step SmoothGrid.sampleStep(w)) {
                    counts[first + (x.toLong() * cols / w).toInt()][luminance(row[x]) / 4]++
                    whites?.add(row[x])
                }
            }
            fun levels(share: Float) = FloatArray(counts.size) { cell ->
                val wanted = counts[cell].sum() * share
                var seen = 0
                counts[cell].indices.firstOrNull { seen += counts[cell][it]; seen >= wanted }?.let { it * 4 + 2f } ?: 0f
            }
            return PageTones(cols, rows, levels(0.04f), levels(0.5f), levels(0.96f), whites?.balance())
        }
    }
}

/**
 * Finds the whitest places of a card. White throws back the most of all three colours, so under any lamp
 * red x green x blue is largest there. What those places look like is then the colour of the lamp.
 */
private class Whites {
    private val count = IntArray(LEVELS)
    private val sum = DoubleArray(LEVELS * 3)

    fun add(colour: Int) {
        val i = ((colour shr 16) and 0xFF) * ((colour shr 8) and 0xFF) * (colour and 0xFF) / (256 * 256 * 256 / LEVELS)
        count[i]++
        for (k in 0..2) sum[i * 3 + k] += ((colour shr (16 - 8 * k)) and 0xFF).toDouble()
    }

    /** What to multiply red, green and blue by to make those places white, if theirs can be the colour of a lamp. */
    fun balance(): FloatArray {
        var wanted = count.sum() * 0.005
        val colour = DoubleArray(3)
        for (i in LEVELS - 1 downTo 0) {
            if (count[i] == 0) continue
            val take = minOf(wanted, count[i].toDouble())
            for (k in 0..2) colour[k] += sum[i * 3 + k] / count[i] * take
            wanted -= take
            if (wanted <= 0) break
        }
        val (red, green, blue) = colour.map { it.toFloat().coerceAtLeast(1f) }
        fun within(value: Float, from: Float, to: Float, margin: Float) = (1 - maxOf(from - value, value - to, 0f) / margin).coerceIn(0f, 1f)
        val sure = within(blue / red, 0.60f, 1.25f, 0.12f) * within(green / sqrt(red * blue), 0.95f, 1.12f, 0.06f)
        return floatArrayOf(1 + (green / red - 1) * sure, 1f, 1 + (green / blue - 1) * sure)
    }

    private companion object {
        const val LEVELS = 1024
    }
}
