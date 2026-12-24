package com.scancade.scanner.smart

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

// This file is the same in both apps.

/** A line of a page, trimmed. [size] is how large its letters are beside those of the rest of the page, or null if that isn't known. */
internal class PageLine(val text: String, val size: Float? = null, val sure: Float? = null)

/**
 * Finds the title of a page. It is rarely the first line: above it stand the name of the company or school, an
 * address, a page number or blanks to fill in. A title is larger than the rest, near the top, and often says what
 * the paper is: "Memorandum", "Laboratory Test Report", "Things to do".
 */
internal object Headings {

    /** The lines of a title, best first. A title in large letters can go over two or three lines. */
    fun find(lines: List<PageLine>, isLetter: Boolean = false): List<List<Int>> {
        // What comes after the greeting is the letter itself.
        val end = if (isLetter) lines.indexOfFirst { greeting.containsMatchIn(it.text.lowercase(Locale.ROOT)) }.takeIf { it > 0 } ?: lines.size else lines.size
        val scores = (0 until minOf(end, MOST_LINES)).mapNotNull { i -> score(lines, i, isLetter)?.let { i to it } }
        val left = scores.sortedByDescending { it.second }.map { it.first }.toMutableList()
        val good = scores.toMap()
        val found = mutableListOf<List<Int>>()
        while (left.isNotEmpty() && found.size < MOST_TITLES) {
            val best = left.first()
            val whole = together(lines, best, good)
            left -= whole.toSet()
            found += whole
        }
        return found
    }

    /** What a letter or memo is about, from its line "Subject:" or "Re:". */
    fun subject(lines: List<PageLine>): Int? =
        lines.take(MOST_LINES).indexOfFirst { line -> subjectOf(line.text).let { it != null && it.count(Char::isLetter) >= 4 } }.takeIf { it >= 0 }

    fun subjectOf(line: String): String? {
        subject.find(line)?.let { return line.substring(it.range.last + 1).trim() }
        // "Subjeet: Holiday work"
        val colon = line.indexOf(':').takeIf { it in 5..9 } ?: return null
        return line.substring(colon + 1).trim().takeIf { lettersApart(line.substring(0, colon).lowercase(Locale.ROOT), "subject") <= 2 }
    }

    /** Whether a title only says what kind of paper it is, so that what it is about belongs beside it. */
    fun needsSubject(title: String): Boolean = memo.containsMatchIn(plain(title))

    /** The lines right above and below that are part of the same title: just as large, and larger than the rest. */
    private fun together(lines: List<PageLine>, best: Int, scores: Map<Int, Float>): List<Int> {
        val size = lines[best].size ?: return listOf(best)
        if (size < LARGE) return listOf(best)
        var length = lines[best].text.length
        fun belongs(i: Int): Boolean {
            val score = scores[i] ?: return false
            val line = lines[i]
            // The name of a company in large letters stands above the title, but isn't part of it.
            if (organisation.containsMatchIn(plain(line.text)) && kinds.containsMatchIn(plain(lines[best].text))) return false
            if (score < 0 || abs(ln((line.size ?: return false) / size)) > 0.17f || length + line.text.length >= LONGEST) return false
            length += line.text.length + 1
            return true
        }
        var first = best
        var last = best
        while (last - first < 2 && belongs(last + 1)) last++
        while (last - first < 2 && belongs(first - 1)) first--
        return (first..last).toList()
    }

