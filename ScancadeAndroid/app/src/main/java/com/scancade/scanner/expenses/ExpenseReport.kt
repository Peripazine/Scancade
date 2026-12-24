package com.scancade.scanner.expenses

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Currency
import java.util.Locale

/** One receipt or invoice, as Scancade read it or as it was corrected. */
data class Expense(
    val id: Long,
    val date: LocalDate,
    val shop: String,
    val isInvoice: Boolean,
    /** What was paid; null if no total was found. */
    val amount: BigDecimal?,
    /** Three letters, such as PHP. */
    val currency: String,
    /** The name of the scan it comes from. */
    val scan: String = "",
) {
    val kind: String get() = if (isInvoice) "Invoice" else "Receipt"
}

/** Everything the report says. Amounts in different currencies can't be added up, so each currency has a part of its own. */
class ExpenseReport(title: String, expenses: List<Expense>) {

    val title: String = title.tidy().take(MOST_LETTERS).ifEmpty { USUAL_TITLE }

    /** The currency with the most expenses first. */
    val parts: List<Part> = expenses.groupBy { it.currency }.map { (currency, own) -> Part(currency, own) }
        .sortedWith(compareByDescending<Part> { it.expenses.size }.thenBy { it.currency })

    class MonthSum(val month: YearMonth, val total: BigDecimal)

    class ShopSum(val shop: String, val total: BigDecimal)

    class Part(val currency: String, own: List<Expense>) {

        /** Oldest first. */
        val expenses: List<Expense> = own.map { it.copy(shop = it.shop.tidy(), scan = it.scan.tidy()) }
            .sortedWith(compareBy<Expense> { it.date }.thenBy { it.shop.lowercase(Locale.ROOT) }.thenBy { it.id })

        private val counted = expenses.filter { it.amount != null }
        val count: Int get() = counted.size
        val withoutTotal: Int = expenses.size - counted.size

        val total: BigDecimal = counted.sum()
        val average: BigDecimal = if (counted.isEmpty()) ZERO else total.divide(BigDecimal(counted.size), 2, RoundingMode.HALF_UP)
        val highest: Expense? = counted.maxByOrNull { it.amount!! }

        val first: LocalDate = expenses.first().date
        val last: LocalDate = expenses.last().date

        /**
         * Each month from the first to the last, also those without expenses; over more than a year only months with
         * expenses, the latest ones. What is before them is [earlier].
         */
        val months: List<MonthSum>

        /** What was spent before the [months]; null if that is nothing. */
        val earlier: BigDecimal?

        init {
            val sums = counted.groupBy { YearMonth.from(it.date) }.mapValues { it.value.sum() }.toSortedMap()
            val span = if (sums.isEmpty()) 0L else sums.firstKey().until(sums.lastKey(), ChronoUnit.MONTHS) + 1
            months = when {
                span <= MOST_MONTHS -> (0 until span).map { sums.firstKey().plusMonths(it) }
                sums.size <= MOST_MONTHS -> sums.keys.toList()
                else -> sums.keys.toList().takeLast(MOST_MONTHS - 1)
            }.map { MonthSum(it, sums[it] ?: ZERO) }
            earlier = (total - months.fold(ZERO) { sum, month -> sum + month.total }).takeIf { it.signum() != 0 }
        }

        val busiest: MonthSum? = months.maxByOrNull { it.total }

        /** The shops where the most was spent, most first. The rest is in [otherShops]. */
        val shops: List<ShopSum>

        val otherShops: BigDecimal?

        init {
            val all = counted.groupBy { it.shop.lowercase(Locale.ROOT) }.values
                .map { same -> ShopSum(same.groupingBy { it.shop }.eachCount().entries.sortedByDescending { (shop, _) -> shop.any(Char::isLowerCase) }.maxBy { it.value }.key, same.sum()) }
                .sortedWith(compareByDescending<ShopSum> { it.total }.thenBy { it.shop })
            shops = if (all.size <= MOST_SHOPS) all else all.take(MOST_SHOPS - 1)
            otherShops = all.drop(shops.size).takeIf { it.isNotEmpty() }?.fold(ZERO) { sum, shop -> sum + shop.total }
        }
    }

