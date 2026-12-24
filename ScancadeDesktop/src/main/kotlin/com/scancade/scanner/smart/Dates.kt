package com.scancade.scanner.smart

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

// This file is the same in both apps.

/** Saved by name, so these names must not change. */
enum class DateKind(val label: String) {
    EXPIRY("Expires"),
    DUE("Due"),
    /** Bills for power and water say when they cut it off. */
    CUT_OFF("Disconnection"),
    ISSUED("Issued"),
    FROM("Period from"),
    TO("Period to"),
    BIRTH("Birth date"),
    OTHER("Date");

    /** Something happens on that day, so it is worth a reminder. */
    val matters: Boolean get() = this == EXPIRY || this == DUE || this == CUT_OFF
}

/** [context] is the line it was read in. If it is [unsure], a figure of it was hard to read. */
data class DetectedDate(val date: LocalDate, val kind: DateKind, val context: String, val unsure: Boolean = false)

/** Finds the dates in the text of a page, and what each of them is. */
object DateFinder {

    private const val WORD = "([a-z]{3,9})(?![a-z])\\.?"
    private val isoRegex = Regex("""\b(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
    private val numericRegex = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})\b""")
    private val dayMonthRegex = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?[ -]$WORD[ ,.-]+(\d{4})\b""", RegexOption.IGNORE_CASE)
    private val monthDayRegex = Regex("""\b$WORD ?(\d{1,2})(?:st|nd|rd|th)?(?:[,.] ?| +)(\d{4})\b""", RegexOption.IGNORE_CASE)

    /** All ways a date is written. */
    internal val patterns = listOf(isoRegex, numericRegex, dayMonthRegex, monthDayRegex)

    private val months = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
    )

    private class Found(val at: IntRange, val date: LocalDate, val unsure: Boolean)

    /**
     * How a document writes dates in figures. If it is [dayFirst] in one date, it is in all of them. If its dates have
     * [twoDigits] everywhere, a lone one has lost its other digit; [surely], if it writes a 0 in front of small numbers.
     */
    private class Style(val dayFirst: Boolean = false, val twoDigits: Boolean = false, val surely: Boolean = false, val others: List<LocalDate> = emptyList())

    fun find(lines: List<String>): List<DetectedDate> {
        val clear = lines.map(::legible)
        val style = styleOf(clear)
        val result = mutableListOf<DetectedDate>()
        clear.forEachIndexed { index, line ->
            val found = datesIn(line, style)
            if (found.isEmpty()) return@forEachIndexed
            // IDs often print the label above the date, and invoices a row of them. A line with its own date is not a label.
            val above = clear.getOrNull(index - 1)?.takeIf { datesIn(it).isEmpty() }.orEmpty()
            val columns = labelEnd.replace(above.trim(), "$1  ").split(columnGap).filter { it.isNotBlank() }
            val kinds = mutableListOf<DateKind>()
            found.forEachIndexed { i, one ->
                val before = line.substring(if (i == 0) 0 else found[i - 1].at.last + 1, one.at.first)
                val next = found.getOrNull(i + 1)?.let { line.substring(one.at.last + 1, it.at.first) }
                val kind = kindBefore(before)
                    ?: when {
                        found.size == 1 -> kindFor(line)
                        // "Issue date  Due date" above "12 Dec 2026  19 Dec 2026"
                        columns.size == found.size -> kindFor(columns[i])
                        // "Billing period: 12 Nov 2026 to 12 Dec 2026"
                        next != null && range.matches(next) && plain(before).let { periodWords.containsMatchIn(it) || validWords.containsMatchIn(it) } -> DateKind.FROM
                        i > 0 && kinds[i - 1] == DateKind.FROM && range.matches(before) -> DateKind.TO
                        i > 0 && before.none(Char::isLetter) -> kinds[i - 1].takeIf { it != DateKind.OTHER }
                        else -> null
                    }
                    ?: if (i == 0) kindFor(above) else null
                // What is valid from one day to another expires on the second.
                kinds += if (kind == DateKind.TO && validWords.containsMatchIn(plain(line))) DateKind.EXPIRY else kind ?: DateKind.OTHER
                result += DetectedDate(one.date, kinds[i], lines[index].take(80), one.unsure)
            }
        }
        return tidy(result)
    }

    /** Each date once for each thing it is. One nobody knows more about says nothing beside the same date with a name. */
    internal fun tidy(dates: List<DetectedDate>): List<DetectedDate> {
        val once = dates.groupBy { it.date to it.kind }.values.map { same -> same.firstOrNull { !it.unsure } ?: same.first() }
        val named = once.filter { it.kind != DateKind.OTHER }.map { it.date }.toSet()
        return once.filter { it.kind != DateKind.OTHER || it.date !in named }
    }

    fun parseDates(line: String): List<LocalDate> = datesIn(legible(line)).map { it.date }.distinct()

    private fun datesIn(line: String, style: Style = Style()): List<Found> {
        val out = mutableListOf<Found>()
        fun add(match: MatchResult, date: LocalDate?, unsure: Boolean = false) {
            if (date != null && out.none { it.at.first <= match.range.last && match.range.first <= it.at.last }) out += Found(match.range, date, unsure)
        }
        isoRegex.findAll(line).forEach { m ->
            val (y, mo, d) = m.destructured
            add(m, date(y.toInt(), mo.toInt(), d.toInt()))
        }
        numericRegex.findAll(line).forEach { m ->
            val (a, b, y) = m.destructured
            val read = inFigures(a, b, y, style.dayFirst)
            if (!style.twoDigits || (a.length == 2 && b.length == 2)) return@forEach add(m, read)
            // Of two equal digits the text reader often sees only one: "1/12/2026" for "11/12/2026". The dates on one
            // document are close to each other, which tells the two apart.
            val best = listOf(a, a + a).filter { it.length <= 2 }.flatMap { first -> listOf(b, b + b).filter { it.length <= 2 }.map { first to it } }
                .mapNotNull { (first, second) -> inFigures(first, second, y, style.dayFirst) }
                .minByOrNull { day -> style.others.minOf { abs(ChronoUnit.DAYS.between(it, day)) } }
            add(m, best, unsure = style.surely || best != read)
        }
        dayMonthRegex.findAll(line).forEach { m -> add(m, date(m.groupValues[3].toInt(), monthIndex(m.groupValues[2]), m.groupValues[1].toInt())) }
        monthDayRegex.findAll(line).forEach { m -> add(m, date(m.groupValues[3].toInt(), monthIndex(m.groupValues[1]), m.groupValues[2].toInt())) }
        return out.sortedBy { it.at.first }
    }

    private fun styleOf(lines: List<String>): Style {
        val all = lines.flatMap { numericRegex.findAll(it) }.map { it.destructured.toList() }
        val dayFirst = all.any { (a, b) -> a.toInt() > 12 && b.toInt() <= 12 } && all.none { (a, b) -> b.toInt() > 12 && a.toInt() <= 12 }
        val (full, short) = all.partition { (a, b) -> a.length == 2 && b.length == 2 }
        val others = full.mapNotNull { (a, b, y) -> inFigures(a, b, y, dayFirst) }
        return Style(
            dayFirst,
            twoDigits = others.size >= 2 && others.size > short.size,
            surely = full.any { (a, b) -> a.startsWith('0') || b.startsWith('0') },
            others,
        )
    }

    /** Month first, unless the first number can't be a month (13/02/2026) or the document writes the day first. */
    private fun inFigures(a: String, b: String, year: String, dayFirst: Boolean): LocalDate? {
        val y = year.toInt().let { if (year.length == 2) 2000 + it else it }
        val first = a.toInt()
        val second = b.toInt()
        return when {
            first > 12 -> date(y, second, first)
            dayFirst -> date(y, second, first) ?: date(y, first, second)
            else -> date(y, first, second) ?: date(y, second, first)
        }
    }

    private val figures = Regex("""(?<!\w)[\dOoIl|]{1,2}([-/.])[\dOoIl|]{1,2}\1[\dOoIl|]{4}(?!\w)""")

    /** With the letters put right that were seen for figures in a date: "O1/l1/2027". As long as before. */
    private fun legible(line: String): String = figures.replace(line) { m ->
        if (m.value.count(Char::isDigit) < 4) m.value
        else m.value.map { if (it == 'O' || it == 'o') '0' else if (it == 'I' || it == 'l' || it == '|') '1' else it }.joinToString("")
    }

    /**
     * 1 to 12, or 0 if it isn't a month. Whole names or their short forms only, so "12 Market 2026" is not a
     * day in March. In a long name one letter may be misread: "Novenber".
     */
    private fun monthIndex(token: String): Int {
        val word = token.lowercase(Locale.ROOT)
        val exact = months.indexOfFirst { it == word || it.take(3) == word || (word == "sept" && it == "september") }
        if (exact >= 0) return exact + 1
        return months.indexOfFirst { it.length >= 6 && it.length == word.length && it.indices.count { i -> it[i] != word[i] } == 1 } + 1
    }

    private fun date(year: Int, month: Int, day: Int): LocalDate? =
        if (year !in 1900..2100) null else runCatching { LocalDate.of(year, month, day) }.getOrNull()

    // ---------------------------------------------------------------- what a date is

    private val expiryWords = wholeWords(
        "exp", "expiry", "expire", "expired", "expiration", "expdate", "valid until", "valid thru",
        "valid through", "valid till", "valid to", "renew", "renewal",
    )
    private val cutOffWords = wholeWords("disconnection", "disconnect", "disco", "cut off", "cutoff", "cut-off")
    private val dueWords = wholeWords("due", "duedate", "pay by", "pay before", "deadline", "payable on")
    private val birthWords = wholeWords("birth", "birthdate", "birthday", "dob", "born")
    private val issuedWords = wholeWords(
        "issued", "date of issue", "issue date", "invoice date", "bill date", "billing date", "statement date",
        "receipt date", "order date", "purchase date", "transaction date",
    )
    private val validWords = wholeWords("valid", "validity")
    private val periodWords = wholeWords("period", "covered", "coverage", "covering")
    private val dateLabel = Regex("""(?<![a-z])date\s*:""")
    private val anyDate = Regex("""(?<![a-z])date(?![a-z])""")
    /** Alone or after "Period", but not in "Bill to". */
    private val from = Regex("""(?:^|(?<![a-z])(?:periods?|covered|coverage|dates?|valid)\W*)\W*from\W*$""")
    private val to = Regex("""(?:^|(?<![a-z])(?:periods?|covered|coverage|dates?)\W*)\W*to\W*$""")
    private val range = Regex("""\s*(?:-|–|—|~|to|until|till|thru|through)\s*""", RegexOption.IGNORE_CASE)
    /** "Issue date  Due date" */
    private val labelEnd = Regex("""\b(date:?)\s+""", RegexOption.IGNORE_CASE)
    private val columnGap = Regex("""\s{2,}""")

    /** Faded print right before a date: "ISSUED DAVE", "Due dat". */
    private val almostDate = Regex("""(?<![a-z])(?:da[a-z]{2}|[a-z]ate)(?=\W*$)""")
    /** The same with "due": "iue", "duf". Not Tuesday. */
    private val almostDue = Regex("""(?<![a-z0-9])(?:[a-su-z0-9]ue|du[a-z0-9])(?=(?:\W+date)?\W*$)""")

    /** Whether the date printed beside this text belongs to it: "Due date", "Valid until", "Delivery date". */
    internal fun labelsADate(text: String): Boolean = kindBefore(text) != null || anyDate.containsMatchIn(text.lowercase(Locale.ROOT))

    private fun kindFor(line: String): DateKind? = named(plain(line))

    private fun named(l: String): DateKind? = when {
        expiryWords.containsMatchIn(l) -> DateKind.EXPIRY
        cutOffWords.containsMatchIn(l) -> DateKind.CUT_OFF
        dueWords.containsMatchIn(l) -> DateKind.DUE
        birthWords.containsMatchIn(l) -> DateKind.BIRTH
        from.containsMatchIn(l) -> DateKind.FROM
        to.containsMatchIn(l) -> DateKind.TO
        issuedWords.containsMatchIn(l) || dateLabel.containsMatchIn(l) -> DateKind.ISSUED
        else -> null
    }

    /** The same for the words right [before] a date. They may be harder to read, because it is known what to expect there. */
    private fun kindBefore(before: String): DateKind? {
        val l = plain(before)
        if (l.none(Char::isLetter)) return null
        named(l)?.let { return it }
        val words = l.split(notALetter).filter { it.length >= 5 }.takeLast(3)
        return when {
            words.any { it.length >= 10 && lettersApart(it, "disconnection") <= 3 } -> DateKind.CUT_OFF
            words.any { lettersApart(it, "expiry") <= 1 || lettersApart(it, "expires") <= 1 } -> DateKind.EXPIRY
            almostDue.containsMatchIn(almostDate.replace(l, "date")) -> DateKind.DUE
            words.any { lettersApart(it, "issued") <= 1 } -> DateKind.ISSUED
            else -> named(almostDate.replace(l, "date"))
        }
    }

    private val notALetter = Regex("[^a-z]+")
}

/**
 * What the user says about a date on a scan: the one that was read as [was], a [wasKind], is really [date], a [kind].
 * Without a [date] it doesn't belong on the list; without a [was] the user added it.
 */
data class DateEdit(val was: LocalDate?, val wasKind: DateKind, val date: LocalDate?, val kind: DateKind) {
    internal fun isAbout(read: DetectedDate) = was == read.date && wasKind == read.kind
    internal fun became(shown: DetectedDate) = date == shown.date && kind == shown.kind
}

/** All corrections to the dates of one scan. They are kept apart from the text, which can be read again without losing them. */
object DateEdits {

    fun write(edits: List<DateEdit>): String? =
        edits.joinToString(";") { "${it.was ?: "-"},${it.wasKind.name},${it.date ?: "-"},${it.kind.name}" }.ifEmpty { null }

    /** Skips what it can't make sense of. */
    fun read(text: String?): List<DateEdit> = text.orEmpty().split(';').mapNotNull { part ->
        runCatching {
            val (was, wasKind, date, kind) = part.split(',')
            DateEdit(dayOf(was), DateKind.valueOf(wasKind), dayOf(date), DateKind.valueOf(kind))
        }.getOrNull()
    }

    private fun dayOf(text: String): LocalDate? = if (text == "-") null else LocalDate.parse(text)

    /** The dates that were [read], as the user corrected them. What they said stays, also if the text is now read in another way. */
    fun apply(read: List<DetectedDate>, edits: List<DateEdit>): List<DetectedDate> {
        if (edits.isEmpty()) return read
        val kept = read.mapNotNull { date ->
            val edit = edits.firstOrNull { it.isAbout(date) } ?: return@mapNotNull date
            edit.date?.let { DetectedDate(it, edit.kind, date.context) }
        }
        val more = edits.filter { edit -> read.none(edit::isAbout) }.mapNotNull { edit -> edit.date?.let { DetectedDate(it, edit.kind, "") } }
        return DateFinder.tidy(kept + more)
    }

    /**
     * The [edits] with one more: the date [shown] is really [date], a [kind], or belongs away if that is null.
     * Without one that is shown, the date is added. [read] are the dates as they were read.
     */
    fun with(edits: List<DateEdit>, read: List<DetectedDate>, shown: DetectedDate?, date: LocalDate?, kind: DateKind): List<DateEdit> {
        if (shown == null) return edits + DateEdit(null, DateKind.OTHER, date, kind)
        val asRead = read.any { it.date == shown.date && it.kind == shown.kind } && edits.none { it.isAbout(shown) }
        val changed = edits.map { if (it.became(shown)) it.copy(date = date, kind = kind) else it } +
            (if (asRead) listOf(DateEdit(shown.date, shown.kind, date, kind)) else emptyList())
        return changed.filter { it.was != null || it.date != null }
    }
}
