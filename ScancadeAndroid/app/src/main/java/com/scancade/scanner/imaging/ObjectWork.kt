package com.scancade.scanner.imaging

import java.io.File
import java.io.IOException

/** Takes things off a page in a photo of it. The corners are those of the page in the photo, the right way up. */
internal object ObjectWork {

    fun open(photo: String, corners: Corners): PageThings = ImageProcessor.withMemory { PageThings(pageOf(photo, corners, OPEN_DIM)) }

    /** Whether something seems to lie on the page. This is quick. */
    fun seesOne(photo: String, corners: Corners): Boolean = ImageProcessor.withMemory {
        ObjectFinder.find(pageOf(photo, corners, 1000).smaller(ObjectFinder.DIM)).any { it.looksLikeOne }
    }

    /** The same page in another photo, or null if it can't be found there. */
    fun second(things: PageThings, photo: String): SecondPhoto? = ImageProcessor.withMemory {
        val other = ImageProcessor.small(photo, SheetPiece.LOOK_DIM)
        SecondPhoto.of(things.page, Pixels(other.w, other.h, other.pixels))
    }

    /** Saves the photo with the page as [repair] leaves it. The rest of the photo stays as it is. */
    fun save(photo: String, corners: Corners, repair: PageRepair, second: String?, out: File) = ImageProcessor.withMemory {
        val needed = second?.let { path ->
            val other = ImageProcessor.flatten(path, Corners.WHOLE, SECOND_DIM)
            try {
                repair.neededOf(SheetWork.board(other))
            } finally {
                other.recycle()
            }
        }
        val whole = ImageProcessor.flatten(photo, Corners.WHOLE)
        try {
            repair.paint(SheetWork.board(whole), corners, needed)
            ImageProcessor.save(whole, out, quality = 96)
            ImageProcessor.sameCamera(photo, out.path)
        } finally {
            whole.recycle()
        }
    }

    private fun pageOf(photo: String, corners: Corners, photoDim: Int): Pixels {
        val page = ImageProcessor.flatten(photo, corners, photoDim)
        try {
            val pixels = Pixels(page.width, page.height)
            page.getPixels(pixels.argb, 0, page.width, 0, 0, page.width, page.height)
            if (pixels.w < 8 || pixels.h < 8) throw IOException("The page is too small.")
            return pixels.smaller(SheetPiece.LOOK_DIM)
        } finally {
            page.recycle()
        }
    }

    /** Of the whole photo: the page is often only two thirds of it. */
    private const val OPEN_DIM = 2200
    private const val SECOND_DIM = 4200
}
