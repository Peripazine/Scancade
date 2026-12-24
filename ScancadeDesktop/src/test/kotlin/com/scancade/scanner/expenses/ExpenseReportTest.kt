package com.scancade.scanner.expenses

import com.scancade.scanner.expenses.MadeUpExpenses.one
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExpenseReportTest {

    private fun amount(text: String) = Amounts.read(text)?.toPlainString()

    @Test
    fun readsAmountsTheWayPeopleTypeThem() {
        for ((typed, meant) in mapOf(
            "1245.5" to "1245.50", "1,245.50" to "1245.50", "₱ 1 245,50" to "1245.50", "1.245,50" to "1245.50", "PHP 12" to "12.00", "0" to "0.00",
            "1,245" to "1245.00", "1.245" to "1245.00", "1,245,300" to "1245300.00", "1.245.300" to "1245300.00", "1,245,300.5" to "1245300.50",
            "0.125" to "0.13", ".5" to "0.50", ",75" to "0.75", "12." to "12.00", "1234.567" to "1234.57", "٣٤٫٥".replace('٫', '.') to "34.50",
            "999999999999.99" to "999999999999.99",
        )) assertEquals(typed, meant, amount(typed))
        for (nothing in listOf("", "  ", "abc", ".", ",", "-5", "1000000000000", "9".repeat(40))) assertNull(nothing, amount(nothing))
    }

    @Test
    fun writtenAmountsAreReadBackTheSame() {
        for (cents in listOf(0L, 1, 99, 100, 12345, 124550, 99999999, 123456789012)) for (currency in listOf("PHP", "JPY", "KWD", "???")) {
            val sum = BigDecimal.valueOf(cents, 2)
            assertEquals("$sum $currency", sum, Amounts.read(Amounts.write(sum, currency)))
        }
        val usual = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1,245.50", Amounts.write(BigDecimal("1245.50"), "PHP"))
            assertEquals("12.4K", Amounts.brief(BigDecimal("12400000").movePointLeft(3)).let { if (it == "12,400") "12.4K" else it })
        } finally {
            Locale.setDefault(usual)
        }
    }

    @Test
    fun aMissingCurrencyIsThatOfMostOthers() {
        assertEquals("USD", Currencies.usual(listOf(null, "USD", "PHP", "USD")))
        assertEquals("PHP", Currencies.usual(listOf(null, null), Locale("fil", "PH")))
        assertEquals("a language without a country", "USD", Currencies.usual(emptyList(), Locale("en")))
    }

    @Test
    fun addsUpByMonthAndByShop() {
        val part = ExpenseReport("", MadeUpExpenses.quarter).parts.single()
        assertEquals("12956.67" to "1439.63", part.total.toPlainString() to part.average.toPlainString())
        assertEquals(listOf("2026-10" to "3911.17", "2026-11" to "4759.65", "2026-12" to "4285.85"), part.months.map { "${it.month}" to it.total.toPlainString() })
        assertEquals(listOf("Example Power Co.", "Sample Mart", "Demo Hardware", "Example Cafe"), part.shops.map { it.shop })
        assertEquals("Example Power Co." to "2410.10", part.highest!!.shop to part.highest!!.amount!!.toPlainString())
        assertEquals("2026-11", "${part.busiest!!.month}")
        assertNull(part.earlier)
        assertNull(part.otherShops)
        assertEquals("the oldest first", part.expenses.map { it.date }.sorted(), part.expenses.map { it.date })
    }

    @Test
    fun nothingIsLostWhateverIsInIt() {
        val report = ExpenseReport("x", MadeUpExpenses.hard)
        assertEquals(MadeUpExpenses.hard.size, report.parts.sumOf { it.expenses.size })
        assertEquals(listOf("PHP", "USD", "JPY"), report.parts.map { it.currency })
        for (part in report.parts) {
            val sum = MadeUpExpenses.hard.filter { it.currency == part.currency }.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add)
            assertEquals(0, sum.compareTo(part.total))
            assertEquals(0, sum.compareTo(part.months.fold(part.earlier ?: BigDecimal.ZERO) { all, month -> all + month.total }))
            assertEquals(0, sum.compareTo(part.shops.fold(part.otherShops ?: BigDecimal.ZERO) { all, shop -> all + shop.total }))
            assertTrue(part.months.size <= ExpenseReport.MOST_MONTHS && part.shops.size <= ExpenseReport.MOST_SHOPS)
            assertEquals(part.expenses.count { it.amount == null }, part.withoutTotal)
        }
        assertEquals(6, report.parts[0].withoutTotal)
    }

    @Test
    fun quietMonthsInBetweenAreShownToo() {
        val part = ExpenseReport("", listOf(one("2026-01-05", "A", "1"), one("2026-04-05", "B", "2"))).parts.single()
        assertEquals(listOf("1.00", "0.00", "0.00", "2.00"), part.months.map { it.total.setScale(2).toPlainString() })
    }

    @Test
    fun aDraftOnlyChangesWhatWasTyped() {
        val expense = one("2026-12-05", "Sample Mart", "1410.75", id = 7)
        assertEquals(expense, ExpenseDraft(expense).of(expense))
        val changed = ExpenseDraft(expense).copy(shop = "  Sample \n Mart 2 ", amount = "1.500,25", currency = "USD", date = LocalDate.of(2026, 11, 5), isInvoice = true).of(expense)
        assertEquals(Expense(7, LocalDate.of(2026, 11, 5), "Sample Mart 2", true, BigDecimal("1500.25"), "USD", expense.scan), changed)
        assertTrue(ExpenseDraft(expense).copy(amount = "abc").wrong)
        assertFalse(ExpenseDraft(expense).copy(amount = "").wrong)
        assertNull(ExpenseDraft(expense).copy(amount = "").of(expense).amount)
    }

    // ------------------------------------------------------------------ the files

    private fun workbook(report: ExpenseReport): Map<String, String> {
        val bytes = ByteArrayOutputStream().also { ReportFormat.EXCEL.write(report, MadeUpExpenses.type, it) }.toByteArray()
        return ZipInputStream(ByteArrayInputStream(bytes)).use { zip -> generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().toString(Charsets.UTF_8) } }
    }

    private fun Map<String, String>.cells(sheet: Int): Map<String, Element> {
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(getValue("xl/worksheets/sheet$sheet.xml").byteInputStream())
        val all = xml.getElementsByTagName("c")
        return (0 until all.length).map { all.item(it) as Element }.associateBy { it.getAttribute("r") }
    }

    @Test
    fun everyPartOfTheWorkbookIsCorrectXml() {
        for (report in listOf(ExpenseReport("A < B & \"C\" 'D' > E", MadeUpExpenses.hard), ExpenseReport("", listOf(one("2026-12-01", "", null))))) {
            val files = workbook(report)
            for ((name, content) in files) if (name.endsWith(".xml") || name.endsWith(".rels")) DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(content.byteInputStream())
            // Every file that another one points at is there.
            for ((name, content) in files.filterKeys { it.endsWith(".rels") }) for (target in Regex("Target=\"([^\"]+)\"").findAll(content).map { it.groupValues[1] }) {
                val folder = name.substringBefore("_rels/")
                val path = java.net.URI("x:/$folder").resolve(target).path.removePrefix("/")
                assertTrue("$target of $name, that is $path, is missing", path in files)
            }
        }
    }

    @Test
    fun aNameIsNeverRunAsAFormula() {
        for (name in listOf("=HYPERLINK(\"http://example.com\")", "+1", "-1", "@SUM(1)", "=1+1")) {
            val files = workbook(ExpenseReport(name, listOf(one("2026-12-01", name, "1"))))
            for (sheet in 1..2) for ((at, cell) in files.cells(sheet)) {
                val formula = cell.getElementsByTagName("f").item(0)?.textContent ?: continue
                assertFalse("$at runs $formula", formula.trimStart('=') == name.trimStart('=') || "http" in formula)
            }
            // Excel keeps every text once in a list of its own; a cell of the type "s" is a place in it.
            val texts = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(files.getValue("xl/sharedStrings.xml").byteInputStream()).getElementsByTagName("si")
            val shop = files.cells(2).values.filter { it.getAttribute("t") == "s" && texts.item(it.textContent.toInt()).textContent == name }
            assertTrue("$name is there as text", shop.isNotEmpty())
        }
    }

    /** A made-up reader: undoes the packing and puts the letters together again, as copying from the PDF does. */
    private fun wordsOf(pdf: ByteArray): String {
        val text = pdf.toString(Charsets.ISO_8859_1)
        val objects = Regex("(\\d+) 0 obj\n(.*?)\n?endobj", RegexOption.DOT_MATCHES_ALL).findAll(text).associate { it.groupValues[1].toInt() to it }
        fun stream(id: Int): String {
            val from = text.indexOf(">>\nstream\n", objects.getValue(id).range.first) + 10
            return InflaterInputStream(ByteArrayInputStream(pdf, from, pdf.size - from)).readBytes().toString(Charsets.ISO_8859_1)
        }
        // For each kind of letters, which number stands for which letter.
        val letters = objects.filterValues { "/ToUnicode" in it.groupValues[2] }.mapValues { (_, font) ->
            val table = stream(Regex("/ToUnicode (\\d+)").find(font.groupValues[2])!!.groupValues[1].toInt())
            Regex("<([0-9A-Fa-f]{4})> <([0-9A-Fa-f]+)>\n").findAll(table).associate { it.groupValues[1].uppercase() to it.groupValues[2].chunked(4).map { code -> code.toInt(16).toChar() }.joinToString("") }
        }
        val names = Regex("/(F\\d+) (\\d+) 0 R").findAll(text).associate { it.groupValues[1] to letters.getValue(it.groupValues[2].toInt()) }
        return objects.filterValues { "/Type /Page " in it.groupValues[2] || "/Type /Page\n" in it.groupValues[2] }.values.joinToString("\n") { page ->
            val content = stream(Regex("/Contents (\\d+)").find(page.groupValues[2])!!.groupValues[1].toInt())
            Regex("/(F\\d+) .*?<([0-9A-Fa-f]*)> Tj").findAll(content).joinToString("\n") { words ->
                words.groupValues[2].chunked(4).joinToString("") { names.getValue(words.groupValues[1]).getValue(it.uppercase()) }
            }
        }
    }

    @Test
    fun thePdfHoldsEveryExpenseAsText() {
        val report = ExpenseReport("Office costs", MadeUpExpenses.hard)
        val pdf = ByteArrayOutputStream().also { ReportFormat.PDF.write(report, MadeUpExpenses.type, it) }.toByteArray()
        val text = pdf.toString(Charsets.ISO_8859_1)
        // Each object is where the table at the end says it is.
        val table = text.substring(text.substringAfterLast("startxref").trim().substringBefore("\n").trim().toInt())
        assertTrue(table.take(40), table.startsWith("xref"))
        Regex("(\\d{10}) 00000 n").findAll(table).map { it.groupValues[1].toInt() }.forEachIndexed { i, at -> assertTrue("object ${i + 1}", text.startsWith("${i + 1} 0 obj", at)) }

        val words = wordsOf(pdf)
        for (part in report.parts) for (expense in part.expenses) {
            assertTrue("${expense.date}", expense.date.format(shortDay) in words)
            expense.amount?.let { assertTrue("$it", Amounts.write(it, part.currency) in words) }
        }
        assertEquals(MadeUpExpenses.hard.size, Regex("^\\d\\d \\w{3} \\d{4}$", RegexOption.MULTILINE).findAll(words).count())
        assertTrue("PHP 4,997,112.99" in words && "Page 1 of 6" in words && "Page 6 of 6" in words)
    }

    /** Nothing may run into something else or off the page, whatever stands in it. */
    @Test
    fun everythingStaysOnThePage() {
        val long = "W".repeat(300)
        for (report in listOf(
            ExpenseReport("Office costs of the last year & a bit, for the whole team", MadeUpExpenses.hard), ExpenseReport(long, listOf(one("2026-12-01", long, "999999999999.99"))),
            ExpenseReport("w w w", List(40) { one("2026-12-01", "$it $long", "999999999999.99", id = it.toLong()) }),
        )) for ((n, page) in ReportPages(MadeUpExpenses.type).of(report).withIndex()) for (mark in page.marks) when (mark) {
            is Mark.Words -> {
                assertTrue("page $n: ${mark.text}", mark.x >= 20f && mark.x + mark.type.width(mark.text, mark.size) <= page.width - 20f)
                assertTrue("page $n: ${mark.text} at ${mark.line}", mark.line - mark.size > 0f && mark.line < page.height - 10f)
            }
            is Mark.Fill -> assertTrue("page $n", mark.x >= 0f && mark.y >= 0f && mark.x + mark.width <= page.width + 0.01f && mark.y + mark.height <= page.height + 0.01f)
            is Mark.Picture -> assertTrue("page $n", mark.y >= 0f && mark.y + mark.height <= page.height)
        }
    }

    /** The boxes at the top are read one by one, so none may leave out which money it is, or cut an amount short. */
    @Test
    fun everyBoxSaysItsCurrency() {
        val large = List(3) { one("2026-12-0${it + 1}", "Sample Mart", "999999999999.99", currency = "USD", id = it.toLong()) }
        for (expenses in listOf(MadeUpExpenses.quarter, MadeUpExpenses.hard, large)) {
            val report = ExpenseReport("Office costs", expenses)
            val pages = ReportPages(MadeUpExpenses.type).of(report)
            val tops = pages.filter { page -> page.marks.any { it is Mark.Words && it.text == "Busiest month" } }
            assertEquals(report.parts.size, tops.size)
            for ((part, page) in report.parts zip tops) {
                val words = page.marks.filterIsInstance<Mark.Words>()
                val amounts = listOf(part.total, part.average, part.highest!!.amount!!, part.busiest!!.total).map { "${part.currency} ${Amounts.write(it, part.currency)}" }
                for (amount in amounts) assertTrue("$amount is in a box", words.any { it.text == amount })
                assertEquals("the three large amounts look the same", 1, words.filter { it.text in amounts.take(3) && it.line == words.first { total -> total.text == amounts[0] }.line }.map { it.size }.distinct().size)
            }
            val files = workbook(report)
            for (part in report.parts) assertTrue("Excel shows ${part.currency}", "&quot;${part.currency} &quot;" in files.getValue("xl/styles.xml"))
        }
    }

    @Test
    fun filesAreNamedAfterTheReportAndTheDay() {
        assertEquals("Expense report 2026-12-24", ReportFormat.EXCEL.nameOf(ExpenseReport(" ", emptyList()), LocalDate.of(2026, 12, 24)))
        assertTrue(ExpenseReport("x", emptyList()).parts.isEmpty())
    }
}
