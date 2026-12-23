package com.scancade.scanner.smart

import java.math.BigInteger

enum class SensitiveType(val label: String) {
    CARD("Card numbers"),
    IBAN("Bank account (IBAN)"),
    ID_NUMBER("ID & account numbers"),
    EMAIL("Email addresses"),
    PHONE("Phone numbers"),
}

data class SensitiveMatch(val type: SensitiveType, val value: String, val range: IntRange)

/**
 * Finds personal data in OCR text so it can be blacked out before a document is shared.
 * Pure Kotlin so it can be unit-tested on the JVM.
 */
object SensitiveDataDetector {

    /** The name of a copy must not give away what is blacked out in it. */
    fun withoutPersonalInfo(title: String, types: Set<SensitiveType>): String =
        find(title, types).asReversed().fold(title) { text, found -> text.replaceRange(found.range, "hidden") }

    /** The text with these parts of it blacked out. */
    fun masked(text: String, ranges: List<IntRange>): String {
        val chars = text.toCharArray()
        for (r in ranges) for (i in r) if (i in chars.indices && !chars[i].isWhitespace()) chars[i] = '█'
        return String(chars)
    }

    // A page can be anything, also thousands of digits in a row. "++" and the limits keep that from taking
    // forever or running out of memory.
    private val digitRunRegex = Regex("""(?<!\d)\d(?:[ -]?\d){12,}+""")
    private val digitGroupRegex = Regex("""\d+""")
    private val ibanRegex = Regex("""\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,4})?\b""")
    private val emailRegex = Regex("""[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]{1,250}\.[A-Za-z]{2,}""")
    private val phoneRegex = Regex("""(?<![\w])(?:\+\d{1,3}[ -]?|0|\(\d{1,4}\)[ -]?)\d{2,4}(?:(?! 09\d{2}[ -])[ -]?\d{2,4}){1,3}(?![\w])""")
    private val usSsnRegex = Regex("""\b\d{3}-\d{2}-\d{4}\b""")
    private val groupedIdRegex = Regex("""\b\d{2,6}(?:[ -]\d{2,7}){2,4}\b""")
    private val longNumberRegex = Regex("""\b\d{9,}\b""")

    /** Shapes only an ID has, though some look like phone numbers: SSS, PhilHealth and CRN, TIN, driver's licence, passport. */
    private val idShapes = listOf(
        Regex("""\b\d{2,4}-\d{7,9}-\d\b"""),
        Regex("""\b\d{3}-\d{3}-\d{3}(?:-\d{3,5})?\b"""),
        Regex("""\b[A-Z]\d{2}-\d{2}-\d{6}\b"""),
        Regex("""\b(?:P\d{7}[A-Z]|E[A-C]\d{7})\b"""),
        // The machine-readable lines at the bottom of a passport or ID.
        Regex("""(?=\S{0,60}[<«]\S{0,60}[<«])[A-Z0-9<«]{20,}"""),
    )

    fun find(text: String, types: Set<SensitiveType> = SensitiveType.entries.toSet()): List<SensitiveMatch> {
        val found = mutableListOf<SensitiveMatch>()

        fun add(type: SensitiveType, range: IntRange) {
            if (type !in types) return
            // Where finds overlap, everything either of them covers is hidden, under the first one's type.
            val overlapping = found.filter { it.range.first <= range.last && range.first <= it.range.last }
            found.removeAll(overlapping)
            val whole = minOf(range.first, overlapping.minOfOrNull { it.range.first } ?: range.first)..
                maxOf(range.last, overlapping.maxOfOrNull { it.range.last } ?: range.last)
            found += SensitiveMatch(overlapping.firstOrNull()?.type ?: type, text.substring(whole), whole)
        }

        digitRunRegex.findAll(text).forEach { run -> cardsIn(run).forEach { add(SensitiveType.CARD, it) } }
        ibanRegex.findAll(text).forEach { m ->
            val compact = m.value.replace(" ", "")
            if (compact.length in 15..34 && ibanChecksumOk(compact)) add(SensitiveType.IBAN, m.range)
        }
        emailRegex.findAll(text).forEach { add(SensitiveType.EMAIL, it.range) }
        val ids = idShapes.flatMap { shape -> shape.findAll(text).map { it.range } }
        ids.forEach { add(SensitiveType.ID_NUMBER, it) }
        phoneRegex.findAll(text).forEach { m ->
            val digits = m.value.count(Char::isDigit)
            val isId = ids.any { it.first <= m.range.last && m.range.first <= it.last }
            if (digits in 10..13 && !isId) add(SensitiveType.PHONE, m.range)
        }
        usSsnRegex.findAll(text).forEach { add(SensitiveType.ID_NUMBER, it.range) }
        groupedIdRegex.findAll(text).forEach { m ->
            if (m.value.count(Char::isDigit) >= 9) add(SensitiveType.ID_NUMBER, m.range)
        }
        longNumberRegex.findAll(text).forEach { add(SensitiveType.ID_NUMBER, it.range) }

        return found.sortedBy { it.range.first }
    }

    /**
     * Card numbers inside a longer run of digits. A card's expiry or security code often follows
     * on the same line ("4111 1111 1111 1111 12/28"), and must not hide the card from the check.
     */
    private fun cardsIn(run: MatchResult): List<IntRange> {
        val groups = digitGroupRegex.findAll(run.value).map { it.range }.toList()
        val digits = run.value.filter(Char::isDigit)
        // How many digits come before each group.
        val before = groups.runningFold(0) { sum, group -> sum + group.last - group.first + 1 }
        val cards = mutableListOf<IntRange>()
        var from = 0
        while (from < groups.size) {
            // No card has more than 19 digits, so it can't have more groups either.
            val to = if (digits[before[from]] !in '2'..'6') null else (minOf(groups.lastIndex, from + 18) downTo from).firstOrNull { end ->
                before[end + 1] - before[from] in 13..19 && luhn(digits.substring(before[from], before[end + 1]))
            }
            if (to == null) {
                from++
            } else {
                val start = run.range.first
                cards += (start + groups[from].first)..(start + groups[to].last)
                from = to + 1
            }
        }
        return cards
    }

    fun luhn(digits: String): Boolean {
        var sum = 0
        var double = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return sum % 10 == 0
    }

    private fun ibanChecksumOk(iban: String): Boolean {
        val rearranged = iban.substring(4) + iban.substring(0, 4)
        val numeric = buildString {
            for (c in rearranged) {
                if (c.isDigit()) append(c) else append(c - 'A' + 10)
            }
        }
        return runCatching { BigInteger(numeric).mod(BigInteger.valueOf(97)).toInt() == 1 }.getOrDefault(false)
    }
}
