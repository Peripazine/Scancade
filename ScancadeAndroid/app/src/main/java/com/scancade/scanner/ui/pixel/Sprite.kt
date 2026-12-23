package com.scancade.scanner.ui.pixel

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * A small picture drawn as text, one character per pixel. '.' is transparent; every other
 * character is looked up in [palette]. Icons use only '#', which is tinted where they are shown.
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

internal fun pixelsToImage(argb: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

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
