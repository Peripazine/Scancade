package com.scancade.scanner.export

import com.scancade.scanner.smart.OcrWord
import java.io.Closeable
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale
import kotlin.math.max

/**
 * Minimal PDF 1.4 writer that embeds JPEG pages as-is (DCTDecode), so PDFs stay small,
 * and can add an invisible text layer (text render mode 3) so the PDF is searchable and
 * text can be selected/copied in any PDF viewer.
 *
 * Coordinates are PDF points, origin at the bottom-left of the page.
 */
class JpegPdfWriter(private val out: OutputStream) : Closeable {

    data class TextRun(val text: String, val x: Float, val baselineY: Float, val fontSize: Float, val width: Float) {
        companion object {
            /** For the [words] on a picture of [pixelsWide] x [pixelsHigh] that covers this place, from the bottom left. */
            fun of(words: List<OcrWord>, pixelsWide: Int, pixelsHigh: Int, x: Float, y: Float, width: Float, height: Float): List<TextRun> {
                val (sx, sy) = width / pixelsWide to height / pixelsHigh
                return words.map { word ->
                    val h = word.box.height * sy
                    TextRun(
                        text = word.text,
                        x = x + word.box.left * sx,
                        baselineY = y + height - word.box.bottom * sy + h * 0.2f,
                        fontSize = max(1f, h * 0.85f),
                        width = (word.box.right - word.box.left) * sx,
                    )
                }
            }
        }
    }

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
            appendText(text)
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

    private fun StringBuilder.appendText(text: List<TextRun>) {
        if (text.isEmpty()) return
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

    /**
     * One side of an ID. Its picture is so many points [imageWidth] and [imageHeight], in the middle of the card, and
     * the [text] on it is placed from the bottom left of the card as it is before [CardSide.turned].
     */
    class Card(val picture: Int, val side: CardSide, val imageWidth: Float, val imageHeight: Float, val text: List<TextRun>)

    /** A page with IDs, cut to the round corners that cards have, and with a thin grey line around each to cut along. */
    fun addCards(pageWidth: Float, pageHeight: Float, cards: List<Card>) {
        check(!closed) { "Writer is closed" }
        val pageId = nextId++
        val contentId = nextId++
        val content = buildString {
            for (card in cards) {
                val side = card.side
                // A PDF counts from the bottom.
                val bottom = pageHeight - side.y - side.height
                val (w, h) = if (side.turned) side.height to side.width else side.width to side.height
                append(if (side.turned) "q 0 -1 1 0 ${f(side.x)} ${f(bottom + w)} cm\n" else "q 1 0 0 1 ${f(side.x)} ${f(bottom)} cm\n")
                append("q\n").append(roundCorners(w, h)).append("W n\n")
                append("${f(card.imageWidth)} 0 0 ${f(card.imageHeight)} ${f((w - card.imageWidth) / 2)} ${f((h - card.imageHeight) / 2)} cm /Im${card.picture} Do Q\n")
                append("0.6 G 0.5 w\n").append(roundCorners(w, h)).append("S\n")
                appendText(card.text)
                append("Q\n")
            }
        }.toByteArray(Charsets.ISO_8859_1)
        val pictures = cards.map { it.picture }.distinct().joinToString(" ") { "/Im$it $it 0 R" }
        writeObject(
            pageId,
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pageWidth)} ${f(pageHeight)}] " +
                "/Resources << /XObject << $pictures >> /Font << /F1 3 0 R >> /ProcSet [/PDF /Text /ImageC] >> /Contents $contentId 0 R >>",
        )
        writeStream(contentId, "<< /Length ${content.size} >>", content)
        pageIds += pageId
    }

    /** The outline of a card from its bottom left, the corners as nearly quarter circles as a PDF can draw. */
    private fun roundCorners(w: Float, h: Float): String {
        val r = CardPages.ROUND
        val c = r * 0.4477f
        fun p(x: Float, y: Float) = "${f(x)} ${f(y)}"
        return "${p(r, 0f)} m ${p(w - r, 0f)} l ${p(w - c, 0f)} ${p(w, c)} ${p(w, r)} c ${p(w, h - r)} l ${p(w, h - c)} ${p(w - c, h)} ${p(w - r, h)} c " +
            "${p(r, h)} l ${p(c, h)} ${p(0f, h - c)} ${p(0f, h - r)} c ${p(0f, r)} l ${p(0f, c)} ${p(c, 0f)} ${p(r, 0f)} c h\n"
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
