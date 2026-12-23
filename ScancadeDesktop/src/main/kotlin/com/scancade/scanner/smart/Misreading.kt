package com.scancade.scanner.smart

/**
 * How easily one word is read as another. The numbers come from 1,300 made-up handwritten words read by the
 * phone's text reader: it mostly loses thin letters ("Acconpishment"), and takes a letter for one of the
 * same shape. 100 is a letter that was read as a completely different one.
 */
internal object Misreading {

    const val DIFFERENT = 100
    private const val EXTRA = 130
    private const val EXTRA_SIGN = 40
    private const val TWICE = 35
    private const val TOGETHER = 50
    /** The end of a word missing, as in "Acomp", and a little more for every letter of it. */
    private const val CUT_OFF = 55
    private const val CUT_LETTER = 5
    const val FAR = 100_000
    /** The most letters a word that was read may have. */
    const val LONGEST = 30

    private val lost = IntArray(128) { if (it.toChar() in "lirsctn") 55 else if (it.toChar() in "aeou") 65 else 80 }

    /** What was written, then what it is read as. */
    private val swapped = IntArray(128 * 128) { if (it / 128 == it % 128) 0 else DIFFERENT }.also { cost ->
        fun alike(letters: String, others: String, price: Int) {
            for (a in letters) for (b in others) if (a != b) cost[a.code * 128 + b.code] = price
        }
        fun bothWays(letters: String, others: String, price: Int) {
            alike(letters, others, price)
            alike(others, letters, price)
        }
        for (group in listOf("nmhr", "mw", "ao", "ce", "coe", "il", "ijl", "lt", "tf", "uv", "vy", "gqy", "un", "hbk", "lk", "ld", "ad", "sy", "rsy", "vr", "ea", "pf", "ua", "zs", "ec", "li", "yg", "kh", "hl")) alike(group, group, 60)
        for (group in listOf("mn", "mw", "ao", "ce", "il", "hn", "rn", "dl", "uv", "kl", "gq", "hk", "tl")) alike(group, group, 45)
        bothWays("cd", "cd", 60)
        for ((letter, sign) in listOf('o' to '0', 'l' to '1', 'i' to '1', 's' to '5', 'g' to '9', 'q' to '9', 'b' to '8', 'z' to '2', 'e' to '3', 'a' to '4', 'b' to '6', 't' to '7')) cost[letter.code * 128 + sign.code] = 30
    }

    /** Two letters read as one. */
    private val merged = pairs("rn>m", "ni>m", "in>m", "nn>m", "ri>n", "cl>d", "vv>w", "ii>u", "ic>k", "lc>k", "ac>k", "ck>k", "ic>o", "li>h", "ti>h", "le>k", "il>u", "ll>u", "ll>v", "it>u", "is>s", "ol>d")
    /** One letter read as two. */
    private val parted = pairs("m>rn", "m>nn", "m>in", "m>ni", "n>ri", "d>cl", "w>vv", "w>ui", "w>uu", "u>ii", "h>li", "h>lr", "k>lc", "k>le", "k>ic", "a>ci", "o>ci")

    private fun pairs(vararg rules: String): BooleanArray = BooleanArray(1 shl 15).also { table ->
        for (rule in rules) {
            val (two, one) = rule.split('>').sortedByDescending { it.length }
            table[key(one[0].code.toByte(), two[0].code.toByte(), two[1].code.toByte())] = true
        }
    }

    private fun key(one: Byte, first: Byte, second: Byte): Int = ((one.toInt() and 31) shl 10) or ((first.toInt() and 31) shl 5) or (second.toInt() and 31)

    private fun isLetter(b: Byte) = b in 'a'.code.toByte()..'z'.code.toByte()

    /** Rows used again for every word, because one title is compared with all the words there are. */
    class Rows {
        var before = IntArray(LONGEST + 1)
        var last = IntArray(LONGEST + 1)
        var now = IntArray(LONGEST + 1)
    }

    /**
     * What it takes for the word at [start] in [words] to be read as [read]; [FAR] as soon as that is sure to
     * be more than [most]. Both in lower case without accents. If it [mayBeCut], its end can be missing cheaply.
     */
    fun cost(words: ByteArray, start: Int, length: Int, read: ByteArray, mayBeCut: Boolean, most: Int, rows: Rows): Int {
        val n = read.size
        var before = rows.before
        var last = rows.last
        var now = rows.now
        last[0] = 0
        for (j in 1..n) last[j] = last[j - 1] + extra(read[j - 1])
        var best = FAR
        for (i in 1..length) {
            val letter = words[start + i - 1]
            val previous = if (i > 1) words[start + i - 2] else 0
            val missing = if (letter == previous) TWICE else if (letter.toInt() < 0) DIFFERENT else lost[letter.toInt()]
            now[0] = last[0] + missing
            var least = now[0]
            for (j in 1..n) {
                val seen = read[j - 1]
                var cost = last[j - 1] + swapped[letter * 128 + seen]
                cost = minOf(cost, last[j] + missing, now[j - 1] + extra(seen))
                if (i > 1 && isLetter(seen) && merged[key(seen, previous, letter)]) cost = minOf(cost, before[j - 1] + TOGETHER)
                if (j > 1 && isLetter(seen) && isLetter(read[j - 2]) && parted[key(letter, read[j - 2], seen)]) cost = minOf(cost, last[j - 2] + TOGETHER)
                now[j] = cost
                if (cost < least) least = cost
            }
            // The rest of the word may be cut off, if enough of it is there.
            if (mayBeCut && n >= 4 && i >= 4) best = minOf(best, now[n] + (if (i == length) 0 else CUT_OFF + (length - i) * CUT_LETTER))
            if (least > most && i > 1) return if (best <= most) best else FAR
            val spare = before
            before = last
            last = now
            now = spare
        }
        rows.before = before
        rows.last = last
        rows.now = now
        return minOf(best, last[n])
    }

    private fun extra(seen: Byte): Int = if (isLetter(seen)) EXTRA else EXTRA_SIGN
}
