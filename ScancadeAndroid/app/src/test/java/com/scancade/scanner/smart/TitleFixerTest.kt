package com.scancade.scanner.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Uses the words that ship inside the app. */
class TitleFixerTest {

    private val everything = NamingLanguage.entries.toSet()

    private fun read(line: String, sure: Float?) = line.split(" ").map { ReadWord(it, sure) }

    private fun fix(line: String, sure: Float? = 0.45f, languages: Set<NamingLanguage> = everything, own: List<String> = emptyList()) =
        TitleFixer(words, languages, own).fix(read(line, sure)).text

    @Test
    fun knowsTheWordsOfFourLanguages() {
        assertTrue("${words.size}", words.size in 40_000..70_000)
        val examples = mapOf(
            NamingLanguage.ENGLISH to "accomplishments",
            NamingLanguage.FILIPINO to "katitikan",
            NamingLanguage.CEBUANO to "salamat",
            NamingLanguage.SPANISH to "factura",
        )
        for ((language, word) in examples) {
            val at = words.indexOf(word)
            assertTrue(word, at >= 0)
            assertEquals(word, words.word(at))
            assertTrue("$word is $language", words.languages(at) and WordList.bit(language) != 0)
            assertTrue(words.level(at) in 3..8)
        }
        assertEquals("accents don't matter", words.indexOf("reunion"), words.indexOf("REUNIÓN"))
        for (nothing in listOf("", "zzqx", "12", "日本", "a".repeat(300))) assertEquals(nothing, -1, words.indexOf(nothing))
    }

    @Test
    fun putsBadHandwritingRight() {
        for (sure in listOf(0.3f, 0.4f, 0.5f)) assertEquals("Pickle Ball Accomplishments", fix("Pidkke Bal keomp", sure))
        assertEquals("Emergency Contact Numbers", fix("Emergercy Contact Numbers"))
        assertEquals("Mahalagang Paalala", fix("Mdhalagang Paaala"))
        assertEquals("Birthday Party Checklist", fix("Bithty Paty cecki'st", 0.35f))
        assertEquals("keeps the signs around a word", "(Physics) Formula, Sheet", fix("(Physcs) fomula, Sheet"))
        assertEquals("keeps capitals", "BASKETBALL TOURNAMENT", fix("BASKETBAL TOURNAMEMT"))
        assertEquals("two words read as one", "Wedding Program", fix("WedingProgram"))
    }

    @Test
    fun leavesAloneWhatWasReadClearly() {
        for (line in listOf("Pidkke Bal keomp", "Jhunrey Zyrelle Quiambao", "Q4 2026 K-12 COVID-19")) {
            assertEquals(line, fix(line, 0.9f))
            assertEquals("not known how sure", line, fix(line, null))
        }
        // Names, numbers and dates that were read fairly well.
        for (line in listOf("Jhunrey Motorcycle Papers", "Room 204 12/18/2026", "Dimaculangan Clinic Visit")) assertEquals(line, fix(line, 0.65f))
    }

    @Test
    fun usesOnlyTheChosenLanguages() {
        assertEquals("Paalala", fix("Paaala", languages = setOf(NamingLanguage.FILIPINO)))
        assertFalse(fix("Paaala", languages = setOf(NamingLanguage.ENGLISH)) == "Paalala")
        for (word in listOf("Katitikan", "Factura", "Salamat")) assertEquals("read right, in a language that wasn't chosen", word, fix(word, languages = setOf(NamingLanguage.ENGLISH)))
        assertEquals("nothing to correct with", "Birthday", fix("Birthday", languages = emptySet()))
    }

    @Test
    fun prefersWordsTheUserHasTyped() {
        assertFalse(fix("Zyrele Dance") == "Zyrelle Dance")
        assertEquals("Zyrelle Dance", fix("Zyrele Dance", own = listOf("Zyrelle · 3 Dec 2026")))
    }

    @Test
    fun leavesOutWhatNobodyCanRead() {
        val fixed = TitleFixer(words, everything).fix(read("Xqzvwk Meeting", 0.2f))
        assertEquals("Meeting", fixed.text)
        assertTrue("${fixed.readable}", fixed.readable in 0.3f..0.7f)
        val nothing = TitleFixer(words, everything).fix(read("Xqzvwk Qxjzkv", 0.2f))
        assertEquals("" to 0f, nothing.text to nothing.readable)
        assertEquals("", TitleFixer(words, everything).fix(emptyList()).text)
    }

    /** Whatever a page holds, naming a scan must not fail. */
    @Test
    fun neverFails() {
        val fixer = TitleFixer(words, everything, listOf("", "···", "É", "Ñañ-ñ'", "日本語 テスト", "a".repeat(5_000)))
        val odd = listOf("", "'", "-", "''''", "É", "ß", "ﬁﬂ", "日本語", "🙂🙂🙂", "a".repeat(5_000), "aB".repeat(300), "1a2b3c", "\u0000\u0000abc", "abcDEF", "aaBb", "....a", "İıẞ")
        for (a in odd) for (b in odd) fixer.fix(listOf(ReadWord(a, 0.1f), ReadWord(b, 0.4f)))
        for (a in odd) fixer.fix(listOf(ReadWord(a, 0.3f)), asName = true)
    }

    // ------------------------------------------------------------------ in the names of scans

    private fun title(vararg lines: Pair<String, Int>, languages: Set<NamingLanguage> = everything): String? {
        val page = PageText(
            lines.joinToString("\n") { it.first },
            lines.joinToString("") { (line, sure) -> sure.toString().repeat(PageText.words(line).size) },
        )
        return DocAnalyzer.analyze(listOf(page), LocalDate.of(2026, 12, 22), fixer = TitleFixer(words, languages)).suggestedTitle
    }

    @Test
    fun namesAHandwrittenPage() {
        assertEquals("Pickle Ball Accomplishments", title("Pidkke Bal keomp" to 4, "won 3 games" to 6))
        assertEquals("skips a line that can't be read", "Grocery List", title("Xqzvwk Qxjzkv" to 2, "Grocery List" to 6))
        assertEquals("nothing on it can be read", null, title("Xqzvwk Qxjzkv" to 1, "Vvkqz Wxzzqj" to 1))
    }

    @Test
    fun aShopKeepsItsName() {
        val receipt = arrayOf("OFFICIAL RECEIPT" to 8, "Date: 12/18/2026" to 8, "TOTAL 190.40" to 8, "CASH 500.00" to 8)
        assertEquals("Receipt · Jhunzel's Eatery · 18 Dec 2026", title("JHUNZEL'S EATERY" to 6, *receipt))
        assertEquals("a small slip", "Receipt · Golden Bakery · 18 Dec 2026", title("GOLDEN BAKERV" to 4, *receipt))
    }

    companion object {
        private val words = File("src/main/assets/words.txt").inputStream().use(WordList::read)
    }
}
