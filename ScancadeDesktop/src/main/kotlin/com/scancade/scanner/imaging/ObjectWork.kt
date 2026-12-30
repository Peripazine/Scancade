package com.scancade.scanner.imaging

import java.io.IOException
import java.nio.file.Path

/** Takes things off a page in a picture of it. The corners are those of the page in the picture. (The desktop's version of the phone app's file.) */
internal object ObjectWork {

    fun open(photo: Path, corners: Corners): PageThings = ImageProcessor.withMemory {
        val page = ImageProcessor.flatten(photo, corners, OPEN_DIM)
        if (page.width < 8 || page.height < 8) throw IOException("The page is too small.")
        PageThings(Pixels(page.width, page.height, page.pixels).smaller(SheetPiece.LOOK_DIM))
    }

    /** The same page in another photo, or null if it can't be found there. */
    fun second(things: PageThings, photo: Path): SecondPhoto? = ImageProcessor.withMemory { SecondPhoto.of(things.page, SheetWork.open(photo, SheetPiece.LOOK_DIM)) }

    /** Saves the picture with the page as [repair] leaves it. The rest of the picture stays as it is. */
    fun save(photo: Path, corners: Corners, repair: PageRepair, second: Path?, out: Path) = ImageProcessor.withMemory {
        val needed = second?.let { repair.neededOf(SheetWork.open(it, SECOND_DIM)) }
        val (w, h) = ImageProcessor.sizeOf(photo) ?: throw IOException("\"${photo.fileName}\" can't be opened any more.")
        val whole = SheetWork.open(photo, longestSideOpened(w, h))
        repair.paint(whole, corners, needed)
        ImageProcessor.save(Raster(whole.w, whole.h, whole.argb), out, quality = 96)
        ImageProcessor.sameCamera(photo, out)
    }

    /** Of the whole photo: the page is often only two thirds of it. It is kept at this size anyway, to find the text. */
    private const val OPEN_DIM = 2000
    private const val SECOND_DIM = 4200
}
