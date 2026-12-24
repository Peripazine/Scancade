package com.scancade.scanner.desktop.edit

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/**
 * Takes the pages out of a PDF that is one JPG picture per page, as the phone's PDFs are (and those of
 * most scanner apps). The pictures come out exactly as they are stored, so nothing is lost. A PDF made
 * any other way (typed text, drawings, compressed structure) is refused with [NotEditable].
 */
object PdfPages {

    class NotEditable(message: String) : IOException(message)

    /** One page: its picture, and how far the PDF turns it to the right for showing (0, 90, 180 or 270). */
    class Page internal constructor(private val pdf: ByteArray, private val from: Int, private val length: Int, val rotate: Int) {
        /** A copy of the picture's own file, made each time it is asked for: all of them at once could be very large. */
        val jpeg: ByteArray get() = pdf.copyOfRange(from, from + length)
    }

    /** How large a page is as it is shown, in points, 72 to an inch. */
    data class Sheet(val width: Double, val height: Double)

    /** Its first pages, at [most] that many. */
    fun read(bytes: ByteArray, most: Int = Int.MAX_VALUE): List<Page> = carefully { pagesOf(bytes, most) }

    /** The size of every page, also in a PDF that isn't made of pictures. */
    fun sheets(bytes: ByteArray): List<Sheet> = carefully {
        val sheets = mutableListOf<Sheet>()
        eachPage(bytes) { pdf, page, _ -> sheets += pdf.sheet(page) }
        sheets
    }

    private fun <T> carefully(read: () -> T): T = try {
        read()
    } catch (e: RuntimeException) {
        // A damaged file can point anywhere at all.
        throw notMadeOfPictures()
    } catch (e: StackOverflowError) {
        throw notMadeOfPictures()
    }

    private fun pagesOf(bytes: ByteArray, most: Int): List<Page> {
        val pages = mutableListOf<Page>()
        eachPage(bytes) { pdf, page, contents -> if (pages.size < most) pages += pdf.page(page, contents) }
        if (pages.isEmpty()) throw NotEditable("This PDF has no pages.")
        return pages
    }

    private fun eachPage(bytes: ByteArray, visit: (Parsed, Inherited, Any?) -> Unit) {
        if (!startsWith(bytes, "%PDF-")) throw NotEditable("This file isn't a PDF.")
        val pdf = Parsed(bytes)
        val catalog = pdf.dict(pdf.trailer["Root"]) ?: throw notMadeOfPictures()
        pdf.walk(pdf.dict(catalog["Pages"]) ?: throw notMadeOfPictures(), Inherited(null, 0, null), depth = 0) { page, contents -> visit(pdf, page, contents) }
    }

    private fun notMadeOfPictures() =
        NotEditable("Only PDFs made of scanned pages, like the ones from your phone, can be edited here. This one was made another way.")

    private class Ref(val number: Int)

    private class Name(val name: String)

    private class Inherited(val resources: Any?, val rotate: Int, val box: Any?)

    private class Parsed(private val b: ByteArray) {
        private val offsets = HashMap<Int, Int>()
        val trailer: Map<String, Any?>

        init {
            val tail = String(b, maxOf(0, b.size - 2048), minOf(2048, b.size), Charsets.ISO_8859_1)
            val at = tail.lastIndexOf("startxref")
            if (at < 0) throw notMadeOfPictures()
            var start = Regex("""\d+""").find(tail, at)?.value?.toIntOrNull() ?: throw notMadeOfPictures()
            var newest: Map<String, Any?>? = null
            val seen = HashSet<Int>()
            while (seen.add(start)) {
                val section = xref(start)
                if (newest == null) newest = section
                start = (section["Prev"] as? Int) ?: break
            }
            trailer = newest ?: throw notMadeOfPictures()
        }

        /** Reads one cross-reference table and returns the trailer that follows it. */
        private fun xref(start: Int): Map<String, Any?> {
            val read = Reader(b, start)
            // A cross-reference stream (PDF 1.5's packed form) is not read here.
            if (read.word() != "xref") throw notMadeOfPictures()
            while (true) {
                val word = read.word()
                if (word == "trailer") break
                val first = word.toIntOrNull() ?: throw notMadeOfPictures()
                val count = read.word().toIntOrNull() ?: throw notMadeOfPictures()
                for (i in 0 until count) {
                    val offset = read.word().toIntOrNull() ?: throw notMadeOfPictures()
                    read.word()
                    if (read.word() == "n") offsets.putIfAbsent(first + i, offset)
                }
            }
            @Suppress("UNCHECKED_CAST")
            return read.value() as? Map<String, Any?> ?: throw notMadeOfPictures()
        }

        private class Object(val value: Any?, val streamAt: Int)

