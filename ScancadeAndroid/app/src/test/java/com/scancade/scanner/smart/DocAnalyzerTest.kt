package com.scancade.scanner.smart

import com.scancade.scanner.data.DocCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DocAnalyzerTest {

    private val receipt = """
        GOLDEN BAKERY
        123 Rizal Ave., Manila
        VAT REG TIN 000-111-222-000
        OFFICIAL RECEIPT
        Date: 12/18/2026 14:05
        Pandesal x10        50.00
        Ensaymada x2       120.00
        SUBTOTAL           170.00
        VAT 12%             20.40
        TOTAL              ₱190.40
        CASH               500.00
        CHANGE             309.60
        Thank you!
    """.trimIndent()

    @Test
    fun understandsAReceipt() {
        val insights = DocAnalyzer.analyze(receipt, today = LocalDate.of(2026, 12, 19))
        assertEquals(DocCategory.RECEIPT, insights.category)
        assertEquals(190.40, insights.total!!.amount, 0.001)
        assertEquals("PHP", insights.total!!.currency)
        assertEquals("Golden Bakery", insights.merchant)
        assertEquals(LocalDate.of(2026, 12, 18), insights.mainDate)
        assertEquals("Receipt · Golden Bakery · 18 Dec 2026", insights.suggestedTitle)
    }

    @Test
    fun findsExpiryOnAnId() {
        val text = """
            REPUBLIC OF THE PHILIPPINES
            DRIVER'S LICENSE
            Date of Birth 1990/05/14
            Expiration Date
            2029-03-12
        """.trimIndent()
        val insights = DocAnalyzer.analyze(text)
        assertEquals(DocCategory.ID_CARD, insights.category)
        val expiry = insights.dates.firstOrNull { it.kind == DateKind.EXPIRY }
        assertNotNull(expiry)
        assertEquals(LocalDate.of(2029, 3, 12), expiry!!.date)
        assertTrue(insights.dates.any { it.kind == DateKind.BIRTH && it.date == LocalDate.of(1990, 5, 14) })
    }

    @Test
    fun findsDueDateOnABill() {
        val text = """
            STATEMENT OF ACCOUNT
            Billing period Nov 1 - Nov 30, 2026
            Amount due: PHP 2,345.67
            Due date: January 5, 2027
        """.trimIndent()
        val insights = DocAnalyzer.analyze(text)
        assertEquals(DocCategory.INVOICE, insights.category)
        assertEquals(2345.67, insights.total!!.amount, 0.001)
        val due = insights.dates.first { it.kind == DateKind.DUE }
        assertEquals(LocalDate.of(2027, 1, 5), due.date)
    }

    @Test
    fun parsesCommonDateFormats() {
        val expected = LocalDate.of(2026, 12, 19)
        listOf("2026-12-19", "12/19/2026", "19/12/2026", "19 Dec 2026", "Dec 19, 2026", "December 19 2026", "19-December-2026")
            .forEach { assertEquals(it, listOf(expected), DocAnalyzer.parseDates(it)) }
    }

    @Test
    fun matchesWholeWordsOnly() {
        // "Express" is not an expiry, "Hotel" is not a phone line, "Wavecrest" is not an avenue.
        val day = LocalDate.of(2026, 12, 19)
        assertEquals(DateKind.OTHER, DocAnalyzer.findDates(listOf("Express lane 12/19/2026")).single().kind)
        assertEquals(DetectedDate(day, DateKind.EXPIRY, "Exp. 12/19/2026"), DocAnalyzer.findDates(listOf("Exp. 12/19/2026")).single())
        assertEquals("Grand Hotel", DocAnalyzer.findMerchant(listOf("GRAND HOTEL", "Tel 123")))
        assertEquals("Wavecrest Market", DocAnalyzer.findMerchant(listOf("WAVECREST MARKET")))
        assertEquals("St. Sample's Pharmacy", DocAnalyzer.findMerchant(listOf("Example St., Manila", "St. Sample's Pharmacy")))
        // "private" and "exchange" must not count as "vat" and "change".
        assertEquals(DocCategory.UNKNOWN, DocAnalyzer.classify("A private exchange of notes"))
    }

    @Test
    fun labelAppliesOnlyToTheDateBelowIt() {
        val dates = DocAnalyzer.findDates(listOf("Valid until 2029-03-12", "2020-01-02"))
        assertEquals(listOf(DateKind.EXPIRY, DateKind.OTHER), dates.map { it.kind })
    }

    @Test
    fun namesADocumentAfterItsTitle() {
        fun title(vararg lines: String) = DocAnalyzer.analyze(lines.joinToString("\n")).suggestedTitle
        assertEquals("The Field Handbook", title("2026 Edition", "The Field Handbook", "MATH"))
        assertEquals("Garden Plan", title("Page 1 of 3", "GARDEN PLAN"))
        assertEquals("Garden Plan · 19 Dec 2026", title("December 19, 2026", "Garden Plan"))
        assertEquals("Special Edition Cookbook", title("Special Edition Cookbook"))
    }

    @Test
    fun plainTextIsOther() {
        assertEquals(DocCategory.UNKNOWN, DocAnalyzer.classify("Shopping list: eggs, milk, bread"))
    }

    private fun total(vararg lines: String) = DocAnalyzer.analyze(lines.joinToString("\n"), knownType = DocCategory.RECEIPT).total?.amount

    @Test
    fun picksTheAmountToPay() {
        assertEquals("after a discount", 800.0, total("Total 1,000.00", "Total discount 200.00", "AMOUNT DUE 800.00", "Cash 1,000.00", "Change 200.00")!!, 0.001)
        assertEquals("amount on the next line", 190.4, total("TOTAL", "190.40", "CASH", "500.00")!!, 0.001)
        assertEquals("not the cash handed over", 190.4, total("Bread 190.40", "Cash 500.00", "Change 309.60")!!, 0.001)
        assertEquals("not what was saved", 450.0, total("Sub-total 500.00", "Total savings 999.00", "Grand total 450.00")!!, 0.001)
        assertNull("part of a longer number", total("Total 1.234.567.890"))
    }

    @Test
    fun readsOnlyRealMonthNames() {
        assertTrue(DocAnalyzer.parseDates("12 Market 2026").isEmpty())
        assertTrue(DocAnalyzer.parseDates("10 Junction 2026").isEmpty())
        assertEquals(listOf(LocalDate.of(2026, 12, 19)), DocAnalyzer.parseDates("Dec.19,2026"))
        assertEquals(listOf(LocalDate.of(2026, 9, 5)), DocAnalyzer.parseDates("5 Sept. 2026"))
    }

    @Test
    fun keepsTheTypeTheUserChose() {
        val insights = DocAnalyzer.analyze(receipt, knownType = DocCategory.CONTRACT)
        assertEquals(DocCategory.CONTRACT, insights.category)
    }

    @Test
    fun copesWithMisreadLettersOnReceipts() {
        val insights = DocAnalyzer.analyze("Golden Spoon Diner\n#1234\n2 x Soup\n..440.00\nTota1: 538.00\nCash: 600,00\nChange 62.00\nNovenber 27. 2026 1:36 PM", LocalDate.of(2026, 12, 19))
        assertEquals(538.0, insights.total!!.amount, 0.001)
        assertEquals(LocalDate.of(2026, 11, 27), insights.mainDate)
        assertEquals("Golden Spoon Diner", insights.merchant)
        for (line in listOf("T0TAL: 272.00", "Tota1 272.00", "TOTAL: 272,00")) {
            assertEquals(line, 272.0, DocAnalyzer.findTotal(listOf(line, "CASH 500.00", "PRICE 999.00"), "")!!.amount, 0.001)
        }
        assertEquals("a comma before three digits still means thousands", 1538.0, DocAnalyzer.findTotal(listOf("TOTAL 1,538"), "")!!.amount, 0.001)
    }

    @Test
    fun blanksToFillInAreNotTheShop() {
        val lines = listOf("Name:", "Adress", "TINS", "BUYER'S INFORMATION", "HARBOR BREAD AND PASTRIES CO.", "SALES INVOICE")
        assertEquals("Harbor Bread and Pastries Co.", DocAnalyzer.findMerchant(lines))
    }

    @Test
    fun onlyRealMonthsMakeADate() {
        assertEquals(listOf(LocalDate.of(2026, 9, 5)), DocAnalyzer.parseDates("Septenber 5, 2026"))
        assertEquals(listOf(LocalDate.of(2026, 9, 5)), DocAnalyzer.parseDates("5 Sept. 2026"))
        for (text in listOf("12 Market 2026", "Marsh 12, 2026", "Remember 12, 2026", "Table 4 2026")) {
            assertEquals(text, emptyList<LocalDate>(), DocAnalyzer.parseDates(text))
        }
    }

    @Test
    fun takesTheShopFromATitleTheUserCorrected() {
        val read = "Comer Shcp"
        assertEquals("Corner Shop", DocAnalyzer.shopInTitle("Receipt · Corner Shop · 3 Dec 2026", read))
        assertEquals("Corner Shop", DocAnalyzer.shopInTitle("Corner Shop · 3 Dec 2026", null))
        assertEquals("a small correction", "Corner Shop", DocAnalyzer.shopInTitle("Corner Shop", read))
        assertEquals("a title of their own", null, DocAnalyzer.shopInTitle("Lunch with the team", read))
        assertEquals(null, DocAnalyzer.shopInTitle("Receipt · 3 Dec 2026", read))
        assertEquals("can't tell which", null, DocAnalyzer.shopInTitle("Lunch · Corner Shop · 3 Dec 2026", read))
    }
}
