package com.scancade.scanner.export

/** What a file will look like before it is made, laid out by the same rules as the file itself. */
object PreviewPages {

    /** For pages of so many pixels, in order. Empty for a text file, which has no pages. */
    fun of(sizes: List<Pair<Int, Int>>, options: ExportOptions): List<PaperPage> = when (options.format) {
        ExportFormat.TEXT -> emptyList()
        ExportFormat.PDF -> PageLayouts.of(sizes, options.layout, options.paper, options.card, options.custom)
        else -> sizes.mapIndexed { i, (w, h) -> PaperPage(w.toFloat(), h.toFloat(), listOf(PlacedScan(i, 0f, 0f, w.toFloat(), h.toFloat()))) }
    }
}
