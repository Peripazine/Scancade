package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.floor

/** The QR code's modules, without the quiet zone. */
class QrMatrix(val size: Int, private val dark: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]

    companion object {
        /** Medium error correction: still reads with a bit of glare on the screen. */
        fun of(text: String): QrMatrix {
            val code = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
            val m = code.matrix
            return QrMatrix(m.width, BooleanArray(m.width * m.height) { m.get(it % m.width, it / m.width).toInt() == 1 })
        }
    }
}

/** Light "paper" around the code: phone cameras read dark-on-light codes best. */
val QrPaper = Color(0xFFF3F7FF)
private const val QUIET = 4

/**
 * Draws the code with every module a whole number of screen pixels, so its edges stay sharp,
 * in the app's navy on the page white of the phone app's artwork.
 */
@Composable
fun QrCode(payload: String, modifier: Modifier = Modifier) {
    val matrix = remember(payload) { QrMatrix.of(payload) }
    val total = matrix.size + QUIET * 2
    // As large as fits with whole-pixel modules, and no larger, so a frame around it hugs the paper.
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val cell = floor(with(density) { maxWidth.toPx() } / total).coerceAtLeast(1f)
        val side = with(density) { (cell * total).toDp() }
        QrCanvas(matrix, cell, Modifier.size(side))
    }
}

@Composable
private fun QrCanvas(matrix: QrMatrix, cell: Float, modifier: Modifier) {
    Canvas(modifier.aspectRatio(1f).semantics { contentDescription = "QR code for the Scancade phone app" }) {
        val total = matrix.size + QUIET * 2
        val drawn = cell * total
        val left = floor((size.width - drawn) / 2).coerceAtLeast(0f)
        val top = floor((size.height - drawn) / 2).coerceAtLeast(0f)
        drawRect(QrPaper, Offset(left, top), Size(drawn, drawn))
        for (y in 0 until matrix.size) {
            var x = 0
            while (x < matrix.size) {
                if (!matrix[x, y]) {
                    x++
                    continue
                }
                val start = x
                while (x < matrix.size && matrix[x, y]) x++
                drawRect(
                    Px.Night,
                    Offset(left + (start + QUIET) * cell, top + (y + QUIET) * cell),
                    Size((x - start) * cell, cell),
                )
            }
        }
    }
}