    /** How well a line would do as the title, or null if it can't be one. */
    private fun score(lines: List<PageLine>, i: Int, isLetter: Boolean): Float? {
        val line = lines[i]
        val text = line.text
        val lower = plain(text)
        if (!canBeTitle(text)) return null
        val words = lower.split(' ').filter { word -> word.any(Char::isLetter) }
        val saysKind = kinds.containsMatchIn(lower)
        var score = 2.4f * ln((line.size ?: 1f).coerceIn(0.6f, 3.5f)) - 0.07f * i
        if (saysKind) score += if (words.size <= 6) 1.1f else 0.5f
        val letters = text.filter(Char::isLetter)
        if (letters.length >= 6 && letters.none(Char::isLowerCase)) score += 0.3f
        // A letter goes by who sent it.
        if (organisation.containsMatchIn(lower) && !isLetter) score -= if (saysKind) 0.2f else 0.8f
        if (place.containsMatchIn(lower)) score -= 1.3f
        if (person.containsMatchIn(lower)) score -= 1.6f
        if (aside.containsMatchIn(lower)) score -= 1f
        if (label.containsMatchIn(text)) score -= 1.6f else if (text.endsWith(':')) score -= if (saysKind) 0.2f else 1.2f
        if (item.containsMatchIn(text)) score -= 0.8f
        if (amount.containsMatchIn(text)) score -= 1f
        val digits = text.count(Char::isDigit)
        if (digits > letters.length * 0.4f) score -= 1f
        // The number of a card, an account or a phone.
        if (digits >= 8) score -= 2.5f
        // Running text: it goes on from one line to the next, or is a whole sentence.
        val first = text.first { it.isLetterOrDigit() }
        val next = lines.getOrNull(i + 1)?.text?.firstOrNull()
        if (first.isLowerCase()) score -= 1f
        if (text.last() in ".,;" && !text.endsWith("Co.") && !text.endsWith("Inc.")) score -= 0.7f
        if (next?.isLowerCase() == true && words.size >= 5) score -= 0.8f
        if (words.size >= 7 && words.count { it in small } >= 2) score -= 0.6f
        if (words.size == 1 && letters.length < 5 && !saysKind) score -= 0.5f
        line.sure?.let { score -= 1.6f * (0.75f - it).coerceIn(0f, 0.75f) }
        return score
    }

    fun canBeTitle(line: String): Boolean {
        val rest = DateFinder.patterns.fold(line.lowercase(Locale.ROOT)) { text, date ->
            date.replace(text) { if (DateFinder.parseDates(it.value).isEmpty()) it.value else "" }
        }.trim(' ', ':', '-', ',', '.')
        return line.length <= LONGEST && rest.count(Char::isLetter) >= 4 && !notATitle.matches(rest) && !blank.containsMatchIn(line)
    }

    private const val MOST_LINES = 30
    private const val MOST_TITLES = 5
    private const val LONGEST = 60
    private const val LARGE = 1.25f

    /** Whole lines that sit above a title without being one: "2026 Edition", "Page 1 of 3", "Draft". */
    private val notATitle = Regex(
        """(?:[\w.]+ ){0,2}edition|(?:vol|volume|issue|version|revision|rev|page|form|no)\.? ?(?:no\.? ?)?[\d.]+[a-z\d-]*(?: of \d+)?(?: \(.*)?|date|draft|copy|(?:strictly )?confidential|(?:original|duplicate|customer|file|office)(?:'?s)? copy"""
    )

    /** Blanks to fill in: a row of lines or dots. */
    private val blank = Regex("""_{3,}|\.{5,}|(?:_ ){3,}""")

    private val greeting = Regex("""^\W*(?:dear|to whom it may concern|mahal (?:kong|na)|gentlemen|sir\W|madam)\b""")
    private val subject = Regex("""^\W*(?:subject|subj|re|regarding|paksa|asunto)\s*[:;]\s*""", RegexOption.IGNORE_CASE)
    private val memo = Regex("""^\W*(?:(?:office|special|inter-?office|internal) )?(?:memorandum|memo|notice|circular|advisory|(?:office|special) order|announcement|bulletin)(?: (?:circular|order))?(?: ?(?:no|number|#)?\.? ?[\d-]+)?(?:,? s(?:eries)?\.? ?(?:of )?\d+)?\W*$""")

