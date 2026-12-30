package com.scancade.scanner.imaging

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Opens the photos of a large sheet, and joins them at full size. */
internal object SheetWork {

    fun look(path: String): SheetPhoto = ImageProcessor.withMemory {
        val photo = ImageProcessor.small(path, SheetPiece.LOOK_DIM)
        SheetPhoto.of(Pixels(photo.w, photo.h, photo.pixels))
    }

    /** Saves the joined picture as [out], and returns a frame with nothing but photos in it. */
    fun join(sheet: LargeSheet, out: File): Corners = ImageProcessor.withMemory {
        val sizes = sheet.names.associateWith { path ->
            val (w, h) = ImageProcessor.uprightSizeOf(path) ?: throw IOException("A photo could not be read.")
            val k = min(1f, PART_DIM / max(w, h).toFloat())
            (w * k).roundToInt() to (h * k).roundToInt()
        }
        // A phone with little memory still gets the whole sheet, only smaller.
        try {
            join(sheet, sizes, MOST_PIXELS_OPENED, out)
        } catch (e: Throwable) {
            if (e !is OutOfMemoryError && e.cause !is OutOfMemoryError) throw e
            join(sheet, sizes, MOST_PIXELS_OPENED / 3, out)
        }
    }

    private fun join(sheet: LargeSheet, sizes: Map<String, Pair<Int, Int>>, mostPixels: Int, out: File): Corners {
        val painter = sheet.painter(mostPixels, LONGEST_SIDE_OPENED) { sizes.getValue(it) }
        val canvas = Bitmap.createBitmap(painter.w, painter.h, Bitmap.Config.ARGB_8888)
        try {
            painter.paint(board(canvas)) { index, use ->
                val path = sheet.names[index]
                val photo = ImageProcessor.decode(path, PART_DIM)
                try {
                    use(board(photo), ImageProcessor.orientationOf(path))
                } finally {
                    photo.recycle()
                }
            }
            ImageProcessor.save(canvas, out, quality = 96)
        } finally {
            canvas.recycle()
        }
        return painter.frame
    }

    fun board(bitmap: Bitmap): PixelBoard = object : PixelBoard {
        override val w = bitmap.width
        override val h = bitmap.height
        override fun read(into: IntArray, x: Int, y: Int, w: Int, h: Int) = bitmap.getPixels(into, 0, w, x, y, w, h)
        override fun write(from: IntArray, x: Int, y: Int, w: Int, h: Int) = bitmap.setPixels(from, 0, w, x, y, w, h)
    }

    /** The longer side of a photo to join. Most show no more detail than this, and larger ones need much more memory. */
    private const val PART_DIM = 4200
}
