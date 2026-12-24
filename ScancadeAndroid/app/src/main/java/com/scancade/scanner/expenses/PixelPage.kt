package com.scancade.scanner.expenses

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A picture of single colours, row by row, as [argb]. */
class Pixels(val width: Int, val height: Int, val argb: IntArray) {

    /** Every pixel as a square of [times] by [times], so that no program that shows it larger can blur it. */
    fun enlarged(times: Int): Pixels = Pixels(width * times, height * times, IntArray(width * times * height * times) { i ->
        argb[i / (width * times) / times * width + i % (width * times) / times]
    })

    /** Without see-through parts: these show [behind]. */
    fun over(behind: Int): Pixels = Pixels(width, height, IntArray(argb.size) { if (argb[it] ushr 24 == 0) behind else argb[it] })

    /** Red, green and blue of every pixel. */
    fun rgb(): ByteArray = ByteArray(argb.size * 3) { i -> (argb[i / 3] shr (16 - i % 3 * 8)).toByte() }

    fun png(): ByteArray {
        val clear = argb.any { it ushr 24 != 0xFF }
        val size = if (clear) 4 else 3
        // Each row says only what differs from the one above it, which is little in pixel art.
        val rows = ByteArray((width * size + 1) * height)
        fun part(x: Int, y: Int, k: Int): Int = if (y < 0) 0 else argb[y * width + x].let { if (k == 3) it ushr 24 else it shr (16 - k * 8) }
        var at = 0
        for (y in 0 until height) {
            rows[at++] = 2
            for (x in 0 until width) for (k in 0 until size) rows[at++] = (part(x, y, k) - part(x, y - 1, k)).toByte()
        }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun chunk(name: String, data: ByteArray) {
            val body = name.toByteArray(Charsets.ISO_8859_1) + data
            out.write(bytes(data.size))
            out.write(body)
            out.write(bytes(CRC32().apply { update(body) }.value.toInt()))
        }
        chunk("IHDR", bytes(width) + bytes(height) + byteArrayOf(8, if (clear) 6 else 2, 0, 0, 0))
        chunk("IDAT", packed(rows))
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun bytes(value: Int) = ByteArray(4) { (value ushr (24 - it * 8)).toByte() }
}

internal fun packed(data: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    val packer = Deflater(Deflater.BEST_COMPRESSION)
    DeflaterOutputStream(out, packer).use { it.write(data) }
    packer.end()
    return out.toByteArray()
}

/** What stands on a page, in points (1/72 inch) from its top left. */
sealed interface Mark {
    class Fill(val x: Float, val y: Float, val width: Float, val height: Float, val argb: Int) : Mark
    class Words(val text: String, val x: Float, val line: Float, val size: Float, val argb: Int, val type: PixelType) : Mark
    class Picture(val pixels: Pixels, val x: Float, val y: Float, val width: Float, val height: Float) : Mark
}

/**
 * A page described by its [marks] alone, so the same page can be shown on the screen and written to a PDF. Everything
 * on it is a rectangle, also the letters: that is what makes drawing it this simple.
 */
class PixelPage(val width: Float, val height: Float) {

    val marks = mutableListOf<Mark>()

    fun fill(x: Float, y: Float, width: Float, height: Float, argb: Int) {
        if (width > 0f && height > 0f) marks += Mark.Fill(x, y, width, height, argb)
    }

    fun picture(pixels: Pixels, x: Float, y: Float, width: Float, height: Float) {
        marks += Mark.Picture(pixels, x, y, width, height)
    }

    /** Writes [text] on the [line]; [x] is where it starts, or with [align] its middle (0.5) or its end (1). */
    fun words(text: String, x: Float, line: Float, size: Float, argb: Int, type: PixelType, align: Float = 0f) {
        val plain = type.plain(text)
        if (plain.isNotBlank()) marks += Mark.Words(plain, x - type.width(plain, size) * align, line, size, argb, type)
    }

    /** As a picture of [wide] pixels across. Not for the window's own thread. */
    fun draw(wide: Int, paper: Int = 0xFFFFFFFF.toInt()): Pixels {
        val k = wide / width
        val high = (height * k).roundToInt().coerceAtLeast(1)
        val argb = IntArray(wide * high) { paper }

        fun fill(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
            val (l, r) = max(0f, left * k) to min(wide.toFloat(), right * k)
            val (t, b) = max(0f, top * k) to min(high.toFloat(), bottom * k)
            if (l >= r || t >= b) return
            for (y in floor(t).toInt() until ceil(b).toInt()) {
                val down = min(b, y + 1f) - max(t, y.toFloat())
                for (x in floor(l).toInt() until ceil(r).toInt()) {
                    val part = down * (min(r, x + 1f) - max(l, x.toFloat()))
                    val i = y * wide + x
                    argb[i] = if (part > 0.996f) color else mix(argb[i], color, part)
                }
            }
        }
        for (mark in marks) when (mark) {
            is Mark.Fill -> fill(mark.x, mark.y, mark.x + mark.width, mark.y + mark.height, mark.argb)
            is Mark.Words -> {
                var x = mark.x
                val s = mark.size / 1000f
                for (letter in mark.text) {
                    val glyph = mark.type.glyph(letter)
                    for ((left, low, right, up) in mark.type.boxes(glyph)) fill(x + left * s, mark.line - up * s, x + right * s, mark.line - low * s, mark.argb)
                    x += mark.type.advances[glyph] * s
                }
            }
            is Mark.Picture -> {
                val (l, t) = (mark.x * k).roundToInt() to (mark.y * k).roundToInt()
                val (r, b) = ((mark.x + mark.width) * k).roundToInt() to ((mark.y + mark.height) * k).roundToInt()
                val own = mark.pixels
                for (y in max(0, t) until min(high, b)) for (x in max(0, l) until min(wide, r)) {
                    val c = own.argb[((y - t + 0.5f) / (b - t) * own.height).toInt() * own.width + ((x - l + 0.5f) / (r - l) * own.width).toInt()]
                    if (c ushr 24 != 0) argb[y * wide + x] = c
                }
            }
        }
        return Pixels(wide, high, argb)
    }

    private fun mix(under: Int, over: Int, part: Float): Int {
        fun one(shift: Int): Int {
            val (a, b) = ((under ushr shift) and 0xFF) to ((over ushr shift) and 0xFF)
            return (a + (b - a) * part).roundToInt() shl shift
        }
        return one(24) or one(16) or one(8) or one(0)
    }
}
