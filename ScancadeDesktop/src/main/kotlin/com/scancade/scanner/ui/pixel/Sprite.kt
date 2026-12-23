package com.scancade.scanner.ui.pixel

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * A small picture drawn as text, one character per pixel. '.' is transparent; every other
 * character is looked up in [palette]. Icons use only '#', which is tinted where they are shown.
 * (Same as the phone app's Sprite; only [pixelsToImage] differs.)
 */
class Sprite(art: String, private val palette: Map<Char, Color> = mapOf('#' to Color.White)) {

    val rows: List<String> = art.trimIndent().lines()
    val width: Int = rows.maxOf { it.length }
    val height: Int = rows.size

    /** Pixels as ARGB, row by row. */
    val argb: IntArray by lazy {
        IntArray(width * height) { i ->
            val c = rows[i / width].getOrElse(i % width) { '.' }
            if (c == '.') 0 else palette.getValue(c).toArgb()
        }
    }

    val painter: Painter by lazy { PixelPainter(pixelsToImage(argb, width, height)) }
}

/** ARGB pixels to a Skia image (BGRA in memory on a little-endian computer, premultiplied). */
internal fun pixelsToImage(argb: IntArray, width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(width * height * 4)
    for (i in argb.indices) {
        val c = argb[i]
        val a = c ushr 24
        fun premultiplied(channel: Int) = if (a == 255) channel else (channel * a + 127) / 255
        bytes[i * 4] = premultiplied(c and 0xFF).toByte()
        bytes[i * 4 + 1] = premultiplied((c shr 8) and 0xFF).toByte()
        bytes[i * 4 + 2] = premultiplied((c shr 16) and 0xFF).toByte()
        bytes[i * 4 + 3] = a.toByte()
    }
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
    return Image.makeRaster(info, bytes, width * 4).toComposeImageBitmap()
}

/** Draws a tiny image so that every art pixel covers the same whole number of screen pixels. */
private class PixelPainter(private val image: ImageBitmap) : Painter() {

    override val intrinsicSize: Size = Size.Unspecified

    override fun DrawScope.onDraw() {
        val cell = minOf(size.width / image.width, size.height / image.height).let { if (it >= 1f) it.toInt().toFloat() else it }
        val shown = IntSize((image.width * cell).toInt(), (image.height * cell).toInt())
        drawImage(
            image = image,
            dstOffset = IntOffset(((size.width - shown.width) / 2).toInt(), ((size.height - shown.height) / 2).toInt()),
            dstSize = shown,
            filterQuality = FilterQuality.None,
        )
    }
}
