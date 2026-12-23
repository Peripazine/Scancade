package com.scancade.scanner.desktop

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random

/** Made-up documents for the tests: nothing here comes from a real scan. */
object MadeUpScans {

    /** A photographed page: off-white paper with a heading and lines of grey "text". */
    fun pageJpeg(seed: Int, width: Int = 1240, height: Int = 1754): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(246, 244, 238)
        g.fillRect(0, 0, width, height)
        g.color = Color(40, 40, 48)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 56)
        g.drawString("SAMPLE STORE  #$seed", 100, 160)
        g.font = Font(Font.MONOSPACED, Font.PLAIN, 34)
        val random = Random(seed)
        var y = 260
        while (y < height - 160) {
            g.drawString("Item ${random.nextInt(100, 999)}  ....  ${random.nextInt(10, 500)}.00", 100, y)
            y += 56
        }
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    /** A tiny but valid one-page PDF with a line of text. */
    fun pdf(title: String): ByteArray {
        val content = "BT /F1 24 Tf 72 720 Td ($title) Tj ET"
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
            "<< /Length ${content.length} >>\nstream\n$content\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        objects.forEachIndexed { i, body ->
            offsets += out.length
            out.append("${i + 1} 0 obj\n$body\nendobj\n")
        }
        val xref = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.append("%010d 00000 n \n".format(it)) }
        out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().toByteArray(Charsets.ISO_8859_1)
    }

    fun write(folder: File, name: String, bytes: ByteArray): File = File(folder, name).apply { writeBytes(bytes) }
}
