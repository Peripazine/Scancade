package com.scancade.scanner.smart

import com.scancade.scanner.data.DocCategory
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

enum class DateKind(val label: String) {
    EXPIRY("Expires"),
    DUE("Due"),
    ISSUED("Issued"),
    BIRTH("Birth date"),
    OTHER("Date"),
}

data class DetectedDate(val date: LocalDate, val kind: DateKind, val context: String)

data class Money(val amount: Double, val currency: String?) {
    fun format(): String = (currency?.let { "$it " } ?: "") + String.format(Locale.US, "%,.2f", amount)
}

data class DocInsights(
    val category: DocCategory,
    val suggestedTitle: String?,
    val dates: List<DetectedDate>,
    val mainDate: LocalDate?,
    val total: Money?,
    val merchant: String?,
    val sensitive: List<SensitiveMatch>,
)

/**
 * Understands a scanned document from its OCR text: what kind it is, a good name,
 * the dates on it (expiry, due, issue), and for receipts the merchant and total.
 * Pure Kotlin, no Android types, so it can be unit-tested and reused by a desktop app.
 */
object DocAnalyzer {

    val displayDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /**
     * Matches any of the phrases as whole words (a plural "s" is fine), in lower-case text.
     * Plain substring checks are wrong too often: "exp" is in "express", "vat" is in "private".
     */
    private fun wholeWords(vararg phrases: String): Regex =
        Regex("(?<![a-z])(?:" + phrases.joinToString("|") { Regex.escape(it) } + ")s?(?![a-z])")

    private val keywords: Map<DocCategory, List<Regex>> = mapOf(
        DocCategory.RECEIPT to listOf(
            "receipt", "subtotal", "sub total", "total", "cash", "change", "vat", "qty",
            "cashier", "tender", "thank you", "official receipt", "sales invoice", "item",
        ),
        DocCategory.INVOICE to listOf(
            "invoice", "bill to", "amount due", "due date", "payment terms", "invoice no",
            "balance due", "statement of account", "billing period", "account number",
        ),
        DocCategory.ID_CARD to listOf(
            "date of birth", "birthdate", "birth date", "nationality", "passport", "driver",
            "license", "licence", "identification", "id no", "expiry", "valid until", "sex",
            "blood type", "republic of", "card no", "holder",
        ),
        DocCategory.CONTRACT to listOf(
            "agreement", "hereby", "parties", "terms and conditions", "witness", "whereas",
            "signature", "clause", "lessor", "lessee", "in witness whereof", "effective date",
        ),
        DocCategory.LETTER to listOf(
            "dear", "sincerely", "regards", "yours truly", "to whom it may concern", "respectfully",
        ),
    ).mapValues { (_, words) -> words.map { wholeWords(it) } }

    /** [knownType] is the type the user (or an earlier scan) already gave the document, if any. */
    fun analyze(text: String, today: LocalDate = LocalDate.now(), knownType: DocCategory? = null): DocInsights =
        analyze(listOf(PageText(text)), today, knownType)

    /** The same for the text of all [pages]. With a [fixer], words that were hard to read are put right in the title. */
    fun analyze(pages: List<PageText>, today: LocalDate = LocalDate.now(), knownType: DocCategory? = null, fixer: TitleFixer? = null): DocInsights {
        val text = pages.joinToString("\n\n") { it.text }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val titles = Titles(lines, pages.flatMap { it.lines() }, fixer)
        val category = knownType ?: classify(text)
        val dates = findDates(lines)
        val mainDate = dates.firstOrNull { it.kind == DateKind.ISSUED }?.date
            ?: dates.firstOrNull { it.kind == DateKind.OTHER && !it.date.isAfter(today.plusDays(1)) }?.date
        val isExpense = category == DocCategory.RECEIPT || category == DocCategory.INVOICE
        val total = if (isExpense) findTotal(lines, text) else null
        val merchant = if (isExpense) merchantLine(lines)?.let { niceCase(titles.name(it)) } else null
        return DocInsights(
            category = category,
            suggestedTitle = suggestTitle(category, titles, mainDate, merchant, dates),
            dates = dates,
            mainDate = mainDate,
            total = total,
            merchant = merchant,
            sensitive = SensitiveDataDetector.find(text),
        )
    }

    private val wordWithDigits = Regex("[a-z01]{3,}")

    /** Lower case, with the digits put right that text recognition sees in words: "T0TAL", "Tota1". */
    private fun plain(text: String): String = wordWithDigits.replace(text.lowercase(Locale.ROOT)) { m ->
        if (m.value.count(Char::isLetter) >= 3) m.value.replace('0', 'o').replace('1', 'l') else m.value
    }

