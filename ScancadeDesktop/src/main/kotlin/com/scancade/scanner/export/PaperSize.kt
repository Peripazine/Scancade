package com.scancade.scanner.export

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.max
import kotlin.math.min

// This file is the same in both apps.

/** What the sides of a paper are measured in. Saved by name, so these names must not change. */
enum class PaperUnit(val label: String, val short: String, internal val points: Double, internal val smallest: Int, internal val largest: Int) {
    CM("cm", "cm", 72 / 2.54, 250, 12000),
    INCH("inches", "in", 72.0, 100, 4700),
    ;

    /** What can be typed, for people. */
    val range: String get() = "from ${text(smallest)} to ${text(largest)} $label"

    /** As many hundredths of this unit as so many of the [other] one. */
    fun from(hundredths: Int, other: PaperUnit): Int =
        if (other == this) hundredths else BigDecimal(hundredths * other.points / points).setScale(0, RoundingMode.HALF_UP).toInt()

    companion object {
        /** Hundredths of a unit as they are written: 21.5 for 2150. */
        fun text(hundredths: Int): String = BigDecimal(hundredths).movePointLeft(2).stripTrailingZeros().toPlainString()

        /** Null if it is no number. A comma is as good as a point. */
        fun read(text: String): Int? = text.trim().replace(',', '.').toBigDecimalOrNull()
            ?.takeIf { it.signum() > 0 && it < BigDecimal(100_000) }?.movePointRight(2)?.setScale(0, RoundingMode.HALF_UP)?.toInt()
    }
}

/**
 * The paper that the pages of a PDF are made for, upright and in points, 72 to an inch. A picture that is
 * wider than tall gets the same paper on its side. Saved by [name], so these names must not change.
 */
class PaperSize private constructor(
    val name: String,
    val label: String,
    val about: String,
    val short: Float,
    val long: Float,
    /** What it was typed in, if it isn't one of the usual sizes. */
    val typedIn: PaperUnit? = null,
) {
    val isOwn: Boolean get() = typedIn != null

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

    /** The sides of a size that was typed, in hundredths of what it was [typedIn]: the shorter one, then the longer one. */
    val sides: Pair<Int, Int>? get() = if (isOwn) name.split('_').takeLast(2).let { (a, b) -> a.toInt() to b.toInt() } else null

    override fun equals(other: Any?) = other is PaperSize && other.name == name
    override fun hashCode() = name.hashCode()
    override fun toString() = name

    companion object {
        val A4 = PaperSize("A4", "A4", "21 × 29.7 cm, the usual size in most countries.", 595f, 842f)
        val LETTER = PaperSize("LETTER", "Letter", "8.5 × 11 inches, also called short bond paper.", 612f, 792f)
        val LONG_BOND = PaperSize("LONG_BOND", "Long bond", "8.5 × 13 inches, also called folio.", 612f, 936f)
        val LEGAL = PaperSize("LEGAL", "Legal", "8.5 × 14 inches.", 612f, 1008f)
        val A5 = PaperSize("A5", "A5", "14.8 × 21 cm, half as large as A4.", 420f, 595f)
        val FIT = PaperSize("FIT", "Fit to scan", "Each page has the shape of its scan, without white around it. Made for reading on a screen.", 595f, 842f)

        /** The usual ones. */
        val entries: List<PaperSize> = listOf(A4, LETTER, LONG_BOND, LEGAL, A5, FIT)

        /** To choose from: the usual ones, and the [own] one that was typed last. By hand, there has to be a sheet to place something on. */
        fun choices(own: PaperSize?, byHand: Boolean): List<PaperSize> = entries.filter { !byHand || it != FIT } + listOfNotNull(own?.takeIf { it.isOwn })

        /** A size of one's own, in hundredths of a unit, whichever side is longer. Null if a printer or a PDF has no use for it. */
        fun own(width: Int, height: Int, unit: PaperUnit): PaperSize? {
            if (width !in unit.smallest..unit.largest || height !in unit.smallest..unit.largest) return null
            val (a, b) = min(width, height) to max(width, height)
            val other = PaperUnit.entries.first { it != unit }
            fun side(hundredths: Int) = PaperUnit.text(other.from(hundredths, unit))
            return PaperSize(
                "OWN_${unit.name}_${a}_$b",
                "${PaperUnit.text(a)} × ${PaperUnit.text(b)} ${unit.short}",
                "Your own size, the same as ${side(a)} × ${side(b)} ${other.label}.",
                (a * unit.points / 100).toFloat(),
                (b * unit.points / 100).toFloat(),
                unit,
            )
        }

        /** By its name; null if there is none like that. */
        fun parse(name: String?): PaperSize? = entries.firstOrNull { it.name == name } ?: runCatching {
            val (own, unit, a, b) = name!!.split('_')
            if (own == "OWN") own(a.toInt(), b.toInt(), PaperUnit.valueOf(unit)) else null
        }.getOrNull()

        fun of(name: String?): PaperSize = parse(name) ?: A4
    }
}

/** Whether an ID fits on this paper in its real size. */
fun PaperSize.holds(card: CardSize): Boolean = this == PaperSize.FIT || (card.height * MM <= short + TINY && card.width * MM <= long + TINY)
