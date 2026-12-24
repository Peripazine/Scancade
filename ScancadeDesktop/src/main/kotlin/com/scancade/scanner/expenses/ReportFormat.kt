package com.scancade.scanner.expenses

import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate

/** The kinds of file a report can be saved as. */
enum class ReportFormat(val label: String, val ending: String, val mime: String, val about: String) {
    EXCEL("Excel", "xlsx", Workbook.MIME, "To go on working with: the list is on a sheet of its own, and the figures follow what you change there."),
    PDF("PDF", "pdf", "application/pdf", "To print, or to hand in as it is.");

    fun write(report: ExpenseReport, type: ReportType, out: OutputStream) = when (this) {
        EXCEL -> ReportWorkbook(type).of(report).write(out)
        PDF -> PixelPdf.write(ReportPages(type).of(report), report.title, out)
    }

    /** "Expense report 2026-12-24", still without its ending and with letters that file names can't have. */
    fun nameOf(report: ExpenseReport, day: LocalDate = LocalDate.now()): String = "${report.title} $day"
}

/** What stands in the boxes while an expense is corrected. */
data class ExpenseDraft(val shop: String, val date: LocalDate, val amount: String, val currency: String, val isInvoice: Boolean) {

    constructor(expense: Expense) : this(
        expense.shop, expense.date, expense.amount?.let { Amounts.write(it, expense.currency) }.orEmpty(), expense.currency, expense.isInvoice,
    )

    val read: BigDecimal? get() = Amounts.read(amount)

    /** Something was typed that is no amount. */
    val wrong: Boolean get() = amount.isNotBlank() && read == null

    fun of(expense: Expense): Expense = expense.copy(shop = shop.tidy(), date = date, amount = read, currency = currency, isInvoice = isInvoice)
}
