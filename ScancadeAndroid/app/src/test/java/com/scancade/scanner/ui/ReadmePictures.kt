package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.idphoto.Eyes
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Spot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.Random

/**
 * Makes the phone pictures for the README, with made-up documents only. It runs only if SCANCADE_SHOTS says
 * where to put them: readme-home, readme-live, readme-corners, readme-filter, readme-document and readme-idphotos.
 */
@RunWith(AndroidJUnit4::class)
class ReadmePictures : ScreenTest() {

    private val receipt = listOf(
        "SAMPLE MART", "123 Example Street", "OFFICIAL RECEIPT", "Date: December 18, 2026", "Rice 5 kg    $ 9.50", "Eggs, dozen    $ 3.20",
        "Coffee    $ 6.75", "Bread    $ 2.40", "Apples 1 kg    $ 2.95", "TOTAL    $ 24.80", "CASH    $ 30.00", "CHANGE    $ 5.20", "Thank you, come again!",
    )
    private val invoice = listOf(
        "EXAMPLE POWER CO.", "STATEMENT OF ACCOUNT", "Bill date: December 10, 2026", "Due date: January 5, 2099", "Account name: Alex Sample",
        "Contact: alex@example.com", "Energy charge    $ 48.20", "Delivery charge    $ 11.35", "Taxes and fees    $ 4.95", "Amount due: $ 64.50",
    )
    private val notes = listOf(
        "Meeting notes", "Garden club, December 2026", "- order seeds before spring", "- fix the greenhouse door", "- plan the open day",
        "- ask for more volunteers", "Next meeting: bring the budget", "and the list of tools",
    )
    private val card = listOf("SAMPLE CITY LIBRARY", "IDENTIFICATION CARD", "Name: ALEX SAMPLE", "Date of birth: January 1, 2000", "ID No. 0000-1111-2222")

    @Before
    fun onlyWhenAskedFor() = assumeTrue(System.getenv("SCANCADE_SHOTS") != null)

