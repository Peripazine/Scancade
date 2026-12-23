package com.scancade.scanner.idphoto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.scancade.scanner.data.FileStore
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.export.JpegPdfWriter
import com.scancade.scanner.imaging.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns a framed photo into sheets that print in the real size: one PDF, or a JPG for every sheet. */
class SheetMaker(private val files: FileStore) {

    suspend fun make(photo: String, frame: PhotoFrame, plan: SheetPlan, format: ExportFormat): ExportResult = withContext(Dispatchers.IO) {
        val sheets = plan.sheets()
        if (sheets.isEmpty()) throw IOException("Choose at least one photo to print.")
        val folder = files.newExportFolder()
        val name = "ID photos ${plan.paper.label}"
        try {
            ImageProcessor.withMemory {
                val head = cutOut(photo, frame)
                try {
                    val sizes = sheets.flatMap { it.pieces }.map { it.size }.distinct()
                    val made = if (format == ExportFormat.PDF) {
                        listOf(File(folder, "$name.pdf").also { writePdf(it, head, sizes, sheets) })
                    } else {
                        val pictures = sizes.associateWith { sized(head, it, SHEET_DPI) }
                        sheets.mapIndexed { i, sheet ->
                            ensureActive()
                            File(folder, if (sheets.size == 1) "$name.jpg" else "${name}_${i + 1}.jpg").also { writeJpg(it, sheet, pictures) }
                        }
                    }
                    ExportResult(made, if (format == ExportFormat.PDF) format.mime else ExportFormat.JPEG.mime, 0)
                } finally {
                    head.recycle()
                }
            }
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e
        }
    }

    private fun writePdf(file: File, head: Bitmap, sizes: List<PhotoSize>, sheets: List<Sheet>) = write(file) { out ->
        JpegPdfWriter(out).use { pdf ->
            val pictures = sizes.associateWith { size ->
                val picture = sized(head, size, PHOTO_DPI)
                pdf.addPicture(jpeg(picture), picture.width, picture.height).also { if (picture !== head) picture.recycle() }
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
    }

    private fun writeJpg(file: File, sheet: Sheet, pictures: Map<PhotoSize, Bitmap>) {
        val page = Bitmap.createBitmap(pixels(sheet.width, SHEET_DPI), pixels(sheet.height, SHEET_DPI), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(page).apply { drawColor(Color.WHITE) }
            val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
            val line = Paint().apply { color = Color.rgb(153, 153, 153); style = Paint.Style.STROKE; strokeWidth = 2f }
            val places = sheet.pieces.map { (size, x, y) ->
                size to Rect(pixels(x, SHEET_DPI), pixels(y, SHEET_DPI), pixels(x + size.width, SHEET_DPI), pixels(y + size.height, SHEET_DPI))
            }
            for ((size, place) in places) canvas.drawBitmap(pictures.getValue(size), null, place, smooth)
            for ((_, place) in places) canvas.drawRect(place, line)
            val bytes = withResolution(jpeg(page), SHEET_DPI)
            write(file) { it.write(bytes) }
        } finally {
            page.recycle()
        }
    }

    /** Completely on the phone, or an error. */
    private fun write(file: File, content: (java.io.OutputStream) -> Unit) = FileOutputStream(file).use { out ->
        val buffered = out.buffered()
        content(buffered)
        buffered.flush()
        out.fd.sync()
    }

    companion object {
        /** What photos are printed with; more can't be told apart. */
        private const val SHEET_DPI = 300
        /** In a PDF the photo itself is kept sharper than that: it costs little, since the file holds it only once. */
        private const val PHOTO_DPI = 600
        /** Enough for a framed head from any camera, without loading all of a giant photo. */
        private const val PHOTO_DIM = 4000

        private fun points(mm: Float): Float = mm * 72 / 25.4f
        private fun pixels(mm: Float, dpi: Int): Int = (mm * dpi / 25.4f).roundToInt()

        /** The framed part of a photo at the photo's own resolution. */
        internal fun cutOut(photo: String, frame: PhotoFrame): Bitmap {
            val (w, h) = ImageProcessor.uprightSizeOf(photo) ?: throw IOException("The photo could not be read. Take or choose it again.")
            val corners = if (frame.turns % 2 == 0) frame.corners(w, h) else frame.corners(h, w)
            return ImageProcessor.flatten(photo, corners, PHOTO_DIM)
        }

        /** The framed square cut to the shape of [size], with at most [dpi] pixels to an inch. */
        internal fun sized(head: Bitmap, size: PhotoSize, dpi: Int): Bitmap {
            val cutWidth = (head.height * size.width / size.height).roundToInt().coerceIn(1, head.width)
            val tall = min(head.height, pixels(size.height, dpi)).coerceAtLeast(1)
            val wide = (tall * size.width / size.height).roundToInt().coerceAtLeast(1)
            var picture = Bitmap.createBitmap(head, (head.width - cutWidth) / 2, 0, cutWidth, head.height)
            // By halves first: made much smaller in one go, hair and edges would get jagged.
            while (true) {
                val half = picture.height / 2
                val (w, h) = if (half >= tall && picture.width / 2 >= wide) picture.width / 2 to half else wide to tall
                if (w == picture.width && h == picture.height) return picture
                val smaller = Bitmap.createScaledBitmap(picture, w, h, true)
                if (picture !== head) picture.recycle()
                picture = smaller
            }
        }

        private fun jpeg(picture: Bitmap): ByteArray {
            val bytes = ByteArrayOutputStream()
            if (!picture.compress(Bitmap.CompressFormat.JPEG, 93, bytes)) throw IOException("The photos could not be saved.")
            return bytes.toByteArray()
        }

        /** A JPG that says how many pixels go to an inch, so that programs print it in its real size. */
        internal fun withResolution(jpeg: ByteArray, dpi: Int): ByteArray {
            val note = byteArrayOf(
                0xFF.toByte(), 0xE0.toByte(), 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0, 1, 1,
                1, (dpi shr 8).toByte(), dpi.toByte(), (dpi shr 8).toByte(), dpi.toByte(), 0, 0,
            )
            // Right after the first two bytes of the file: in place of such a note, if there is one already.
            val old = if (jpeg.size > 20 && jpeg[2] == note[0] && jpeg[3] == note[1] && (6..9).all { jpeg[it] == note[it - 2] }) {
                2 + ((jpeg[4].toInt() and 0xFF) shl 8) + (jpeg[5].toInt() and 0xFF)
            } else 0
            return jpeg.copyOfRange(0, 2) + note + jpeg.copyOfRange(2 + old, jpeg.size)
        }
    }
}