    /** What papers call themselves. */
    private val kinds = wholeWords(
        "memorandum", "memo", "minutes", "certificate", "certification", "report", "agreement", "contract", "application", "examination", "exam",
        "quiz", "test", "notice", "proposal", "plan", "guide", "manual", "handbook", "schedule", "syllabus", "lesson", "chapter", "module", "lecture",
        "resume", "curriculum vitae", "invitation", "program", "programme", "statement", "request", "checklist", "list", "recipe", "menu", "summary",
        "review", "research", "essay", "notes", "agenda", "policy", "budget", "questionnaire", "survey", "assignment", "worksheet", "homework",
        "activity", "thesis", "abstract", "affidavit", "authorization", "permit", "clearance", "prescription", "results", "brochure", "announcement",
        "bulletin", "newsletter", "catalog", "catalogue", "instructions", "rules", "guidelines", "to do", "things to", "reflection", "portfolio",
        "journal", "diary", "itinerary", "warranty", "waiver", "consent", "resolution", "ordinance", "circular", "advisory", "warning", "reminder",
        "form", "card", "record", "log", "inventory", "quotation", "purchase order", "delivery", "voucher", "payslip", "pay slip", "diploma",
        "transcript", "accomplishment", "requirements", "table of contents", "introduction to", "how to", "timetable", "calendar", "map", "festival",
        "seminar", "workshop", "conference", "tournament", "contest", "recital", "meeting", "project", "analysis", "evaluation", "assessment",
        "study", "case study", "will and testament", "deed", "lease", "power of attorney", "story", "poem", "lyrics", "ideas", "goals", "wish list",
        "kontrata", "katunayan", "sertipiko", "sertipikasyon", "pagsusulit", "proyekto", "takdang", "listahan", "talaan", "patakaran", "paunawa", "programa",
        "contrato", "certificado", "informe", "lista", "solicitud",
    )

    /** Who a paper is from. */
    private val organisation = wholeWords(
        "company", "corporation", "corp", "inc", "incorporated", "ltd", "llc", "co", "association", "clinic", "hospital", "university", "college", "school",
        "academy", "institute", "department", "dept", "bureau", "office of", "republic of", "republika ng", "city of", "municipality of", "province of",
        "bank", "center", "centre", "library", "ministry", "district", "barangay", "division of", "region", "foundation", "cooperative", "church", "parish",
        "society", "club", "council", "agency", "commission", "authority", "enterprises", "trading", "services", "electronics", "industries", "group",
        "daily", "times", "gazette", "tribune", "presents", "presents the", "kagawaran", "paaralan", "pamahalaan",
    )

    /** Where someone is, or how to reach them. */
    private val place = Regex("""(?<![a-z])(?:street|st\.|avenue|ave\.?|road|rd\.|blvd|boulevard|lane|floor|flr|building|bldg|brgy|zip|tel|telephone|phone|mobile|fax|e-?mail|website|po box|p\.o\.)(?![a-z])|@|www\.|https?:|\.com|^\d+ [a-z]+ [a-z]+,""")
    private val person = Regex("""^\W*(?:by|from|for|to|prepared by|submitted (?:by|to)|written by|noted by|approved by|checked by|presented (?:by|to)|given to|name|teacher|instructor|adviser|professor|student|mr|mrs|ms|dr|engr|atty|prof)(?:\.|:| )(?! ?do\b)""")
    private val aside = Regex("""^\W*(?:welcome to|thank you|please|note|total time|grade \d|section|submitted|published|printed|revised|registered|is hereby|this is to|in partial)""")

    /** "Patient: Jordan", "Period: October 1 to 31". */
    private val label = Regex("""^\W*[A-Za-z][A-Za-z .'/#]{0,24}:\s*\S""")
    private val item = Regex("""^\s*(?:\(?(?:\d{1,2}|[a-zA-Z]|[ivxIVX]{1,4})[.)]\s|[-•*·>]\s)""")
    private val amount = Regex("""\d[.,]\d{2}(?!\d)""")
    private val small = setOf("the", "a", "an", "of", "and", "to", "in", "is", "are", "was", "were", "be", "for", "on", "at", "with", "that", "this", "it", "we", "you", "i", "will", "from", "as", "by", "or", "our", "your", "their")
}
