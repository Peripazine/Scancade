package com.scancade.scanner.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentDialog
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.PretendDownloads
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.shop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.zip.ZipFile

/** Checking, correcting and saving the expenses, as people do it. */
@RunWith(AndroidJUnit4::class)
class ExpensesFlowTest : ScreenTest() {

    private fun save(vararg lines: String, pages: Int = 1): Long = runBlocking {
        app.reader.lines = lines.toList()
        val id = repository.createFromScan(List(pages) { ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 600, 850)), PageFilter.ORIGINAL) })
        repository.processing.first { it.isEmpty() }
        id
    }

    private fun bill() = save("CITY POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 12/10/2026", "Due date: January 5, 2099", "Amount due: PHP 2,345.67")
    private fun receipt(pages: Int = 1) = save("SAMPLE MART", "OFFICIAL RECEIPT", "Date: December 18, 2026", "TOTAL PHP 24.80", "Thank you, come again!", pages = pages)

    private fun open() {
        ui.onAllNodes(button("Invoice")).onFirst().performClick()
        tap("Make a report")
        waitFor("Check what was read")
    }

    private fun scrollTo(text: String) {
        ui.onAllNodes(hasScrollAction() and upAndDown).onFirst().performScrollToNode(hasText(text, substring = true) or hasContentDescription(text))
        ui.waitForIdle()
    }

    private fun shown(text: String) = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private val upAndDown = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun type(field: String, text: String) {
        val box = ui.onAllNodes(hasContentDescription(field) and hasSetTextAction()).onLast()
        runCatching { box.performScrollTo() }
        box.performTextReplacement(text)
        ui.waitForIdle()
    }

    /** How much of the window with the large page is as dark as the report's heading. The page is drawn in the background. */
    private fun inkOnTheLargePage(): Double {
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(picture)) }
        // Only where the page is: the middle half of the window, which is white until the page is there.
        val spots = (0 until 100).flatMap { y -> (0 until 100).map { x -> picture.getPixel(view.width * (25 + x / 2) / 100, view.height * (25 + y / 2) / 100) } }
        return spots.count { Color.red(it) < 0xA0 }.toDouble() / spots.size
    }

    private fun back() = ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }

    private fun sheetOf(file: File, name: String) = ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry("xl/$name")).readBytes().toString(Charsets.UTF_8) }

    @Test
    fun correctsAMisreadReceiptAndSavesTheReport() {
        val phone = PretendDownloads.install()
        val power = bill()
        val mart = receipt(pages = 2)
        open()
        waitFor("2 documents · PHP 2,370.47")
        waitFor("Preview of page 1 of 1")
        shot("x-1-expenses")

        scrollTo("Sample Mart")
        ui.onNodeWithText("Sample Mart").performClick()
        waitFor("Correct it")
        waitFor("Next page")
        waitFor("Counted as PHP 24.80")
        shot("x-2-correct")
        type("Shop", "Sample Mart North")
        type("Total", "abc")
        waitFor("Type an amount, such as 1,245.50.")
        ui.onAllNodes(hasText("Save")).onLast().assertIsNotEnabled()
        shot("x-3-wrong")
        type("Total", "124,80")
        waitFor("Counted as PHP 124.80")
        tap("18 Dec 2026")
        waitFor("Use it")
        shot("x-4-date")
        tap("Cancel")
        tap("Currency: PHP")
        waitFor("USD")
        shot("x-5-currency")
        tap("Cancel")
        tap("Save")
        waitUntilGone("Counted as")
        waitFor("2 documents · PHP 2,470.47")
        runBlocking { repository.getDocument(mart)!!.let { assertEquals("Sample Mart North" to 124.80, it.shop to it.totalAmount) } }

        // Leaving without saving changes nothing.
        scrollTo("City Power Co.")
        ui.onNodeWithText("City Power Co.").performClick()
        waitFor("Counted as PHP 2,345.67")
        type("Shop", "Something else")
        back()
        waitUntilGone("Counted as")
        runBlocking { assertEquals("City Power Co.", repository.getDocument(power)!!.shop) }

        tap("Download")
        waitFor("is now in Downloads › Scancade.")
        shot("x-6-saved")
        val (place, sheet) = phone.seen.entries.single()
        assertTrue(place, Regex("Download/Scancade/Expense report [0-9-]+\\.xlsx").matches(place))
        val texts = sheetOf(sheet, "sharedStrings.xml")
        assertTrue(texts, "Sample Mart North" in texts && "City Power Co." in texts)
        assertTrue("2345.67" in sheetOf(sheet, "worksheets/sheet2.xml") && "124.80" in sheetOf(sheet, "worksheets/sheet2.xml"))

        scrollTo("File")
        type("Title", "Office costs")
        tap("PDF")
        waitFor("To print, or to hand in as it is.")
        tap("Share")
        waitUntil("the share menu opens") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val sent = shadowOf(ui.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("application/pdf", sent.type)
        val file = File(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!)
        assertTrue(file.name, file.name.startsWith("Office costs 20") && file.readText(Charsets.ISO_8859_1).startsWith("%PDF-1."))
        shot("x-7-pdf")
    }

    @Test
    fun onlyWhatIsTickedGoesIntoTheReport() {
        bill()
        receipt()
        save("SAMPLE KIOSK", "OFFICIAL RECEIPT", "Date: December 19, 2026", "Thank you, come again!")
        open()
        waitFor("3 documents · PHP 2,370.47")
        waitFor("1 has no total yet.")
        scrollTo("City Power Co.")
        ui.onNode(hasContentDescription("City Power Co. is in the report")).performClick()
        scrollTo("Title")
        waitFor("2 documents · PHP 24.80")
        ui.activityRule.scenario.recreate()
        waitFor("2 documents · PHP 24.80")
        tap("Untick all")
        waitFor("Nothing is ticked")
        for (name in listOf("Download", "Computer", "Share")) ui.onAllNodes(hasText(name)).onLast().assertIsNotEnabled()
        shot("x-8-none")
        tap("Tick all")
        waitFor("3 documents · PHP 2,370.47")
        tap("Preview of page 1 of 1")
        waitFor("Page 1, large")
        waitUntil("the large page is drawn") { inkOnTheLargePage() > 0.02 }
        shot("x-9-large")
        back()
        waitUntilGone("Page 1, large")
    }

    @Test
    fun aReceiptIsCorrectedOnItsOwnScreenToo() {
        receipt()
        tap("Receipt · Sample Mart · 18 Dec 2026")
        waitFor("Smart insights")
        shot("x-a-insights")
        ui.onNodeWithText("Correct total or currency").performScrollTo()
        tap("Correct total or currency")
        waitFor("Counted as PHP 24.80")
        type("Shop", "Sample Mart West")
        type("Total", "1,024.80")
        tap("Save")
        waitUntilGone("Counted as")
        waitFor("Receipt · Sample Mart West · 18 Dec 2026")
        waitFor("PHP 1,024.80")
        shot("x-b-corrected")
    }

    /** A receipt whose currency was misread splits the report, which says so and where to change it. */
    @Test
    fun aMisreadCurrencyIsPointedOut() {
        receipt()
        save("SAMPLE POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 12/12/2026", "TOTAL AMOUNT DUE £654.32")
        // Receipts alone lead there as well.
        ui.onAllNodes(button("Receipt")).onFirst().performClick()
        tap("Make a report")
        waitFor("Check what was read")
        waitFor("Preview of page 2 of 2")
        waitFor("GBP and PHP can't be added up, so each gets its own page. If a currency was misread, tap that one to change it.")
        shot("x-e-split")
        scrollTo("Sample Power Co.")
        tap("Sample Power Co.")
        waitFor("Counted as GBP 654.32")
        shot("x-f-currency")
        tap("Currency: GBP")
        tap("PHP")
        waitFor("Counted as PHP 654.32")
        tap("Save")
        waitUntilGone("Counted as")
        waitFor("Preview of page 1 of 1")
        waitFor("2 documents · PHP 679.12")
        assertFalse(shown("can't be added up"))
    }

    @Test
    fun datesAreCorrectedRemovedAndAdded() {
        save(
            "SAMPLE POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 12/12/2026", "Due date : 01/19/2099", "Disconnection date : 02/11/2099",
            "Period To : 12/12/2026", "Period From : 1/12/2026", "TOTAL AMOUNT DUE 654.32",
        )
        tap("Invoice · Sample Power Co. · 12 Dec 2026")
        waitFor("Smart insights")
        waitFor("Due 19 Jan 2099")
        waitFor("Disconnection 11 Feb 2099")
        waitFor("Hard to read. Is this date right?")
        shot("x-g-dates")
        assertFalse("not in the way", shown("Period to 12 Dec 2026"))
        tap("Show 1 more date")
        waitFor("Period to 12 Dec 2026")
        shot("x-h-all")
        tap("Show fewer dates")
        waitUntilGone("Period to 12 Dec 2026")

        // One with a reminder: that moves along.
        ui.onAllNodes(button("Remind me")).onFirst().performScrollTo().performClick()
        waitFor("Reminder set")
        assertEquals(1, app.alarms.set.size)
        tap("Due 19 Jan 2099")
        waitFor("What it is")
        shot("x-i-correct")
        ui.activityRule.scenario.recreate()
        waitFor("What it is")
        waitFor("19 Jan 2099")
        waitFor("Correct it")
        tap("Expires")
        tap("Save")
        waitUntilGone("What it is")
        waitFor("Expires 19 Jan 2099")
        waitUntil("it is stored") { runBlocking { repository.observeAllReminders().first() }.singleOrNull()?.reminder?.message?.startsWith("Expires 19 Jan 2099") == true }
        assertEquals(1, app.alarms.set.size)

        tap("Expires 19 Jan 2099")
        tap("Remove this date")
        waitUntilGone("Expires 19 Jan 2099")
        waitUntil("it is stored") { app.alarms.set.isEmpty() }

        // Looked at and found right.
        tap("Period from 12 Nov 2026")
        waitFor("This one was hard to read. Compare it with the scan.")
        shot("x-j-unsure")
        tap("Save")
        waitUntilGone("Hard to read. Is this date right?")

        tap("Add a date")
        waitFor("What it is")
        tap("Other date")
        tap("Save")
        waitUntilGone("What it is")
        waitUntil("it is stored") { runBlocking { repository.getDocument(1) }?.dateEdits.orEmpty().count { it == ';' } == 2 }
        // Back changes nothing.
        tap("Disconnection 11 Feb 2099")
        waitFor("What it is")
        back()
        waitUntilGone("What it is")
        waitFor("Disconnection 11 Feb 2099")
    }

    @Test
    fun saysSoWhileThereIsNothing() {
        waitFor("No scans yet")
        // The panel only shows above invoices, so this can only be seen after deleting the last one while it is open.
        val id = bill()
        open()
        runBlocking { repository.deleteDocument(id) }
        waitFor("No receipts or invoices yet.")
        ui.onNodeWithText("Download").assertDoesNotExist()
        shot("x-c-empty")
    }

    @Test
    fun sendsTheReportToTheComputer() {
        receipt()
        open()
        waitFor("Preview of page 1 of 1")
        tap("Computer")
        waitFor("Open or print it there")
        waitFor("Scan QR code on computer")
        shot("x-d-computer")
    }

    private fun readable(text: String, where: String) {
        val laidOut = mutableListOf<TextLayoutResult>()
        ui.onAllNodes(hasText(text), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
        val name = laidOut.single()
        assertTrue("$text is cut off on $where", name.size.width >= name.multiParagraph.maxIntrinsicWidth)
    }

    @Test
    fun datesFitEveryScreen() {
        save(
            "SAMPLE POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 12/12/2026", "Due date : 01/19/2099", "Disconnection date : 02/11/2099",
            "Period To : 12/12/2026", "Period From : 1/12/2026", "TOTAL AMOUNT DUE £654.32",
        )
        tap("Invoice · Sample Power Co. · 12 Dec 2026")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 2f, "w360dp-h640dp-port" to 1.5f, "w740dp-h360dp-land" to 1f, "w568dp-h320dp-land" to 1.5f, "w800dp-h1280dp-port" to 1f)) {
            val where = "$screen-$letters"
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Add pages")
            for (text in listOf("Smart insights", "Disconnection 11 Feb 2099", "Add a date")) {
                scrollTo(text)
                shot("z-$where-${text.take(3)}")
            }
            readable("Add a date", where)
            readable(if (shown("Show 1 more date")) "Show 1 more date" else "Show 1 more", where)
            readable(if (shown("Correct it")) "Correct it" else "Correct total or currency", where)
            readable("Remind me", where)
            ui.onNodeWithText("Disconnection 11 Feb 2099").performScrollTo().performClick()
            waitFor("What it is")
            shot("z-$where-x")
            readable("Save", where)
            ui.onNodeWithText("Remove this date").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Disconnection").performScrollTo().assertIsDisplayed()
            readable("Disconnection", where)
            shot("z-$where-y")
            back()
            waitUntilGone("What it is")
        }
    }

    /** Small phones, large letters and phones on their side: all of it must be reached and read. */
    @Test
    fun everythingFitsEveryScreen() {
        bill()
        receipt()
        waitFor("Receipt · Sample Mart · 18 Dec 2026")
        ui.onAllNodes(button("Invoice")).onFirst().performClick()
        tap("Make a report")
        for ((screen, letters) in listOf(
            "w360dp-h780dp-port" to 1f, "w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 2f, "w360dp-h640dp-port" to 1.5f,
            "w411dp-h891dp-port" to 1.3f, "w740dp-h360dp-land" to 1f, "w568dp-h320dp-land" to 1.5f, "w800dp-h1280dp-port" to 1f,
        )) {
            val where = "$screen-$letters"
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            // The list is still where it was before the phone was turned.
            waitUntil("the report is back on $where") { shown("Title") || shown("Check what was read") }
            scrollTo("Preview of page 1 of 1")
            waitFor("Preview of page 1 of 1")
            shot("y-$where-1")
            for (name in listOf("Download", "Computer", "Share")) {
                ui.onNodeWithText(name).assertIsDisplayed()
                readable(name, where)
            }
            scrollTo("City Power Co.")
            readable("PHP 2,345.67", where)
            shot("y-$where-2")
            ui.onNodeWithText("City Power Co.").performClick()
            waitFor("Counted as PHP 2,345.67")
            shot("y-$where-3")
            readable("Save", where)
            ui.onAllNodes(hasText("Save")).onLast().assertIsDisplayed()
            for (name in listOf("Total", "Date", "Receipt")) ui.onAllNodes(hasText(name)).onLast().performScrollTo().assertIsDisplayed()
            tap("10 Dec 2026")
            waitFor("Use it")
            shot("y-$where-4")
            for (name in listOf("Cancel", "Use it")) ui.onAllNodes(hasText(name)).onLast().assertIsDisplayed().fetchSemanticsNode().let { assertEquals("$name is cut off on $where", it.size.width.toFloat(), it.boundsInRoot.width, 1f) }
            tap("Cancel")
            tap("Back")
            waitUntilGone("Counted as")
        }
    }
}
