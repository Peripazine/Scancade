package com.scancade.scanner.smart

import java.util.Locale
import kotlin.math.max

/** A word as it was read, and how sure the text reader was of it: 0 to 1, or null if that isn't known. */
data class ReadWord(val text: String, val sure: Float? = null)

/**
 * Puts right the words of a title that the text reader wasn't sure of, as handwriting often leaves them:
 * "Pidkke Bal" becomes "Pickle Ball". Each is compared with the words of the chosen [languages] and with
 * [own], the titles the user has typed. The best is the one that is common, fits a title and is easily
 * misread that way ([Misreading]). What the reader was sure of stays as it is, so clear print and most
 * names are safe. All of it happens on the phone.
 */
class TitleFixer(private val list: WordList, languages: Set<NamingLanguage>, own: Collection<String> = emptyList()) {

    /** [text] as put right, and [readable]: how much of it can be made out, 0 to 1. */
    class Fixed(val text: String, val readable: Float)

    private val wanted = languages.fold(0) { bits, language -> bits or WordList.bit(language) }
    private val rows = Misreading.Rows()

    /** The user's own words, by how they are compared. */
    private val ownWords: Map<String, String> =
        own.flatMap { it.split(NOT_IN_A_WORD) }.filter { it.count(Char::isLetter) >= 3 }.associateBy(::key)
            .filterKeys { it.length <= Misreading.LONGEST }

    /** What is known about a page: the share of its words that is in each language, and the words read without doubt. */
    class Page internal constructor(internal val languages: FloatArray, internal val words: Set<String>)

    /** Looks through the words of a whole page, which help to put its title right. */
    fun page(words: List<ReadWord>): Page {
        val counts = FloatArray(NamingLanguage.entries.size)
        val clear = HashSet<String>()
        var known = 0
        for (word in words.asSequence().take(MOST_WORDS)) {
            val letters = word.text.trim { !it.isLetter() }
            val at = if (letters.isEmpty()) -1 else find(letters)
            if (at < 0) continue
            known++
            for (language in NamingLanguage.entries) if (list.languages(at) and WordList.bit(language) != 0) counts[language.ordinal]++
            if (letters.length >= 4 && (word.sure ?: 0f) >= SURE) clear += key(letters)
        }
        // Starts out even, so that one short word doesn't decide it.
        for (i in counts.indices) counts[i] = (counts[i] + 1f) / (known + 2f)
        return Page(counts, clear)
    }

    /**
     * Puts one line right. With [asName], for the name of a shop, only small slips are, and nothing is left
     * out; otherwise a word that nobody could make out is.
     */
    fun fix(read: List<ReadWord>, page: Page = page(read), asName: Boolean = false): Fixed {
        val line = read.flatMap(::parted)
        val out = mutableListOf<Word>()
        var i = 0
        while (i < line.size) {
            val alone = fixed(line[i], page, asName)
            val next = line.getOrNull(i + 1)
            // "Accom plishments": two pieces that make more sense as one word.
            if (next != null && isUnsure(line[i]) && isUnsure(next) && line[i].text.last().isLetter() && next.text.first().isLetter()) {
                val other = fixed(next, page, asName)
                val both = fixed(joined(line[i], next), page, asName)
                if (both.changed && !(alone.known && other.known) && both.score > alone.score + other.score - JOINED) {
                    out += both
                    i += 2
                    continue
                }
            }
            out += alone
            i++
        }
        val kept = if (asName) out else out.filterNot { it.lost }
        val inCapitals = kept.any { word -> word.letters >= 3 && word.text.first { it.isLetter() }.isUpperCase() }
        return Fixed(
            kept.joinToString(" ") { if (inCapitals && it.changed && it.letters >= 4) it.text.replaceFirstChar(Char::titlecase) else it.text },
            readable = out.filterNot { it.lost }.sumOf { it.letters } / out.sumOf { it.letters }.coerceAtLeast(1).toFloat(),
        )
    }

    /** [score] is how likely the word is, in steps of ten times. */
    private class Word(
        val text: String,
        val letters: Int,
        val score: Float,
        val known: Boolean,
        val changed: Boolean = false,
        val lost: Boolean = false,
    )

    /** "WedingProgram": two words that were read without the space between them. */
    private fun parted(word: ReadWord): List<ReadWord> {
        val text = word.text
        if (!isUnsure(word) || find(text) >= 0) return listOf(word)
        val at = (2..text.length - 3).firstOrNull {
            text[it - 1].isLowerCase() && text[it].isUpperCase() && text[it + 1].isLowerCase() && (it >= 4 || find(text.take(it)) >= 0)
        } ?: return listOf(word)
        return listOf(ReadWord(text.take(at), word.sure), ReadWord(text.drop(at), word.sure))
    }

    private fun joined(a: ReadWord, b: ReadWord) = ReadWord(
        a.text + b.text,
        ((a.sure ?: 0f) * a.text.length + (b.sure ?: 0f) * b.text.length) / (a.text.length + b.text.length),
    )

    private fun isUnsure(word: ReadWord) = word.sure != null && word.sure < SURE && word.text.isNotEmpty()

    /** Where a word of the chosen languages is in the list, or -1. */
    private fun find(word: String): Int = list.indexOf(word).takeIf { it >= 0 && list.languages(it) and wanted != 0 } ?: -1

    /** How well known a word is that is right in a language that wasn't chosen, or 0. A short one can be chance. */
    private fun levelElsewhere(word: String, letters: Int): Int = if (letters < 5) 0 else list.indexOf(word).let { if (it >= 0) list.level(it) else 0 }

