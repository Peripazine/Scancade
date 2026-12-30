package com.scancade.scanner.smart

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in picture pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val height: Float get() = bottom - top
    val centerY: Float get() = (top + bottom) / 2

    /** Printed on the same row: the middles are closer than half a line apart. */
    fun sameRowAs(other: Box): Boolean = abs(centerY - other.centerY) < min(height, other.height) * 0.5f
}

/** [sure] is how sure the text reader was of the word, 0 to 1. */
class OcrWord(val text: String, val box: Box, val sure: Float = 1f) {
    /** The same word in the same picture at another size. */
    fun scaled(sx: Float, sy: Float) = OcrWord(text, Box(box.left * sx, box.top * sy, box.right * sx, box.bottom * sy), sure)
}

class OcrLine(val words: List<OcrWord>) {
    val text: String = words.joinToString(" ") { it.text }
    val box: Box = Box(
        words.minOf { it.box.left },
        words.minOf { it.box.top },
        words.maxOf { it.box.right },
        words.maxOf { it.box.bottom },
    )
}

/**
 * The text of a page, and a digit for each of its words: how sure the reader was, from 0 to 9. [sizes] has a sign for
 * each line that isn't empty: how large its letters are beside those of most of the page ([size]).
 */
data class PageText(val text: String, val sure: String? = null, val sizes: String? = null) {

    /** The words of every line that has any. */
    fun lines(): List<List<ReadWord>> {
        val lines = text.lines().map(::words).filter { it.isNotEmpty() }
        if (sure == null || lines.sumOf { it.size } != sure.length) return lines.map { line -> line.map { ReadWord(it) } }
        var at = 0
        return lines.map { line -> line.map { ReadWord(it, (sure[at++] - '0' + 0.5f) / 10) } }
    }

    /** How large the letters of each line that isn't empty are beside those of most of the page, or null if that isn't known. */
    fun lineSizes(): List<Float>? = sizes?.mapNotNull { it.digitToIntOrNull(36)?.div(5f) }?.takeIf { it.size == text.lines().count(String::isNotBlank) }

    companion object {
        fun words(line: String): List<String> = line.map { if (it.isWhitespace()) ' ' else it }.joinToString("").split(' ').filter { it.isNotEmpty() }

        internal fun digit(sure: Float): Char = '0' + (sure * 10).toInt().coerceIn(0, 9)

        /** Fifths of the usual size, from 1 to 35, as a digit or letter: '5' is the usual size and 'a' twice that. */
        internal fun size(ratio: Float): Char = (ratio * 5).roundToInt().coerceIn(1, 35).digitToChar(36)
    }
}

object TextLayout {

    private const val AMOUNT = """(?:PHP|Php|USD|EUR|GBP|P|[^\w\s])?\s?-?\d{1,3}(?:[, ]?\d{3})*[.,]\d{2}(?:\s?[A-Z]{1,2}(?![\w]))?"""
    private val amountsOnly = Regex("""$AMOUNT(?:\s+$AMOUNT)*""")

    /**
     * The text line by line. Receipts and bills print names on the left and prices on the right,
     * and text recognition reads those as two separate columns; here each price (and each date
     * beside its label) goes back to the end of its own row, so "TOTAL" keeps its amount.
     */
    fun readingOrder(recognised: List<OcrLine>): String = read(recognised).text

