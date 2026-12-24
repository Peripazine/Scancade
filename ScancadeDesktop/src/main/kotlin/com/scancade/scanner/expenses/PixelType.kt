package com.scancade.scanner.expenses

import java.text.Normalizer

/**
 * One of Scancade's own fonts, read from its file so that a PDF can carry it along and a picture can be drawn with it.
 * Their letters are made of rectangles, as tools/pixel-font builds them; other fonts can't be used here.
 */
class PixelType(val name: String, val file: ByteArray) {

    init {
        require(name.all(Char::isLetterOrDigit)) { "A PDF can't hold the name $name" }
    }

    private val tables: Map<String, Int> = (0 until u16(4)).associate { i ->
        val entry = 12 + i * 16
        String(file, entry, 4, Charsets.ISO_8859_1) to u32(entry + 8)
    }

    private fun table(name: String): Int = requireNotNull(tables[name]) { "The font has no $name" }

    val glyphs: Int = u16(table("maxp") + 4)

    /** How far each letter moves on, in thousandths of the size. */
    val advances: IntArray = IntArray(glyphs) { u16(table("hmtx") + it * 4) }

    private val glyphOf: Map<Char, Int> = buildMap {
        val letters = table("cmap").let { it + u32(it + 8) }
        val segments = u16(letters + 6) / 2
        for (s in 0 until segments) {
            val end = u16(letters + 14 + s * 2)
            val start = u16(letters + 16 + (segments + s) * 2)
            val delta = u16(letters + 16 + (segments * 2 + s) * 2)
            if (start == 0xFFFF) continue
            for (code in start..end) put(code.toChar(), (code + delta) and 0xFFFF)
        }
    }

    val letters: Map<Char, Int> get() = glyphOf

    fun glyph(letter: Char): Int = glyphOf[letter] ?: 0

    /** The rectangles of a letter: left, bottom, right and top of each, in thousandths of the size, from the line up. */
    fun boxes(glyph: Int): List<IntArray> = boxes[glyph]

    private val boxes: List<List<IntArray>> = List(glyphs) { glyph ->
        val places = table("loca")
        val at = table("glyf") + u32(places + glyph * 4)
        if (u32(places + glyph * 4) == u32(places + glyph * 4 + 4)) return@List emptyList()
        val count = u16(at)
        val points = count * 4
        val xs = at + 10 + count * 2 + 2 + points
        fun along(from: Int) = IntArray(points).also { all ->
            var sum = 0
            for (i in all.indices) {
                sum += u16(from + i * 2).toShort()
                all[i] = sum
            }
        }
        val (x, y) = along(xs) to along(xs + points * 2)
        List(count) { i -> intArrayOf(x[i * 4], y[i * 4], x[i * 4 + 2], y[i * 4 + 1]) }
    }

    fun width(text: String, size: Float): Float = text.sumOf { advances[glyph(it)] } * size / 1000f

    /** Whether everything in [text] can be written, if need be with plainer letters. */
    fun canWrite(text: String): Boolean = text.all { plain(it) != null }

    /** [text] in letters that this font has: "Café" stays, "Šárka" becomes "Sárka". */
    fun plain(text: String): String = buildString { for (letter in text) append(plain(letter) ?: "?") }

    private fun plain(letter: Char): String? = when {
        letter in glyphOf -> letter.toString()
        letter.isWhitespace() -> " "
        else -> alike[letter] ?: Normalizer.normalize(letter.toString(), Normalizer.Form.NFKD).filter { it in glyphOf }.ifEmpty { null }
    }

    private fun u8(at: Int) = file[at].toInt() and 0xFF
    private fun u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
    private fun u32(at: Int) = (u16(at) shl 16) or u16(at + 2)

    private companion object {
        val alike = mapOf(
            'ß' to "ss", 'æ' to "ae", 'Æ' to "AE", 'œ' to "oe", 'Œ' to "OE", 'ø' to "o", 'Ø' to "O", 'đ' to "d", 'Đ' to "D", 'ł' to "l", 'Ł' to "L",
            'ı' to "i", 'ð' to "d", 'þ' to "th", '“' to "\"", '”' to "\"", '„' to "\"", '‘' to "'", '’' to "'", '‚' to "'", '`' to "'", '´' to "'",
            '–' to "-", '—' to "-", '−' to "-", '‐' to "-", '‑' to "-", '…' to "...", '×' to "x", '•' to "-", '·' to "-", '\u200B' to "", '\u00AD' to "",
        )
    }
}
