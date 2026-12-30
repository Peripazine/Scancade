package com.scancade.scanner.imaging

import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.NamingLanguage
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.WordList
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// This file is the same in both apps.

/**
 * Completes words of which a part was hidden. What is still there of them, the room there is, and how common words are
 * have to leave one clear answer. The letters that are missing are taken from other words of the page.
 */
internal class CutWords(
    /** The page as it can be read ([PageRepair.toRead]), its longer side about [SheetPiece.LOOK_DIM]. */
    private val page: Pixels,
    /** Pixels nobody can see, and those that were marked. */
    private val unseen: BooleanArray,
    private val marked: BooleanArray,
    lines: List<OcrLine>,
    private val list: WordList,
) {
    /** A word that was [seen] only in part, what it [becomes], and the letters for that. */
    class Completed(val seen: String, val becomes: String, val box: Box, val stamps: List<Stamp>)

    /** How high small letters are in a line, how bold it is beside the rest of the page, and where it stands. */
    private class Style(val size: Float, val a: Float, val b: Float, var weight: Float = 1f) {
        fun base(x: Float) = a + b * x
        fun isLike(other: Style) = max(size, other.size) / min(size, other.size) < 1.09f && max(weight, other.weight) / min(weight, other.weight) < 1.2f
        fun gap(other: Style) = abs(ln(size / other.size)) / 0.08f + abs(ln(weight / other.weight)) / 0.15f
    }

    private class Letter(val char: Char, val left: Int, val top: Int, val w: Int, val h: Int, val cells: BooleanArray, val ink: FloatArray) {
        lateinit var style: Style
        /** Whether it can be taken from here. */
        var isWhole = false
        val right get() = left + w
        val bottom get() = top + h
        fun inkAt(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) ink[y * w + x] else 0f
    }

    /** A word and its letters. Those of a cut one are only sure up to somewhere: [start] is what can be told apart from the left, [end] from the right. */
    private class Word(val read: OcrWord, val pieces: List<Letter>, val start: List<Letter>, val end: List<Letter>, val light: Float, val dark: Float) {
        lateinit var style: Style
        val isWhole get() = start.size == read.text.length
        val left get() = pieces.first().left
        val right get() = pieces.last().right
        /** Without what isn't a letter around it. */
        val text = read.text.trim { !it.isLetter() }
    }

    /** How wide each letter usually is, where the word is one high. */
    private val usualWidth = HashMap<Char, Float>()

    private val rows: List<List<Word>>

    /** All letters of the page that can be taken from it. */
    private val letters: Map<Char, List<Letter>>

    /** How far apart two letters stand, for lines whose small letters are one high. */
    private val gaps = HashMap<Int, FloatArray>()

    /** How common a word is that is somewhere else on the page. */
    private val here = HashMap<String, Int>()

    private val languages = FloatArray(NamingLanguage.entries.size)

    init {
        // Words whose letters all stand apart tell how wide those are, and with that the others can be taken apart.
        val first = lines.map { line -> line.words.map { it to take(it, false) } }
        val widths = HashMap<Char, MutableList<Float>>()
        for (line in first) {
            val read = line.flatMap { it.second?.start.orEmpty() }
            val small = read.filter { it.char in SMALL }.map { it.h }
            if (small.isNotEmpty()) for (letter in read) widths.getOrPut(letter.char) { ArrayList() } += letter.w / small.average().toFloat()
        }
        for ((char, all) in widths) usualWidth[char] = all.sorted()[all.size / 2]
        rows = first.map { line -> line.mapNotNull { (read, word) -> word ?: take(read, true) } }.filter { it.isNotEmpty() }.mapNotNull(::styled)
        val all = rows.flatten().flatMap { it.start }.filter { it.isWhole }
        val usual = all.groupBy { it.char }.mapValues { (_, of) -> of.map(::fullness).average().toFloat() }
        for (row in rows) {
            val full = row.flatMap { it.start }.filter { it.isWhole }.map { fullness(it) / (usual[it.char] ?: fullness(it)) }
            if (full.isNotEmpty()) row[0].style.weight = full.average().toFloat().coerceIn(0.4f, 2.5f)
        }
        letters = all.groupBy { it.char }
        val known = ArrayList<Int>()
        for (word in rows.flatten()) {
            for ((one, next) in word.start.zipWithNext()) if (one.isWhole && next.isWhole) {
                val gap = (next.left - one.right) / word.style.size
                for (key in listOf(one.char.code * 65536 + next.char.code, one.char.code * 65536, next.char.code, 0)) gaps.getOrPut(key) { FloatArray(2) }.let { it[0] += gap; it[1]++ }
            }
            if (word.isWhole && !isCut(word, 1) && !isCut(word, -1)) {
                val text = word.read.text.trim { !it.isLetter() }.lowercase()
                if (text.length < 2 || !text.all { it.isLetter() }) continue
                here[text] = (here[text] ?: 0) + 1
                val at = list.indexOf(text)
                if (at >= 0) known += list.languages(at)
            }
        }
        // Many words belong to several languages. Those that don't tell which ones the page is in.
        languages.fill(1f / languages.size)
        repeat(if (known.isEmpty()) 0 else 200) {
            val next = FloatArray(languages.size)
            for (bits in known) {
                val all = languages.indices.filter { bits and WordList.bit(NamingLanguage.entries[it]) != 0 }
                val sum = all.sumOf { languages[it].toDouble() }.toFloat()
                for (i in all) next[i] += languages[i] / sum
            }
            for (i in next.indices) languages[i] = max(0.03f / known.size, next[i] / known.size)
        }
    }

    private fun fullness(letter: Letter) = letter.ink.sum() / (letter.style.size * letter.style.size)

    private fun gapBetween(one: Char, next: Char): Float {
        fun mean(key: Int) = gaps[key]?.let { it[0] / it[1] }
        mean(one.code * 65536 + next.code)?.let { return it }
        val all = mean(0) ?: return 0.15f
        return (mean(one.code * 65536) ?: all) + (mean(next.code) ?: all) - all
    }

    private fun light(x: Int, y: Int) = luminance(page.argb[y * page.w + x])

    /** Finds the letters of a word that was read; null if they can't be told apart. If [guesses], those that touch are parted where they usually end. */
    private fun take(read: OcrWord, guesses: Boolean): Word? {
        val l = (read.box.left - 2).toInt().coerceIn(0, page.w - 1)
        val t = (read.box.top - 2).toInt().coerceIn(0, page.h - 1)
        val w = (read.box.right + 2).roundToInt().coerceIn(l + 1, page.w) - l
        val h = (read.box.bottom + 2).roundToInt().coerceIn(t + 1, page.h) - t
        if (h < 6 || h > page.h / 6 || w < 3 || read.text.length > 30) return null
        val grey = IntArray(w * h) { light(l + it % w, t + it / w) }
        val sorted = grey.sortedArray()
        val (paper, dark) = sorted[(sorted.size * 0.85f).toInt()] to sorted[(sorted.size * 0.03f).toInt()]
        if (paper - dark < 45 || sorted[sorted.size / 2] < (paper + dark) / 2) return null
        val ink = FloatArray(w * h) { ((paper - grey[it]) / (paper - dark).toFloat()).coerceIn(0f, 1f).let { much -> if (much < 0.08f) 0f else much } }
        // Pieces of ink that hang together, and those above each other, such as the dot of an i.
        val name = IntArray(w * h)
        val pieces = ArrayList<IntArray>()
        val queue = IntArray(w * h)
        for (start in name.indices) {
            if (name[start] != 0 || ink[start] < 0.45f) continue
            var (head, tail) = 0 to 0
            queue[tail++] = start
            name[start] = pieces.size + 1
            val box = intArrayOf(start % w, start / w, start % w, start / w, pieces.size + 1)
            while (head < tail) {
                val i = queue[head++]
                val (x, y) = i % w to i / w
                box[0] = min(box[0], x); box[1] = min(box[1], y); box[2] = max(box[2], x); box[3] = max(box[3], y)
                for (ny in max(0, y - 1)..min(h - 1, y + 1)) for (nx in max(0, x - 1)..min(w - 1, x + 1)) {
                    val j = ny * w + nx
                    if (name[j] == 0 && ink[j] >= 0.45f) { name[j] = pieces.size + 1; queue[tail++] = j }
                }
            }
            if (tail >= 3) pieces += box
            else for (i in 0 until tail) name[queue[i]] = -1
        }
        // The number counts only those that were kept.
        val groups = ArrayList<MutableList<IntArray>>()
        for (piece in pieces.sortedBy { it[0] }) {
            val last = groups.lastOrNull()
            val (from, to) = (last?.minOf { it[0] } ?: 0) to (last?.maxOf { it[2] } ?: -1)
            if (last != null && min(to, piece[2]) - max(from, piece[0]) + 1 >= 0.5f * min(to - from + 1, piece[2] - piece[0] + 1)) last += piece else groups += mutableListOf(piece)
        }
        val text = read.text
        if (groups.isEmpty() || groups.size != text.length && !guesses) return null
        fun letter(char: Char, group: List<IntArray>, from: Int = 0, to: Int = Int.MAX_VALUE): Letter {
            val x = max(from, group.minOf { it[0] })
            val right = min(to, group.maxOf { it[2] } + 1)
            val names = group.map { it[4] }.toSet()
            fun isIn(px: Int, py: Int) = name[py * w + px] in names
            val inside = (group.minOf { it[1] }..group.maxOf { it[3] }).filter { py -> (x until right).any { isIn(it, py) } }
            val (y, gw) = (inside.firstOrNull() ?: 0) to max(1, right - x)
            val gh = (inside.lastOrNull() ?: 0) - y + 1
            val cells = BooleanArray(gw * gh) { isIn(x + it % gw, y + it / gw) }
            return Letter(char, l + x, t + y, gw, gh, cells, FloatArray(gw * gh) { if (cells[it]) ink[(y + it / gw) * w + x + it % gw] else 0f }).also {
                it.isWhole = to == Int.MAX_VALUE && noneOf(marked, it.left - 2, it.top - 2, it.right + 2, it.bottom + 2)
            }
        }
        val all = groups.map { letter(' ', it) }
        if (groups.size == text.length) {
            val letters = groups.mapIndexed { n, group -> letter(text[n], group) }
            // If small letters aren't about equally high, some were taken for others.
            val small = letters.filter { it.char in SMALL && it.isWhole }.map { it.h }
            if (small.isEmpty() || small.max() <= small.min() * 1.3f + 1) return Word(read, letters, letters, letters, paper.toFloat(), dark.toFloat())
            if (!guesses) return null
        }
        // Letter by letter from one end, as long as each is about as wide as it should be.
        val sized = all.map { it.h }.sorted().let { it[it.size / 4] }.toFloat()
        fun from(side: Int): List<Letter> {
            val order = if (side > 0) groups else groups.reversed()
            val found = ArrayList<Letter>()
            for (group in order) {
                val left = text.length - found.size
                if (left == 0) return emptyList()
                val done = found.size
                fun char(n: Int) = if (side > 0) text[done + n] else text[text.length - 1 - done - n]
                val (a, b) = group.minOf { it[0] } to group.maxOf { it[2] } + 1
                var count = 0
                var wide = 0f
                // As many of them as are about that wide together.
                while (count < min(4, left)) {
                    val more = (usualWidth[char(count)] ?: return found) * sized + if (count > 0) 0.05f * sized else 0f
                    if (count > 0 && abs(wide + more - (b - a)) > abs(wide - (b - a))) break
                    wide += more
                    count++
                }
                if (abs(wide - (b - a)) > 0.28f * sized + 1) return found
                if (count == 1) found += letter(char(0), group) else {
                    var at = if (side > 0) a else b
                    for (n in 0 until count) {
                        var end = if (n == count - 1) { if (side > 0) b else a } else at + side * (usualWidth[char(n)]!! * sized * (b - a) / wide).roundToInt()
                        // Where there is the least ink around there.
                        if (n < count - 1) {
                            end = (end - 2..end + 2).filter { it in a + 1 until b }
                                .minByOrNull { x -> (0 until h).sumOf { y -> ink[y * w + min(w - 1, x)].toDouble() } + abs(x - end) * 0.1 } ?: return found
                        }
                        if (abs(end - at) < 1) return found
                        found += letter(char(n), group, min(at, end), max(at, end))
                        at = end
                    }
                }
            }
            return found
        }
        val (start, end) = from(1) to from(-1).reversed()
        if (start.isEmpty() && end.isEmpty()) return null
        return Word(read, all, start, end, paper.toFloat(), dark.toFloat())
    }

    private fun noneOf(set: BooleanArray, l: Int, t: Int, r: Int, b: Int): Boolean {
        for (y in max(0, t) until min(page.h, b)) for (x in max(0, l) until min(page.w, r)) if (set[y * page.w + x]) return false
        return true
    }

    /** Finds out how high the letters of a line are, and the line they stand on. */
    private fun styled(row: List<Word>): List<Word>? {
        val all = row.flatMap { if (it.start.size >= it.end.size) it.start else it.end }.filter { noneOf(unseen, it.left - 1, it.top - 1, it.right + 1, it.bottom + 1) }
        val heights = all.filter { it.char in SMALL }.map { it.h.toFloat() }
            .ifEmpty { all.filter { it.char.isUpperCase() && it.char != 'Q' || it.char.isDigit() || it.char in "bdhkl" }.map { it.h / 1.4f } }
        if (heights.isEmpty()) return null
        val standing = all.filter { it.char.isLetterOrDigit() && it.char !in "gjpqyQJ" }
        if (standing.isEmpty()) return null
        val size = heights.average().toFloat()
        // A straight line through where they stand, without those that are off.
        var use = standing.map { (it.left + it.right) / 2f to it.bottom.toFloat() }
        var line = 0f to 0f
        repeat(2) {
            val (mx, my) = use.map { it.first }.average().toFloat() to use.map { it.second }.average().toFloat()
            val spread = use.sumOf { ((it.first - mx) * (it.first - mx)).toDouble() }.toFloat()
            val slope = if (use.size < 8 || spread < 100 * size * size) 0f else (use.sumOf { ((it.first - mx) * (it.second - my)).toDouble() } / spread).toFloat().coerceIn(-0.05f, 0.05f)
            line = my - slope * mx to slope
            use = use.filter { abs(it.second - line.first - line.second * it.first) < 0.2f * size + 1 }.ifEmpty { use }
        }
        val style = Style(size, line.first, line.second)
        for (word in row) { word.style = style; for (letter in word.pieces + word.start + word.end) letter.style = style }
        return row
    }

    /** Whether nothing is hidden where a letter is, nor above it, where the rest of a larger one could be. */
    private fun isClear(letter: Letter): Boolean {
        val base = letter.style.base(letter.left.toFloat())
        val high = if (letter.char in SMALL) 0.95f else 1.3f
        return noneOf(unseen, letter.left - 1, min(letter.top, (base - high * letter.style.size).roundToInt()), letter.right + 1, max(letter.bottom, base.roundToInt()))
    }

    /** Whether something may be missing at one [side] of a word, 1 for the right one: letters at most, but no room, are between it and what is hidden. */
    private fun isCut(word: Word, side: Int): Boolean {
        if (!isClear(if (side > 0) word.pieces.last() else word.pieces.first())) return true
        val end = if (side > 0) word.right else word.left - 1
        var room = 0
        for (n in 0..(word.style.size * 3).toInt()) {
            val x = end + side * n
            if (isHidden(x, word.style)) return true
            if (hasInk(x, word)) room = 0 else room++
            if (room > 0.62f * word.style.size) return false
        }
        return false
    }

    private fun hasInk(x: Int, word: Word): Boolean {
        if (x < 0 || x >= page.w) return false
        val base = word.style.base(x.toFloat())
        return ((base - 1.4f * word.style.size).roundToInt()..base.roundToInt()).any { y -> y in 0 until page.h && !unseen[y * page.w + x] && inkAt(x, y, word) > 0.45f }
    }

    /** Whether a part of another letter can be seen between a word and what is hidden. */
    private fun inkBeside(word: Word, side: Int): Boolean {
        val end = if (side > 0) word.right else word.left - 1
        for (n in 1..(word.style.size * 3).toInt()) {
            if (isHidden(end + side * n, word.style)) return false
            if (hasInk(end + side * n, word)) return true
        }
        return false
    }

    /** Whether letters could be hidden there. */
    private fun isHidden(x: Int, style: Style): Boolean {
        if (x < 0 || x >= page.w) return false
        val base = style.base(x.toFloat())
        var n = 0
        val (from, to) = (base - style.size).roundToInt() to base.roundToInt()
        for (y in from until to) if (y in 0 until page.h && unseen[y * page.w + x]) n++
        return n > (to - from) * 0.25f
    }

    /** What stands at an end of a hidden place, to go on from there to the right (1) or to the left (-1). [isFirst] if a sentence begins there. */
    private inner class End(val word: Word, val side: Int, val isFirst: Boolean = false, isInside: Boolean = false) {
        /** If there is room beside the word, nothing of it is hidden. */
        val isWhole = !isInside && !isCut(word, side)
        /** A letter that touches what is hidden may be another one, as may be all that couldn't be told apart. */
        private val left = if (side > 0) word.start.takeWhile(::isClear) else word.end.takeLastWhile(::isClear)
        /** Whether there is a part of another letter to be seen. */
        val hasMore = left.size < word.read.text.length || inkBeside(word, side)
        /** Only letters: "(langu" is "langu". */
        val sure: List<Letter> = if (side > 0) left.takeLastWhile { it.char.isLetter() } else left.takeWhile { it.char.isLetter() }
        /** What was read of the other letters, in small ones. */
        val read = word.read.text.lowercase().let { text -> if (side > 0) text.dropWhile { !it.isLetter() }.drop(sure.size) else text.dropLastWhile { !it.isLetter() }.dropLast(sure.size) }
        /** How likely the word ends here all the same, and what can be seen beside it is a comma or the like. */
        val ends = if (!hasMore) 1.0 else if ((if (side > 0) read.firstOrNull() else read.lastOrNull())?.isLetter() == true) MARK * LETTER else MARK
        val text = if (isWhole) word.text else String(sure.map { it.char }.toCharArray())
        val isPossible = isWhole || sure.isNotEmpty()
        val from: Int get() = if (isWhole) { if (side > 0) word.right else word.left } else if (side > 0) sure.last().right else sure.first().left
        val char: Char get() = if (isWhole) { if (side > 0) word.read.text.last() else word.read.text.first() } else if (side > 0) sure.last().char else sure.first().char
        val upper = text.length > 1 && text.all { it.isUpperCase() }
        val style get() = word.style
    }

    /** A word that may stand there, with the letters it has beyond the certain ones, in the order they are read. */
    private inner class Choice(val word: String, val at: Int, val more: String, val weight: Double, val width: Float) {
        var stands = 0.0
    }

    private fun letterFor(char: Char, style: Style): Letter? = bestOf.getOrPut(char to style) {
        val all = letters[char]?.filter { it.style.isLike(style) }?.sortedBy { it.style.gap(style) + abs(it.style.a - style.a) / page.h }?.take(6) ?: return@getOrPut null
        // The one most like the others: a reader takes a letter for another now and then.
        all.minByOrNull { one -> all.sumOf { other -> unlike(one, other).toDouble() } + all.indexOf(one) * 0.02 }
    }

    private val bestOf = HashMap<Pair<Char, Style>, Letter?>()

    private fun unlike(one: Letter, other: Letter): Float {
        var sum = 0f
        for (y in 0 until max(one.h, other.h)) for (x in 0 until max(one.w, other.w)) sum += abs(one.inkAt(x, y) - other.inkAt(x, y))
        return sum / (one.style.size * one.style.size)
    }

    /** How wide a letter is where small ones are one high, also of one that isn't on the page. */
    private fun widthOf(char: Char, style: Style): Float =
        letterFor(char, style)?.let { it.w / style.size } ?: letters[char]?.let { all -> all.map { it.w / it.style.size }.average().toFloat() } ?: when (char.lowercaseChar()) {
            in "ijl" -> 0.3f
            in "ftr" -> 0.65f
            in "mw" -> 1.6f
            else -> 1f
        }

    private fun wide(from: Char, more: String, side: Int, style: Style): Float {
        var sum = 0f
        var last = from
        for (char in if (side > 0) more else more.reversed()) {
            sum += (if (side > 0) gapBetween(last, char) else gapBetween(char, last)) + widthOf(char, style)
            last = char
        }
        return sum
    }

    private fun commonness(at: Int, word: String): Double {
        val listed = if (at < 0) 0.0 else {
            val bits = list.languages(at)
            10.0.pow(list.level(at)) * NamingLanguage.entries.maxOf { if (bits and WordList.bit(it) != 0) languages[it.ordinal] else 0f }
        }
        return listed + (here[word] ?: 0) * PAGE
    }

    /** How much likelier a word is because the reader took what is left of the other letters for the same ones. */
    private fun asRead(end: End, more: String): Double {
        val read = end.read
        val same = if (end.side > 0) read.zip(more).takeWhile { (a, b) -> a == b }.size else read.reversed().zip(more.reversed()).takeWhile { (a, b) -> a == b }.size
        return SAME.pow(min(3, same)) * if (same > 0 && same == more.length && same == read.length) SAME else 1.0
    }

    /** All words that have the certain letters of an [end], and more; also the word as it is. The likeliest come first. */
    private fun choices(end: End): List<Choice> {
        if (end.isWhole) return listOf(Choice(end.text.lowercase(), list.indexOf(end.text.lowercase()), "", 1.0, 0f))
        val known = end.text.lowercase()
        val found = HashMap<String, Int>()
        eachWith(known, end.side) { found[list.word(it)] = it }
        for (word in here.keys) if (if (end.side > 0) word.startsWith(known) else word.endsWith(known)) found.getOrPut(word) { list.indexOf(word) }
        return found.filter { it.key.length in known.length..known.length + 14 }.map { (word, at) ->
            var more = if (end.side > 0) word.drop(known.length) else word.dropLast(known.length)
            if (end.upper) more = more.uppercase() else if (end.isFirst) more = more.replaceFirstChar { it.uppercase() }
            Choice(word, at, more, commonness(at, word) * asRead(end, more.lowercase()) * (if (more.isEmpty()) end.ends else 1.0) / ALL, 0f)
        }.sortedByDescending { it.weight }.take(MOST).map { Choice(it.word, it.at, it.more, it.weight, wide(end.char, it.more, end.side, end.style)) }
    }

    private inline fun eachWith(known: String, side: Int, use: (Int) -> Unit) {
        val wanted = WordList.plain(known)
        for (i in 0 until list.size) {
            val length = list.length(i)
            if (length < wanted.size) continue
            val from = list.start(i) + if (side > 0) 0 else length - wanted.size
            var k = 0
            while (k < wanted.size && list.plain[from + k] == wanted[k]) k++
            if (k == wanted.size) use(i)
        }
    }

    /**
     * How well letters fit to what can be seen where they would be, from 0 to 1, with every letter where it fits best.
     * They start at [from] and are stretched by [stretch] small letters for each of them.
     */
    private fun fit(end: End, more: String, from: Float, stretch: Float, isJoined: Boolean, out: MutableList<Stamp>?): Double {
        val style = end.style
        val size = style.size
        var x = from
        var last = end.char
        var off = 0f
        for ((n, char) in (if (end.side > 0) more else more.reversed()).withIndex()) {
            val gap = ((if (end.side > 0) gapBetween(last, char) else gapBetween(char, last)) + stretch) * size
            val letter = letterFor(char, style)
            val w = letter?.w?.toFloat() ?: (widthOf(char, style) * size)
            val left = if (end.side > 0) x + gap else x - gap - w
            if (left < 0 || left + w > page.w) return 0.0
            var best = 0
            if (letter == null) {
                if (out != null) return 0.0
            } else {
                var least = Float.MAX_VALUE
                val dy = style.base(left + w / 2) - letter.style.base(letter.left + w / 2)
                for (move in -2..2) {
                    val much = differs(letter, (left + move).roundToInt(), (letter.top + dy).roundToInt(), end) + abs(move) * 0.1f
                    if (much < least) { least = much; best = move }
                }
                off += least
                out?.add(Stamp(letter.left, letter.top, letter.w, letter.h, letter.cells, left + best - letter.left, dy))
            }
            x = if (end.side > 0) left + best + w else left + best
            last = char
        }
        // After a word there is nothing for a while.
        val step = (0.4f * size).roundToInt()
        val (a, b) = if (end.side > 0) x.roundToInt() + 1 to x.roundToInt() + 1 + step else x.roundToInt() - 1 - step to x.roundToInt() - 1
        if (!isJoined) off += inkIn(a, b, end)
        return exp(-off.toDouble())
    }

    /**
     * How much of what can be seen isn't as it would be with a letter there: pixels of ink where there should be none,
     * and the other way round. A pixel further to one side doesn't matter.
     */
    private fun differs(letter: Letter, left: Int, top: Int, end: End): Float {
        val style = end.style
        val (from, to) = (style.base(left.toFloat()) - 1.6f * style.size).roundToInt() to (style.base(left.toFloat()) + 0.5f * style.size).roundToInt()
        var off = 0
        for (y in max(1, min(from, top)) until min(page.h - 1, max(to, top + letter.h))) for (x in max(1, left - 1) until min(page.w - 1, left + letter.w + 1)) {
            if (unseen[y * page.w + x]) continue
            val (meant, seen) = letter.inkAt(x - left, y - top) to inkAt(x, y, end.word)
            if (meant > 0.55f && seen < 0.35f) { if (!any { ox, oy -> unseen[(y + oy) * page.w + x + ox] || inkAt(x + ox, y + oy, end.word) > 0.45f }) off++ }
            else if (seen > 0.55f && meant < 0.35f) { if (!any { ox, oy -> letter.inkAt(x + ox - left, y + oy - top) > 0.45f }) off++ }
        }
        return off * weightOf(style)
    }

    private inline fun any(isSo: (Int, Int) -> Boolean): Boolean {
        for (oy in -1..1) for (ox in -1..1) if (isSo(ox, oy)) return true
        return false
    }

    /** How much each pixel counts: in large letters there are more of them. */
    private fun weightOf(style: Style) = SHARP * (15 / style.size).pow(1.5f)

    private fun inkIn(from: Int, to: Int, end: End): Float {
        val style = end.style
        val base = style.base(from.toFloat())
        var off = 0
        // A full stop or a comma may stand there: those are low, and all letters are higher.
        for (y in max(0, (base - 1.5f * style.size).roundToInt()) until min(page.h, (base - 0.35f * style.size).roundToInt())) for (x in max(0, from) until min(page.w, to)) {
            if (!unseen[y * page.w + x] && inkAt(x, y, end.word) > 0.55f) off++
        }
        return off * weightOf(style)
    }

    private fun inkAt(x: Int, y: Int, word: Word) = ((word.light - light(x, y)) / (word.light - word.dark)).coerceIn(0f, 1f)

    fun find(): List<Completed> {
        val words = rows.flatten()
        val done = ArrayList<Completed>()
        val used = HashSet<Word>()
        for (word in words) if (!isCut(word, 1) && !isCut(word, -1)) {
            // Something may also be hidden in the middle of a word that was read as one.
            val (start, end) = End(word, 1, isInside = true) to End(word, -1, isInside = true)
            if (start.sure.isEmpty() || end.sure.isEmpty() || start.sure.last().right >= end.sure.first().left) continue
            if (word.start.isEmpty() || word.start.any { !isClear(it) }) done += between(start, end)
        }
        for (word in words) if (isCut(word, 1)) {
            val other = facing(word, 1)
            if (other != null) used += other
            done += between(End(word, 1), other?.let { End(it, -1, endsSentence(word)) })
        }
        for (word in words) if (word !in used && isCut(word, -1)) facing(word, -1).let { other -> done += between(other?.let { End(it, 1) }, End(word, -1, other != null && endsSentence(other))) }
        return done
    }

    /** What has to be written where the thing was: the letters of [words], and all those that could be read beside it. */
    fun written(words: List<Completed>): List<Stamp> {
        val new = words.flatMap { it.stamps }
        val read = rows.flatten().filter { word -> word.read.text.any { it.isLetterOrDigit() } }.flatMap { it.pieces }.filter { !noneOf(marked, it.left, it.top, it.right, it.bottom) }
        return new + read.map { Stamp(it.left, it.top, it.w, it.h, it.cells) }.filter { stamp -> new.none { it.covers(stamp) } }
    }

    private fun endsSentence(word: Word) = !isCut(word, 1) && word.read.text.last() in ".!?"

    /** The next word in the same line of the page, which may have been read as another line. */
    private fun facing(word: Word, side: Int): Word? = rows.flatten().filter {
        it !== word && (if (side > 0) it.left >= word.right else it.right <= word.left) && max(it.style.size, word.style.size) < 1.25f * min(it.style.size, word.style.size) &&
            abs(it.style.base(it.left.toFloat()) - word.style.base(it.left.toFloat())) < 0.45f * word.style.size
    }.minByOrNull { if (side > 0) it.left - word.right else word.left - it.right }?.takeIf { (if (side > 0) it.left - word.right else word.left - it.right) < 16 * word.style.size }

    private fun completed(end: End, more: String, stamps: List<Stamp>): Completed {
        val sure = end.sure
        val text = if (end.side > 0) end.text + more else more + end.text
        return Completed(end.word.read.text, text, Box(
            min(sure.first().left, stamps.minOf { it.x }).toFloat(), min(sure.minOf { it.top }, stamps.minOf { it.y }).toFloat(),
            max(sure.last().right, stamps.maxOf { it.x + it.w }).toFloat(), max(sure.maxOf { it.bottom }, stamps.maxOf { it.y + it.h }).toFloat(),
        ), stamps)
    }

    /** Something is hidden between two words, or between one and the margin: either it is one word, or two that have to fit in between. */
    private fun between(left: End?, right: End?): List<Completed> {
        val some = left ?: right!!
        val style = some.style
        if (left?.isPossible == false || right?.isPossible == false) {
            // What isn't clear on one side doesn't help the other.
            return if (left?.isPossible == true && !left.isWhole) between(left, null) else if (right?.isPossible == true && !right.isWhole) between(null, right) else emptyList()
        }
        val lefts = left?.let(::choices).orEmpty()
        val rights = right?.let(::choices).orEmpty()
        // What can be seen beside a word that ends there is a comma or the like.
        for (one in lefts) one.stands = one.weight * (if (left!!.isWhole || left.hasMore && one.more.isEmpty()) 1.0 else fit(left, one.more, left.from.toFloat(), 0f, false, null))
        for (one in rights) one.stands = one.weight * (if (right!!.isWhole || right.hasMore && one.more.isEmpty()) 1.0 else fit(right, one.more, right.from.toFloat(), 0f, false, null))
        // A word that nobody knows may stand there too. The more letters are certain, the fewer of those there are.
        fun strange(letters: Int) = STRANGE / ALL * 10.0.pow(-max(0, letters - 1))
        if (left == null || right == null) {
            // As far as the margin.
            val (end, all) = if (left != null) left to lefts else right!! to rights
            val room = (if (left != null) margins?.second?.minus(end.from) else margins?.first?.let { end.from - it })?.div(style.size)
            if (room != null) for (one in all) {
                val rest = room - one.width
                one.stands *= if (left != null) { if (rest < -0.6f) 0.02 else 1.0 } else if (rest < -0.5f) 0.02 else if (rest < 0.35f) 2.0 else if (rest < 1.4f) 0.1 else 1.0
            }
            return listOfNotNull(clear(all, strange(end.text.length), end))
        }
        val size = style.size
        val room = (right.from - left.from) / size
        val space = spaceIn(style)
        // One word.
        class Whole(val more: String, val stretch: Float, val stands: Double, val word: String)
        val whole = ArrayList<Whole>()
        val (begin, stop) = left.text.lowercase() to right.text.lowercase()
        if (!left.isWhole && !right.isWhole && left.text.length + right.text.length > 1) {
            val end = WordList.plain(stop)
            fun offer(word: String, at: Int) {
                if (word.length <= begin.length + stop.length) return
                var more = word.drop(begin.length).dropLast(stop.length)
                if (left.upper) more = more.uppercase()
                val wide = wide(left.char, more, 1, style) + gapBetween(more.last(), right.char)
                val unsure = 0.07f + 0.02f * more.length
                if (abs(room - wide) > 3 * unsure) return
                val stands = commonness(at, word) / ALL * asRead(left, more.lowercase()) * asRead(right, more.lowercase()) * exp(-0.5 * ((room - wide) / unsure).pow(2)) * 0.16 / unsure
                whole += Whole(more, (room - wide) / (more.length + 1), stands, word)
            }
            val seen = HashSet<String>()
            eachWith(begin, 1) { i ->
                val from = list.start(i) + list.length(i) - end.size
                if (list.length(i) > begin.length + stop.length && end.indices.all { list.plain[from + it] == end[it] }) list.word(i).let { seen += it; offer(it, i) }
            }
            for (word in here.keys) if (word !in seen && word.startsWith(begin) && word.endsWith(stop)) offer(word, list.indexOf(word))
        }
        val ones = whole.sortedByDescending { it.stands }.take(MOST).map { Whole(it.more, it.stretch, it.stands * fit(left, it.more, left.from.toFloat(), it.stretch, true, null), it.word) }
        // Two words, and maybe some in between that can't be known.
        fun fits(rest: Float) = exp(-0.5 * ((rest - space) / 0.16f).pow(2)) to if (rest > 2 * space + 0.8f) 0.3 else 0.0
        val (sumLeft, sumRight) = DoubleArray(lefts.size) to DoubleArray(rights.size)
        for ((i, a) in lefts.withIndex()) for ((j, b) in rights.withIndex()) {
            val rest = room - a.width - b.width
            if (rest < 0.25f) continue
            val (next, apart) = fits(rest)
            val much = a.stands * b.stands * (next + apart)
            sumLeft[i] += much
            sumRight[j] += much
        }
        // The other word may also be one that nobody knows.
        val (oddLeft, oddRight) = (if (left.isWhole) 0.0 else strange(left.text.length)) to if (right.isWhole) 0.0 else strange(right.text.length)
        val (allLeft, allRight) = lefts.sumOf { it.stands } to rights.sumOf { it.stands }
        val strangers = oddRight * 0.3
        for ((i, a) in lefts.withIndex()) { val rest = room - a.width; a.stands = sumLeft[i] + if (rest < 0.25f) 0.0 else a.stands * strangers }
        val strangersLeft = oddLeft * 0.3
        for ((j, b) in rights.withIndex()) { val rest = room - b.width; b.stands = sumRight[j] + if (rest < 0.25f) 0.0 else b.stands * strangersLeft }
        val (two, one) = sumLeft.sum() to ones.sumOf { it.stands }
        val best = ones.maxByOrNull { it.stands }
        val oddWhole = if (left.isWhole || right.isWhole) 0.0 else strange(left.text.length + right.text.length) * 0.1
        if (best != null && best.stands > CLEAR * (one + two + oddWhole)) {
            val stamps = ArrayList<Stamp>()
            if (fit(left, best.more, left.from.toFloat(), best.stretch, true, stamps) < LEAST || stamps.size < best.more.length) return emptyList()
            val seen = if (left.word === right.word) left.word.read.text else left.word.read.text + "…" + right.word.read.text
            val start = completed(left, best.more, stamps)
            return listOf(Completed(seen, start.becomes + right.text, start.box.copy(right = right.word.read.box.right), stamps))
        }
        val other = one + oddWhole
        return listOfNotNull(if (left.isWhole) null else clear(lefts, other + oddLeft * allRight * 0.3, left), if (right.isWhole) null else clear(rights, other + oddRight * allLeft * 0.3, right))
    }

    /** The one that is clearly likelier than all others together. */
    private fun clear(all: List<Choice>, other: Double, end: End): Completed? {
        val best = all.maxByOrNull { it.stands } ?: return null
        val least = if (end.sure.size > 1) CLEAR else CLEARER
        if (best.more.isEmpty() || best.word.length < 2 || best.stands < least * (all.sumOf { it.stands } + other)) return null
        val stamps = ArrayList<Stamp>()
        if (fit(end, best.more, end.from.toFloat(), 0f, false, stamps) < LEAST || stamps.size < best.more.length) return null
        return completed(end, best.more, stamps)
    }

    /** Between which places the lines stand, if there are enough of them to tell. */
    private val margins: Pair<Int, Int>? by lazy {
        val long = rows.filter { it.size > 2 }
        val starts = long.filter { !isCut(it.first(), -1) }.map { it.first().left }.sorted()
        val ends = long.filter { !isCut(it.last(), 1) }.map { it.last().right }.sorted()
        if (starts.size < 5 || ends.size < 5) null else starts[starts.size / 8] to ends[ends.size * 15 / 16]
    }

    /** How far apart words stand in the line. */
    private fun spaceIn(style: Style): Float {
        val spaces = rows.filter { it[0].style === style || it[0].style.isLike(style) }
            .flatMap { row -> row.zipWithNext { a, b -> (b.left - a.right) / style.size } }.filter { it in 0.3f..1.4f }.sorted()
        return if (spaces.size < 3) 0.62f else spaces[spaces.size / 2]
    }

    private companion object {
        const val SMALL = "acemnorsuvwxz"
        /** What the commonness of all words comes to. */
        const val ALL = 1e9
        const val MOST = 120
        const val CLEAR = 0.9
        /** How likely what can be seen beside a word is no letter. */
        const val MARK = 0.05
        /** And how much less likely, if it was read as a letter. */
        const val LETTER = 0.1
        /** With one letter alone. */
        const val CLEARER = 0.99
        /** How well the letters have to fit to what can be seen. */
        const val LEAST = 0.02
        /** What it counts that a word is somewhere else on the page, beside how common it is. */
        const val PAGE = 1e6
        /** How common all words are together that nobody knows. */
        const val STRANGE = 3e4
        /** How much likelier each letter makes a word that the reader took for the same. */
        const val SAME = 3.0
        /** How much it counts when something isn't as it would have to be. */
        const val SHARP = 0.6f
    }
}
