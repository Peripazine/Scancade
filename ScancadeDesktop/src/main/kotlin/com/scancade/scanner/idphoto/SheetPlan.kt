package com.scancade.scanner.idphoto

import kotlin.math.min

/** The usual sizes of ID photos, in millimetres. Never wider than tall. Saved by name, so these names must not change. */
enum class PhotoSize(val label: String, val about: String, val width: Float, val height: Float) {
    ONE("1×1 inch", "2.5 × 2.5 cm", 25.4f, 25.4f),
    ONE_AND_HALF("1.5×1.5 inch", "3.8 × 3.8 cm", 38.1f, 38.1f),
    TWO("2×2 inch", "5.1 × 5.1 cm", 50.8f, 50.8f),
    PASSPORT("Passport", "3.5 × 4.5 cm", 35f, 45f),
    WALLET("Wallet", "6.4 × 8.9 cm", 63.5f, 88.9f),
}

/** What the photos can be printed on, upright and in millimetres. Saved by name, so these names must not change. */
enum class PhotoPaper(val label: String, val about: String, val short: Float, val long: Float) {
    R4("4R", "4 × 6 inches, the usual photo paper.", 101.6f, 152.4f),
    R5("5R", "5 × 7 inches, larger photo paper.", 127f, 177.8f),
    A4("A4", "21 × 29.7 cm, the usual size in most countries.", 210f, 297f),
    LETTER("Letter", "8.5 × 11 inches, also called short bond paper.", 215.9f, 279.4f),
    LONG_BOND("Long bond", "8.5 × 13 inches, also called folio.", 215.9f, 330.2f),
}

/** One photo on a sheet, with its place from the top left, in millimetres. */
data class Piece(val size: PhotoSize, val x: Float, val y: Float)

class Sheet(val width: Float, val height: Float, val pieces: List<Piece>)

/** How many photos of each size to print, and on what. */
data class SheetPlan(
    val paper: PhotoPaper = PhotoPaper.A4,
    /** For printers that leave no white border. Others would cut off what is there. */
    val toTheEdge: Boolean = false,
    val counts: Map<PhotoSize, Int> = mapOf(PhotoSize.TWO to 4, PhotoSize.ONE to 4),
) {
    fun count(size: PhotoSize): Int = counts[size] ?: 0

    val total: Int get() = counts.values.sum()

    fun with(size: PhotoSize, count: Int): SheetPlan = copy(counts = counts + (size to count.coerceIn(0, MOST)))

    /** Without photos, on the same paper. */
    fun cleared(): SheetPlan = copy(counts = emptyMap())

    /**
     * The photos on as few sheets as they fit on. They stand side by side without a gap, in rows from the top left:
     * that way one cut parts two photos, and what stays empty is one large piece of paper that can be used again.
     */
    fun sheets(): List<Sheet> {
        val upright = sheets(paper.short, paper.long)
        val sideways = sheets(paper.long, paper.short)
        return if (sideways.size < upright.size) sideways else upright
    }

    /** With as many more photos of this [size] as still fit without starting another sheet. */
    fun filledUp(size: PhotoSize): SheetPlan {
        val allowed = sheets().size.coerceAtLeast(1)
        var best = this
        while (best.count(size) < MOST) {
            val next = best.with(size, best.count(size) + 1)
            if (next.sheets().size > allowed) break
            best = next
        }
        return best
    }

    private fun sheets(width: Float, height: Float): List<Sheet> {
        val margin = if (toTheEdge) 0f else MARGIN
        val left = IntArray(PhotoSize.entries.size) { count(PhotoSize.entries[it]) }
        val sheets = mutableListOf<Sheet>()
        while (left.any { it > 0 }) {
            val pieces = mutableListOf<Piece>()
            fill(margin, margin, width - 2 * margin, height - 2 * margin, left, pieces)
            // Every size fits on every paper; should one ever not, this must still end.
            if (pieces.isEmpty()) break
            sheets += Sheet(width, height, pieces)
        }
        return sheets
    }

    /** A row of the tallest photos that are [left] and fit; then the space beside that row, then the space below it. */
    private fun fill(x: Float, y: Float, width: Float, height: Float, left: IntArray, pieces: MutableList<Piece>) {
        val size = TALLEST_FIRST.firstOrNull { left[it.ordinal] > 0 && it.width <= width + HAIR && it.height <= height + HAIR } ?: return
        val inRow = min(left[size.ordinal], ((width + HAIR) / size.width).toInt())
        repeat(inRow) { pieces += Piece(size, x + it * size.width, y) }
        left[size.ordinal] -= inRow
        fill(x + inRow * size.width, y, width - inRow * size.width, size.height, left, pieces)
        fill(x, y + size.height, width, height - size.height, left, pieces)
    }

    fun asText(): String =
        listOf(paper.name, if (toTheEdge) "edge" else "border", counts.filterValues { it > 0 }.map { (size, count) -> "${size.name}=$count" }.joinToString(",")).joinToString("|")

    companion object {
        /** Of one size. More than anyone needs, and still quick to lay out. */
        const val MOST = 99

        /** Most printers can't print closer to the edge than this. Four 2×2 photos still fit side by side on Letter. */
        const val MARGIN = 6f

        /** So that rounding never keeps out a photo that fits exactly. */
        private const val HAIR = 0.01f

        private val TALLEST_FIRST = PhotoSize.entries.sortedWith(compareByDescending<PhotoSize> { it.height }.thenByDescending { it.width })

        /** What [asText] wrote; anything unknown in it is left out. */
        fun parse(text: String?): SheetPlan {
            val parts = text?.split("|")?.takeIf { it.size == 3 } ?: return SheetPlan()
            val counts = parts[2].split(",").mapNotNull { entry ->
                val size = PhotoSize.entries.firstOrNull { it.name == entry.substringBefore("=") }
                val count = entry.substringAfter("=", "").toIntOrNull()?.takeIf { it in 1..MOST }
                if (size == null || count == null) null else size to count
            }.toMap()
            return SheetPlan(PhotoPaper.entries.firstOrNull { it.name == parts[0] } ?: PhotoPaper.A4, parts[1] == "edge", counts)
        }
    }
}
