package com.scancade.scanner.imaging

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.sign.PlacedMark
import java.io.File
import java.io.IOException
import kotlin.math.hypot

/** One page of a book, cut out of the photo that shows it. */
internal class BookPage(
    /** The page itself, flat. */
    val path: String,
    /** Where it is in the photo, with its upper left corner first. */
    val corners: Corners,
    /** The middle of the fold beside it, in the photo; null for a page on its own. */
    val foldAt: Spot?,
    val edges: PageEdges?,
    val isBlurry: Boolean,
    /** The filter chosen for it, null for the usual one: nobody has changed anything about this page. */
    val filter: PageFilter? = null,
    /** What was signed on it, each with the full path of its picture. */
    val marks: List<PlacedMark> = emptyList(),
) {
    fun asText() = listOf(
        path, corners.list.flatMap { listOf(it.x, it.y) }.joinToString(","), foldAt?.let { "${it.x},${it.y}" }.orEmpty(),
        "$isBlurry", filter?.name.orEmpty(), edges?.asText().orEmpty(),
        PlacedMark.write(marks).orEmpty().replace('\n', ';'),
    ).joinToString("|")

    companion object {
        /** Null if it can't be read, or the page is gone. */
        fun parse(text: String): BookPage? {
            val parts = text.split('|')
            if (parts.size != 7 || !File(parts[0]).exists()) return null
            fun spots(numbers: String): List<Spot>? = numbers.split(',').map { it.toFloatOrNull() ?: return null }.chunked(2).map { Spot(it[0], it.getOrNull(1) ?: return null) }
            val corners = spots(parts[1])?.takeIf { it.size == 4 } ?: return null
            return BookPage(
                parts[0], Corners.of(corners), if (parts[2].isEmpty()) null else spots(parts[2])?.firstOrNull() ?: return null,
                PageEdges.parse(parts[5]), parts[3].toBoolean(), PageFilter.entries.firstOrNull { it.name == parts[4] },
                PlacedMark.read(parts[6].replace(';', '\n')),
            )
        }
    }
}

/** What a photo of a book shows: its [pages], from left to right. */
internal class BookShot(
    val pages: List<BookPage>,
    /** Quarter turns to the right that bring the photo upright; null if there is too little text to tell. */
    val turns: Int?,
) {
    val isSplit get() = pages.size > 1

    fun asText() = (listOf(turns?.toString().orEmpty()) + pages.map { it.asText() }).joinToString("\n")

    companion object {
        fun parse(text: String): BookShot? {
            val lines = text.split('\n')
            val pages = lines.drop(1).map { BookPage.parse(it) ?: return null }
            return if (pages.size in 1..2) BookShot(pages, lines[0].toIntOrNull()) else null
        }
    }
}

/** Takes photos of an open book apart. */
internal object BookWork {

    /**
     * Cuts the pages out of a [photo], which showed the book at the corners [seen] a moment before it was taken. Whether
     * there are two of them is up to [split], or else to its shape: a cover or a single page is taller than wide.
     */
    suspend fun open(
        photo: String,
        seen: Corners?,
        split: Boolean?,
        /** How the photo before this one had to be turned: pages with nothing but pictures don't say. */
        before: Int?,
        /** Finds the quarter turns that bring a picture upright, or null. */
        turnsOf: suspend (android.graphics.Bitmap) -> Int?,
        newFile: () -> File,
    ): BookShot {
        val around = ImageProcessor.findBook(photo, seen)
        val small = ImageProcessor.flatten(photo, around, TURN_DIM)
        val turns = try {
            turnsOf(small)
        } finally {
            small.recycle()
        }
        val upright = around.turned(turns ?: before ?: 0)
        val (w, h) = ImageProcessor.uprightSizeOf(photo) ?: throw IOException("This photo can't be read.")
        val wide = with(upright) { (length(topLeft, topRight, w, h) + length(bottomLeft, bottomRight, w, h)) / (length(topLeft, bottomLeft, w, h) + length(topRight, bottomRight, w, h)) }
        val pages: List<Pair<Corners, Spot?>> = when {
            split == true -> halves(ImageProcessor.foldOf(photo, upright), upright)
            split == false || wide < 1 / NEARLY_SQUARE -> listOf(upright to null)
            else -> {
                val fold = ImageProcessor.foldOf(photo, upright, isUpright = true)
                if (wide > NEARLY_SQUARE || fold.clarity > CLEAR) halves(fold, upright) else listOf(upright to null)
            }
        }
        val done = ArrayList<BookPage>()
        try {
            for ((corners, foldAt) in pages) done += cutOut(photo, corners, foldAt, newFile())
        } catch (e: Throwable) {
            done.forEach { File(it.path).delete() }
            throw e
        }
        return BookShot(done, turns ?: before)
    }

    private fun length(a: Spot, b: Spot, w: Int, h: Int) = hypot((a.x - b.x) * w, (a.y - b.y) * h)

    private fun halves(fold: BookFold, upright: Corners): List<Pair<Corners, Spot>> = fold.pages(upright).map { it to fold.middle }

    private fun cutOut(photo: String, corners: Corners, foldAt: Spot?, out: File): BookPage {
        // If it can't be flattened, it is still a page.
        val shape = runCatching { shapeOf(photo, corners, foldAt) }.getOrDefault(PageShape(corners, null))
        return cutOut(photo, shape, foldAt, runCatching { ImageProcessor.findEdges(photo, shape) }.getOrNull(), null, out)
    }

    /** The page with this [shape], as [out]. */
    fun cutOut(photo: String, shape: PageShape, foldAt: Spot?, edges: PageEdges?, filter: PageFilter?, out: File, marks: List<PlacedMark> = emptyList()): BookPage {
        ImageProcessor.cutOut(photo, shape, out)
        val isBlurry = runCatching {
            val small = ImageProcessor.decode(out.path, BLUR_DIM)
            ImageProcessor.isBlurry(small).also { small.recycle() }
        }.getOrDefault(false)
        return BookPage(out.path, shape.corners, foldAt, edges, isBlurry, filter, marks)
    }

    /** How to flatten a page that dips into the fold beside it. */
    fun shapeOf(photo: String, corners: Corners, foldAt: Spot?): PageShape =
        BookFold.sideOf(corners, foldAt)?.let { ImageProcessor.shapeInBook(photo, corners, it) } ?: ImageProcessor.shapeOf(photo, corners)

    private const val NEARLY_SQUARE = 1.12f
    /** A fold that is seen as clearly as this is one, even if the shape leaves it open. */
    private const val CLEAR = 0.08f
    /** Enough to read the text of both pages, and to see whether they are sharp. */
    private const val TURN_DIM = 2000
    private const val BLUR_DIM = 1400
}
