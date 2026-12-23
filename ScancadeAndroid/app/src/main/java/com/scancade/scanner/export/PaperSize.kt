package com.scancade.scanner.export

import kotlin.math.max
import kotlin.math.min

/**
 * The paper that the pages of a PDF are made for, upright and in points, 72 to an inch. A picture that is
 * wider than tall gets the same paper on its side. Saved by name, so these names must not change.
 */
enum class PaperSize(val label: String, val about: String, private val short: Float, private val long: Float) {
    A4("A4", "21 × 29.7 cm, the usual size in most countries.", 595f, 842f),
    LETTER("Letter", "8.5 × 11 inches, also called short bond paper.", 612f, 792f),
    LONG_BOND("Long bond", "8.5 × 13 inches, also called folio.", 612f, 936f),
    LEGAL("Legal", "8.5 × 14 inches.", 612f, 1008f),
    A5("A5", "14.8 × 21 cm, half as large as A4.", 420f, 595f),
    FIT("Fit to scan", "Each page has the shape of its scan, without white around it. Made for reading on a screen.", 595f, 842f),
    ;

    /** Where a picture goes on its page, in points. [scale] turns its pixels into points. */
    class Place(
        val pageWidth: Float,
        val pageHeight: Float,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val scale: Float,
    )

    /** A picture of so many pixels as large as it goes on this paper, in the middle. */
    fun place(widthPx: Int, heightPx: Int): Place {
        val paperW = if (widthPx > heightPx) long else short
        val paperH = if (widthPx > heightPx) short else long
        val scale = min(paperW / widthPx, paperH / heightPx)
        val width = widthPx * scale
        val height = heightPx * scale
        val pageW = if (this == FIT) width else paperW
        val pageH = if (this == FIT) height else paperH
        // Rounding can make the picture a hair wider than the paper.
        val x = max(0f, (pageW - width) / 2f)
        val y = max(0f, (pageH - height) / 2f)
        return Place(pageW, pageH, x, y, width, height, scale)
    }

    companion object {
        fun of(name: String?): PaperSize = entries.firstOrNull { it.name == name } ?: A4
    }
}
