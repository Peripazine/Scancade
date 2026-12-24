package com.scancade.scanner.expenses

import java.io.OutputStream
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.TreeMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** How a cell looks. Colours are written like "0B2040". */
data class Look(
    val size: Int = 10,
    val bold: Boolean = false,
    val color: String = "13263F",
    val fill: String? = null,
    /** A line under the cell. */
    val under: String? = null,
    val format: String? = null,
    val across: String? = null,
    val indent: Int = 0,
    val shrink: Boolean = false,
    val wrap: Boolean = false,
)

/**
 * Writes .xlsx files, as Excel, LibreOffice and Google Sheets open them: a zip with a few small XML files. Only what
 * a report needs; formulas come with their result, so that programs that only show the file have the numbers as well.
 */
class Workbook(private val title: String) {

    private val sheets = mutableListOf<Sheet>()
    private val texts = LinkedHashMap<String, Int>()
    private val looks = LinkedHashMap<Look, Int>().apply { put(Look(), 0) }

    fun sheet(name: String): Sheet = Sheet(name).also(sheets::add)

    class Picture(val pixels: Pixels, val about: String, val from: Place, val to: Place, val wide: Int?)

    /** Cells are named by row and column, both counted from 1. */
    inner class Sheet(val name: String) {
        internal val cells = TreeMap<Int, TreeMap<Int, String>>()
        internal val heights = HashMap<Int, Float>()
        internal val widths = TreeMap<Int, Pair<Float, Look?>>()
        internal val merged = mutableListOf<String>()
        internal val pictures = mutableListOf<Picture>()
        internal val rules = mutableListOf<Triple<String, String, String>>()

        /** The row with the headings, which stay in view and are printed on every page; the list under it can be filtered. */
        internal var head: Int? = null
        internal var listEnd = Place(1, 1)
        internal var choices: Pair<String, List<String>>? = null

        fun width(column: Int, letters: Float, look: Look? = null) {
            widths[column] = letters to look
        }

        fun height(row: Int, points: Float) {
            heights[row] = points
        }

        /** Fills the cells from [first] to [last] and makes them one. */
        fun merge(row: Int, first: Int, last: Int, look: Look, toRow: Int = row) {
            for (r in row..toRow) for (c in first..last) if (cells[r]?.get(c) == null) empty(r, c, look)
            if (first != last || row != toRow) merged += "${Place(row, first)}:${Place(toRow, last)}"
        }

        fun empty(row: Int, column: Int, look: Look) = put(row, column, look, "", "")

        /** Text stays text, also if it starts like a formula. */
        fun text(row: Int, column: Int, text: String, look: Look) =
            if (text.isEmpty()) empty(row, column, look) else put(row, column, look, " t=\"s\"", "<v>${texts.getOrPut(text) { texts.size }}</v>")

        fun number(row: Int, column: Int, number: BigDecimal, look: Look) = put(row, column, look, "", "<v>${number.toPlainString()}</v>")

        fun date(row: Int, column: Int, date: LocalDate, look: Look) {
            // Excel doesn't know days before 1900.
            if (date.year < 1901) text(row, column, date.toString(), look) else number(row, column, BigDecimal(serial(date)), look)
        }

        /** A formula and what it gives now: a number, a date or a text. */
        fun formula(row: Int, column: Int, formula: String, now: Any, look: Look) {
            val (type, value) = when (now) {
                is BigDecimal -> "" to now.toPlainString()
                is LocalDate -> "" to serial(now).toString()
                else -> " t=\"str\"" to safe(now.toString())
            }
            put(row, column, look, type, "<f>${safe(formula)}</f><v>$value</v>")
        }

        /** A picture over the cells [from] to [to]; or, if it is [wide] pixels across, at the right end of them. */
        fun picture(pixels: Pixels, about: String, from: Place, to: Place, wide: Int? = null) {
            pictures += Picture(pixels, about, from, to, wide)
        }

        /** Colours the cells of [area] for which [formula], as written for its first cell, is true. */
        fun colour(area: String, formula: String, fill: String) {
            rules += Triple(area, formula, fill)
        }

        /** Makes the rows from [head] to [end] a list. */
        fun list(head: Int, end: Place) {
            this.head = head
            listEnd = end
        }

        fun choices(area: String, from: List<String>) {
            choices = area to from
        }

        private fun put(row: Int, column: Int, look: Look, type: String, content: String) {
            cells.getOrPut(row) { TreeMap() }[column] = "<c r=\"${Place(row, column)}\" s=\"${styleOf(look)}\"$type>$content</c>"
        }
    }

    data class Place(val row: Int, val column: Int) {
        override fun toString() = letters(column) + row
    }

