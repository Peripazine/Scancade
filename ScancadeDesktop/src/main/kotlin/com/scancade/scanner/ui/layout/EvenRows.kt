package com.scancade.scanner.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// This file is the same in both apps.

/** Buttons in as few rows as have room for all of their text. Every row is filled from the left to the right edge. */
@Composable
internal fun EvenRows(
    modifier: Modifier = Modifier,
    gap: Dp = 8.dp,
    /** From one row to the next. */
    between: Dp = gap,
    buttons: @Composable () -> Unit,
) = Layout(buttons, modifier) { measurables, limits ->
    val beside = gap.roundToPx()
    val below = between.roundToPx()
    val width = limits.maxWidth
    val needs = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
    val rows = evenRows(needs, width, beside).map { row ->
        val widths = shares(row.map { needs[it] }, width - beside * (row.count() - 1))
        val height = row.zip(widths).maxOf { (i, wide) -> measurables[i].maxIntrinsicHeight(wide) }
        row.zip(widths).map { (i, wide) -> measurables[i].measure(Constraints.fixed(wide, height)) }
    }
    val height = rows.sumOf { it.first().height } + below * (rows.size - 1).coerceAtLeast(0)
    layout(width, limits.constrainHeight(height)) {
        var y = 0
        for (row in rows) {
            var x = 0
            for (button in row) {
                button.placeRelative(x, y)
                x += button.width + beside
            }
            y += row.first().height + below
        }
    }
}

private fun Constraints.constrainHeight(height: Int) = height.coerceIn(minHeight, maxHeight)

/** Which buttons go in each row, in their order: as few rows as possible, with about as many in each. */
internal fun evenRows(needs: List<Int>, width: Int, between: Int): List<IntRange> {
    class Way(val rows: List<IntRange>) {
        val uneven = rows.sumOf { it.count() * it.count() }
    }
    // The best way for all buttons from this one on. One that has no room even alone is cut off, but not lost.
    val best = arrayOfNulls<Way>(needs.size + 1)
    best[needs.size] = Way(emptyList())
    for (from in needs.indices.reversed()) {
        var used = -between
        for (to in from until needs.size) {
            used += between + needs[to]
            if (to > from && used > width) break
            val way = Way(listOf(from..to) + best[to + 1]!!.rows)
            val now = best[from]
            // The longer row first, if both are as even.
            if (now == null || compareValuesBy(way, now, { it.rows.size }, { it.uneven }) <= 0) best[from] = way
        }
    }
    return best[0]!!.rows
}

/** Shares the room in a row out evenly. Whoever needs more than that gets it, and the others share the rest. */
internal fun shares(needs: List<Int>, room: Int): List<Int> {
    val widths = needs.toMutableList()
    var left = needs.indices.toList()
    var rest = room
    while (left.isNotEmpty()) {
        val large = left.filter { needs[it] > rest / left.size }
        if (large.isEmpty() || large.size == left.size) break
        rest -= large.sumOf { needs[it] }
        left = left - large.toSet()
    }
    // To the last pixel, so that the right edges are in one line.
    left.forEachIndexed { n, i -> widths[i] = rest * (n + 1) / left.size - rest * n / left.size }
    return widths
}
