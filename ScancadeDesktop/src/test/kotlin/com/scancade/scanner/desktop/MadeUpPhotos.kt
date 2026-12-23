package com.scancade.scanner.desktop

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.random.Random

/**
 * Made-up photos for the editor's tests: a sheet of off-white paper with lines of made-up text, lying a
 * little crooked on a dark table. Nothing here comes from a real scan. [corners] says where the sheet is.
 */
object MadeUpPhotos {

    class Photo(val image: BufferedImage, val corners: Corners) {
        fun jpeg(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
        fun png(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    fun pageOnTable(seed: Int = 1, width: Int = 1600, height: Int = 1200, degrees: Double = 6.0): Photo {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        // A dark wooden table, with a little grain.
        val random = Random(seed)
        g.color = Color(74, 52, 38)
        g.fillRect(0, 0, width, height)
        for (i in 0 until 400) {
            g.color = Color(60 + random.nextInt(30), 42 + random.nextInt(20), 30 + random.nextInt(14))
            val y = random.nextInt(height)
            g.fillRect(0, y, width, 1 + random.nextInt(3))
        }
        // An A4 sheet, turned a few degrees about the middle of the photo.
        val pageH = height * 0.78
        val pageW = pageH / 1.4142
        val turn = AffineTransform.getRotateInstance(Math.toRadians(degrees), width / 2.0, height / 2.0)
        val x0 = (width - pageW) / 2
        val y0 = (height - pageH) / 2
        val saved = g.transform
        g.transform(turn)
        g.color = Color(246, 244, 238)
        g.fill(java.awt.geom.Rectangle2D.Double(x0, y0, pageW, pageH))
        g.color = Color(38, 38, 46)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 34)
        g.drawString("MADE-UP STORE  #$seed", (x0 + 50).toFloat(), (y0 + 80).toFloat())
        g.font = Font(Font.MONOSPACED, Font.PLAIN, 22)
        var y = y0 + 140
        while (y < y0 + pageH - 60) {
            g.drawString("Item ${random.nextInt(100, 999)}  .......  ${random.nextInt(10, 500)}.00", (x0 + 50).toFloat(), y.toFloat())
            y += 34
        }
        g.stroke = BasicStroke(2f)
        g.drawLine((x0 + 50).toInt(), (y0 + pageH - 50).toInt(), (x0 + pageW - 50).toInt(), (y0 + pageH - 50).toInt())
        g.transform = saved
        g.dispose()
        val points = listOf(x0 to y0, x0 + pageW to y0, x0 + pageW to y0 + pageH, x0 to y0 + pageH).map { (x, yy) ->
            val p = turn.transform(java.awt.geom.Point2D.Double(x, yy), null)
            Spot((p.x / width).toFloat(), (p.y / height).toFloat())
        }
        return Photo(image, Corners.of(points))
    }

    /** A flat made-up page, as the phone sends them: no table around it. */
    fun flatPage(seed: Int, width: Int = 620, height: Int = 877): BufferedImage {
        val bytes = MadeUpScans.pageJpeg(seed, width, height)
        return ImageIO.read(bytes.inputStream())
    }
}

/** Puts an EXIF block with an orientation and a 35 mm focal length right after the JPEG's start. */
fun withExif(jpeg: ByteArray, orientation: Int, film35: Int): ByteArray {
    fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
    fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    val tiff = ByteArrayOutputStream().apply {
        write(byteArrayOf('I'.code.toByte(), 'I'.code.toByte()) + le16(42) + le32(8))
        write(le16(2))
        write(le16(0x0112) + le16(3) + le32(1) + le16(orientation) + le16(0))
        write(le16(0x8769) + le16(4) + le32(1) + le32(38))
        write(le32(0))
        write(le16(1))
        write(le16(0xA405) + le16(3) + le32(1) + le16(film35) + le16(0))
        write(le32(0))
    }.toByteArray()
    val body = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
    val length = body.size + 2
    val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + body
    return jpeg.copyOfRange(0, 2) + segment + jpeg.copyOfRange(2, jpeg.size)
}
