package com.scancade.scanner.imaging

import java.io.IOException
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Opens the photos of a large sheet, and joins them at full size. (The desktop's version of the phone app's file.) */
internal object SheetWork {

    fun look(path: Path): SheetPhoto = ImageProcessor.withMemory { SheetPhoto.of(open(path, SheetPiece.LOOK_DIM)) }

    /** Saves the joined picture as [out], and returns a frame with nothing but photos in it. */
    fun join(sheet: LargeSheet, pathOf: (String) -> Path, out: Path): Corners = ImageProcessor.withMemory {
        val sizes = sheet.names.associateWith { name ->
            val (w, h) = PictureFiles.sizeOf(pathOf(name)) ?: throw IOException("\"${pathOf(name).fileName}\" can't be opened any more.")
            val k = min(1f, PART_DIM / max(w, h).toFloat())
            (w * k).roundToInt() to (h * k).roundToInt()
        }
        // A computer with little memory still gets the whole sheet, only smaller.
        try {
            join(sheet, sizes, pathOf, MOST_PIXELS_OPENED, out)
        } catch (e: Throwable) {
            if (e !is OutOfMemoryError && e.cause !is OutOfMemoryError) throw e
            join(sheet, sizes, pathOf, MOST_PIXELS_OPENED / 3, out)
        }
    }

    private fun join(sheet: LargeSheet, sizes: Map<String, Pair<Int, Int>>, pathOf: (String) -> Path, mostPixels: Int, out: Path): Corners {
        val painter = sheet.painter(mostPixels, LONGEST_SIDE_OPENED) { sizes.getValue(it) }
        val canvas = Pixels(painter.w, painter.h)
        painter.paint(canvas) { index, use -> use(open(pathOf(sheet.names[index]), PART_DIM), 1) }
        PictureFiles.save(Raster(canvas.w, canvas.h, canvas.argb), out, quality = 96)
        return painter.frame
    }

    /** The photo the right way up. */
    private fun open(path: Path, maxDim: Int): Pixels = PictureFiles.read(path, maxDim).fitting(maxDim).let { Pixels(it.width, it.height, it.pixels) }

    /** The longer side of a photo to join. Most show no more detail than this, and larger ones need much more memory. */
    private const val PART_DIM = 4200
}
