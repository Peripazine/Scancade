package com.scancade.scanner.desktop.idphoto

import com.scancade.scanner.desktop.edit.NewFiles
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.export.JpegPdfWriter
import com.scancade.scanner.export.withResolution
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.Sheet
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.scaled
import java.io.IOException
import java.nio.file.Path
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns a framed photo into sheets that print in the real size, as the phone's SheetMaker does: one PDF, or a JPG for every sheet. */
object SheetMaker {

    /** What photos are printed with; more can't be told apart. */
    private const val SHEET_DPI = 300
    /** In a PDF the photo itself is kept sharper than that: it costs little, since the file holds it only once. */
    private const val PHOTO_DPI = 600
    /** Enough for a framed head from any camera, without loading all of a giant photo. */
    private const val PHOTO_DIM = 4000
    private const val JPEG_QUALITY = 93
    /** The thin grey lines that show where to cut. */
    private const val LINE = 0xFF999999.toInt()

    private fun points(mm: Float): Float = mm * 72 / 25.4f
    private fun pixels(mm: Float, dpi: Int): Int = (mm * dpi / 25.4f).roundToInt()

    /** Saves the sheets in [folder], never over an existing file, and returns the files made. */
    fun make(photo: Path, frame: PhotoFrame, plan: SheetPlan, format: SaveFormat, folder: Path): List<Path> {
        val sheets = plan.sheets()
        if (sheets.isEmpty()) throw IOException("Choose at least one photo to print.")
        val name = "ID photos ${plan.paper.label}"
        val sizes = sheets.flatMap { it.pieces }.map { it.size }.distinct()
        ImageProcessor.withMemory {
            val head = cutOut(photo, frame)
            return NewFiles.all(folder) {
                if (format == SaveFormat.PDF) {
                    write("$name.pdf") { out -> JpegPdfWriter(out).use { writePdf(it, head, sizes, sheets) } }
                } else {
                    if (sheets.size > 1) inOwnFolder(name)
                    sheets.forEachIndexed { i, sheet ->
                        val picture = withResolution(ImageProcessor.jpeg(draw(sheet, head), JPEG_QUALITY), SHEET_DPI)
                        write(if (sheets.size == 1) "$name.jpg" else "${name}_${i + 1}.jpg") { it.write(picture) }
                    }
                }
            }
        }
    }

    private fun writePdf(pdf: JpegPdfWriter, head: Raster, sizes: List<PhotoSize>, sheets: List<Sheet>) {
        val pictures = sizes.associateWith { size ->
            val shape = shapeOf(head, size)
            val tall = min(head.height, pixels(size.height, PHOTO_DPI)).coerceAtLeast(1)
            val picture = shape.scaled((tall * size.width / size.height).roundToInt().coerceAtLeast(1), tall)
            pdf.addPicture(ImageProcessor.jpeg(picture, JPEG_QUALITY), picture.width, picture.height)
        }
        for (sheet in sheets) {
            pdf.addSheet(
                points(sheet.width),
                points(sheet.height),
                sheet.pieces.map { (size, x, y) ->
                    // A PDF counts from the bottom.
                    JpegPdfWriter.Placed(pictures.getValue(size), points(x), points(sheet.height - y - size.height), points(size.width), points(size.height))
                },
            )
        }
    }

    /** A whole sheet as one picture, with lines to cut along. */
    internal fun draw(sheet: Sheet, head: Raster): Raster {
        val page = Raster.filled(pixels(sheet.width, SHEET_DPI), pixels(sheet.height, SHEET_DPI), -1)
        // Rounded to whole pixels, photos of one size can differ by one.
        val made = HashMap<Triple<PhotoSize, Int, Int>, Raster>()
        val places = sheet.pieces.map { (size, x, y) ->
            val (left, top) = pixels(x, SHEET_DPI) to pixels(y, SHEET_DPI)
            val (w, h) = pixels(x + size.width, SHEET_DPI) - left to pixels(y + size.height, SHEET_DPI) - top
            val picture = made.getOrPut(Triple(size, w, h)) { shapeOf(head, size).scaled(w, h) }
            for (row in 0 until min(h, page.height - top)) picture.pixels.copyInto(page.pixels, (top + row) * page.width + left, row * w, row * w + min(w, page.width - left))
            intArrayOf(left, top, left + w, top + h)
        }
        for ((left, top, right, bottom) in places) {
            for (y in listOf(top, bottom)) page.line(left - 1, y - 1, right + 1, y + 1)
            for (x in listOf(left, right)) page.line(x - 1, top - 1, x + 1, bottom + 1)
        }
        return page
    }

    private fun Raster.line(left: Int, top: Int, right: Int, bottom: Int) {
        for (y in top.coerceIn(0, height) until bottom.coerceIn(0, height)) pixels.fill(LINE, y * width + left.coerceIn(0, width), y * width + right.coerceIn(0, width))
    }

    /** The framed part of a photo at the photo's own resolution. */
    internal fun cutOut(photo: Path, frame: PhotoFrame): Raster {
        val (w, h) = ImageProcessor.sizeOf(photo) ?: throw IOException("The photo could not be read. Take or choose it again.")
        val corners = if (frame.turns % 2 == 0) frame.corners(w, h) else frame.corners(h, w)
        return ImageProcessor.flatten(photo, corners, PHOTO_DIM)
    }

    /** The middle of the framed square, as wide as photos of this [size] are. */
    private fun shapeOf(head: Raster, size: PhotoSize): Raster {
        val w = (head.height * size.width / size.height).roundToInt().coerceIn(1, head.width)
        return if (w == head.width) head else head.part((head.width - w) / 2, 0, w, head.height)
    }
}

/** A rectangle out of a picture. */
internal fun Raster.part(left: Int, top: Int, w: Int, h: Int): Raster =
    Raster(w, h).also { for (y in 0 until h) pixels.copyInto(it.pixels, y * w, (top + y) * width + left, (top + y) * width + left + w) }