    fun read(recognised: List<OcrLine>): PageText {
        val lines = topToBottom(recognised)
        val (values, texts) = lines.partition { amountsOnly.matches(it.text) || isDate(it.text) }
        val beside = HashMap<OcrLine, MutableList<OcrLine>>()
        val moved = HashSet<OcrLine>()
        for (value in values) {
            val left = texts.filter { it.box.left < value.box.left && it.box.sameRowAs(value.box) }
            val label = when {
                amountsOnly.matches(value.text) -> left.maxByOrNull { it.box.left }
                else -> dateLabel(value, left) ?: columnLabel(value, values, texts)
            } ?: continue
            beside.getOrPut(label) { mutableListOf() } += value
            moved += value
        }
        val rows = lines.filter { it !in moved }.map { line -> listOf(line) + beside[line].orEmpty().sortedBy { it.box.left } }
        return PageText(
            text = rows.joinToString("\n") { row -> row.joinToString("  ") { it.text } },
            sure = rows.flatten().flatMap { it.words }.joinToString("") { word -> PageText.digit(word.sure).toString().repeat(PageText.words(word.text).size) },
            sizes = sizes(rows.map { it.first() }.filter { it.text.isNotBlank() }),
        )
    }

    private fun sizes(lines: List<OcrLine>): String {
        val each = lines.map(::letterSize)
        // The size of most of the letters, not of most of the lines.
        val sorted = lines.indices.sortedBy { each[it] }
        val letters = lines.sumOf { it.text.length }
        var passed = 0
        val usual = sorted.firstOrNull { passed += lines[it].text.length; passed * 2 >= letters }?.let { each[it] }?.takeIf { it > 0 } ?: 1f
        return String(CharArray(lines.size) { PageText.size(each[it] / usual) })
    }

    /**
     * The size of a line's letters, whichever letters they are: "no" is lower than "By", though both are as large.
     * One reader gives each word its own height, and another the height of the whole line.
     */
    internal fun letterSize(line: OcrLine): Float {
        val heights = line.words.map { it.box.height }.sorted()
        val same = heights.last() < heights.first() * 1.12f
        if (same) return heights[heights.size / 2] / reach(line.text)
        val sizes = line.words.map { it.box.height / reach(it.text) to it.text.length }.sortedBy { it.first }
        val half = sizes.sumOf { it.second } / 2f
        var passed = 0
        return sizes.first { passed += it.second; passed >= half }.first
    }

    /** How much of the height of a line these letters take up. */
    private fun reach(text: String): Float =
        0.5f + (if (text.any { it.isUpperCase() || it.isDigit() || it in "bdfhklit" }) 0.22f else 0f) + (if (text.any { it in "gjpqy,;()" }) 0.2f else 0f)

    /** Whatever stands to the [left] of a date with a colon between them says what it is, as in "Period to  : 12/12/2026". */
    private fun dateLabel(date: OcrLine, left: List<OcrLine>): OcrLine? {
        val nearest = left.maxByOrNull { it.box.left } ?: return null
        return if (date.text.startsWith(':') || nearest.text.endsWith(':')) nearest
        else left.filter { DocAnalyzer.labelsADate(it.text) }.maxByOrNull { it.box.left }
    }

    /** Where several dates stand side by side, as on many invoices, what each of them is stands right above it. */
    private fun columnLabel(date: OcrLine, values: List<OcrLine>, texts: List<OcrLine>): OcrLine? {
        if (values.none { it !== date && it.box.sameRowAs(date.box) && isDate(it.text) }) return null
        return texts.filter { text ->
            val gap = date.box.top - text.box.bottom
            val shared = min(text.box.right, date.box.right) - max(text.box.left, date.box.left)
            text.box.centerY < date.box.top && gap < date.box.height * 1.5f && shared > min(text.box.right - text.box.left, date.box.right - date.box.left) * 0.4f
        }.maxByOrNull { it.box.bottom }?.takeIf { DocAnalyzer.labelsADate(it.text) }
    }

