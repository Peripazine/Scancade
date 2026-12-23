package com.scancade.scanner.export

import java.io.Closeable
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale

/**
 * Minimal PDF 1.4 writer that embeds JPEG pages as-is (DCTDecode), so PDFs stay small,
 * and can add an invisible text layer (text render mode 3) so the PDF is searchable and
 * text can be selected/copied in any PDF viewer.
 *
 * Coordinates are PDF points, origin at the bottom-left of the page.
 */
class JpegPdfWriter(private val out: OutputStream) : Closeable {

    data class TextRun(val text: String, val x: Float, val baselineY: Float, val fontSize: Float, val width: Float)

    private var offset = 0L
    private val offsets = HashMap<Int, Long>()
    private val pageIds = mutableListOf<Int>()
    private var nextId = 4 // 1 = catalog, 2 = page tree, 3 = font
    private var closed = false

    init {
        writeRaw("%PDF-1.4\n%âãÏÓ\n")
        writeObject(1, "<< /Type /Catalog /Pages 2 0 R >>")
        writeObject(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
    }

    fun addPage(
        jpeg: ByteArray,
        imageWidthPx: Int,
        imageHeightPx: Int,
        pageWidth: Float,
        pageHeight: Float,
        imageX: Float,
        imageY: Float,
        imageWidth: Float,
        imageHeight: Float,
        text: List<TextRun> = emptyList(),
    ) {
        check(!closed) { "Writer is closed" }
        val pageId = nextId++
        val contentId = nextId++
        val imageId = nextId++

        val content = buildString {
            append("q ${f(imageWidth)} 0 0 ${f(imageHeight)} ${f(imageX)} ${f(imageY)} cm /Im0 Do Q\n")
            if (text.isNotEmpty()) {
                append("BT 3 Tr\n")
                for (run in text) {
                    if (run.text.isBlank() || run.fontSize <= 0f) continue
                    val estimated = 0.5f * run.fontSize * run.text.length
                    val scale = if (estimated > 0f) (100f * run.width / estimated).coerceIn(10f, 500f) else 100f
                    append("/F1 ${f(run.fontSize)} Tf ${f(scale)} Tz 1 0 0 1 ${f(run.x)} ${f(run.baselineY)} Tm (")
                    append(escape(run.text))
                    // The space keeps words apart when the PDF is searched or copied from.
                    append(" ) Tj\n")
                }
                append("ET\n")
            }
        }.toByteArray(Charsets.ISO_8859_1)

        writeObject(
            pageId,
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pageWidth)} ${f(pageHeight)}] " +
                "/Resources << /XObject << /Im0 $imageId 0 R >> /Font << /F1 3 0 R >> " +
                "/ProcSet [/PDF /Text /ImageC] >> /Contents $contentId 0 R >>",
        )
        writeStream(contentId, "<< /Length ${content.size} >>", content)
        writePicture(imageId, jpeg, imageWidthPx, imageHeightPx)
        pageIds += pageId
    }

    /** A picture placed on a page by [addSheet], with its place from the bottom left. */
    class Placed(val picture: Int, val x: Float, val y: Float, val width: Float, val height: Float)

    /** Stores a picture for [addSheet], which can show it any number of times while the file holds it only once. */
    fun addPicture(jpeg: ByteArray, widthPx: Int, heightPx: Int): Int {
        check(!closed) { "Writer is closed" }
        return nextId++.also { writePicture(it, jpeg, widthPx, heightPx) }
    }

    /** A page with any number of stored pictures, each with a thin grey line around it to cut along. */
    fun addSheet(pageWidth: Float, pageHeight: Float, placed: List<Placed>) {
        check(!closed) { "Writer is closed" }
        val pageId = nextId++
        val contentId = nextId++
        val content = buildString {
            for (p in placed) append("q ${f(p.width)} 0 0 ${f(p.height)} ${f(p.x)} ${f(p.y)} cm /Im${p.picture} Do Q\n")
            append("0.6 G 0.5 w\n")
            for (p in placed) append("${f(p.x)} ${f(p.y)} ${f(p.width)} ${f(p.height)} re S\n")
        }.toByteArray(Charsets.ISO_8859_1)
        val pictures = placed.map { it.picture }.distinct().joinToString(" ") { "/Im$it $it 0 R" }
        writeObject(
            pageId,
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pageWidth)} ${f(pageHeight)}] " +
                "/Resources << /XObject << $pictures >> /ProcSet [/PDF /ImageC] >> /Contents $contentId 0 R >>",
        )
        writeStream(contentId, "<< /Length ${content.size} >>", content)
        pageIds += pageId
    }

    override fun close() {
        if (closed) return
        closed = true
        writeObject(2, "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>")
        val size = nextId
        val xrefStart = offset
        val xref = StringBuilder("xref\n0 $size\n0000000000 65535 f \n")
        for (id in 1 until size) {
            xref.append(String.format(Locale.US, "%010d 00000 n \n", offsets[id] ?: 0L))
        }
        xref.append("trailer\n<< /Size $size /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
        writeRaw(xref.toString())
        out.flush()
    }

    private fun writePicture(id: Int, jpeg: ByteArray, widthPx: Int, heightPx: Int) = writeStream(
        id,
        "<< /Type /XObject /Subtype /Image /Width $widthPx /Height $heightPx " +
            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>",
        jpeg,
    )

    private fun writeObject(id: Int, dictionary: String) {
        offsets[id] = offset
        writeRaw("$id 0 obj\n$dictionary\nendobj\n")
    }

    private fun writeStream(id: Int, dictionary: String, data: ByteArray) {
        offsets[id] = offset
        writeRaw("$id 0 obj\n$dictionary\nstream\n")
        out.write(data)
        offset += data.size
        writeRaw("\nendstream\nendobj\n")
    }

    private fun writeRaw(s: String) {
        val bytes = s.toByteArray(Charsets.ISO_8859_1)
        out.write(bytes)
        offset += bytes.size
    }

    private fun f(v: Float): String = String.format(Locale.US, "%.2f", v)

    /** PDF literal string escaping; characters outside Latin-1 become the nearest plain one, or '?'. */
    private fun escape(text: String): String = buildString {
        for (c in text) {
            when {
                c == '\\' -> append("\\\\")
                c == '(' -> append("\\(")
                c == ')' -> append("\\)")
                c.code in 32..126 || c.code in 160..255 -> append(c)
                else -> append(plain(c))
            }
        }
    }

    private fun plain(c: Char): Char = when (c) {
        '\u2018', '\u2019' -> '\''
        '\u201C', '\u201D' -> '"'
        '\u2013', '\u2014' -> '-'
        '\u20B1' -> 'P' // peso sign
        else -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().takeIf { it.code in 48..122 } ?: '?'
    }
}
