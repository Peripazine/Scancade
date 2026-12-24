package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.windows.WindowsRecognition
import org.junit.Assume.assumeTrue
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.awt.Font
import java.awt.Color
import com.scancade.scanner.desktop.expenses.Receipts
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.expenses.MadeUpExpenses
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The list of receipts for a report, from files to the finished report. Every shop is made up. */
class ReceiptsTest {

    private val root: Path = Files.createTempDirectory("scancade-receipts")

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private var turn = 0

    /** Reads these texts one after another, one for each page. */
    private fun reading(vararg texts: List<String>) = PageReader { picture: Raster ->
        val k = picture.width / 1000f
        texts[turn++ % texts.size].mapIndexed { row, line ->
            OcrLine(line.split(" ").mapIndexed { i, word -> OcrWord(word, Box((100 + i * 120) * k, (200 + row * 100) * k, (200 + i * 120) * k, (240 + row * 100) * k)) })
        }
    }

    private fun jpg(name: String, seed: Int = 1): Path = root.resolve(name).also { Files.write(it, MadeUpScans.pageJpeg(seed, 620, 877)) }
    private fun receipts(reader: PageReader?) = Receipts(root.resolve("work"), { reader })

    private val cafe = listOf("Example Cafe", "Receipt", "Date 12/18/2026", "Coffee 120.00", "TOTAL PHP 465.00", "CASH 500.00", "Change 35.00")

    @Test
    fun readsWhatIsOnEachReceipt() = runBlocking<Unit> {
        val list = receipts(reading(cafe))
        assertNull(list.add(listOf(jpg("IMG_0001.jpg"))))
        assertTrue(list.all.single().reading && list.unsaved)
        list.readNew()
        val read = list.expenses.single()
        assertEquals("Example Cafe", read.shop)
        assertEquals(LocalDate.of(2026, 12, 18), read.date)
        assertEquals(BigDecimal("465.00"), read.amount)
        assertEquals("PHP", read.currency)
        assertFalse(read.isInvoice || list.blind || list.all.single().reading)
        assertEquals("IMG_0001.jpg", read.scan)
    }

    @Test
    fun aNameGivenOnThePhoneCountsMoreThanWhatIsRead() = runBlocking<Unit> {
        val list = receipts(reading(cafe))
        list.add(listOf(jpg("Invoice - Sample - Mart - 3 Oct 2026 (2).jpg"), jpg("Receipt - 18 Dec 2026.jpg")))
        list.readNew()
        val (named, unnamed) = list.expenses
        assertEquals(listOf("Sample - Mart", LocalDate.of(2026, 10, 3), true, BigDecimal("465.00")), listOf(named.shop, named.date, named.isInvoice, named.amount))
        assertEquals("Example Cafe", unnamed.shop)
    }

    @Test
    fun aPdfOfSeveralPagesIsOneReceipt() = runBlocking<Unit> {
        val pages = (1..3).map { MadeUpScans.pageJpeg(it, 620, 877) }
        val pdf = root.resolve("Scan.pdf").also { Files.write(it, phonePdf(pages, 620, 877)) }
        val list = receipts(reading(cafe.take(4), listOf("more"), listOf("TOTAL PHP 1,245.50")))
        assertNull(list.add(listOf(pdf)))
        list.readNew()
        assertEquals(3, list.all.single().pages.size)
        assertEquals(BigDecimal("1245.50"), list.expenses.single().amount)
        assertTrue(list.draw(list.all.single().pages[2], 200).width > 50)
    }

    @Test
    fun correctionsStayEvenWhileItIsStillBeingRead() = runBlocking<Unit> {
        lateinit var list: Receipts
        val slow = PageReader { picture ->
            list.correct(list.expenses.single().copy(shop = "Sample Mart", amount = BigDecimal("12.00")))
            reading(cafe).read(picture)
        }
        list = receipts(slow)
        list.add(listOf(jpg("a.jpg")))
        list.readNew()
        assertEquals("Sample Mart", list.expenses.single().shop)
        assertEquals(BigDecimal("12.00"), list.expenses.single().amount)
        assertFalse(list.all.single().reading)
    }

