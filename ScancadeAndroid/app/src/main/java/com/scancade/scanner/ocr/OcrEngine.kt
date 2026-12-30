package com.scancade.scanner.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.PageText
import com.scancade.scanner.smart.Readings
import com.scancade.scanner.smart.TextLayout
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.cancellation.CancellationException

/** Reads the text on a page. An interface, so tests can say what a page "reads" as. */
interface TextReader {

    /** Every recognised line, in the recogniser's order, with the place of each word in [bitmap]. */
    suspend fun recognize(bitmap: Bitmap): List<OcrLine>

    /** How many quarter turns to the right bring the text in [bitmap] upright; null if there is too little to tell. */
    suspend fun quarterTurns(bitmap: Bitmap): Int?

    /**
     * As well as it can be read: if much of it was hard to make out, it is read once more from a larger picture
     * with even light, and the surer lines of both are kept. That takes about a second longer.
     */
    suspend fun readWell(bitmap: Bitmap): List<OcrLine> {
        val first = recognize(bitmap)
        if (!Readings.isWeak(first)) return first
        // Whatever goes wrong with the second look, there is the first.
        return try {
            Readings.best(first, readCleaner(bitmap, Readings.enlargement(first, bitmap.width, bitmap.height)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            first
        } catch (e: OutOfMemoryError) {
            first
        }
    }

    private suspend fun readCleaner(bitmap: Bitmap, larger: Float): List<OcrLine> {
        val shown = ImageProcessor.enlarged(bitmap, larger)
        val clean = try {
            ImageProcessor.applyFilter(shown, PageFilter.MAGIC)
        } finally {
            if (shown !== bitmap) shown.recycle()
        }
        try {
            val (sx, sy) = bitmap.width.toFloat() / clean.width to bitmap.height.toFloat() / clean.height
            return recognize(clean).map { line -> OcrLine(line.words.map { it.scaled(sx, sy) }) }
        } finally {
            clean.recycle()
        }
    }

    suspend fun recognizeFile(path: String): String = readFile(path).text

    suspend fun readFile(path: String): PageText {
        val bitmap = ImageProcessor.decode(path, READ_DIM)
        return try {
            TextLayout.read(readWell(bitmap))
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        /** Enough detail for small print; larger pictures are only slower to read. */
        const val READ_DIM = 3000
    }
}

/** On-device text recognition (the model ships inside the app, so it works offline). */
class OcrEngine : TextReader {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> =
        recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().textBlocks
            .flatMap { it.lines }
            .map { line ->
                line.elements.mapNotNull { word ->
                    word.boundingBox?.let { b -> OcrWord(word.text, Box(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()), word.confidence) }
                }
            }
            .filter { it.isNotEmpty() }
            .map(::OcrLine)

    override suspend fun quarterTurns(bitmap: Bitmap): Int? =
        TextLayout.quarterTurns(recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().textBlocks.flatMap { it.lines }.map { it.text to it.angle })
}