    fun classify(text: String): DocCategory {
        val lower = plain(text)
        val scores = keywords.mapValues { (_, words) -> words.count { it.containsMatchIn(lower) } }
        val best = scores.maxByOrNull { it.value } ?: return DocCategory.UNKNOWN
        return if (best.value >= 2) best.key else DocCategory.UNKNOWN
    }

    // ---------------------------------------------------------------- dates

    private val months = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
    )
    private const val WORD = "([a-z]{3,9})(?![a-z])\\.?"
    private val isoRegex = Regex("""\b(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
    private val numericRegex = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})\b""")
    private val dayMonthRegex = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?[ -]$WORD[ ,.-]+(\d{4})\b""", RegexOption.IGNORE_CASE)
    private val monthDayRegex = Regex("""\b$WORD ?(\d{1,2})(?:st|nd|rd|th)?(?:[,.] ?| +)(\d{4})\b""", RegexOption.IGNORE_CASE)

    fun findDates(lines: List<String>): List<DetectedDate> {
        val result = mutableListOf<DetectedDate>()
        lines.forEachIndexed { index, line ->
            val found = parseDates(line)
            if (found.isEmpty()) return@forEachIndexed
            // IDs often print the label above the date. A line with its own date is not a label.
            val label = lines.getOrNull(index - 1)?.takeIf { parseDates(it).isEmpty() }.orEmpty()
            val kind = kindFor(line) ?: kindFor(label) ?: DateKind.OTHER
            for (date in found) {
                if (result.none { it.date == date && it.kind == kind }) {
                    result += DetectedDate(date, kind, line.take(80))
                }
            }
        }
        return result
    }

    fun parseDates(line: String): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        isoRegex.findAll(line).forEach { m ->
            val (y, mo, d) = m.destructured
            date(y.toInt(), mo.toInt(), d.toInt())?.let(out::add)
        }
        numericRegex.findAll(line).forEach { m ->
            val (a, b, yRaw) = m.destructured
            val y = yRaw.toInt().let { if (yRaw.length == 2) 2000 + it else it }
            val first = a.toInt()
            val second = b.toInt()
            // Month-first unless the first number cannot be a month (13/02/2026).
            val parsed = if (first > 12) date(y, second, first) else date(y, first, second) ?: date(y, second, first)
            parsed?.let(out::add)
        }
        dayMonthRegex.findAll(line).forEach { m ->
            val day = m.groupValues[1].toInt()
            val month = monthIndex(m.groupValues[2])
            val year = m.groupValues[3].toInt()
            date(year, month, day)?.let(out::add)
        }
        monthDayRegex.findAll(line).forEach { m ->
            val month = monthIndex(m.groupValues[1])
            val day = m.groupValues[2].toInt()
            val year = m.groupValues[3].toInt()
            date(year, month, day)?.let(out::add)
        }
        return out.distinct()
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

    private val expiryWords = wholeWords(
        "exp", "expiry", "expire", "expired", "expiration", "expdate", "valid until", "valid thru",
        "valid through", "valid till", "renew", "renewal",
    )
    private val dueWords = wholeWords("due", "duedate", "pay by", "pay before", "deadline", "payable on")
    private val birthWords = wholeWords("birth", "birthdate", "birthday", "dob", "born")
    private val issuedWords = wholeWords(
        "issued", "date of issue", "issue date", "invoice date", "bill date", "billing date", "statement date",
        "receipt date", "order date", "purchase date", "transaction date",
    )
    private val dateLabel = Regex("""(?<![a-z])date\s*:""")

    private val anyDate = Regex("""(?<![a-z])date(?![a-z])""")

    /** Whether the date printed beside this text belongs to it: "Due date", "Valid until", "Delivery date". */
    internal fun labelsADate(text: String): Boolean = kindFor(text) != null || anyDate.containsMatchIn(text.lowercase(Locale.ROOT))

    private fun kindFor(line: String): DateKind? {
        val l = plain(line)
        return when {
            expiryWords.containsMatchIn(l) -> DateKind.EXPIRY
            dueWords.containsMatchIn(l) -> DateKind.DUE
            birthWords.containsMatchIn(l) -> DateKind.BIRTH
            issuedWords.containsMatchIn(l) || dateLabel.containsMatchIn(l) -> DateKind.ISSUED
            else -> null
        }
    }

    // ---------------------------------------------------------------- money

    private val amountRegex = Regex(
        """(₱|PHP|Php|USD|US\$|\$|€|EUR|£|GBP|¥|JPY|₹|INR|RM|S\$|A\$|C\$)?\s?(?<![\d.,])(\d{1,3}(?:,\d{3})+(?:\.\d{2})?(?!\d)|\d+\.\d{2}(?!\d)|\d+,\d{2}(?![\d.,]))"""
    )

    private val decimalComma = Regex("""\d+,\d{2}""")

    /** What to pay, best first: after a discount "Amount due" is lower than "Total", and is the right one. */
    private val totalLabels: List<Regex> = listOf(
        Regex("amount due|balance due|total due|amount payable|amount to pay"),
        Regex("grand total|total amount|net total"),
        Regex("total"),
    )
    /** Lines with "total" in them that are not the total. */
    private val notTheTotal = Regex(
        """sub[ -]?total|total\s+(?:savings|saved|discounts?|less|points|change|cash|tender(?:ed)?|vat|tax|qty|quantity|items?|no)\b"""
    )
    /** What was handed over and given back: always on a receipt, never the price. */
    private val paidLine = Regex("""\b(?:cash|tender(?:ed)?|change|received|paid)\b""")

    fun findTotal(lines: List<String>, fullText: String): Money? {
        val lower = lines.map(::plain)
        fun onOrBelow(i: Int): List<Money> = amounts(lines[i]).ifEmpty {
            val next = i + 1
            if (next < lines.size && !paidLine.containsMatchIn(lower[next])) amounts(lines[next]) else emptyList()
        }
        val labelled = totalLabels.firstNotNullOfOrNull { label ->
            lines.indices
                .filter { label.containsMatchIn(lower[it]) && !notTheTotal.containsMatchIn(lower[it]) }
                .flatMap(::onOrBelow)
                .maxByOrNull { it.amount }
        }
        val best = labelled
            ?: lines.indices.filterNot { paidLine.containsMatchIn(lower[it]) }.flatMap { amounts(lines[it]) }.maxByOrNull { it.amount }
            ?: amounts(fullText).maxByOrNull { it.amount }
            ?: return null
        return best.copy(currency = best.currency ?: detectCurrency(fullText))
    }

    private fun amounts(line: String): List<Money> = amountRegex.findAll(line).mapNotNull { m ->
        val digits = m.groupValues[2]
        // "538,00" is a misread (or a European) 538.00, unlike the comma in "1,538".
        val value = (if (decimalComma.matches(digits)) digits.replace(',', '.') else digits.replace(",", "")).toDoubleOrNull() ?: return@mapNotNull null
        Money(value, normalizeCurrency(m.groupValues[1]))
    }.toList()

    private fun normalizeCurrency(symbol: String): String? = when (symbol) {
        "₱", "PHP", "Php" -> "PHP"
        "$", "USD", "US$" -> "USD"
        "€", "EUR" -> "EUR"
        "£", "GBP" -> "GBP"
        "¥", "JPY" -> "JPY"
        "₹", "INR" -> "INR"
        "RM" -> "MYR"
        "S$" -> "SGD"
        "A$" -> "AUD"
        "C$" -> "CAD"
        else -> null
    }

    private fun detectCurrency(text: String): String? = when {
        text.contains("₱") || text.contains("PHP") || text.contains("Php") -> "PHP"
        text.contains("€") || text.contains("EUR") -> "EUR"
        text.contains("£") || text.contains("GBP") -> "GBP"
        text.contains("₹") || text.contains("INR") -> "INR"
        text.contains("¥") || text.contains("JPY") -> "JPY"
        text.contains("$") || text.contains("USD") -> "USD"
        else -> null
    }

    // ---------------------------------------------------------------- naming

    private val notAName = wholeWords(
        "receipt", "invoice", "official", "tel", "telephone", "phone", "vat", "tin", "reg",
        "date", "time", "cashier", "branch", "address", "street", "ave", "avenue",
    )
    /** Web addresses, "No. 12", "#12", and "Example St." (but not a name like "St. Sample's"). */
    private val notANamePattern = Regex("""www\.|https?:|#|(?<![a-z])no\.|[a-z0-9] st\b""")

    /** Blanks to fill in, like "Name:" and "Address", and the heading above them. */
    private val formLabel = Regex("""(?:name|add?ress|tin\w?|buyer.{0,3}\s(?:information|name)|customer(?:\sname)?|sold to|bill to|ship to)\W*""")

    fun findMerchant(lines: List<String>): String? = merchantLine(lines)?.let { niceCase(lines[it]) }

    private fun merchantLine(lines: List<String>): Int? = lines.take(6).indexOfFirst { line ->
        val l = plain(line)
        line.length in 3..40 &&
            !line.endsWith(':') && !formLabel.matches(l) &&
            line.count(Char::isLetter) >= 3 &&
            line.count(Char::isDigit) <= 2 &&
            !notAName.containsMatchIn(l) && !notANamePattern.containsMatchIn(l)
    }.takeIf { it >= 0 }

    private val datePatterns = listOf(isoRegex, numericRegex, dayMonthRegex, monthDayRegex)
    /** Whole lines that sit above a title without being one: "2026 Edition", "Page 1 of 3", "Draft". */
    private val notAHeading = Regex(
        """(?:[\w.]+ ){0,2}edition|(?:vol|volume|issue|version|revision|rev|page|no)\.? ?[\d.]+(?: of \d+)?|date|draft|copy|confidential"""
    )

    private fun isHeading(line: String): Boolean {
        val rest = datePatterns.fold(line.lowercase(Locale.ROOT)) { text, date ->
            date.replace(text) { if (parseDates(it.value).isEmpty()) it.value else "" }
        }.trim(' ', ':', '-', ',', '.')
        return line.length <= 48 && rest.count(Char::isLetter) >= 4 && !notAHeading.matches(rest)
    }

    /** The lines a title is taken from, with the words as they were [read] beside them. */
    private class Titles(val lines: List<String>, private val read: List<List<ReadWord>>, private val fixer: TitleFixer?) {
        private val page by lazy { fixer?.page(read.flatten()) }

        private fun fixed(line: Int, asName: Boolean): TitleFixer.Fixed? =
            page?.takeIf { read.size == lines.size }?.let { fixer?.fix(read[line], it, asName) }

        fun name(line: Int): String = fixed(line, asName = true)?.text ?: lines[line]

        /** The first line that looks like a title and can be read; if none is clear, the clearest of the first few. */
        fun heading(): String? {
            var best: TitleFixer.Fixed? = null
            for (line in lines.indices.asSequence().filter { isHeading(lines[it]) }.take(4)) {
                val fixed = fixed(line, asName = false) ?: return lines[line]
                if (fixed.readable >= 0.5f) return fixed.text
                if (fixed.readable > (best?.readable ?: 0.3f) && isHeading(fixed.text)) best = fixed
            }
            return best?.text
        }
    }

    private fun suggestTitle(
        category: DocCategory,
        titles: Titles,
        mainDate: LocalDate?,
        merchant: String?,
        dates: List<DetectedDate>,
    ): String? {
        if (titles.lines.isEmpty()) return null
        val dateText = mainDate?.format(displayDate)
        return when (category) {
            DocCategory.RECEIPT, DocCategory.INVOICE ->
                listOfNotNull(category.label, merchant, dateText).joinToString(" · ")
            DocCategory.ID_CARD -> {
                val expiry = dates.firstOrNull { it.kind == DateKind.EXPIRY }?.date?.format(displayDate)
                if (expiry != null) "ID / Card · expires $expiry" else "ID / Card"
            }
            else -> {
                val heading = titles.heading()?.let(::niceCase)
                listOfNotNull(
                    category.label.takeIf { category != DocCategory.OTHER && category != DocCategory.UNKNOWN },
                    heading,
                    dateText,
                ).joinToString(" · ").ifBlank { null }
            }
        }
    }

    /**
     * The shop in a title the user wrote: the part that isn't the type or a date, as in "Receipt · Corner
     * Shop · 3 Dec 2026", or the whole title if it is a small correction of the name that was [read].
     */
    fun shopInTitle(title: String, read: String?): String? {
        val parts = title.split('·').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size > 1) {
            return parts.filter { part -> DocCategory.entries.none { it.label.equals(part, ignoreCase = true) } && parseDates(part).isEmpty() }.singleOrNull()
        }
        val whole = parts.singleOrNull() ?: return null
        val (a, b) = listOf(whole, read ?: return null).map { it.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit) }
        return whole.takeIf { lettersApart(a, b) <= max(a.length, b.length) * 0.35 }
    }

    /** How many letters have to be changed, added or left out to get from one text to the other. */
    private fun lettersApart(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (k in b.indices) next[k + 1] = minOf(next[k] + 1, row[k + 1] + 1, row[k] + if (a[i] == b[k]) 0 else 1)
            row = next
        }
        return row[b.length]
    }

    /** "GOLDEN BAKERY CORP" -> "Golden Bakery Corp"; mixed-case text is left alone. */
    private fun niceCase(s: String): String {
        val letters = s.filter(Char::isLetter)
        if (letters.isEmpty() || letters.any { it.isLowerCase() }) return s.trim()
        return s.trim().lowercase(Locale.ROOT).split(" ").joinToString(" ") { word ->
            word.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }
}