    @Test
    fun whatCanNotBeReadIsTypedInstead() = runBlocking<Unit> {
        for (reader in listOf(null, PageReader { throw IOException("no") }, PageReader { emptyList() })) {
            val list = receipts(reader)
            list.add(listOf(jpg("blank.jpg")))
            list.readNew()
            val blank = list.expenses.single()
            assertEquals("", blank.shop)
            assertNull(blank.amount)
            assertEquals(reader == null, list.blind)
            list.correct(blank.copy(shop = "Demo Hardware", amount = BigDecimal("1575.00")))
            assertEquals(BigDecimal("1575.00"), list.report.parts.single().total)
        }
    }

    /** A till receipt as shops print them: names on the left, prices far away on the right. */
    private fun printed(name: String, heading: String, day: String, total: String): Path {
        val image = BufferedImage(1000, 1500, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(247, 246, 242)
        g.fillRect(0, 0, 1000, 1500)
        g.color = Color(35, 35, 40)
        g.font = Font("Arial", Font.BOLD, 64)
        g.drawString(heading, 90, 150)
        g.font = Font("Arial", Font.PLAIN, 40)
        val rows = listOf("Official Receipt" to "", "Date" to day, "Rice 5 kg" to "310.00", "Coffee" to "120.00", "Soap" to "35.00", "TOTAL" to total, "CASH" to "2,000.00")
        rows.forEachIndexed { i, (what, value) ->
            g.drawString(what, 90, 300 + i * 100)
            g.drawString(value, 910 - g.fontMetrics.stringWidth(value), 300 + i * 100)
        }
        g.dispose()
        return root.resolve(name).also { ImageIO.write(image, "png", it.toFile()) }
    }

    @Test
    fun windowsReadsPrintedReceipts() = runBlocking<Unit> {
        assumeTrue("this Windows has no text recognition", WindowsRecognition.text != null)
        val list = receipts(WindowsRecognition.text)
        list.add(listOf(printed("1.png", "SAMPLE MART", "12/18/2026", "PHP 465.00"), printed("2.png", "EXAMPLE CAFE", "3 October 2026", "PHP 1,245.50")))
        list.readNew()
        assertEquals(
            listOf(LocalDate.of(2026, 12, 18) to BigDecimal("465.00"), LocalDate.of(2026, 10, 3) to BigDecimal("1245.50")),
            list.expenses.map { it.date to it.amount },
        )
        assertEquals(listOf("sample mart", "example cafe"), list.expenses.map { it.shop.lowercase() })
    }

    @Test
    fun wrongFilesAreNamedAndTheOthersStillCome() = runBlocking<Unit> {
        val list = receipts(reading(cafe))
        val broken = root.resolve("broken.jpg").also { Files.write(it, ByteArray(40)) }
        val typed = root.resolve("typed.pdf").also { Files.write(it, MadeUpScans.pdf("Made up")) }
        val good = jpg("good.jpg")
        val problem = list.add(listOf(broken, good, typed, good))
        assertTrue(problem!!.isNotBlank(), problem)
        assertEquals(listOf(good), list.all.map { it.file })
        assertTrue("already" in list.add(listOf(good))!!)
        assertEquals(1, list.all.size)
        list.remove(list.all.single().id)
        assertFalse(list.unsaved)
        assertTrue(Files.exists(good), "only the list forgets it")
    }

    @Test
    fun bothKindsOfReportAreSavedNeverOverAnother() = runBlocking<Unit> {
        val list = receipts(reading(cafe))
        list.add(listOf(jpg("a.jpg"), jpg("b.jpg", 2)))
        list.readNew()
        list.left = setOf(list.all[1].id)
        list.title = "Costs: 12/2026?"
        val out = root.resolve("saved")
        val files = ReportFormat.entries.flatMap { list.format = it; list.save(out) { MadeUpExpenses.type } + list.save(out) { MadeUpExpenses.type } }
        assertEquals(4, files.toSet().size)
        assertEquals(listOf("xlsx", "xlsx", "pdf", "pdf"), files.map { it.fileName.toString().substringAfterLast('.') })
        for (file in files) {
            assertTrue(file.fileName.toString().startsWith("Costs_ 12-2026_ "), "$file")
            assertTrue(Files.size(file) > 5_000, "$file")
        }
        assertEquals("PK", String(Files.readAllBytes(files[0]), 0, 2))
        assertEquals("%PDF", String(Files.readAllBytes(files[2]), 0, 4))
        assertFalse(list.unsaved)
        assertEquals(files.size.toLong(), Files.list(out).use { it.count() }, "nothing half done is left")
        list.clear()
        assertTrue(list.all.isEmpty() && list.left.isEmpty())
    }
}
