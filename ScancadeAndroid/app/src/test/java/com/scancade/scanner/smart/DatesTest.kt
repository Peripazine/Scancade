package com.scancade.scanner.smart

import com.scancade.scanner.data.DocCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DatesTest {

    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day)
    private fun find(vararg lines: String) = DateFinder.find(lines.toList()).map { it.kind to it.date }

    /** A line of text starting at [x] on printed row [row]. */
    private fun line(text: String, x: Int, row: Int): OcrLine {
        var left = x.toFloat()
        return OcrLine(text.split(" ").map { word ->
            val box = Box(left, row * 40f, left + word.length * 10, row * 40f + 24)
            left = box.right + 10
            OcrWord(word, box, 1f)
        })
    }

    /** A made-up bill in faded print: words apart from their dates, one figure lost, and an E read as "£". */
    private val bill = listOf(
        line("SAMPLE POWER CO.", 100, 0),
        line("ISSUED DAIE", 0, 1), line("TIME :", 400, 1), line("PC IUE DAIE", 0, 2), line("DISCO. DAIF :", 400, 2),
        line("STATEMENT OF ACCOUNT", 100, 3), line("Billing Month", 0, 4), line("Period To", 0, 5), line("Period From", 0, 6), line("Prev Reading", 400, 6),
        line("PAYMENT C£NTER IUE", 0, 8), line("DISCONNECIION DATF", 0, 9), line("TOTAL AMOUNT DUE", 0, 10),
        line(": 12/12/2026", 200, 1), line("07:37:40 AM", 520, 1), line(": 12/19/2026", 200, 2), line("01/11/2027", 560, 2),
        line(": November 2026", 200, 4), line(": 12/12/2026", 200, 5), line(": 1/12/2026", 200, 6), line("925.0", 600, 6),
        line(": 12/19/2026", 300, 8), line(": 01/11/2027", 300, 9), line("654.32", 600, 10),
    )

    @Test
    fun readsEveryDateOfAFadedBill() {
        val text = TextLayout.readingOrder(bill)
        val found = DocAnalyzer.analyze(text, today = day(2026, 12, 24))
        assertEquals(
            text,
            setOf(
                DateKind.ISSUED to day(2026, 12, 12), DateKind.DUE to day(2026, 12, 19), DateKind.CUT_OFF to day(2027, 1, 11),
                DateKind.TO to day(2026, 12, 12), DateKind.FROM to day(2026, 11, 12),
            ),
            found.dates.map { it.kind to it.date }.toSet(),
        )
        assertEquals("each is listed once", 5, found.dates.size)
        assertEquals("the one with the lost figure is to be checked", listOf(DateKind.FROM), found.dates.filter { it.unsure }.map { it.kind })
        assertEquals(day(2026, 12, 12), found.mainDate)
        assertEquals(DocCategory.INVOICE, found.category)
        assertEquals(654.32, found.total!!.amount, 0.001)
        assertNull("nothing on it is in pounds", found.total!!.currency)
        assertEquals("Invoice · Sample Power Co. · 12 Dec 2026", found.suggestedTitle)
    }

    @Test
    fun aLostFigureIsOnlyPutRightWhereOthersTellSo() {
        assertEquals(listOf(DateKind.OTHER to day(2026, 1, 12)), find("1/12/2026"))
        assertEquals("a document that writes them short", listOf(day(2026, 1, 12), day(2026, 1, 9), day(2026, 1, 5)), find("1/12/2026", "1/9/2026", "1/5/2026").map { it.second })
        assertEquals("which one is told by the others", day(2026, 1, 12), find("01/10/2026", "01/15/2026", "1/12/2026").last().second)
        val unsure = DateFinder.find(listOf("01/10/2026", "01/15/2026", "1/12/2026"))
        assertEquals("but it is to be checked", listOf(false, false, true), unsure.map { it.unsure })
    }

    @Test
    fun oneDateTellsHowTheOthersAreWritten() {
        assertEquals(listOf(day(2026, 12, 25), day(2026, 12, 5)), find("25/12/2026", "05/12/2026").map { it.second })
        assertEquals("month first if nothing tells", listOf(day(2026, 5, 12)), find("05/12/2026").map { it.second })
        assertEquals("they disagree", listOf(day(2026, 12, 25), day(2026, 12, 26), day(2026, 5, 12)), find("25/12/2026", "12/26/2026", "05/12/2026").map { it.second })
    }

    @Test
    fun lettersReadForFiguresArePutRight() {
        assertEquals(listOf(day(2027, 1, 11)), DateFinder.parseDates("O1/l1/2027"))
        assertEquals(listOf(day(2026, 11, 12)), DateFinder.parseDates("12 Novenber 2026"))
        assertTrue(DateFinder.parseDates("loo/oil/lool").isEmpty())
        assertTrue(DateFinder.parseDates("13/45/2026 and 99.99.9999").isEmpty())
    }

    @Test
    fun knowsWhatEachDateIs() {
        fun kind(text: String) = find(text).single().first
        for (text in listOf("Due date: 12/19/2026", "DUE 12/19/2026", "IUE : 12/19/2026", "Duf daie 12/19/2026", "Pay before 12/19/2026", "12/19/2026 due")) assertEquals(text, DateKind.DUE, kind(text))
        for (text in listOf("Disconnection date: 12/19/2026", "DlSCONNECTlON DATE 12/19/2026", "Disconnecti0m 12/19/2026", "Cut-off 12/19/2026")) assertEquals(text, DateKind.CUT_OFF, kind(text))
        for (text in listOf("Issued date 12/19/2026", "lSSUED : 12/19/2026", "Date: 12/19/2026", "DAIE : 12/19/2026", "Invoice date 12/19/2026")) assertEquals(text, DateKind.ISSUED, kind(text))
        for (text in listOf("Expiry 12/19/2026", "EXPlRY: 12/19/2026", "Valid until 12/19/2026")) assertEquals(text, DateKind.EXPIRY, kind(text))
        for (text in listOf("Tue 12/19/2026", "Value 12/19/2026", "Blue 12/19/2026", "Bill to 12/19/2026", "Letter from 12/19/2026", "Express lane 12/19/2026", "Sample 12/19/2026")) assertEquals(text, DateKind.OTHER, kind(text))
    }

    @Test
    fun knowsAPeriodFromItsTwoDays() {
        val from = day(2026, 11, 12)
        val to = day(2026, 12, 12)
        val period = listOf(DateKind.FROM to from, DateKind.TO to to)
        assertEquals(period, find("Billing period: 11/12/2026 - 12/12/2026"))
        assertEquals(period, find("Period covered 12 Nov 2026 to 12 Dec 2026"))
        assertEquals(period, find("From 11/12/2026 To 12/12/2026"))
        assertEquals("the second is the end of it", listOf(DateKind.FROM to from, DateKind.EXPIRY to to), find("Valid from 11/12/2026 to 12/12/2026"))
        assertEquals("several in one line", listOf(DateKind.ISSUED to from, DateKind.DUE to to), find("Issued date 11/12/2026 Due date 12/12/2026"))
    }

    @Test
    fun readsLabelsStandingAboveTheirDates() {
        val text = TextLayout.readingOrder(listOf(
            line("Invoice date", 0, 0), line("Due date", 200, 0), line("Terms", 400, 0),
            line("11/12/2026", 0, 1), line("12/12/2026", 200, 1), line("30 days", 400, 1),
        ))
        assertEquals(text, setOf(DateKind.ISSUED to day(2026, 11, 12), DateKind.DUE to day(2026, 12, 12)), DateFinder.find(text.lines()).map { it.kind to it.date }.toSet())
        assertEquals(setOf(DateKind.ISSUED to day(2026, 11, 12), DateKind.DUE to day(2026, 12, 12)), find("Invoice date  Due date", "11/12/2026  12/12/2026").toSet())
    }

    @Test
    fun aNamedDateIsNotListedAgainWithoutItsName() {
        assertEquals(listOf(DateKind.DUE to day(2026, 12, 19)), find("12/19/2026", "something else", "Due date 12/19/2026", "Due date 12/19/2026"))
    }

    private fun currency(vararg lines: String) = DocAnalyzer.analyze(lines.joinToString("\n"), knownType = DocCategory.INVOICE).total?.currency

    @Test
    fun aCurrencyCountsOnlyBesideANumber() {
        assertNull(currency("STAT£MENT OF ACCOUNT", "PAYM£NT", "£", "TOTAL 654.32"))
        assertNull("a letter misread inside a word", currency("M£ 12 READING", "TOTAL 654.32"))
        assertEquals("GBP", currency("Tea £3.50", "Cake £4.25", "TOTAL 7.75"))
        assertEquals("GBP", currency("TOTAL £7.75"))
        assertEquals("what most amounts are in", "PHP", currency("Rice ₱50.00", "Fish ₱120.00", "Tax £20.40", "TOTAL 190.40"))
        assertEquals("PHP", currency("Amounts in PHP", "TOTAL 190.40"))
        assertEquals("PHP", currency("TOTAL PHP190.40"))
        assertEquals("EUR", currency("Coffee 3,50 €", "TOTAL 3,50"))
        assertEquals("USD", currency("Fee $5", "TOTAL 5.00"))
    }

    // ---------------------------------------------------------------- corrections

    private val read = listOf(
        DetectedDate(day(2026, 1, 12), DateKind.FROM, "Period from : 1/12/2026", unsure = true),
        DetectedDate(day(2026, 12, 19), DateKind.OTHER, ": 12/19/2026"),
        DetectedDate(day(2026, 12, 12), DateKind.ISSUED, "Issued date 12/12/2026"),
    )

    private fun edited(edits: List<DateEdit>, of: List<DetectedDate> = read) = DateEdits.apply(of, edits)

    @Test
    fun whatTheUserSaysAboutADateCounts() {
        var edits = DateEdits.with(emptyList(), read, read[0], day(2026, 11, 12), DateKind.FROM)
        edits = DateEdits.with(edits, read, read[1], day(2026, 12, 19), DateKind.DUE)
        val now = edited(edits)
        assertEquals(listOf(DateKind.FROM to day(2026, 11, 12), DateKind.DUE to day(2026, 12, 19), DateKind.ISSUED to day(2026, 12, 12)), now.map { it.kind to it.date })
        assertTrue("nothing is left to check", now.none { it.unsure })
        assertEquals("Period from : 1/12/2026", now[0].context)

        // Changed once more, then removed.
        edits = DateEdits.with(edits, read, now[1], day(2026, 12, 20), DateKind.DUE)
        assertEquals(day(2026, 12, 20), edited(edits)[1].date)
        edits = DateEdits.with(edits, read, edited(edits)[1], null, DateKind.DUE)
        assertEquals(listOf(DateKind.FROM, DateKind.ISSUED), edited(edits).map { it.kind })
        assertEquals("one correction for each date", 2, edits.size)
    }

    @Test
    fun anUnsureDateIsRightOnceTheUserSaysSo() {
        val edits = DateEdits.with(emptyList(), read, read[0], read[0].date, read[0].kind)
        assertEquals(listOf(false, false, false), edited(edits).map { it.unsure })
        assertEquals(read.map { it.date }, edited(edits).map { it.date })
    }

    @Test
    fun datesCanBeAddedAndTakenAwayAgain() {
        var edits = DateEdits.with(emptyList(), read, null, day(2027, 1, 11), DateKind.CUT_OFF)
        assertEquals(4, edited(edits).size)
        val added = edited(edits).last()
        assertEquals(DateKind.CUT_OFF to day(2027, 1, 11), added.kind to added.date)
        edits = DateEdits.with(edits, read, added, day(2027, 1, 12), DateKind.CUT_OFF)
        assertEquals(day(2027, 1, 12), edited(edits).last().date)
        edits = DateEdits.with(edits, read, edited(edits).last(), null, DateKind.CUT_OFF)
        assertEquals("nothing is left of it", emptyList<DateEdit>(), edits)
        assertNull(DateEdits.write(edits))
    }

    @Test
    fun correctionsStayWhenTheTextIsReadAgain() {
        val edits = DateEdits.with(emptyList(), read, read[0], day(2026, 11, 12), DateKind.FROM)
        val better = listOf(DetectedDate(day(2026, 11, 12), DateKind.FROM, "Period From : 11/12/2026"), read[2])
        assertEquals("now it is read right, and listed once", better.map { it.date to it.kind }, edited(edits, better).map { it.date to it.kind })
        assertEquals("it can't be read at all any more", listOf(day(2026, 12, 12), day(2026, 11, 12)), edited(edits, listOf(read[2])).map { it.date })
        val removed = DateEdits.with(emptyList(), read, read[1], null, DateKind.OTHER)
        assertEquals(2, edited(removed, read).size)
    }

    @Test
    fun twoDatesMadeTheSameAreOneFromThenOn() {
        var edits = DateEdits.with(emptyList(), read, read[1], day(2026, 12, 12), DateKind.ISSUED)
        assertEquals(2, edited(edits).size)
        edits = DateEdits.with(edits, read, edited(edits).last(), day(2026, 12, 13), DateKind.ISSUED)
        assertEquals(listOf(day(2026, 1, 12), day(2026, 12, 13)), edited(edits).map { it.date })
    }

    @Test
    fun correctionsAreSavedAsText() {
        val edits = listOf(
            DateEdit(day(2026, 1, 12), DateKind.FROM, day(2026, 11, 12), DateKind.FROM),
            DateEdit(day(2026, 12, 19), DateKind.OTHER, null, DateKind.OTHER),
            DateEdit(null, DateKind.OTHER, day(2027, 1, 11), DateKind.CUT_OFF),
        )
        assertEquals("2026-01-12,FROM,2026-11-12,FROM;2026-12-19,OTHER,-,OTHER;-,OTHER,2027-01-11,CUT_OFF", DateEdits.write(edits))
        assertEquals(edits, DateEdits.read(DateEdits.write(edits)))
        assertEquals("the rest is still understood", edits.take(1), DateEdits.read("nonsense;2026-01-12,FROM,2026-11-12,FROM;2026-99-99,DUE,-,DUE;;1,2,3,4,5"))
        assertEquals(emptyList<DateEdit>(), DateEdits.read(null))
    }
}