    /** Prints [lines] as on paper, amounts on the right. */
    private fun sheet(lines: List<String>, w: Int, h: Int, size: Float, font: Typeface = Typeface.SANS_SERIF): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { page ->
            val canvas = Canvas(page).apply { drawColor(Color.WHITE) }
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 34, 40); textSize = size; typeface = font }
            val margin = w * 0.1f
            lines.forEachIndexed { i, line ->
                val y = margin + size + i * size * 2.1f
                val (text, amount) = line.split("    ").let { it[0] to it.getOrNull(1) }
                val paint = if (i == 0) Paint(ink).apply { textSize = size * 1.5f; typeface = Typeface.create(font, Typeface.BOLD) } else ink
                canvas.drawText(text, margin, y, paint)
                if (amount != null) canvas.drawText(amount, w - margin - ink.measureText(amount), y, ink)
                if (i == 3 || text.startsWith("TOTAL") || text.startsWith("Taxes")) canvas.drawRect(margin, y + size * 0.6f, w - margin, y + size * 0.6f + 3, ink)
            }
        }

    /** The [page] on a wooden table, seen at an angle, in warm light. */
    private fun onATable(page: Bitmap): File {
        val (w, h) = 1500 to 2000
        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(photo).apply { drawColor(Color.rgb(104, 72, 48)) }
        val random = Random(7)
        val grain = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 260) {
            grain.color = Color.argb(26 + random.nextInt(30), 50, 30, 16)
            val y = random.nextFloat() * h
            canvas.drawRect(0f, y, w.toFloat(), y + 1 + random.nextInt(5), grain)
        }
        for (y in listOf(480f, 1010f, 1560f)) canvas.drawRect(0f, y, w.toFloat(), y + 7, Paint().apply { color = Color.rgb(58, 38, 24) })
        val corners = floatArrayOf(w * .22f, h * .11f, w * .76f, h * .15f, w * .84f, h * .88f, w * .15f, h * .85f)
        val lay = Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, page.width.toFloat(), 0f, page.width.toFloat(), page.height.toFloat(), 0f, page.height.toFloat()), 0, corners, 0, 4) }
        canvas.save()
        canvas.translate(16f, 20f)
        canvas.concat(lay)
        canvas.drawRect(0f, 0f, page.width.toFloat(), page.height.toFloat(), Paint().apply { color = Color.argb(90, 20, 10, 4) })
        canvas.restore()
        canvas.drawBitmap(page, lay, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        canvas.drawColor(Color.argb(40, 255, 190, 110))
        return File.createTempFile("photo", ".jpg").also { ImageProcessor.save(photo, it) }
    }

    private fun save(text: List<String>, vararg pages: Bitmap) = runBlocking {
        app.reader.lines = text
        repository.createFromScan(pages.map { page ->
            ScannedPage(Uri.fromFile(app.container.files.newCameraFile().also { ImageProcessor.save(page, it) }), PageFilter.ORIGINAL)
        })
        repository.processing.first { it.isEmpty() }
    }

    /** Pictures of pages are loaded in the background. */
    private fun shotWhenLoaded(name: String) {
        repeat(8) { Thread.sleep(250); ui.waitForIdle() }
        shot(name)
    }

    @Test
    fun liveView() {
        waitFor("No scans yet")
        app.container.settings.setLiveCamera(true)
        app.camera.sees = onATable(sheet(receipt, 900, 1500, 42f, Typeface.MONOSPACE))
        tap("Scan")
        waitFor("Point the camera at the page")
        app.camera.look(2)
        waitFor("Page found")
        shotWhenLoaded("readme-live")
    }

    @Test
    fun scanning() {
        waitFor("No scans yet")
        app.reader.lines = receipt
        val photo = onATable(sheet(receipt, 900, 1500, 42f, Typeface.MONOSPACE))
        tap("Import")
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        ui.runOnUiThread {
            shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, Intent().apply { clipData = ClipData.newRawUri("photos", Uri.fromFile(photo)) })
        }
        waitFor("Drag the corners and sides onto the page")
        waitFor("Photo of the page")
        shotWhenLoaded("readme-corners")
        tap("Next")
        waitFor("Preview with Magic color")
        shotWhenLoaded("readme-filter")
    }

    @Test
    fun idPhotos() {
        app.eyes = Eyes(Spot(0.5f, 0.36f), 0.16f)
        app.container.settings.setSheetPlan(SheetPlan(PhotoPaper.LETTER, false, mapOf(PhotoSize.TWO to 8, PhotoSize.ONE to 8, PhotoSize.PASSPORT to 4)))
        waitFor("No scans yet")
        tap("ID photos")
        tap("Choose photo")
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        val photo = File.createTempFile("portrait", ".jpg").also { ImageProcessor.save(Pictures.portrait(), it) }
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo))) }
        waitFor("Your photo in the frame")
        tap("Next")
        waitFor("on 1 sheet")
        shotWhenLoaded("readme-idphotos")
    }

    @Test
    fun library() {
        app.hour = 7
        waitFor("No scans yet")
        save(card, Pictures.card())
        save(notes, sheet(notes, 1000, 1300, 48f, Typeface.SERIF))
        save(receipt, sheet(receipt, 900, 1500, 42f, Typeface.MONOSPACE))
        save(invoice, sheet(invoice, 1000, 1414, 40f), sheet(listOf("DETAILS", "Meter reading    4821", "Previous reading    4610", "Used this month    211"), 1000, 1414, 40f))
        val bill = hasText("Example Power", substring = true) and hasClickAction()
        ui.waitUntil("the bill is listed", 20_000) { ui.onAllNodes(bill).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(bill).onFirst().performClick()
        waitFor("Smart insights")
        shotWhenLoaded("readme-document")
        tap("Remind me")
        waitFor("Reminder set")
        tap("Back")
        waitFor("Your scans")
        shotWhenLoaded("readme-home")
    }
}
