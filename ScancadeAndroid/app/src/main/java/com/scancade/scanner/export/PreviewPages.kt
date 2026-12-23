package com.scancade.scanner.export

/** A page of the file that is made of a scan: how large it is, and which pictures are where on it, from the top left. */
class PreviewPage(val width: Float, val height: Float, val pictures: List<Picture>) {

    /** The page number [scan] of the scan. If it is [turned] a quarter to the right, its own width is this [height]. */
    class Picture(val scan: Int, val x: Float, val y: Float, val width: Float, val height: Float, val turned: Boolean = false, val card: Boolean = false)
}

/** What a file will look like before it is made, laid out by the same rules as the file itself. */
object PreviewPages {

    /** For pages of so many pixels, in order. Empty for a text file, which has no pages. */
    fun of(sizes: List<Pair<Int, Int>>, options: ExportOptions): List<PreviewPage> = when {
        options.format == ExportFormat.TEXT -> emptyList()
        options.format != ExportFormat.PDF -> sizes.mapIndexed { i, (w, h) ->
            PreviewPage(w.toFloat(), h.toFloat(), listOf(PreviewPage.Picture(i, 0f, 0f, w.toFloat(), h.toFloat())))
        }
        options.layout.isId -> CardPages.of(sizes, options.card, options.layout, options.paper).map { page ->
            PreviewPage(page.width, page.height, page.sides.map { PreviewPage.Picture(it.scan, it.x, it.y, it.width, it.height, it.turned, card = true) })
        }
        else -> sizes.mapIndexed { i, (w, h) ->
            val place = options.paper.place(w, h)
            PreviewPage(place.pageWidth, place.pageHeight, listOf(PreviewPage.Picture(i, place.x, place.pageHeight - place.y - place.height, place.width, place.height)))
        }
    }
}
