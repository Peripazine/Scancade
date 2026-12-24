package com.scancade.scanner.desktop

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.windows.FaceFinder
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/** Clicks through Expenses in the real app screen (no window), with made-up receipts. */
@OptIn(ExperimentalTestApi::class)
class ExpensesFlowTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel
    private var works = 0

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-expenses-home")
        inbox = Files.createTempDirectory("scancade-expenses-inbox")
        SettingsStore(home.resolve("settings.properties")).save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = ReceiverModel(
            SettingsStore(home.resolve("settings.properties")), HistoryStore(home.resolve("history.json")), scope,
            loopbackOnly = true, quietMs = 200, recycle = { Files.deleteIfExists(it) }, checkMs = 100,
        )
        model.start()
    }

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        ImageProcessor.forget()
        listOf(home, inbox).forEach { it.toFile().deleteRecursively() }
    }

    private val reader = PageReader { picture ->
        val k = picture.width / 1000f
        listOf("Exampel Cafe", "Receipt", "Date 12/18/2026", "TOTAL PHP 465.00").mapIndexed { row, line ->
            OcrLine(line.split(" ").mapIndexed { i, word -> OcrWord(word, Box((100 + i * 120) * k, (200 + row * 100) * k, (200 + i * 120) * k, (240 + row * 100) * k)) })
        }
    }

    private fun ComposeUiTest.until(done: () -> Boolean) {
        // Real seconds: waitUntil counts frames, and those can take many times longer to draw.
        val end = System.nanoTime() + 20_000_000_000
        do {
            check(System.nanoTime() < end) {
                "Still not so: " + onAllNodes(SemanticsMatcher("text") { true }).fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString(" | ")
            }
            mainClock.advanceTimeByFrame()
        } while (!done())
    }

    private fun ComposeUiTest.waitFor(text: String) = until { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.click(text: String) {
        until { onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(text).performClick()
    }

    private fun works() = Files.list(home.resolve("editing")).use { it.count() }

    @Test
    fun receiptsBecomeAReportAfterOneIsCorrected() = runComposeUiTest {
        val files = listOf("one.jpg", "two.jpg").mapIndexed { i, name -> home.resolve(name).also { Files.write(it, MadeUpScans.pageJpeg(i, 620, 877)) } }
        mainClock.autoAdvance = false
        setContent {
            ScancadeApp(
                model, null, reader = { reader }, faces = FaceFinder { null }, choosePictures = { files },
                newWorkFolder = { Files.createDirectories(home.resolve("editing").resolve("work${works++}")) },
            )
        }
        click("Expenses")
        click("Add receipts")
        waitFor("2 documents · PHP 930.00")
        // The first one was misread.
        onAllNodesWithText("Exampel Cafe")[0].performClick()
        waitFor("Correct it")
        until { onAllNodesWithContentDescription("Total").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Shop").performTextReplacement("Example Cafe")
        onNodeWithContentDescription("Total").performTextReplacement("four")
        waitFor("Type an amount, such as 1,245.50.")
        onNodeWithContentDescription("Total").performTextReplacement("1,465.50")
        click("Done")
        waitFor("2 documents · PHP 1,930.50")
        waitFor("Example Cafe")
        // Going back keeps the list.
        onNodeWithContentDescription("Back").performClick()
        waitFor("History")
        click("Expenses")
        waitFor("2 documents · PHP 1,930.50")
        onNode(hasContentDescription("Example Cafe is in the report")).performClick()
        waitFor("1 document · PHP 465.00")
        click("Save")
        until { model.received.value.size == 1 }
        waitFor("History")
        assertTrue(model.received.value.single().name, model.received.value.single().name.matches(Regex("Expense report \\d{4}-\\d\\d-\\d\\d\\.xlsx")))
        // Once more as PDF: the receipts are still there.
        click("Expenses")
        click("PDF")
        click("Save")
        until { model.received.value.size == 2 }
        assertTrue(model.received.value.any { it.name.endsWith(".pdf") && it.mime == "application/pdf" })
        waitFor("History")
        // An emptied list leaves nothing behind.
        assertEquals(1, works())
        click("Expenses")
        click("Clear")
        waitFor("Clear the list?")
        onAllNodesWithText("Clear")[1].performClick()
        waitFor("Make one report of your receipts and invoices")
        onNodeWithContentDescription("Back").performClick()
        waitFor("History")
        assertEquals(0, works())
        assertTrue(files.all(Files::exists))
    }
}