    private fun fixed(read: ReadWord, page: Page, asName: Boolean): Word {
        val sure = read.sure ?: 1f
        val from = read.text.indexOfFirst(Char::isLetterOrDigit)
        if (from < 0) return Word(read.text, 0, 0f, known = false, lost = sure < LOST)
        val to = read.text.indexOfLast(Char::isLetterOrDigit) + 1
        val core = read.text.substring(from, to)
        val letters = core.count(Char::isLetter)
        val at = find(core)
        val isOwn = key(core) in ownWords
        val known = at >= 0 || isOwn
        // "Katitikan" stays as it is, also when only English was chosen.
        val elsewhere = if (known) 0 else levelElsewhere(core, letters)
        val self = when {
            known -> KNOWN + likely(at, isOwn, page)
            elsewhere > 0 -> KNOWN + COMMON * elsewhere
            else -> UNKNOWN + UNKNOWN_SURE * certainty(sure)
        }
        // Too short to tell, or not a word at all: "Q4", "2nd", "12/05", or half a line without spaces.
        val seen = WordList.plain(core)
        val isWord = letters >= 3 && core.length - letters <= 1 + letters / 4 && seen.size <= Misreading.LONGEST
        if (sure >= SURE || !isWord) return Word(read.text, letters, self, known, lost = !known && letters in 1..2 && letters == core.length && sure < LOST)

        val each = LETTER + LETTER_SURE * sure
        val most = (max(LEAST_FAR, letters * (if (asName) FAR_NAME else FAR)) * 100).toInt()
        var best = self + MARGIN
        var better: String? = null
        var betterAt = -1
        for (i in 0 until list.size) {
            val length = list.length(i)
            if (length < 3 || length < seen.size - 2 || length > seen.size + MOST_MISSING) continue
            // The most it may cost and still be the best so far.
            val limit = minOf(most, ((COMMON * list.level(i) + TITLE + NEARBY + LANGUAGE - best) / each * 100).toInt())
            if (limit <= 0 || list.languages(i) and wanted == 0) continue
            val cost = Misreading.cost(list.plain, list.start(i), length, seen, mayBeCut = !asName && list.isTitleWord(i), limit, rows)
            if (cost > limit) continue
            val score = likely(i, false, page) - each * cost / 100
            if (score > best) {
                best = score
                betterAt = i
            }
        }
        for ((plain, word) in ownWords) {
            val bytes = WordList.plain(plain)
            val cost = Misreading.cost(bytes, 0, bytes.size, seen, mayBeCut = false, most, rows)
            val score = likely(-1, true, page) - each * cost / 100
            if (cost <= most && score > best) {
                best = score
                better = word
            }
        }
        if (better == null && betterAt >= 0) better = list.word(betterAt)
        if (better == null || key(better) == key(core)) return Word(read.text, letters, self, known, lost = !known && elsewhere == 0 && sure < LOST)
        val cased = when {
            core.none(Char::isLowerCase) -> better.uppercase(Locale.ROOT)
            core.first().isUpperCase() -> better.replaceFirstChar(Char::titlecase)
            else -> better
        }
        return Word(read.text.substring(0, from) + cased + read.text.substring(to), better.length, best, known = true, changed = true)
    }

    /** From 0, for a word as likely wrong as right, to 1, for one that is all but certain. */
    private fun certainty(sure: Float): Float = ((sure - 0.4f) / (SURE - 0.4f)).coerceIn(0f, 1f).let { it * it }

    /** How likely a word is before looking at its letters; [i] is its place in the list, or -1. */
    private fun likely(i: Int, isOwn: Boolean, page: Page): Float {
        var score = COMMON * (if (i >= 0) list.level(i) else OWN_LEVEL)
        if (isOwn) score += OWN
        if (i < 0) return score
        if (list.isTitleWord(i)) score += TITLE
        var share = 0f
        for (language in NamingLanguage.entries) {
            if (list.languages(i) and wanted and WordList.bit(language) != 0) share = max(share, page.languages[language.ordinal])
        }
        score += LANGUAGE * share
        if (page.words.isNotEmpty() && key(list.word(i)) in page.words) score += NEARBY
        return score
    }

    private companion object {
        /** From here on the reader is nearly always right. */
        const val SURE = 0.7f
        /** Below this, a word that means nothing is left out. */
        const val LOST = 0.35f

        // How much each thing counts, in steps of ten times as likely. Found by trying them on 900 pictures of
        // made-up handwritten titles that a phone had read, half of them kept apart to check the result.
        const val COMMON = 0.8f
        const val TITLE = 1.6f
        const val OWN = 3f
        const val OWN_LEVEL = 4
        const val NEARBY = 1.5f
        const val LANGUAGE = 0.5f
        const val KNOWN = 0.4f
        const val UNKNOWN = -1.8f
        const val UNKNOWN_SURE = 4f
        /** What a misread letter costs, and what is added the surer the reader was. */
        const val LETTER = 1f
        const val LETTER_SURE = 3.8f
        const val MARGIN = 0.1f
        const val JOINED = 2f
        /** How much of a word may be misread: a little under half of it. */
        const val FAR = 0.45f
        const val FAR_NAME = 0.2f
        const val LEAST_FAR = 1.2f
        const val MOST_MISSING = 12
        const val MOST_WORDS = 400

        val NOT_IN_A_WORD = Regex("""[^\p{L}'-]+""")

        fun key(word: String): String = String(WordList.plain(word), Charsets.US_ASCII)
    }
}
