package com.scancade.scanner.imaging

import com.scancade.scanner.data.PageFilter

/** What to do, one after the other, to give a page the look of [filter]. */
internal fun stepsOf(filter: PageFilter, w: Int, h: Int, photographed: RowReader): List<RowFilter> {
    if (filter == PageFilter.ORIGINAL) return emptyList()
    val smoother = ScreenSmoother.measure(w, h, photographed)
    // With a copy of the step, so that reading a row doesn't disturb the notes of the step itself.
    val page = if (smoother == null) photographed else CleanedRows(photographed, smoother.another())
    val stripes = smoother?.strength ?: 0f
    val tones = PageTones.measure(w, h, page)
    fun magic() = MagicColor.measure(w, h, tones, stripes, page)
    // The stripes of a screen only show in a sharp photo, and big pixels don't need one.
    val focus = if (smoother != null || filter == PageFilter.PIXEL_ART) null else FocusFixer.measure(w, h, photographed)
    return listOfNotNull(
        smoother,
        focus,
        when (filter) {
            PageFilter.ORIGINAL -> null
            PageFilter.GRAYSCALE -> Greys(w)
            PageFilter.NO_SHADOWS -> NoShadows(w, EvenLight.measure(w, h, tones, page))
            PageFilter.LIGHTEN -> Lighten(Histogram.of(w, h, page), tones.isDark)
            PageFilter.SHARPEN -> Sharpen(w, h, stripes, page)
            PageFilter.BLACK_WHITE -> BlackWhite.measure(w, h, tones, stripes, page)
            PageFilter.WARM_PAPER -> TwoTone.warmPaper(magic())
            PageFilter.INVERT -> TwoTone.inverted(magic())
            PageFilter.PIXEL_ART -> PixelArtFilter.measure(w, h, magic(), page)
            PageFilter.MAGIC -> magic()
        },
    )
}