package com.scancade.scanner.expenses

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Makes the files themselves. With SCANCADE_SHOTS set they are kept there, to be looked at. */
class ReportFilesTest {

    private val keep = System.getenv("SCANCADE_SHOTS")?.let { File(it, "x").apply { mkdirs() } }

    @Test
    fun samples() {
        val reports = mapOf(
            "quarter" to ExpenseReport("Expense report", MadeUpExpenses.quarter),
            "one" to ExpenseReport("Expense report", MadeUpExpenses.quarter.take(1)),
            "unread" to ExpenseReport("Übersicht für das Büro, letztes Quartal im Jahr 2026", listOf(MadeUpExpenses.one("2026-12-01", "Example Cafe", null))),
            "hard" to ExpenseReport("Office costs of the last year & a bit, for the whole team", MadeUpExpenses.hard),
        )
        for ((name, report) in reports) {
            val pages = ReportPages(MadeUpExpenses.type).of(report)
            assertTrue(pages.isNotEmpty())
            val folder = keep ?: continue
            File(folder, "$name.pdf").outputStream().use { PixelPdf.write(pages, report.title, it) }
            File(folder, "$name.xlsx").outputStream().use { ReportWorkbook(MadeUpExpenses.type).of(report).write(it) }
            pages.take(4).forEachIndexed { i, page -> File(folder, "$name-${i + 1}.png").writeBytes(page.draw(1190).png()) }
        }
    }
}
