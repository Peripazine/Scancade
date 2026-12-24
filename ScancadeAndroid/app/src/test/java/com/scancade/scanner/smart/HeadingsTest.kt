package com.scancade.scanner.smart

import com.scancade.scanner.data.DocCategory
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The names of pages whose title isn't their first line. */
class HeadingsTest {

    /** The name for a page with these lines, and how large each is beside the rest. */
    private fun named(vararg lines: Pair<String, Float>) = DocAnalyzer.analyze(
        listOf(PageText(lines.joinToString("\n") { it.first }, sizes = String(CharArray(lines.size) { PageText.size(lines[it].second) }))),
        LocalDate.of(2026, 12, 22),
    )

    @Test
    fun aTitleIsLargerThanTheRest() {
        assertEquals(
            "Class Schedule",
            named("Sample Elementary School" to 1f, "CLASS SCHEDULE" to 1.7f, "Grade 4, Room 12" to 1f, "7:30 to 8:20 Math" to 1f, "8:20 to 9:10 English" to 1f).suggestedTitle,
        )
        assertEquals(
            "a poster",
            "Lost Dog",
            named("LOST DOG" to 3.2f, "Brown and white, answers to Biscuit" to 1f, "Last seen near the public market" to 1f, "Please call 555-0170" to 1f).suggestedTitle,
        )
    }

    @Test
    fun aLongTitleGoesOverTwoLines() {
        assertEquals(
            "The Effects of Screen Time on the Sleep of Students",
            named(
                "EXAMPLE NATIONAL HIGH SCHOOL" to 1f, "Senior High School Department" to 1f, "The Effects of Screen Time on" to 1.8f, "the Sleep of Students" to 1.8f,
                "A Research Paper Presented to the Faculty" to 1f, "Submitted by:" to 1f, "Alex Sample" to 1f,
            ).suggestedTitle,
        )
    }

    @Test
    fun aMemoIsNamedByWhatItIsAbout() {
        assertEquals(
            "Memorandum · Schedule of Holiday Work · 3 Dec 2026",
            named("SAMPLE TRADING CORPORATION" to 1.3f, "MEMORANDUM" to 1.6f, "TO: All Employees" to 1f, "FROM: Human Resources" to 1f, "DATE: December 3, 2026" to 1f, "SUBJECT: Schedule of Holiday Work" to 1f, "Please be informed that the office is closed." to 1f)
                .suggestedTitle,
        )
    }

    @Test
    fun blanksAndLabelsAreNoTitle() {
        assertEquals(
            "Quiz No. 3: Parts of a Plant",
            named("Name: ______________ Section: __________" to 1f, "Date: ______________ Score: ____ / 20" to 1f, "Quiz No. 3: Parts of a Plant" to 1.6f, "Directions: Write the letter of the correct answer." to 1f).suggestedTitle,
        )
    }

    @Test
    fun worksWithoutKnowingTheSizes() {
        val text = "Republic of Example\nProvince of Sampleton\nCERTIFICATE OF RECOGNITION\nis given to\nAlex Example\nfor winning first place"
        assertEquals("Certificate of Recognition", DocAnalyzer.analyze(text, LocalDate.of(2026, 12, 22)).suggestedTitle)
        assertEquals("sizes of another text are left out", "Certificate of Recognition", DocAnalyzer.analyze(listOf(PageText(text, sizes = "9")), LocalDate.of(2026, 12, 22)).suggestedTitle)
    }

    @Test
    fun knowsAReceiptByItsWords() {
        val found = named("CORNER MART" to 1.5f, "1 Rice 5 kg 265.00" to 1f, "TOTAL 265.00" to 1.2f, "CASH 500.00" to 1f, "CHANGE 235.00" to 1f, "12/03/2026 17:20" to 1f)
        assertEquals(DocCategory.RECEIPT to "Receipt · Corner Mart · 3 Dec 2026", found.category to found.suggestedTitle)
    }

    @Test
    fun sizesAreKeptAsOneSignForEachLine() {
        assertEquals(listOf(1f, 2f, 7f, 0.2f), PageText("a\n\nb\nc\nd", sizes = String(charArrayOf(PageText.size(1f), PageText.size(2f), PageText.size(50f), PageText.size(0f)))).lineSizes())
        assertEquals("not those of this text", null, PageText("a\nb", sizes = "5").lineSizes())
        assertEquals(null, PageText("a", sizes = "?").lineSizes())
    }
}
