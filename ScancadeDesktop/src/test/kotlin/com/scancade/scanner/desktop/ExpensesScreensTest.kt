package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.expenses.Receipts
import com.scancade.scanner.desktop.ui.ExpensesActions
import com.scancade.scanner.desktop.ui.ExpensesScreen
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.expenses.MadeUpExpenses
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ui.theme.ScancadeTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/** Draws the Expenses screens with shops that don't exist, in a usual window and in the smallest one. */
class ExpensesScreensTest {

    private val root: Path = Files.createTempDirectory("scancade-expensescreens")
    private val shown = Paths.get("C:\\Users\\Sample\\Downloads\\Scancade")

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private fun shoot(name: String, receipts: Receipts, startWith: Long? = null, problem: String? = null, opening: Boolean = false) {
        for ((size, w, h) in listOf(Triple("usual", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP), Triple("smallest", 900, 640))) {
            val image = ScreenRender.render(1f, w, h, settled = { false }, settleMs = 2_500) {
                ScancadeTheme { ExpensesScreen(receipts, shown, opening, false, problem, ExpensesActions(), startWith) }
            }
            ScreenRender.save(image, "$name-$size")
            val seen = HashSet<Int>()
            for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) seen += image.getRGB(x, y)
            assertTrue("$name is drawn", seen.size > 8)
        }
    }

    private fun filled(blind: Boolean = false) = Receipts(root.resolve("work"), { if (blind) null else PageReader { emptyList() } }).also { list ->
        runBlocking {
            val made = MadeUpExpenses.quarter
            list.add(made.mapIndexed { i, it ->
                root.resolve("${it.kind} - ${it.shop} - ${i + 1}.jpg").also { file -> Files.write(file, MadeUpScans.pageJpeg(i, 620, 1100)) }
            })
            list.readNew()
            list.expenses.zip(made).forEachIndexed { i, (on, it) ->
                list.correct(on.copy(shop = it.shop, date = it.date, amount = it.amount.takeIf { i != 2 }, currency = it.currency, isInvoice = it.isInvoice))
            }
        }
    }

    @Test
    fun nothingYet() = shoot("50-expenses-empty", Receipts(root.resolve("work"), { null }))

    @Test
    fun theReport() {
        val list = filled()
        shoot("51-expenses", list)
        list.left = list.all.map { it.id }.toSet()
        shoot("52-expenses-unticked", list, problem = "Scancade couldn't write to the folder. Choose another one in Settings, or free some space.")
    }

    @Test
    fun aReportOfSeveralPages() {
        val list = filled(blind = true)
        // Another month each, so that the report is long.
        runBlocking { list.add((10..40).map { i -> root.resolve("More $i.jpg").also { Files.write(it, MadeUpScans.pageJpeg(i, 310, 400)) } }) }
        shoot("53-expenses-long", list)
    }

    @Test
    fun correctingOne() {
        val list = filled()
        shoot("54-expenses-correct", list, startWith = list.all[1].id)
    }
}
