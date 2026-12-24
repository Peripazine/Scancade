package com.scancade.scanner.smart

import java.util.Locale

// This file is the same in both apps.

/**
 * Matches any of the phrases as whole words (a plural "s" is fine), in lower-case text.
 * Plain substring checks are wrong too often: "exp" is in "express", "vat" is in "private".
 */
internal fun wholeWords(vararg phrases: String): Regex =
    Regex("(?<![a-z])(?:" + phrases.joinToString("|") { Regex.escape(it) } + ")s?(?![a-z])")

private val wordWithDigits = Regex("[a-z01]{3,}")

/** Lower case, with the digits put right that text recognition sees in words: "T0TAL", "Tota1". */
internal fun plain(text: String): String = wordWithDigits.replace(text.lowercase(Locale.ROOT)) { m ->
    if (m.value.count(Char::isLetter) >= 3) m.value.replace('0', 'o').replace('1', 'l') else m.value
}

/** How many letters have to be changed, added or left out to get from one text to the other. */
internal fun lettersApart(a: String, b: String): Int {
    var row = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val next = IntArray(b.length + 1)
        next[0] = i + 1
        for (k in b.indices) next[k + 1] = minOf(next[k] + 1, row[k + 1] + 1, row[k] + if (a[i] == b[k]) 0 else 1)
        row = next
    }
    return row[b.length]
}