    /**
     * Text recognition returns blocks of text in no reliable order. Here a line never comes before one
     * that is printed above it; where that leaves a choice, as between two columns, its order is kept. What stands
     * above everything else, such as the name of a shop in the middle of its receipt, comes first.
     */
    private fun topToBottom(lines: List<OcrLine>): List<OcrLine> {
        fun isAbove(a: Box, b: Box): Boolean {
            val shared = min(a.right, b.right) - max(a.left, b.left)
            return a.centerY < b.centerY && !a.sameRowAs(b) && shared > min(a.right - a.left, b.right - b.left) * 0.2f
        }
        /** With some room between them, unless one is right below the other: the lines of two columns are hardly ever level. */
        fun standsOver(a: Box, b: Box): Boolean =
            a.centerY < b.centerY && !a.sameRowAs(b) && (min(a.right, b.right) > max(a.left, b.left) || b.top - a.bottom > a.height * 0.3f)
        val above = lines.map { line -> lines.count { it !== line && isAbove(it.box, line.box) } }.toIntArray()
        val done = BooleanArray(lines.size)
        // With nothing beside it: every other line is either over or under it.
        val alone = lines.indices.filter { i -> lines.indices.all { it == i || standsOver(lines[i].box, lines[it].box) || standsOver(lines[it].box, lines[i].box) } }
        return List(lines.size) {
            val next = alone.firstOrNull { i -> !done[i] && above[i] == 0 && lines.indices.all { it == i || done[it] || standsOver(lines[i].box, lines[it].box) } }
                ?: lines.indices.first { !done[it] && above[it] == 0 }
            done[next] = true
            for (i in lines.indices) if (!done[i] && isAbove(lines[next].box, lines[i].box)) above[i]--
            lines[next]
        }
    }

    /**
     * How many quarter turns to the right bring a page upright, from its lines of text and the angle each
     * was read at (in degrees, to the right). Null if there are only a few letters, or they disagree.
     */
    fun quarterTurns(lines: List<Pair<String, Float>>): Int? {
        val letters = IntArray(4)
        for ((text, angle) in lines) letters[(-(angle / 90).roundToInt()).mod(4)] += text.count(Char::isLetterOrDigit)
        val best = letters.indices.maxBy { letters[it] }
        return if (letters[best] >= 10 && letters[best] > letters.sum() * 0.7f) best else null
    }

    private fun isDate(text: String): Boolean = text.length <= 22 && DocAnalyzer.parseDates(text).isNotEmpty() && !DocAnalyzer.labelsADate(text)

    /** Lines printed side by side, each row ordered left to right. */
    fun rows(lines: List<OcrLine>): List<List<OcrLine>> {
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (line in lines.sortedBy { it.box.centerY }) {
            val row = rows.lastOrNull()?.takeIf { it.first().box.sameRowAs(line.box) }
            if (row != null) row += line else rows += mutableListOf(line)
        }
        return rows.onEach { row -> row.sortBy { it.box.left } }
    }
}

/** Decides which recognised words must be blacked out before a page is shared. */
object SensitiveWords {

    class Result(val hidden: Set<OcrWord>, val count: Int)

    /** Printed in widely spaced groups, so recognition often splits them into separate lines. */
    private val oftenSplit = setOf(SensitiveType.CARD, SensitiveType.IBAN)

    fun find(lines: List<OcrLine>, types: Set<SensitiveType>): Result {
        if (types.isEmpty()) return Result(emptySet(), 0)
        val hidden = HashSet<OcrWord>()
        var count = 0
        fun search(words: List<OcrWord>, wanted: Set<SensitiveType>) {
            val starts = IntArray(words.size)
            val text = buildString {
                words.forEachIndexed { i, word ->
                    if (i > 0) append(' ')
                    starts[i] = length
                    append(word.text)
                }
            }
            for (match in SensitiveDataDetector.find(text, wanted)) {
                val covered = words.filterIndexed { i, word ->
                    starts[i] <= match.range.last && match.range.first < starts[i] + max(1, word.text.length)
                }
                if (hidden.addAll(covered)) count++
            }
        }
        lines.forEach { search(it.words, types) }
        val across = types intersect oftenSplit
        if (across.isNotEmpty()) TextLayout.rows(lines).filter { it.size > 1 }.forEach { row -> search(row.flatMap { it.words }, across) }
        return Result(hidden, count)
    }
}
