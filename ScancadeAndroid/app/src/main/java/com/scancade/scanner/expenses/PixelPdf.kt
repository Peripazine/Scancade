package com.scancade.scanner.expenses

import java.io.OutputStream
import java.util.Locale

/** Writes pages as a PDF: letters as text that can be selected and searched, in fonts that come with the file. */
object PixelPdf {

    fun write(pages: List<PixelPage>, title: String, out: OutputStream) {
        val file = Writer(out)
        val (catalog, tree, about) = Triple(file.newId(), file.newId(), file.newId())

        val marks = pages.flatMap { it.marks }
        val types = marks.filterIsInstance<Mark.Words>().map { it.type }.distinct().associateWith { type ->
            file.font(type, marks.filterIsInstance<Mark.Words>().filter { it.type === type }.flatMap { it.text.toList() }.toSortedSet())
        }
        val pictures = marks.filterIsInstance<Mark.Picture>().map { it.pixels }.distinct().associateWith(file::picture)

        val ids = pages.map { page ->
            val content = file.stream("", contentOf(page, types, pictures).toByteArray(Charsets.ISO_8859_1))
            val fonts = types.values.joinToString(" ") { "/F$it $it 0 R" }
            val shown = page.marks.filterIsInstance<Mark.Picture>().map { pictures.getValue(it.pixels) }.distinct().joinToString(" ") { "/P$it $it 0 R" }
            file.newId().also {
                file.put(it, "<< /Type /Page /Parent $tree 0 R /MediaBox [0 0 ${f(page.width)} ${f(page.height)}] " +
                    "/Resources << /Font << $fonts >> /XObject << $shown >> >> /Contents $content 0 R >>")
            }
        }
        file.put(catalog, "<< /Type /Catalog /Pages $tree 0 R /Lang (en) /ViewerPreferences << /DisplayDocTitle true >> >>")
        file.put(tree, "<< /Type /Pages /Kids [${ids.joinToString(" ") { "$it 0 R" }}] /Count ${ids.size} >>")
        file.put(about, "<< /Title <FEFF${hex(title)}> /Creator (Scancade) /Producer (Scancade) >>")
        file.finish(catalog, about)
    }

    private fun contentOf(page: PixelPage, types: Map<PixelType, Int>, pictures: Map<Pixels, Int>): String = buildString {
        var color = 0
        fun use(argb: Int) {
            if (argb == color && isNotEmpty()) return
            color = argb
            append((16 downTo 0 step 8).joinToString(" ") { f(((argb shr it) and 0xFF) / 255f) }).append(" rg\n")
        }
        // A PDF counts from the bottom.
        for (mark in page.marks) when (mark) {
            is Mark.Fill -> {
                use(mark.argb)
                append("${f(mark.x)} ${f(page.height - mark.y - mark.height)} ${f(mark.width)} ${f(mark.height)} re f\n")
            }
            is Mark.Words -> {
                use(mark.argb)
                val glyphs = mark.text.map { mark.type.glyph(it) }.joinToString("") { four(it) }
                append("BT /F${types[mark.type]} ${f(mark.size)} Tf ${f(mark.x)} ${f(page.height - mark.line)} Td <$glyphs> Tj ET\n")
            }
            is Mark.Picture ->
                append("q ${f(mark.width)} 0 0 ${f(mark.height)} ${f(mark.x)} ${f(page.height - mark.y - mark.height)} cm /P${pictures[mark.pixels]} Do Q\n")
        }
    }

    private class Writer(private val out: OutputStream) {
        private var length = 0
        private val places = mutableListOf<Int>()

        init {
            write("%PDF-1.4\n%âãÏÓ\n")
        }

        fun newId(): Int {
            places += 0
            return places.size
        }

        fun put(id: Int, body: String) {
            places[id - 1] = length
            write("$id 0 obj\n$body\nendobj\n")
        }

        /** Stores [data] packed, and returns its number. */
        fun stream(about: String, data: ByteArray): Int {
            val id = newId()
            val small = packed(data)
            places[id - 1] = length
            write("$id 0 obj\n<< $about /Filter /FlateDecode /Length ${small.size} >>\nstream\n")
            write(small)
            write("\nendstream\nendobj\n")
            return id
        }

        /** Larger than it is: programs that show a small picture on a large place make it blurry. */
        fun picture(small: Pixels): Int {
            val pixels = small.enlarged((1360 / small.width).coerceIn(1, 16))
            return stream("/Type /XObject /Subtype /Image /Width ${pixels.width} /Height ${pixels.height} /ColorSpace /DeviceRGB /BitsPerComponent 8", pixels.rgb())
        }

        /** The whole font, and which letter each shape [used] is, for copying and searching. */
        fun font(type: PixelType, used: Set<Char>): Int {
            val program = stream("/Length1 ${type.file.size}", type.file)
            val letters = used.groupBy(type::glyph).map { (glyph, same) -> "<${four(glyph)}> <${four(same.first().code)}>" }
            val names = stream("", buildString {
                append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
                append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
                append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
                for (some in letters.chunked(100)) append("${some.size} beginbfchar\n${some.joinToString("\n")}\nendbfchar\n")
                append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
            }.toByteArray(Charsets.ISO_8859_1))
            val about = newId()
            put(about, "<< /Type /FontDescriptor /FontName /${type.name} /Flags 4 /FontBBox [0 -300 1000 1000] /ItalicAngle 0 /Ascent 900 /Descent -300 " +
                "/CapHeight 700 /StemV 100 /FontFile2 $program 0 R >>")
            val shapes = newId()
            put(shapes, "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /${type.name} /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> " +
                "/FontDescriptor $about 0 R /CIDToGIDMap /Identity /DW 600 /W [0 [${type.advances.joinToString(" ")}]] >>")
            return newId().also {
                put(it, "<< /Type /Font /Subtype /Type0 /BaseFont /${type.name} /Encoding /Identity-H /DescendantFonts [$shapes 0 R] /ToUnicode $names 0 R >>")
            }
        }

        fun finish(catalog: Int, about: Int) {
            val start = length
            write("xref\n0 ${places.size + 1}\n0000000000 65535 f \n")
            for (place in places) write(String.format(Locale.ROOT, "%010d 00000 n \n", place))
            write("trailer\n<< /Size ${places.size + 1} /Root $catalog 0 R /Info $about 0 R >>\nstartxref\n$start\n%%EOF\n")
        }

        private fun write(text: String) = write(text.toByteArray(Charsets.ISO_8859_1))

        private fun write(data: ByteArray) {
            out.write(data)
            length += data.size
        }
    }

    private fun four(value: Int): String = String.format(Locale.ROOT, "%04X", value)

    private fun hex(text: String): String = text.map { four(it.code) }.joinToString("")

    private fun f(value: Float): String = String.format(Locale.ROOT, "%.3f", value).trimEnd('0').trimEnd('.')
}
