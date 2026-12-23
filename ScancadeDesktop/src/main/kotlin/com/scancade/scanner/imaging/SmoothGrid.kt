package com.scancade.scanner.imaging

import java.util.stream.IntStream

/** Reads one row of ARGB pixels into the given array. */
internal fun interface RowReader {
    fun read(y: Int, row: IntArray)

    /** One that can read at the same time as this one: a reader with notes of its own needs a copy of itself. */
    fun another(): RowReader = this
}

/** The rows of [page] after the step [by]. */
internal class CleanedRows(private val page: RowReader, private val by: RowFilter) : RowReader {
    override fun read(y: Int, row: IntArray) {
        page.read(y, row)
        by.cleanRows(row, y, 1)
    }

    override fun another() = CleanedRows(page.another(), by.another())
}

/**
 * Values on a coarse grid over the page, read back smoothly for any pixel. Used to follow how the
 * light changes across a page. Plain Kotlin, so it can be unit-tested.
 */
internal class SmoothGrid private constructor(
    private val cols: Int,
    private val rows: Int,
    private val values: FloatArray,
    private val h: Int,
    // Where each pixel column falls between two grid columns, worked out once.
    private val left: IntArray,
    private val mix: FloatArray,
) {
    /** The values on the row that was loaded last. */
    private val line = FloatArray(cols)

    constructor(cols: Int, rows: Int, values: FloatArray, w: Int, h: Int) : this(cols, rows, values, h, IntArray(w), FloatArray(w)) {
        for (x in 0 until w) {
            val g = ((x + 0.5f) * cols / w - 0.5f).coerceIn(0f, cols - 1f)
            left[x] = g.toInt().coerceAtMost(cols - 2)
            mix[x] = g - left[x]
        }
    }

    /** The same grid for another thread, which is on another row. */
    fun another() = SmoothGrid(cols, rows, values, h, left, mix)

    fun loadRow(y: Int) {
        val g = ((y + 0.5f) * rows / h - 0.5f).coerceIn(0f, rows - 1f)
        val top = g.toInt()
        val bottom = (top + 1).coerceAtMost(rows - 1)
        val f = g - top
        for (c in 0 until cols) line[c] = values[top * cols + c] * (1 - f) + values[bottom * cols + c] * f
    }

    fun at(x: Int): Float = line[left[x]] * (1 - mix[x]) + line[left[x] + 1] * mix[x]

    companion object {
        fun columnsFor(w: Int, wanted: Int): Int = wanted.coerceAtMost(w).coerceAtLeast(2)

        fun rowsFor(w: Int, h: Int, cols: Int): Int = (h.toLong() * cols / w).toInt().coerceIn(1, h)

        /** Average brightness of each cell. Large pages are sampled: every pixel would not change the result. */
        fun brightness(w: Int, h: Int, cols: Int, rows: Int, read: RowReader): FloatArray {
            val sum = LongArray(cols * rows)
            val count = IntArray(cols * rows)
            val row = IntArray(w)
            for (y in 0 until h step sampleStep(h)) {
                read.read(y, row)
                val first = (y.toLong() * rows / h).toInt() * cols
                for (x in 0 until w step sampleStep(w)) {
                    val cell = first + (x.toLong() * cols / w).toInt()
                    sum[cell] += luminance(row[x]).toLong()
                    count[cell]++
                }
            }
            return FloatArray(sum.size) { if (count[it] == 0) 0f else sum[it].toFloat() / count[it] }
        }

        fun sampleStep(length: Int): Int = (length / 900).coerceAtLeast(1)
    }
}

/** Like map, but on all cores at once. The results are in the same order, so nothing depends on which is ready first. */
internal fun <A, B> List<A>.mapAtOnce(work: (A) -> B): List<B> {
    // A problem is kept until all are done: thrown on another core, it would arrive inside a second one, its message changed.
    val results = arrayOfNulls<Result<B>>(size)
    IntStream.range(0, size).parallel().forEach { results[it] = runCatching { work(this[it]) } }
    return results.map { it!!.getOrThrow() }
}

internal fun luminance(color: Int): Int =
    (((color shr 16) and 0xFF) * 77 + ((color shr 8) and 0xFF) * 150 + (color and 0xFF) * 29) shr 8