        private val objects = HashMap<Int, Object>()

        private fun objectOf(number: Int): Object = objects.getOrPut(number) {
            val offset = offsets[number] ?: throw notMadeOfPictures()
            val read = Reader(b, offset)
            read.word()
            read.word()
            if (read.word() != "obj") throw notMadeOfPictures()
            val value = read.value()
            Object(value, read.streamStart())
        }

        fun resolve(value: Any?): Any? = if (value is Ref) objectOf(value.number).value else value

        @Suppress("UNCHECKED_CAST")
        fun dict(value: Any?): Map<String, Any?>? = resolve(value) as? Map<String, Any?>

        private var visited = 0
        private var found = 0

        fun walk(node: Map<String, Any?>, inherited: Inherited, depth: Int, visit: (Inherited, Any?) -> Unit) {
            // A damaged list of pages can go round in circles.
            if (depth > 32 || found > 5000 || ++visited > 20_000) throw notMadeOfPictures()
            val here = Inherited(
                node["Resources"] ?: inherited.resources,
                (resolve(node["Rotate"]) as? Int) ?: inherited.rotate,
                node["CropBox"] ?: node["MediaBox"] ?: inherited.box,
            )
            when ((node["Type"] as? Name)?.name) {
                "Pages" -> (resolve(node["Kids"]) as? List<*>)?.forEach { kid -> dict(kid)?.let { walk(it, here, depth + 1, visit) } }
                "Page" -> {
                    found++
                    visit(here, node["Contents"])
                }
                else -> throw notMadeOfPictures()
            }
        }

        fun sheet(page: Inherited): Sheet {
            val box = (resolve(page.box) as? List<*>)?.map { (resolve(it) as? Number)?.toDouble() ?: throw notMadeOfPictures() }
            if (box?.size != 4) throw notMadeOfPictures()
            val (width, height) = abs(box[2] - box[0]) to abs(box[3] - box[1])
            return if (page.rotate.mod(180) == 90) Sheet(height, width) else Sheet(width, height)
        }

        fun page(page: Inherited, contents: Any?): Page {
            val xobjects = dict(dict(page.resources)?.get("XObject")) ?: throw notMadeOfPictures()
            val pictures = xobjects.values.filterIsInstance<Ref>().filter { (dict(it)?.get("Subtype") as? Name)?.name == "Image" }
            // A page that is more than one picture, or a picture and drawings, can't be edited as a photo.
            if (pictures.size != 1 || xobjects.size != 1) throw notMadeOfPictures()
            val picture = objectOf(pictures.single().number)
            @Suppress("UNCHECKED_CAST")
            val info = picture.value as Map<String, Any?>
            val filter = resolve(info["Filter"]).let { if (it is List<*> && it.size == 1) resolve(it[0]) else it }
            if ((filter as? Name)?.name != "DCTDecode" || picture.streamAt < 0) throw notMadeOfPictures()
            val length = resolve(info["Length"]) as? Int ?: throw notMadeOfPictures()
            if (length <= 2 || length > b.size - picture.streamAt) throw notMadeOfPictures()
            if (b[picture.streamAt] != 0xFF.toByte() || b[picture.streamAt + 1] != 0xD8.toByte()) throw notMadeOfPictures()
            // A letter with a photo or a logo on it also has one picture; as a page it would lose its words.
            if (showsText(contents)) throw notMadeOfPictures()
            return Page(b, picture.streamAt, length, page.rotate.mod(360).let { if (it % 90 == 0) it else 0 })
        }

        /**
         * Whether a page has words that can be seen. The text that scanner apps lay over the picture, so that
         * it can be searched, is written in "mode 3", which shows nothing.
         */
        private fun showsText(contents: Any?): Boolean {
            val parts = when (val whole = resolve(contents)) {
                null -> return false
                is List<*> -> whole.filterIsInstance<Ref>()
                else -> listOfNotNull(contents as? Ref)
            }
            val drawing = ByteArrayOutputStream()
            for (part in parts) {
                drawing.write(streamOf(part))
                drawing.write('\n'.code)
            }
            val read = Reader(drawing.toByteArray(), 0)
            var mode = 0
            val saved = ArrayDeque<Int>()
            var last: Any? = null
            while (!read.atEnd()) {
                val value = read.value()
                when (value) {
                    "Tr" -> mode = last as? Int ?: 0
                    "q" -> saved.addLast(mode)
                    "Q" -> mode = saved.removeLastOrNull() ?: 0
                    "Tj", "TJ", "'", "\"" -> if (mode != 3 && mode != 7) return true
                    // A small picture written into the page itself: bytes that aren't words.
                    "ID" -> read.skipPicture()
                }
                last = value
            }
            return false
        }

