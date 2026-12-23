package com.scancade.scanner.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.PageText
import com.scancade.scanner.smart.TextLayout
import kotlinx.coroutines.tasks.await

/** Reads the text on a page. An interface, so tests can say what a page "reads" as. */
interface TextReader {

    /** Every recognised line, in the recogniser's order, with the place of each word in [bitmap]. */
    suspend fun recognize(bitmap: Bitmap): List<OcrLine>

    /** How many quarter turns to the right bring the text in [bitmap] upright; 0 if there is too little to tell. */
    suspend fun quarterTurns(bitmap: Bitmap): Int

    suspend fun recognizeFile(path: String): String = readFile(path).text

    suspend fun readFile(path: String): PageText {
        val bitmap = ImageProcessor.decode(path, READ_DIM)
        return try {
            TextLayout.read(recognize(bitmap))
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

    override suspend fun quarterTurns(bitmap: Bitmap): Int =
        TextLayout.quarterTurns(recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().textBlocks.flatMap { it.lines }.map { it.text to it.angle })
}