    private fun styleOf(look: Look) = looks.getOrPut(look) { looks.size }

    fun write(out: OutputStream) = ZipOutputStream(out).let { zip ->
        fun file(name: String, content: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content)
            zip.closeEntry()
        }
        fun xml(name: String, content: String) = file(name, "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$content".toByteArray(Charsets.UTF_8))

        // The sheets first: they say which looks and texts there are. Excel wants to find the types at the start, though.
        val pages = sheets.mapIndexed { i, sheet -> sheetXml(sheet, i) }
        val pictures = sheets.flatMap { it.pictures }.map { it.pixels }.distinct()
        val drawn = sheets.filter { it.pictures.isNotEmpty() }

        xml("[Content_Types].xml", buildString {
            append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
            append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
            append("<Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/>")
            fun part(name: String, type: String) = append("<Override PartName=\"/$name\" ContentType=\"application/vnd.openxmlformats-$type+xml\"/>")
            part("xl/workbook.xml", "officedocument.spreadsheetml.sheet.main")
            for (i in sheets.indices) part("xl/worksheets/sheet${i + 1}.xml", "officedocument.spreadsheetml.worksheet")
            part("xl/styles.xml", "officedocument.spreadsheetml.styles")
            part("xl/sharedStrings.xml", "officedocument.spreadsheetml.sharedStrings")
            for (i in drawn.indices) part("xl/drawings/drawing${i + 1}.xml", "officedocument.drawing")
            part("docProps/core.xml", "package.core-properties")
            part("docProps/app.xml", "officedocument.extended-properties")
            append("</Types>")
        })
        xml("_rels/.rels", links("rId1" to ("officeDocument" to "xl/workbook.xml"), "rId3" to ("extended-properties" to "docProps/app.xml"))
            .replace("</Relationships>", "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>"))
        xml("docProps/core.xml", "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
            "<dc:title>${safe(title)}</dc:title><dc:creator>Scancade</dc:creator>" +
            "<dcterms:created xsi:type=\"dcterms:W3CDTF\">${Instant.now().truncatedTo(ChronoUnit.SECONDS)}</dcterms:created></cp:coreProperties>")
        xml("docProps/app.xml", "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\"><Application>Scancade</Application></Properties>")
        xml("xl/workbook.xml", workbookXml())
        xml("xl/_rels/workbook.xml.rels", links(
            *sheets.indices.map { "rId${it + 1}" to ("worksheet" to "worksheets/sheet${it + 1}.xml") }.toTypedArray(),
            "rId${sheets.size + 1}" to ("styles" to "styles.xml"), "rId${sheets.size + 2}" to ("sharedStrings" to "sharedStrings.xml"),
        ))
        xml("xl/styles.xml", stylesXml())
        xml("xl/sharedStrings.xml", texts.keys.joinToString("", "<sst xmlns=\"$MAIN\" uniqueCount=\"${texts.size}\">", "</sst>") { "<si><t xml:space=\"preserve\">${safe(it)}</t></si>" })
        pages.forEachIndexed { i, page -> xml("xl/worksheets/sheet${i + 1}.xml", page) }
        drawn.forEachIndexed { i, sheet ->
            xml("xl/worksheets/_rels/sheet${sheets.indexOf(sheet) + 1}.xml.rels", links("rId1" to ("drawing" to "../drawings/drawing${i + 1}.xml")))
            xml("xl/drawings/drawing${i + 1}.xml", drawingXml(sheet))
            xml("xl/drawings/_rels/drawing${i + 1}.xml.rels", links(
                *sheet.pictures.mapIndexed { k, picture -> "rId${k + 1}" to ("image" to "../media/image${pictures.indexOf(picture.pixels) + 1}.png") }.toTypedArray(),
            ))
        }
        pictures.forEachIndexed { i, picture -> file("xl/media/image${i + 1}.png", picture.png()) }
        zip.finish()
    }

    private fun links(vararg links: Pair<String, Pair<String, String>>) =
        links.joinToString("", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">", "</Relationships>") { (id, link) ->
            "<Relationship Id=\"$id\" Type=\"$OFFICE/${link.first}\" Target=\"${link.second}\"/>"
        }

    private fun workbookXml() = buildString {
        append("<workbook xmlns=\"$MAIN\" xmlns:r=\"$OFFICE\"><bookViews><workbookView xWindow=\"0\" yWindow=\"0\" windowWidth=\"24000\" windowHeight=\"14000\"/></bookViews><sheets>")
        sheets.forEachIndexed { i, sheet -> append("<sheet name=\"${safe(sheet.name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>") }
        append("</sheets>")
        val lists = sheets.withIndex().filter { it.value.head != null }
        if (lists.isNotEmpty()) {
            append("<definedNames>")
            for ((i, sheet) in lists) append("<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"$i\" hidden=\"1\">${safe(area(sheet))}</definedName>")
            for ((i, sheet) in lists) append("<definedName name=\"_xlnm.Print_Titles\" localSheetId=\"$i\">${safe(quoted(sheet.name))}!\$${sheet.head}:\$${sheet.head}</definedName>")
            append("</definedNames>")
        }
        append("<calcPr calcId=\"191029\"/></workbook>")
    }

    private fun area(sheet: Sheet) = "${quoted(sheet.name)}!\$A\$${sheet.head}:\$${letters(sheet.listEnd.column)}\$${sheet.listEnd.row}"

    private fun sheetXml(sheet: Sheet, index: Int) = buildString {
        append("<worksheet xmlns=\"$MAIN\" xmlns:r=\"$OFFICE\"><sheetPr><tabColor rgb=\"FF${if (sheet.head == null) "FFD60A" else "0B2040"}\"/><pageSetUpPr fitToPage=\"1\"/></sheetPr>")
        append("<sheetViews><sheetView showGridLines=\"0\"${if (index == 0) " tabSelected=\"1\"" else ""} workbookViewId=\"0\">")
        sheet.head?.let { append("<pane ySplit=\"$it\" topLeftCell=\"A${it + 1}\" activePane=\"bottomLeft\" state=\"frozen\"/><selection pane=\"bottomLeft\" activeCell=\"A${it + 1}\" sqref=\"A${it + 1}\"/>") }
        append("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"${n(ROW)}\" customHeight=\"1\"/><cols>")
        for ((column, about) in sheet.widths) {
            append("<col min=\"$column\" max=\"$column\" width=\"${n(about.first)}\" customWidth=\"1\"${about.second?.let { " style=\"${styleOf(it)}\"" }.orEmpty()}/>")
        }
        append("</cols><sheetData>")
        for (row in (sheet.cells.keys + sheet.heights.keys).toSortedSet()) {
            append("<row r=\"$row\"${sheet.heights[row]?.let { " ht=\"${n(it)}\" customHeight=\"1\"" }.orEmpty()}>")
            sheet.cells[row]?.values?.forEach(::append)
            append("</row>")
        }
        append("</sheetData>")
        if (sheet.head != null) append("<autoFilter ref=\"A${sheet.head}:${sheet.listEnd}\"/>")
        if (sheet.merged.isNotEmpty()) append(sheet.merged.joinToString("", "<mergeCells count=\"${sheet.merged.size}\">", "</mergeCells>") { "<mergeCell ref=\"$it\"/>" })
        val fills = sheets.flatMap { it.rules }.map { it.third }.distinct()
        sheet.rules.forEachIndexed { i, (area, formula, fill) ->
            append("<conditionalFormatting sqref=\"$area\"><cfRule type=\"expression\" dxfId=\"${fills.indexOf(fill)}\" priority=\"${i + 1}\"><formula>${safe(formula)}</formula></cfRule></conditionalFormatting>")
        }
        sheet.choices?.let { (area, from) ->
            append("<dataValidations count=\"1\"><dataValidation type=\"list\" allowBlank=\"1\" sqref=\"$area\"><formula1>\"${from.joinToString(",")}\"</formula1></dataValidation></dataValidations>")
        }
        append("<printOptions horizontalCentered=\"1\"/><pageMargins left=\"0.4\" right=\"0.4\" top=\"0.4\" bottom=\"0.6\" header=\"0.3\" footer=\"0.3\"/>")
        // Paper 9 is A4.
        append("<pageSetup paperSize=\"9\" orientation=\"portrait\" fitToHeight=\"0\"/><headerFooter><oddFooter>&amp;LMade with Scancade&amp;RPage &amp;P of &amp;N</oddFooter></headerFooter>")
        if (sheet.pictures.isNotEmpty()) append("<drawing r:id=\"rId1\"/>")
        append("</worksheet>")
    }

    private fun drawingXml(sheet: Sheet) = buildString {
        append("<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"$OFFICE\">")
        sheet.pictures.forEachIndexed { i, picture ->
            fun corner(name: String, place: Place, right: Int, down: Int) =
                append("<xdr:$name><xdr:col>${place.column - 1}</xdr:col><xdr:colOff>${right * PIXEL}</xdr:colOff><xdr:row>${place.row - 1}</xdr:row><xdr:rowOff>${down * PIXEL}</xdr:rowOff></xdr:$name>")
            // It ends inside the last cell: one that touched the next would make Excel print that as well.
            val right = (sheet.widths.getValue(picture.to.column).first * LETTER).toInt() - 1
            append("<xdr:twoCellAnchor editAs=\"oneCell\">")
            corner("from", picture.from, picture.wide?.let { right - it } ?: 0, 0)
            corner("to", picture.to, right, ((sheet.heights[picture.to.row] ?: ROW) / 0.75f).toInt() - 1)
            append("<xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"${i + 2}\" name=\"Picture ${i + 1}\" descr=\"${safe(picture.about)}\"/><xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr>")
            append("<xdr:blipFill><a:blip r:embed=\"rId${i + 1}\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>")
            append("<xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"${picture.pixels.width * PIXEL}\" cy=\"${picture.pixels.height * PIXEL}\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:twoCellAnchor>")
        }
        append("</xdr:wsDr>")
    }

    private fun stylesXml() = buildString {
        val all = looks.keys.toList()
        val formats = all.mapNotNull { it.format }.distinct()
        fun fontOf(look: Look) = "<font>${if (look.bold) "<b/>" else ""}<sz val=\"${look.size}\"/><color rgb=\"FF${look.color}\"/><name val=\"Consolas\"/><family val=\"3\"/></font>"
        fun fillOf(color: String) = "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF$color\"/><bgColor indexed=\"64\"/></patternFill></fill>"
        fun borderOf(color: String) = "<border><left/><right/><top/><bottom style=\"medium\"><color rgb=\"FF$color\"/></bottom><diagonal/></border>"
        val fonts = all.map(::fontOf).distinct()
        val fills = listOf("<fill><patternFill patternType=\"none\"/></fill>", "<fill><patternFill patternType=\"gray125\"/></fill>") + all.mapNotNull { it.fill }.distinct().map(::fillOf)
        val borders = listOf("<border><left/><right/><top/><bottom/><diagonal/></border>") + all.mapNotNull { it.under }.distinct().map(::borderOf)
        append("<styleSheet xmlns=\"$MAIN\">")
        if (formats.isNotEmpty()) append(formats.withIndex().joinToString("", "<numFmts count=\"${formats.size}\">", "</numFmts>") { "<numFmt numFmtId=\"${164 + it.index}\" formatCode=\"${safe(it.value)}\"/>" })
        append(fonts.joinToString("", "<fonts count=\"${fonts.size}\">", "</fonts>"))
        append(fills.joinToString("", "<fills count=\"${fills.size}\">", "</fills>"))
        append(borders.joinToString("", "<borders count=\"${borders.size}\">", "</borders>"))
        append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"${all.size}\">")
        for (look in all) {
            val format = look.format?.let { 164 + formats.indexOf(it) } ?: 0
            val fill = look.fill?.let { fills.indexOf(fillOf(it)) } ?: 0
            val border = look.under?.let { borders.indexOf(borderOf(it)) } ?: 0
            append("<xf numFmtId=\"$format\" fontId=\"${fonts.indexOf(fontOf(look))}\" fillId=\"$fill\" borderId=\"$border\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\">")
            append("<alignment vertical=\"center\"${look.across?.let { " horizontal=\"$it\"" }.orEmpty()}${if (look.indent > 0) " indent=\"${look.indent}\"" else ""}")
            append("${if (look.shrink) " shrinkToFit=\"1\"" else ""}${if (look.wrap) " wrapText=\"1\"" else ""}/></xf>")
        }
        append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>")
        val coloured = sheets.flatMap { it.rules }.map { it.third }.distinct()
        append(coloured.joinToString("", "<dxfs count=\"${coloured.size}\">", "</dxfs>") { "<dxf><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF$it\"/><bgColor rgb=\"FF$it\"/></patternFill></fill></dxf>" })
        append("</styleSheet>")
    }

    companion object {
        const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        const val ROW = 16.5f

        /** How wide a letter is in pixels, which is what columns are measured in; and a pixel as pictures are measured. */
        const val LETTER = 7
        private const val PIXEL = 9525L

        fun letters(column: Int): String = if (column <= 26) ('A' + column - 1).toString() else letters((column - 1) / 26) + ('A' + (column - 1) % 26)

        /** A sheet's name as formulas want it. */
        fun quoted(name: String): String = if (name.all { it.isLetterOrDigit() }) name else "'${name.replace("'", "''")}'"

        private fun serial(date: LocalDate): Long = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)

        private fun n(value: Float) = String.format(Locale.ROOT, "%.2f", value)

        private fun safe(text: String): String = buildString {
            for (c in text) when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> if (c >= ' ' || c == '\n' || c == '\t') append(c)
            }
        }
    }
}