        /** What a stream says, unpacked. */
        private fun streamOf(ref: Ref): ByteArray {
            val stream = objectOf(ref.number)
            val info = dict(stream.value) ?: throw notMadeOfPictures()
            val length = resolve(info["Length"]) as? Int ?: throw notMadeOfPictures()
            if (stream.streamAt < 0 || length < 0 || length > b.size - stream.streamAt) throw notMadeOfPictures()
            val filters = resolve(info["Filter"]).let { if (it is List<*>) it.map(::resolve) else listOfNotNull(it) }
            return when {
                filters.isEmpty() -> b.copyOfRange(stream.streamAt, stream.streamAt + length)
                filters.size == 1 && (filters[0] as? Name)?.name == "FlateDecode" -> try {
                    InflaterInputStream(b.inputStream(stream.streamAt, length)).use { it.readNBytes(MOST_DRAWING) }
                } catch (e: IOException) {
                    throw notMadeOfPictures()
                }
                else -> throw notMadeOfPictures()
            }
        }
    }

    private const val MOST_DRAWING = 32 shl 20

    /** Just enough of PDF's syntax for the parts that say where the pages and their pictures are. */
    private class Reader(private val b: ByteArray, private var p: Int) {

        private fun ch(at: Int = p): Char = if (at < b.size) (b[at].toInt() and 0xFF).toChar() else '\u0000'

        private fun isSpace(c: Char) = c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\u000C' || c == '\u0000'

        private fun isDelimiter(c: Char) = c in "()<>[]{}/%"

        private fun skipSpace() {
            while (p < b.size) {
                val c = ch()
                if (c == '%') {
                    while (p < b.size && ch() != '\n' && ch() != '\r') p++
                } else if (isSpace(c)) p++ else break
            }
        }

        fun atEnd(): Boolean {
            skipSpace()
            return p >= b.size
        }

        /** Past the bytes of a picture inside the page's drawing, to its closing "EI". */
        fun skipPicture() {
            while (p < b.size && !(isSpace(ch(p - 1)) && ch() == 'E' && ch(p + 1) == 'I' && (p + 2 >= b.size || isSpace(ch(p + 2))))) p++
            p += 2
        }

        fun word(): String {
            skipSpace()
            val start = p
            while (p < b.size && !isSpace(ch()) && !isDelimiter(ch())) p++
            return String(b, start, p - start, Charsets.ISO_8859_1)
        }

        /** Where a stream's bytes start, if one follows the value just read, or -1. */
        fun streamStart(): Int {
            val back = p
            if (word() != "stream") {
                p = back
                return -1
            }
            if (ch() == '\r') p++
            if (ch() == '\n') p++
            return p
        }

        fun value(): Any? {
            skipSpace()
            if (p >= b.size) throw notMadeOfPictures()
            val c = ch()
            return when {
                c == '<' && ch(p + 1) == '<' -> {
                    p += 2
                    val map = HashMap<String, Any?>()
                    while (true) {
                        skipSpace()
                        if (ch() == '>' && ch(p + 1) == '>') { p += 2; break }
                        val key = value() as? Name ?: throw notMadeOfPictures()
                        map[key.name] = value()
                    }
                    map
                }
                c == '[' -> {
                    p++
                    val list = ArrayList<Any?>()
                    while (true) {
                        skipSpace()
                        if (ch() == ']') { p++; break }
                        list += value()
                    }
                    list
                }
                c == '/' -> {
                    p++
                    val start = p
                    while (p < b.size && !isSpace(ch()) && !isDelimiter(ch())) p++
                    Name(String(b, start, p - start, Charsets.ISO_8859_1))
                }
                c == '(' -> {
                    var depth = 0
                    while (p < b.size) {
                        when (ch()) {
                            '\\' -> p++
                            '(' -> depth++
                            ')' -> if (--depth == 0) { p++; break }
                        }
                        p++
                    }
                    ""
                }
                c == '<' -> {
                    while (p < b.size && ch() != '>') p++
                    p++
                    ""
                }
                c.isDigit() || c == '-' || c == '+' || c == '.' -> {
                    val number = word()
                    val whole = number.toIntOrNull() ?: return number.toDoubleOrNull()
                    // "12 0 R" is a reference to object 12.
                    val back = p
                    val generation = word()
                    if (generation.toIntOrNull() != null && word() == "R") Ref(whole) else whole.also { p = back }
                }
                else -> when (val word = word()) {
                    "true" -> true
                    "false" -> false
                    "null" -> null
                    "" -> throw notMadeOfPictures()
                    else -> word
                }
            }
        }
    }

    private fun startsWith(bytes: ByteArray, text: String) =
        bytes.size >= text.length && String(bytes, 0, text.length, Charsets.ISO_8859_1) == text
}
