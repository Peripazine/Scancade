package com.scancade.scanner.smart

import com.scancade.scanner.data.DocCategory
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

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

    /** Something that is written on papers of one type, and how much it says. */
    private class Cue(val pattern: Regex, val weight: Float)

    private fun cues(weight: Float, vararg words: String) = words.map { Cue(wholeWords(it), weight) }

    /** Words that only say something beside an amount: "Change 17.75", but not "Change the pan if needed". */
    private fun beside(weight: Float, vararg words: String) = words.map { Cue(Regex("(?<![a-z])$it(?![a-z])[^\\n]{0,40}?\\d[.,]\\s?\\d{2}(?!\\d)"), weight) }

    private val cues: Map<DocCategory, List<Cue>> = mapOf(
        DocCategory.RECEIPT to cues(1f, "receipt", "official receipt", "sales invoice", "cash invoice", "subtotal", "sub total", "vat", "cashier", "tender", "tendered") +
            beside(1f, "total", "cash", "change") + cues(0.5f, "total", "qty", "item", "thank you"),
        DocCategory.INVOICE to cues(
            1f, "invoice", "bill to", "amount due", "due date", "payment terms", "invoice no", "invoice number", "invoice date",
            "balance due", "statement of account", "billing period", "billing statement", "account number", "previous balance",
            "billing month", "kwh", "meter no", "meter number", "disconnection", "current bill",
        ),
        DocCategory.ID_CARD to cues(
            1f, "date of birth", "birthdate", "birth date", "nationality", "passport", "driver",
            "license", "licence", "identification", "id no", "expiry", "valid until", "sex",
            "blood type", "republic of", "card no", "holder",
        ),
        DocCategory.CONTRACT to cues(
            1f, "agreement", "hereby", "parties", "terms and conditions", "witness", "whereas", "contract",
            "clause", "lessor", "lessee", "in witness whereof", "effective date", "now therefore",
        ) + cues(0.5f, "signature"),
        DocCategory.LETTER to cues(1f, "sincerely", "regards", "yours truly", "yours faithfully", "respectfully", "i am writing", "we are writing") +
            cues(1f, "to whom it may concern") + Cue(Regex("""(?m)^[^\w\n]{0,10}dear [^\n]{2,45}$"""), 2f),
    )

    /** The longer words of the cues, to know them with a letter misread. */
    private val cueWords = listOf(
        "receipt", "official", "invoice", "subtotal", "cashier", "tendered", "statement", "account", "billing", "balance", "disconnection",
        "nationality", "passport", "license", "identification", "agreement", "parties", "conditions", "whereas", "signature", "effective",
        "sincerely", "regards", "respectfully", "faithfully", "contract",
    )
    /** Real words that are only a letter away from one of those. */
    private val notCueWords = setOf("nationally", "licensed", "licenses", "accounts", "contracts", "contacts", "contact", "statements", "balanced", "balances", "affective", "condition", "signatures", "receipts", "invoices", "invoiced", "officials", "officially", "cashiers", "agreements", "passports", "accounted", "respectful", "partied")
    private val word = Regex("[a-z]{7,}")

    /** "Offlcial Recelpt" is an official receipt. */
    private fun familiar(lower: String): String = word.replace(lower) { m ->
        val read = m.value
        if (read in cueWords || read in notCueWords) read
        else cueWords.firstOrNull { it[0] == read[0] && kotlin.math.abs(it.length - read.length) <= 1 && lettersApart(it, read) <= if (it.length >= 10) 2 else 1 } ?: read
    }

    /** [knownType] is the type the user (or an earlier scan) already gave the document, if any. */
    fun analyze(text: String, today: LocalDate = LocalDate.now(), knownType: DocCategory? = null): DocInsights =
        analyze(listOf(PageText(text)), today, knownType)

    /**
     * The same for the text of all [pages]. With a [fixer], words that were hard to read are put right in the title.
     * The [edits] are what the user said about its dates.
     */
    fun analyze(pages: List<PageText>, today: LocalDate = LocalDate.now(), knownType: DocCategory? = null, fixer: TitleFixer? = null, edits: List<DateEdit> = emptyList()): DocInsights {
        val text = pages.joinToString("\n\n") { it.text }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val titles = Titles(lines, pages, fixer)
        val category = knownType ?: classify(text)
        val dates = DateEdits.apply(findDates(lines), edits)
        val mainDate = mainDate(dates, today)
        val isExpense = category == DocCategory.RECEIPT || category == DocCategory.INVOICE
        val total = if (isExpense) findTotal(lines, text) else null
        val merchant = if (isExpense) merchantLine(lines, titles.sizes)?.let { niceCase(titles.name(it)) } else null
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

    fun classify(text: String): DocCategory {
        val lower = familiar(plain(text))
        val scores = cues.mapValues { (_, those) -> those.sumOf { if (it.pattern.containsMatchIn(lower)) it.weight.toDouble() else 0.0 } }.toMutableMap()
        // A card has room for few words. A form or résumé asks for the same things, but is longer or has blanks.
        if (text.length > MOST_ON_A_CARD || blanks.containsMatchIn(text)) scores.computeIfPresent(DocCategory.ID_CARD) { _, score -> score / 2 }
        val best = scores.maxByOrNull { it.value } ?: return DocCategory.UNKNOWN
        return if (best.value >= 2) best.key else DocCategory.UNKNOWN
    }

    private const val MOST_ON_A_CARD = 900
    private val blanks = Regex("_{4,}")

    // ---------------------------------------------------------------- dates

    fun findDates(lines: List<String>): List<DetectedDate> = DateFinder.find(lines)

    fun parseDates(line: String): List<LocalDate> = DateFinder.parseDates(line)

    /** Whether the date printed beside this text belongs to it: "Due date", "Valid until", "Delivery date". */
    internal fun labelsADate(text: String): Boolean = DateFinder.labelsADate(text)

    /** The date a document goes by: when it was issued, or else the best guess of what is on it. */
    private fun mainDate(dates: List<DetectedDate>, today: LocalDate): LocalDate? {
        val past = dates.filter { !it.date.isAfter(today.plusDays(1)) }
        return (past.firstOrNull { it.kind == DateKind.ISSUED }
            ?: dates.firstOrNull { it.kind == DateKind.ISSUED }
            ?: past.filter { it.kind == DateKind.OTHER }.let { others -> others.firstOrNull { !it.unsure } ?: others.firstOrNull() }
            ?: past.firstOrNull { it.kind == DateKind.TO })?.date
    }

    // ---------------------------------------------------------------- money

    private val amountRegex = Regex(
        """((?<![A-Za-z\d])(?:₱|PHP|Php|USD|US\$|\$|€|EUR|£|GBP|¥|JPY|₹|INR|RM|S\$|A\$|C\$))?\s?(?<![\d.,])(\d{1,3}(?:,\d{3})+(?:\.\d{2})?(?!\d)|\d+\.\d{2}(?!\d)|\d+,\d{2}(?![\d.,]))"""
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

    /** A sign or name of a currency right before or after a number, or its name on its own. */
    private val signBefore = Regex("""(?<![A-Za-z\d])(₱|€|£|¥|₹|US\$|\$)\s?\d{1,6}(?!\d)""")
    private val signAfter = Regex("""\d[.,]\d{2}\s?(₱|€|£|¥|₹)""")
    private val currencyName = Regex("""(?<![A-Za-z])(PHP|Php|EUR|GBP|INR|JPY|USD)(?![A-Za-z])""")

    /**
     * What most amounts are in. A sign that stands anywhere else doesn't count: the text reader also sees them in
     * words and numbers, such as "£" for an E.
     */
    private fun detectCurrency(text: String): String? =
        amounts(text).mapNotNull { it.currency }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: listOf(currencyName, signBefore, signAfter).firstNotNullOfOrNull { it.find(text) }?.let { normalizeCurrency(it.groupValues[1]) }
            ?: "PHP".takeIf { '₱' in text }

    // ---------------------------------------------------------------- naming

    private val notAName = wholeWords(
        "receipt", "invoice", "official", "tel", "telephone", "phone", "vat", "tin", "reg",
        "date", "time", "cashier", "branch", "address", "street", "ave", "avenue",
        "welcome to", "thank you", "customer copy", "merchant copy", "statement of account", "bill",
    )
    /** Web addresses, "No. 12", "#12", and "Example St." (but not a name like "St. Sample's"). */
    private val notANamePattern = Regex("""www\.|https?:|#|(?<![a-z])no\.|[a-z0-9] st\b""")

    /** Blanks to fill in, like "Name:" and "Address", and the heading above them. */
    private val formLabel = Regex("""(?:name|add?ress|tin\w?|buyer.{0,3}\s(?:information|name)|customer(?:\sname)?|sold to|bill to|ship to)\W*""")

    fun findMerchant(lines: List<String>): String? = merchantLine(lines, null)?.let { niceCase(lines[it]) }

    /** The first of the top lines that can be a name, unless a later one is in clearly larger letters. */
    private fun merchantLine(lines: List<String>, sizes: List<Float>?): Int? {
        val names = lines.take(6).indices.filter { i ->
            val line = lines[i]
            val l = plain(line)
            line.length in 3..40 &&
                !line.endsWith(':') && !formLabel.matches(l) &&
                line.count(Char::isLetter) >= 3 &&
                line.count(Char::isDigit) <= 2 &&
                !notAName.containsMatchIn(l) && !notANamePattern.containsMatchIn(l)
        }
        val first = names.firstOrNull() ?: return null
        if (sizes == null) return first
        return names.maxBy { sizes[it] }.takeIf { sizes[it] > sizes[first] * 1.3f } ?: first
    }

    /** The lines a title is taken from, with the words as they were read beside them. */
    private class Titles(val lines: List<String>, pages: List<PageText>, private val fixer: TitleFixer?) {
        private val read = pages.flatMap { it.lines() }
        /** How large the letters of each line are, if that is known of every page. */
        val sizes: List<Float>? = pages.map { it.lineSizes() }.takeIf { null !in it }?.flatMap { it!! }?.takeIf { it.size == lines.size }
        private val page by lazy { fixer?.page(read.flatten()) }
        /** The lines of the first page, which is where a title stands. */
        private val top: List<PageLine> = lines.take(pages.firstOrNull { it.text.isNotBlank() }?.lines()?.size ?: 0).mapIndexed { i, line ->
            PageLine(line, sizes?.get(i), if (read.size == lines.size) read[i].mapNotNull { it.sure }.takeIf { it.isNotEmpty() }?.average()?.toFloat() else null)
        }

        private fun fixed(line: Int, asName: Boolean): TitleFixer.Fixed? =
            page?.takeIf { read.size == lines.size }?.let { fixer?.fix(read[line], it, asName) }

        fun name(line: Int): String = fixed(line, asName = true)?.text ?: lines[line]

        /** The best title that can be read; if none is clear, the clearest of the few best. */
        fun heading(isLetter: Boolean): String? {
            var best: Pair<String, Float>? = null
            for (whole in Headings.find(top, isLetter)) {
                val parts = whole.map { fixed(it, asName = false) ?: TitleFixer.Fixed(lines[it], 1f) }
                val text = parts.joinToString(" ") { it.text }
                val readable = parts.map { it.readable }.average().toFloat()
                if (readable >= 0.5f && text.isNotBlank()) return text
                if (readable > (best?.second ?: 0.3f) && Headings.canBeTitle(text)) best = text to readable
            }
            return best?.first
        }

        /** What a letter or memo is about, as it says itself. */
        fun subject(): String? = Headings.subject(top)?.let { line ->
            val about = Headings.subjectOf(lines[line]) ?: return null
            val words = PageText.words(about).size
            val put = page?.takeIf { read.size == lines.size }?.let { fixer?.fix(read[line].takeLast(words), it) }
            (if (put != null && put.readable >= 0.5f) put.text else about).takeIf { it.length <= 60 }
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
            DocCategory.RECEIPT, DocCategory.INVOICE -> expenseTitle(category, merchant, mainDate)
            DocCategory.ID_CARD -> {
                val expiry = dates.firstOrNull { it.kind == DateKind.EXPIRY }?.date?.format(displayDate)
                listOfNotNull(category.label, kindOfId(titles.lines), expiry?.let { "expires $it" }).joinToString(" · ")
            }
            else -> {
                val isLetter = category == DocCategory.LETTER
                val subject = titles.subject()?.let(::tidy)
                val heading = if (isLetter && subject != null) subject else titles.heading(isLetter)?.let(::tidy)
                listOfNotNull(
                    // "Contract · Contract of Lease" says it twice.
                    category.label.takeIf { category != DocCategory.OTHER && category != DocCategory.UNKNOWN && heading?.startsWith(it, ignoreCase = true) != true },
                    heading,
                    subject.takeIf { !isLetter && heading != null && Headings.needsSubject(heading) },
                    dateText,
                ).joinToString(" · ").ifBlank { null }
            }
        }
    }

    private val idKinds = listOf(
        "driver" to "Driver's License", "passport" to "Passport", "student" to "Student ID", "voter" to "Voter's ID", "senior citizen" to "Senior Citizen ID",
        "postal" to "Postal ID", "national id" to "National ID", "identification system" to "National ID", "employee" to "Employee ID", "health insurance" to "Health Insurance",
        "professional" to "Professional ID", "taxpayer" to "Tax ID", "residence" to "Residence Card",
    ).map { (said, name) -> wholeWords(said) to name }

    /** Which kind of ID it is, if it says so near the top. */
    private fun kindOfId(lines: List<String>): String? {
        val top = familiar(plain(lines.take(8).joinToString("\n")))
        return idKinds.firstOrNull { it.first.containsMatchIn(top) }?.second
    }

    /** "Receipt · Corner Shop · 18 Dec 2026" */
    fun expenseTitle(category: DocCategory, shop: String?, date: LocalDate?): String =
        listOfNotNull(category.label, shop, date?.format(displayDate)).joinToString(" · ")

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

    /** A heading as it stands in a name: without the bullet, colon or full stop around it. */
    private fun tidy(heading: String): String? =
        niceCase(heading.trim { !it.isLetterOrDigit() && it !in "()\"'?!" }.trim('\'', '"')).takeIf { it.any(Char::isLetter) }

    /** "BANK OF EXAMPLE CORP" -> "Bank of Example Corp"; mixed-case text is left alone. */
    private fun niceCase(s: String): String {
        val letters = s.filter(Char::isLetter)
        if (letters.isEmpty() || letters.any { it.isLowerCase() }) return s.trim()
        return s.trim().split(" ").withIndex().joinToString(" ") { (i, word) ->
            val lower = word.lowercase(Locale.ROOT)
            val bare = lower.trim { !it.isLetter() }
            when {
                i > 0 && bare in smallWords -> lower
                bare in numerals || bare.length in 2..4 && bare.all(Char::isLetter) && bare !in shortForms && bare.none { it in "aeiouy" } -> word
                // "(OFFICE USE)" and "SEA-VIEW": each part begins with a capital.
                else -> buildString { lower.forEachIndexed { k, c -> append(if (k == 0 || lower[k - 1] in "-/(&\"") c.titlecase(Locale.ROOT) else c.toString()) } }
            }
        }
    }

    private val smallWords = setOf("a", "an", "and", "as", "at", "by", "de", "del", "for", "from", "in", "la", "mga", "na", "ng", "of", "on", "or", "sa", "the", "to", "with", "y")
    private val numerals = setOf("ii", "iii", "iv", "vi", "vii", "viii", "ix", "xi", "xii")
    /** Short for a word, and not letters that each stand for one. */
    private val shortForms = setOf("mr", "mrs", "ms", "dr", "jr", "sr", "st", "rd", "nd", "th", "ltd", "blvd", "dept", "mt", "ft", "vs", "pts", "qty", "nr")
}