    companion object {
        const val USUAL_TITLE = "Expense report"
        const val MOST_LETTERS = 60
        const val MOST_MONTHS = 12
        const val MOST_SHOPS = 7

        private val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2)

        private fun List<Expense>.sum(): BigDecimal = fold(ZERO) { sum, expense -> sum + expense.amount!! }
    }
}

/** On one line, without spaces around it or characters that no file can hold. */
internal fun String.tidy(): String = filterNot { it.isISOControl() && !it.isWhitespace() || it.isSurrogate() || it == '\uFFFE' || it == '\uFFFF' }
    .replace(Regex("""[\s\u00A0]+"""), " ").trim()

internal val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
internal val longDay: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

object Amounts {

    /** The largest amount that is taken; Excel keeps no more than 15 digits. */
    private val MOST = BigDecimal("999999999999.99")

    /**
     * What somebody typed, or null if it is no amount: "1,245.50", "1245.5" and "₱ 1 245,50" are all the same.
     */
    fun read(text: String): BigDecimal? {
        val typed = text.filter { it.isDigit() || it == '.' || it == ',' }.map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }.joinToString("")
        if (typed.none(Char::isDigit) || '-' in text) return null
        val last = typed.lastIndexOfAny(charArrayOf('.', ','))
        val mark = typed.getOrNull(last)
        val after = typed.length - last - 1
        // "1,245" and "1.245.300" have marks between thousands. In "1,245.5" and "0.125" the last one starts the cents.
        val hasCents = last >= 0 && typed.count { it == mark } == 1 &&
            (after != 3 || last > 3 || last == 0 || typed[0] == '0' || typed.count { !it.isDigit() } > 1)
        val plain = if (hasCents) typed.take(last).filter(Char::isDigit) + "." + typed.drop(last + 1) else typed.filter(Char::isDigit)
        return plain.toBigDecimalOrNull()?.setScale(2, RoundingMode.HALF_UP)?.takeIf { it <= MOST }
    }

    /** "1,245.50", or "1,245" for currencies without cents. */
    fun write(amount: BigDecimal, currency: String): String {
        val cents = if (amount.stripTrailingZeros().scale() > 0) 2 else centsOf(currency)
        return String.format(Locale.US, "%,.${cents}f", amount)
    }

    /** Short enough to stand over a column: "1,246", "12.4K" or "3.1M". */
    fun brief(amount: BigDecimal): String {
        fun cut(by: Long, letter: String) = String.format(Locale.US, "%,.1f", amount.divide(BigDecimal(by))).removeSuffix(".0") + letter
        return when {
            amount < BigDecimal(99_999) -> String.format(Locale.US, "%,.0f", amount)
            amount < BigDecimal(999_950) -> cut(1_000, "K")
            amount < BigDecimal(999_950_000) -> cut(1_000_000, "M")
            else -> cut(1_000_000_000, "B")
        }
    }

    internal fun centsOf(currency: String): Int = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceIn(0, 2)
}

object Currencies {

    /** Those that can be chosen. */
    val all: List<String> = listOf(
        "PHP", "USD", "EUR", "GBP", "JPY", "SGD", "HKD", "MYR", "AUD", "CAD", "NZD", "KRW", "CNY", "TWD", "THB", "IDR", "VND", "INR", "AED", "SAR", "QAR", "KWD", "CHF",
    )

    /** The currency for receipts on which none is printed: that of most others, or else that of the country [here]. */
    fun usual(read: List<String?>, here: Locale = Locale.getDefault()): String =
        read.filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: runCatching { Currency.getInstance(here).currencyCode }.getOrNull()
            ?: "USD"
}
