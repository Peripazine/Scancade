package com.scancade.scanner.imaging

import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.MarkShelf
import java.nio.file.Path
import java.nio.file.Paths

/** The pictures of signatures and stamps on this computer. (The desktop's version of the phone app's file.) */
object SignWork {

    /** A picture that can be see-through, or null if there is none. */
    fun read(path: String): Pixels? = PictureFiles.seeThrough(Paths.get(path))

    /** The [picture] of a signature or stamp as the bytes of a file of its own. */
    fun bytesOf(picture: Pixels, format: MarkFormat): ByteArray {
        val shown = format.shown(picture)
        return if (format == MarkFormat.PNG) MarkShelf.png(shown) else ImageProcessor.jpeg(Raster(shown.w, shown.h, shown.argb), 95)
    }

    /** What is written in a picture of paper, see-through around it. */
    fun inkOf(path: Path): Pixels? = ImageProcessor.withMemory { InkPicker.pick(SheetWork.open(path, InkPicker.DIM)) }
}
