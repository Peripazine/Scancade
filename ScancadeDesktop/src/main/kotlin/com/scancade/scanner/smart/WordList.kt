package com.scancade.scanner.smart

import java.io.InputStream

/** The languages whose words Smart naming knows. Saved by name, so these names must not change. */
enum class NamingLanguage(val label: String, internal val letter: Char) {
    ENGLISH("English", 'e'),
    FILIPINO("Filipino", 'f'),
    CEBUANO("Cebuano", 'c'),
    SPANISH("Spanish", 's'),
}

/**
 * The words of assets/words.txt (made by tools/word-list). They stay together in one array, as they are in
 * the file: fifty thousand separate strings would take many times the memory.
 */
class WordList private constructor(private val file: ByteArray, private val starts: IntArray, private val lengths: ByteArray) {

    /** The same bytes in lower case without accents, which is how words are compared. */
    internal val plain = ByteArray(file.size) { PLAIN[file[it].toInt() and 0xFF] }

    val size: Int get() = starts.size

    fun start(i: Int): Int = starts[i]
    fun length(i: Int): Int = lengths[i].toInt()

    /** How common a word is, 3 to 8: ten times as common for each step. */
    fun level(i: Int): Int = file[starts[i] + lengths[i]] - '0'.code.toByte()

    /** The languages a word belongs to, a bit for each. */
    fun languages(i: Int): Int {
        var bits = 0
        forEachMark(i) { mark -> NamingLanguage.entries.forEach { if (it.letter == mark) bits = bits or bit(it) } }
        return bits
    }

    /** Whether a word is common in the titles of documents. */
    fun isTitleWord(i: Int): Boolean {
        var found = false
        forEachMark(i) { if (it == 't') found = true }
        return found
    }

    private inline fun forEachMark(i: Int, use: (Char) -> Unit) {
        var at = starts[i] + lengths[i] + 1
        while (at < file.size && file[at] != NEW_LINE) use(file[at++].toInt().toChar())
    }

    fun word(i: Int): String = String(file, starts[i], length(i), Charsets.ISO_8859_1)

    /** Where a word is in the list, whatever its accents; -1 if it isn't. */
    fun indexOf(word: String): Int {
        val wanted = plain(word)
        var low = 0
        var high = size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val order = compare(middle, wanted)
            if (order == 0) return middle
            if (order < 0) low = middle + 1 else high = middle - 1
        }
        return -1
    }

    private fun compare(i: Int, wanted: ByteArray): Int {
        val length = length(i)
        for (k in 0 until minOf(length, wanted.size)) {
            val difference = plain[starts[i] + k] - wanted[k]
            if (difference != 0) return difference
        }
        return length - wanted.size
    }

    companion object {
        private const val NEW_LINE = '\n'.code.toByte()

        /** Lower case without accents, for every character of Latin-1. */
        private val PLAIN = ByteArray(256) { code ->
            val bare = java.text.Normalizer.normalize(code.toChar().lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
            (bare.firstOrNull()?.code?.takeIf { it < 128 } ?: '?'.code).toByte()
        }

        /** [word] as the list compares it. Letters from outside Western Europe become question marks. */
        internal fun plain(word: String): ByteArray {
            val bare = java.text.Normalizer.normalize(word.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
            return bare.filterNot { it in '\u0300'..'\u036F' }.map { if (it.code < 128) it.code.toByte() else '?'.code.toByte() }.toByteArray()
        }

        internal fun bit(language: NamingLanguage): Int = 1 shl language.ordinal

        /** Reads words.txt, which is in UTF-8 with only Western European letters. */
        fun read(input: InputStream): WordList {
            val file = String(input.readBytes(), Charsets.UTF_8).toByteArray(Charsets.ISO_8859_1)
            val starts = IntArray(file.count { it == NEW_LINE })
            val lengths = ByteArray(starts.size)
            var at = 0
            for (i in starts.indices) {
                starts[i] = at
                while (file[at] !in DIGITS) at++
                lengths[i] = (at - starts[i]).toByte()
                while (file[at] != NEW_LINE) at++
                at++
            }
            return WordList(file, starts, lengths)
        }

        private val DIGITS = '0'.code.toByte()..'9'.code.toByte()
    }
}
