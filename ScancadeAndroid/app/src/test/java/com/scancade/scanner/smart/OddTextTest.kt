package com.scancade.scanner.smart

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.export.Exporter
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import kotlin.system.measureTimeMillis

/** Whatever is on a page, reading it must neither fail nor take long: a scan of anything can be opened again. */
class OddTextTest {

    private val today = LocalDate.of(2026, 12, 22)
    private val words = File("src/main/assets/words.txt").inputStream().use(WordList::read)
    private val pieces = listOf(
        "TOTAL", "Total:", "Due date", "valid until", "expires", "Receipt", "INVOICE", "TIN", "Amount due", "₱", "PHP", "$", "€", "12/18/2026", "31/02/2026",
        "99/99/9999", "0000-00-00", "2026-12-18", "Dec 18, 2026", "February 30 2026", "4111 1111 1111 1111", "juan@example.com", "+63 917 000 0000", "GB82 WEST 1234 5698 7654 32",
        "1,234.56", "1.234,56", "-0.00", "999999999999999999999999", "...", "·", "-", ":", "'", "\"", "\t", "\u00A0", "\u0000", "é", "ñ", "İ", "ß", "🙂", "\uD83D", "日本語", "e\u0301", "Pidkke", "keomp",
        "A", "l1", "O0", "=1+1", "(", ")", "[", "\\", "%", "_", "a@b", "@", "www.example.com", "",
    )

    private fun check(page: PageText) {
        val fixer = TitleFixer(words, NamingLanguage.entries.toSet(), listOf("Lunch · 3 Dec 2026"))
        for (known in listOf(null, DocCategory.RECEIPT, DocCategory.ID_CARD, DocCategory.OTHER)) {
            val found = DocAnalyzer.analyze(listOf(page, page), today, known, fixer)
            found.suggestedTitle?.let { title ->
                assertTrue("a title is one line: $title", '\n' !in title && title.isNotBlank())
                Exporter.safeFileName(title)
                DocAnalyzer.shopInTitle(title, found.merchant)
            }
        }
        SensitiveDataDetector.find(page.text)
    }

    @Test
    fun neverFailsOnAnyMixOfWords() {
        val random = Random(12)
        repeat(500) {
            val lines = List(random.nextInt(1, 12)) { List(random.nextInt(0, 9)) { pieces.random(random) }.joinToString(listOf(" ", "", "  ").random(random)) }
            val text = lines.joinToString("\n")
            val count = text.lines().sumOf { PageText.words(it).size }
            // Now and then the digits don't belong to the text.
            check(PageText(text, if (random.nextInt(5) == 0) "123" else String(CharArray(count) { '0' + random.nextInt(10) }), String(CharArray(text.lines().count(String::isNotBlank)) { PageText.size(random.nextFloat() * 8) })))
        }
    }

    @Test(timeout = 60_000)
    fun longAndMonotonousPagesAreReadInTime() {
        val long = listOf(
            "1".repeat(20_000), "1 ".repeat(10_000), "1-".repeat(10_000), "4-".repeat(10_000), "1.".repeat(10_000), "a".repeat(20_000), "a ".repeat(10_000), "a@".repeat(10_000), "a.".repeat(10_000),
            "a@a.".repeat(5_000), "+1 (".repeat(5_000), "₱1,".repeat(7_000), "Dec ".repeat(5_000), "Dec 1".repeat(4_000), "GB12".repeat(5_000), " ".repeat(20_000), "\n".repeat(20_000),
            "TOTAL ".repeat(4_000), "TOTAL\n".repeat(4_000), "12/12/2026 ".repeat(2_000), "Name: ".repeat(4_000),
        )
        val slow = mutableListOf<String>()
        for (text in long) {
            val page = PageText(text, "3".repeat(PageText.words(text).size))
            // Eight readings together. Again if they are slow: a busy computer is slow once, bad code every time.
            val took = generateSequence { measureTimeMillis { check(page) } }.take(3).firstOrNull { it <= 1_000 }
            if (took == null) slow += "\"${text.take(12)}\" takes over a second"
        }
        assertTrue("$slow", slow.isEmpty())
    }

    @Test(timeout = 20_000)
    fun aPageFullOfSmallPrintIsReadInTime() {
        val random = Random(3)
        val lines = List(900) { i -> OcrLine(List(6) { w -> OcrWord("word", Box(w * 40f + i % 3 * 300, i / 3 * 12f, w * 40f + 35 + i % 3 * 300, i / 3 * 12f + 9), 0.6f) }) }.shuffled(random)
        val took = generateSequence { measureTimeMillis { TextLayout.read(Readings.best(lines, lines.map { line -> OcrLine(line.words.map { it.scaled(1.001f, 1f) }) })) } }.take(3).min()
        assertTrue("took $took ms", took < 1_500)
    }

    @Test
    fun aLayoutOfAnyShapeIsRead() {
        val random = Random(5)
        val odd = listOf(0f, -50f, 1e9f, Float.MAX_VALUE, 0.0001f)
        fun number() = if (random.nextInt(12) == 0) odd.random(random) else random.nextFloat() * 1_000
        repeat(1_500) {
            val lines = List(random.nextInt(0, 25)) {
                OcrLine(List(random.nextInt(1, 5)) { val (l, t) = number() to number(); OcrWord(pieces.random(random), Box(l, t, l + number(), t + number() / 20), random.nextFloat()) })
            }
            val page = TextLayout.read(lines)
            assertTrue("a digit for every word", page.sure!!.length == page.text.lines().sumOf { PageText.words(it).size })
            assertTrue("and a size for every line", page.lineSizes() != null || page.text.isBlank())
        }
    }
}
