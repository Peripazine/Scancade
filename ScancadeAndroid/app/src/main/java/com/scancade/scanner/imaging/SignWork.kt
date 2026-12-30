package com.scancade.scanner.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.MarkPainter
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.PlacedMark
import java.io.File
import java.io.IOException

/** Signatures and stamps on this phone: their pictures, and pages with them. */
object SignWork {

    /** A picture that can be see-through, or null if there is none. */
    fun read(path: String): Pixels? {
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return Pixels(bitmap.width, bitmap.height, pixels).also { bitmap.recycle() }
    }

    /** The [page] with its [marks], whose pictures are in this [folder] unless they say otherwise. It may be the same picture as before. */
    fun signed(page: Bitmap, marks: List<PlacedMark>, folder: File? = null): Bitmap {
        if (marks.isEmpty()) return page
        val paper = if (page.isMutable) page else page.copy(Bitmap.Config.ARGB_8888, true).also { page.recycle() }
        val board = SheetWork.board(paper)
        for (mark in marks) {
            // Leaving out a signature without a word would be worse than not saving the page.
            val picture = read((File(mark.file).takeIf { it.isAbsolute } ?: File(folder, mark.file)).path) ?: throw IOException("A signature on this page could not be read.")
            MarkPainter.paint(board, picture, mark)
        }
        return paper
    }

    /** The [picture] of a signature or stamp as a file of its own, called [name], in this [folder]. */
    fun file(folder: File, name: String, picture: Pixels, format: MarkFormat): File {
        val shown = format.shown(picture)
        val file = File(folder, "$name.${format.extension}")
        if (format == MarkFormat.PNG) {
            file.writeBytes(MarkShelf.png(shown))
        } else {
            val bitmap = Bitmap.createBitmap(shown.argb, shown.w, shown.h, Bitmap.Config.ARGB_8888)
            val isDone = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
            if (!isDone) throw IOException("The picture could not be made.")
        }
        return file
    }

    /** What is written in a photo of paper, see-through around it. */
    fun inkOf(path: String): Pixels? {
        val photo = ImageProcessor.small(path, InkPicker.DIM)
        return InkPicker.pick(Pixels(photo.w, photo.h, photo.pixels))
    }

    /** How many times as tall as wide a page is that is cut out of a [photo] like this. */
    fun tallOf(photo: String, shape: PageShape): Float = shape.heightForWidth ?: ImageProcessor.tallOf(photo)(shape.corners)

    /** A page that is still to be cut out of a [photo], as large as a screen needs it, with its filter. */
    fun preview(photo: String, shape: PageShape, filter: PageFilter, edges: PageEdges?): Bitmap {
        val page = ImageProcessor.flatten(photo, shape, 1600)
        return ImageProcessor.applyFilter(page, filter, edges).also { if (it !== page) page.recycle() }
    }

    /** A page as large as a screen needs it, with its filter but without what is signed on it. */
    fun preview(path: String, filter: PageFilter, edges: PageEdges?): Bitmap {
        val source = ImageProcessor.decode(path, 1600)
        return ImageProcessor.applyFilter(source, filter, edges).also { if (it !== source) source.recycle() }
    }
}
