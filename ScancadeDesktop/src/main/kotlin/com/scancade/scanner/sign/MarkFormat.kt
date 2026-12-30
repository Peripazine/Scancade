package com.scancade.scanner.sign

import com.scancade.scanner.imaging.Pixels
import kotlin.math.max

// This file is the same in both apps.

/** A saved signature or stamp as a file of its own, for other apps. */
enum class MarkFormat(val label: String, val extension: String, val mime: String) {
    /** Only the ink, so that it can be laid on anything. */
    PNG("PNG", "png", "image/png"),

    /** On white paper, for what can't show see-through pictures. */
    JPG("JPG", "jpg", "image/jpeg"),
    ;

    /** The [picture] of a signature or stamp as it is in such a file. */
    fun shown(picture: Pixels): Pixels {
        if (this == PNG) return picture
        val edge = 8 + max(picture.w, picture.h) / 20
        val (w, h) = picture.w + 2 * edge to picture.h + 2 * edge
        val ink = InkPicker.onPaper(picture)
        return Pixels(w, h, IntArray(w * h) { i ->
            val (x, y) = i % w - edge to i / w - edge
            if (x in 0 until ink.w && y in 0 until ink.h) ink.argb[y * ink.w + x] else WHITE
        })
    }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
