package com.scancade.scanner.desktop.windows

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/** A short film (AVI) in the ways that webcams send their pictures. */
internal object MadeUpFilm {

    enum class Kind(val code: String, val bits: Int) { MJPG("MJPG", 24), YUY2("YUY2", 16), RGB("\u0000\u0000\u0000\u0000", 24) }

    fun of(pictures: List<BufferedImage>, kind: Kind, perSecond: Int = 30): ByteArray {
        val (w, h) = pictures[0].width to pictures[0].height
        val frames = pictures.map { data(it, kind) }
        val most = frames.maxOf { it.size }
        val avih = numbers(1_000_000 / perSecond, most * perSecond, 0, 0x10, frames.size, 0, 1, most, w, h, 0, 0, 0, 0)
        val strh = "vids".bytes() + kind.code.bytes() + numbers(0, 0, 0, 1, perSecond, 0, frames.size, most, -1, 0) + shorts(0, 0, w, h)
        val strf = numbers(40, w, h) + shorts(1, kind.bits) + kind.code.bytes() + numbers(most, 0, 0, 0, 0)
        val name = if (kind == Kind.RGB) "00db" else "00dc"
        val index = ByteArrayOutputStream()
        val movie = ByteArrayOutputStream()
        for (frame in frames) {
            index.write(name.bytes() + numbers(0x10, movie.size() + 4, frame.size))
            movie.write(chunk(name, frame))
        }
        val head = list("hdrl", chunk("avih", avih) + list("strl", chunk("strh", strh) + chunk("strf", strf)))
        val body = "AVI ".bytes() + head + list("movi", movie.toByteArray()) + chunk("idx1", index.toByteArray())
        return "RIFF".bytes() + numbers(body.size) + body
    }

    private fun data(picture: BufferedImage, kind: Kind): ByteArray {
        val (w, h) = picture.width to picture.height
        fun rgb(x: Int, y: Int) = picture.getRGB(x, y).let { intArrayOf((it shr 16) and 0xFF, (it shr 8) and 0xFF, it and 0xFF) }
        return when (kind) {
            Kind.MJPG -> ByteArrayOutputStream().also { ImageIO.write(picture, "jpg", it) }.toByteArray()
            // Rows from the bottom up, each a multiple of four bytes long.
            Kind.RGB -> ByteArrayOutputStream().also { out ->
                for (y in h - 1 downTo 0) {
                    for (x in 0 until w) rgb(x, y).let { (r, g, b) -> out.write(b); out.write(g); out.write(r) }
                    repeat((4 - w * 3 % 4) % 4) { out.write(0) }
                }
            }.toByteArray()
            Kind.YUY2 -> ByteArrayOutputStream().also { out ->
                for (y in 0 until h) for (x in 0 until w step 2) {
                    val (a, b) = rgb(x, y) to rgb(x + 1, y)
                    fun light(c: IntArray) = (16 + 0.257 * c[0] + 0.504 * c[1] + 0.098 * c[2]).toInt()
                    out.write(light(a))
                    out.write((128 - 0.148 * a[0] - 0.291 * a[1] + 0.439 * a[2]).toInt())
                    out.write(light(b))
                    out.write((128 + 0.439 * a[0] - 0.368 * a[1] - 0.071 * a[2]).toInt())
                }
            }.toByteArray()
        }
    }

    private fun String.bytes() = toByteArray(Charsets.ISO_8859_1)
    private fun numbers(vararg values: Int): ByteArray = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach(::putInt) }.array()
    private fun shorts(vararg values: Int): ByteArray = ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach { putShort(it.toShort()) } }.array()
    private fun chunk(name: String, data: ByteArray) = name.bytes() + numbers(data.size) + data + ByteArray(data.size % 2)
    private fun list(kind: String, data: ByteArray) = chunk("LIST", kind.bytes() + data)
}
