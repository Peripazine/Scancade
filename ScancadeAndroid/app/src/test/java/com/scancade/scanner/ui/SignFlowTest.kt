package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.click
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.PretendDownloads
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.sign.InkDot
import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkPainter
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.Stamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import kotlin.math.sin

/** Signs pages: with a signature that is drawn or taken from a photo, and with stamps. All of them are made up. */
@RunWith(AndroidJUnit4::class)
class SignFlowTest : ScreenTest() {

    private val strokes = listOf(List(80) { InkDot(0.1f + it * 0.006f, 0.3f + 0.1f * sin(it / 5f) * (1 - it / 110f), 0.004f) })
    private val shelf get() = app.container.shelf

    private fun press(text: String) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap(text)
    }

    private fun scan(pages: Int = 1): Long = runBlocking {
        app.reader.lines = listOf("CITY POWER CO.", "STATEMENT OF ACCOUNT", "Amount due: PHP 2,345.67")
        val id = repository.createFromScan(List(pages) { ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 1000, 1400)), PageFilter.ORIGINAL) })
        repository.processing.first { it.isEmpty() }
        id
    }

    private fun page(id: Long, index: Int = 0): PageEntity = runBlocking { repository.getPages(id)[index] }

    private fun openSign() {
        press("Invoice · City Power Co.")
        waitFor("Smart insights")
        press("Sign")
        waitFor("New signature")
    }

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private val pad get() = ui.onAllNodesWithContentDescription("Place to sign").onFirst()
    private val paper get() = ui.onAllNodes(hasContentDescription("The page", substring = true)).onFirst()

    private fun drawSignature() {
        waitFor("Sign here with your finger")
        pad.performTouchInput {
            swipe(percentOffset(0.15f, 0.6f), percentOffset(0.4f, 0.2f), 200)
            swipe(percentOffset(0.4f, 0.2f), percentOffset(0.5f, 0.7f), 200)
            swipe(percentOffset(0.45f, 0.5f), percentOffset(0.85f, 0.45f), 300)
        }
        ui.waitForIdle()
    }

    /** Where the signed page differs from the page as scanned: the middle of it, and how much of the page that is. */
    private fun ink(page: PageEntity): Triple<Float, Float, Float> {
        val (before, after) = SignWork.read(page.originalPath)!! to SignWork.read(page.imagePath)!!
        assertEquals(before.w to before.h, after.w to after.h)
        var n = 0
        var (sumX, sumY) = 0L to 0L
        for (i in before.argb.indices) if (kotlin.math.abs((before.argb[i] shr 8 and 0xFF) - (after.argb[i] shr 8 and 0xFF)) > 70) {
            n++
            sumX += i % before.w
            sumY += i / before.w
        }
        return Triple(sumX / maxOf(n, 1).toFloat() / before.w, sumY / maxOf(n, 1).toFloat() / before.h, n / before.argb.size.toFloat())
    }

    private fun markFiles(id: Long) = app.container.files.folderOf(id).listFiles().orEmpty().filter { it.extension == "png" }
    private fun leftovers() = File(app.cacheDir, "camera").listFiles().orEmpty().map { it.name }

    @Test
    fun drawsASignatureAndPutsItOnAPage() {
        val id = scan()
        openSign()
        waitFor("Add your signature once")
        shot("sg-1-empty")
        press("New signature")
        drawSignature()
        press("Undo")
        shot("sg-2-pad")
        press("Blue")
        press("Save")
        waitFor("Drag it into place")
        shot("sg-3-placed")
        // From the lower right to the middle.
        paper.performTouchInput { swipe(percentOffset(0.68f, 0.82f), percentOffset(0.48f, 0.5f), 300) }
        ui.waitForIdle()
        press("Larger")
        shot("sg-4-moved")
        press("Save")
        waitFor("Smart insights")
        val signed = page(id)
        val (x, y, much) = ink(signed)
        assertTrue("signed at $x, $y", x in 0.35f..0.65f && y in 0.4f..0.62f)
        assertTrue("$much of the page", much in 0.0005f..0.05f)
        assertEquals("the page has a copy of its own", 1, markFiles(id).size)
        assertEquals(1, shelf.marks.value.size)
        assertEquals(emptyList<String>(), leftovers())

        // It is still there, can be moved again and taken off.
        press("Sign")
        waitFor("The page with 1 mark")
        waitFor("Tap one to move it")
        paper.performTouchInput { click(percentOffset(0.48f, 0.5f)) }
        waitFor("Drag it into place")
        press("Take off the page")
        press("Save")
        waitFor("Smart insights")
        val plain = page(id)
        assertEquals("nothing of it is left", plain.originalPath, plain.imagePath)
        assertNull(plain.marks)
        assertEquals(emptyList<File>(), markFiles(id))
        assertEquals("the saved one stays", 1, shelf.marks.value.size)
    }

    private fun signed(id: Long, at: PlacedMark = PlacedMark("", 0.7f, 0.8f, 0.3f, 1f)): PageEntity = runBlocking {
        val picture = Pen.picture(strokes, Stamp.BLACK)!!
        val file = shelf.fileOf(shelf.add(MarkKind.SIGNATURE, "Mine", picture))
        repository.sign(page(id).id, listOf(at.copy(file = file.path, ratio = picture.h / picture.w.toFloat())))
        page(id)
    }

    @Test
    fun aSignatureStaysOnItsPlaceWhateverIsDoneToThePage() {
        val id = scan()
        val first = signed(id)
        val (x, y, much) = ink(first)
        assertEquals(0.7f, x, 0.04f)
        assertEquals(0.8f, y, 0.03f)
        runBlocking { repository.setFilter(first.id, PageFilter.GRAYSCALE) }
        val grey = page(id)
        assertEquals(first.marks, grey.marks)
        assertTrue("it is there with another filter", ink(grey).third > much * 0.8f)
        runBlocking { repository.setFilter(first.id, PageFilter.ORIGINAL) }
        runBlocking { repository.rotate(first.id) }
        val (turnedX, turnedY) = ink(page(id))
        assertEquals(1 - y, turnedX, 0.02f)
        assertEquals(x, turnedY, 0.02f)
        runBlocking { repeat(3) { repository.rotate(first.id) } }
        // Its lower right part only: the signature is further to the left and up in it.
        val part = PageShape(Corners(Spot(0.4f, 0.5f), Spot(1f, 0.5f), Spot(1f, 1f), Spot(0.4f, 1f)), null)
        runBlocking { repository.reshape(first.id, part, PageFilter.ORIGINAL, null) }
        val (cutX, cutY) = ink(page(id))
        assertEquals((x - 0.4f) / 0.6f, cutX, 0.03f)
        assertEquals((y - 0.5f) / 0.5f, cutY, 0.03f)
        // Cut off, it is gone, and so is its picture.
        runBlocking { repository.reshape(first.id, PageShape(Corners(Spot(0f, 0f), Spot(0.2f, 0f), Spot(0.2f, 0.2f), Spot(0f, 0.2f)), null), PageFilter.ORIGINAL, null) }
        assertNull(page(id).marks)
        assertEquals(emptyList<File>(), markFiles(id))
    }

    @Test
    fun aSignedPageKeepsItsSignatureWhenTheSavedOneIsDeleted() {
        val id = scan(pages = 2)
        val first = signed(id)
        shelf.delete(shelf.marks.value.single().id)
        runBlocking { repository.setFilter(first.id, PageFilter.GRAYSCALE) }
        assertTrue(ink(page(id)).third > 0.0005f)
        runBlocking { repository.deletePage(first.id) }
        assertEquals(emptyList<File>(), markFiles(id))
        // One that can't be read leaves everything as it was, instead of a page without it.
        val second = page(id)
        val failed = runCatching { runBlocking { repository.sign(second.id, listOf(PlacedMark(File(app.cacheDir, "gone.png").path, 0.5f, 0.5f, 0.3f, 1f))) } }
        assertTrue(failed.isFailure)
        assertEquals(second, page(id))
        assertEquals(emptyList<File>(), markFiles(id))
    }

    @Test
    fun aSignatureIsTakenFromAPhoto() {
        val id = scan()
        openSign()
        press("New signature")
        waitFor("Sign here with your finger")
        press("From a photo")
        waitFor("Sign on plain white paper")
        press("Gallery")
        answer(noteWithSignature())
        waitFor("What was found in the photo")
        shot("sg-5-photo")
        press("Black")
        press("Save")
        waitFor("Drag it into place")
        press("Save")
        waitFor("Smart insights")
        assertTrue(ink(page(id)).third > 0.0005f)
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun aPhotoWithoutWritingSaysSo() {
        scan()
        openSign()
        press("New signature")
        waitFor("Sign here with your finger")
        press("From a photo")
        press("Gallery")
        answer(file(Pixels(900, 700, IntArray(900 * 700) { 0xFFE6E4DE.toInt() })))
        waitFor("Nothing written was found in this photo")
        waitFor("Sign here with your finger")
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun stampsAPageAndAsksBeforeLosingChanges() {
        val id = scan(pages = 2)
        openSign()
        waitFor("Page 1 of 2")
        press("New stamp")
        waitFor("Words on the stamp")
        press("PAID")
        press("Date")
        waitFor("How the stamp looks")
        shot("sg-6-stamp")
        press("Use it")
        waitFor("Drag it into place")
        press("Next page")
        waitFor("Page 2 of 2")
        waitFor("Add your signature once")
        press("Use PAID")
        waitFor("Drag it into place")
        shot("sg-7-stamped")
        back()
        waitFor("Save your changes?")
        press("Keep editing")
        back()
        waitFor("Save your changes?")
        press("Save")
        waitFor("Smart insights")
        for (i in 0..1) {
            val (x, y, much) = ink(page(id, i))
            assertTrue("page ${i + 1}: $x, $y, $much", x in 0.2f..0.4f && y in 0.75f..0.92f && much > 0.002f)
        }
        // Without changes nobody asks, and thrown away changes leave the page as it was.
        press("Sign")
        waitFor("The page with 1 mark")
        press("Use PAID")
        waitFor("The page with 2 marks")
        press("Undo")
        waitFor("The page with 1 mark")
        press("Use PAID")
        waitFor("The page with 2 marks")
        val before = page(id)
        back()
        press("Discard")
        waitFor("Smart insights")
        assertEquals(before, page(id))
        press("Sign")
        waitFor("The page with 1 mark")
        back()
        waitFor("Smart insights")
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun signaturesAreManagedInSettings() {
        waitFor("No scans yet")
        press("Settings")
        ui.onAllNodes(hasText("Manage signatures")).onFirst().performScrollTo()
        press("Manage signatures")
        waitFor("Draw your signature once")
        shot("sg-8-none")
        press("New signature")
        drawSignature()
        press("Save")
        waitFor("Rename Signature")
        press("New stamp")
        press("APPROVED")
        press("Use it")
        waitFor("Delete APPROVED")
        press("Rename Signature")
        ui.onAllNodes(hasContentDescription("Name")).onFirst().performTextReplacement("Work")
        press("Save")
        waitFor("Rename Work")
        shot("sg-9-managed")
        press("Delete Work")
        waitFor("is deleted for good")
        press("Delete")
        waitUntilGone("Rename Work")
        assertEquals(listOf("APPROVED"), shelf.marks.value.map { it.name })
        // An empty pad can't be saved, and leaving it leaves nothing behind.
        press("New signature")
        waitFor("Sign here with your finger")
        back()
        waitFor("Delete APPROVED")
        assertEquals(1, shelf.marks.value.size)
    }

    @Test
    fun signaturesAreDownloadedForOtherApps() {
        val phone = PretendDownloads.install()
        val drawn = Pen.picture(strokes, Stamp.BLUE)!!
        shelf.add(MarkKind.SIGNATURE, "Mine: A/B", drawn)
        shelf.add(Stamp("PAID", Stamp.GREEN))
        waitFor("No scans yet")
        ui.onAllNodes(hasText("Signatures and stamps") and hasClickAction()).onFirst().performScrollTo()
        press("Signatures and stamps")
        waitFor("Download Mine: A/B")
        press("Download Mine: A/B")
        waitFor("Best for putting it on other documents")
        shot("sg-10-download")
        press("Cancel")
        waitUntilGone("JPG, on white")
        assertEquals(emptySet<String>(), phone.seen.keys)
        press("Download Mine: A/B")
        press("PNG, see-through")
        waitFor("is now in Downloads › Scancade")
        shot("sg-11-downloaded")
        press("Download Mine: A/B")
        press("JPG, on white")
        press("Download PAID")
        press("PNG, see-through")
        waitUntil("all three are there") { phone.seen.size == 3 }
        assertEquals(setOf("Mine_ A_B.png", "Mine_ A_B.jpg", "PAID.png"), phone.seen.keys.map { it.substringAfterLast('/') }.toSet())
        fun saved(name: String) = phone.seen.entries.single { it.key.endsWith(name) }.value

        // The PNG is exactly what was drawn. The JPG has white paper around it, and nothing see-through.
        val png = SignWork.read(saved("B.png").path)!!
        assertEquals(drawn.w to drawn.h, png.w to png.h)
        assertTrue(drawn.argb.indices.all { drawn.argb[it] ushr 24 == png.argb[it] ushr 24 })
        val jpg = SignWork.read(saved("B.jpg").path)!!
        assertTrue(jpg.argb.all { it ushr 24 == 0xFF } && jpg.w > drawn.w && jpg.h > drawn.h)
        for (corner in listOf(0, jpg.w - 1, jpg.argb.size - 1)) assertTrue("white", (0..2).all { jpg.argb[corner] shr (8 * it) and 0xFF > 250 })
        // Both can be taken in again, on another phone or a computer, and look the same.
        for (file in listOf("B.png", "B.jpg")) {
            val again = InkPicker.trimmed(SignWork.inkOf(saved(file).path)!!)!!
            assertEquals("$file has its shape", drawn.h / drawn.w.toFloat(), again.h / again.w.toFloat(), 0.03f)
            val ink = again.argb.filter { it ushr 24 > 240 }
            assertTrue("$file is still blue", ink.size > 200 && ink.count { (it and 0xFF) > (it shr 16 and 0xFF) + 60 } > ink.size * 0.9)
        }
        assertEquals("nothing is left in the app", emptyList<String>(), File(app.cacheDir, "exports").listFiles().orEmpty().map { it.name })
        assertEquals(2, shelf.marks.value.size)
    }

    /** Phones with buttons at the bottom of the screen: the message and the end of the list stay above them. */
    @Test
    fun nothingIsBehindThePhonesOwnButtons() {
        PretendDownloads.install()
        val dp = ui.activity.resources.displayMetrics.density
        val bars = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (24 * dp).toInt(), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (48 * dp).toInt()))
            .build()
        fun gapBelow(text: String): Float {
            val node = ui.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().last()
            return (ui.activity.window.decorView.height - node.boundsInRoot.bottom) / dp
        }
        repeat(6) { shelf.add(MarkKind.SIGNATURE, "Mine $it", Pen.picture(strokes, Stamp.BLUE)!!) }
        waitFor("No scans yet")
        ui.onAllNodes(hasText("Signatures and stamps") and hasClickAction()).onFirst().performScrollTo()
        press("Signatures and stamps")
        waitFor("Download Mine 0")
        ui.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(ui.activity.window.decorView, bars) }
        ui.waitForIdle()
        ui.onAllNodes(hasText("They are kept only on this phone", substring = true)).onFirst().performScrollTo()
        ui.waitForIdle()
        assertTrue("${gapBelow("They are kept only on this phone")}", gapBelow("They are kept only on this phone") >= 48f)
        ui.onAllNodes(hasContentDescription("Download Mine 0")).onFirst().performScrollTo()
        press("Download Mine 0")
        press("PNG, see-through")
        waitFor("is now in Downloads")
        shot("sg-12-bars")
        assertTrue("${gapBelow("is now in Downloads")}", gapBelow("is now in Downloads") >= 48f)
    }

    @Test
    fun aSignatureThatCannotBeSavedSaysSo() {
        val phone = PretendDownloads.install()
        shelf.add(MarkKind.SIGNATURE, "Mine", Pen.picture(strokes, Stamp.BLUE)!!)
        waitFor("No scans yet")
        ui.onAllNodes(hasText("Signatures and stamps") and hasClickAction()).onFirst().performScrollTo()
        press("Signatures and stamps")
        waitFor("Download Mine")
        phone.fullAfter = 0
        press("Download Mine")
        press("JPG, on white")
        waitFor("\"Mine\" could not be saved")
        assertEquals(emptySet<String>(), phone.seen.keys)
        assertTrue(phone.entries.isEmpty())
    }

    @Test
    fun twoFingersAndTheCornerResizeAndTurnIt() {
        val id = scan()
        signed(id, PlacedMark("", 0.5f, 0.5f, 0.4f, 1f))
        openSign()
        waitFor("The page with 1 mark")
        paper.performTouchInput {
            click(center)
        }
        waitFor("Drag it into place")
        paper.performTouchInput {
            down(1, center + Offset(-60f, 0f))
            down(2, center + Offset(60f, 0f))
            for (i in 1..10) {
                moveTo(1, center + Offset(-60f - 4 * i, 0f))
                moveTo(2, center + Offset(60f + 4 * i, 0f))
            }
            up(1)
            up(2)
        }
        ui.waitForIdle()
        press("Turn a little")
        shot("sg-a-turned")
        press("Save")
        waitFor("Smart insights")
        val mark = PlacedMark.read(page(id).marks).single()
        assertEquals("larger", 0.4f * 100 / 60, mark.wide, 0.07f)
        assertEquals(15f, mark.angle, 1f)
        assertEquals(0.5f, mark.x, 0.03f)
    }

    /** The way to it: the buttons beside the others, on the scan and on a page. */
    @Test
    fun theButtonsForItFitOnEveryScreen() {
        scan(pages = 2)
        press("Invoice · City Power Co.")
        waitFor("Smart insights")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w360dp-h780dp-port" to 1f, "w640dp-h360dp-land" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Share")
            shot("sg-y-$screen-scan")
            ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Sign"))
            shot("sg-y-$screen-scan2")
            ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("Page 1"))
            ui.onAllNodes(hasContentDescription("Page 1")).onFirst().performClick()
            waitFor("Delete")
            Thread.sleep(700)
            shot("sg-y-$screen-page")
            back()
        }
    }

    @Test
    fun fitsOnEveryScreen() {
        scan(pages = 2)
        val picture = Pen.picture(strokes, Stamp.BLACK)!!
        shelf.add(MarkKind.SIGNATURE, "Mine", picture)
        shelf.add(Stamp("CONFIDENTIAL", Stamp.RED, dated = true))
        openSign()
        press("Use Mine")
        waitFor("Drag it into place")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w640dp-h360dp-land" to 1f, "w800dp-h1200dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            // What was placed is still there, and still chosen.
            waitFor("The page with 1 mark")
            waitFor("Drag it into place")
            shot("sg-z-$screen-a")
            press("New signature")
            waitFor("Sign here with your finger")
            drawSignature()
            shot("sg-z-$screen-b")
            back()
            waitFor("The page with 1 mark")
            ui.onAllNodes(hasContentDescription("New stamp")).onFirst().performScrollTo()
            press("New stamp")
            waitFor("Words on the stamp")
            shot("sg-z-$screen-c")
            press("Cancel")
            waitUntilGone("Words on the stamp")
            ui.onAllNodes(hasContentDescription("Manage signatures")).onFirst().performScrollTo()
            press("Manage signatures")
            waitFor("Rename Mine")
            shot("sg-z-$screen-d")
            ui.onAllNodes(hasContentDescription("Download Mine")).onFirst().performScrollTo()
            press("Download Mine")
            waitFor("Best for putting it on other documents")
            shot("sg-z-$screen-e")
            press("Cancel")
            waitUntilGone("JPG, on white")
            back()
            waitFor("The page with 1 mark")
        }
    }

    private fun file(photo: Pixels): File = File.createTempFile("note", ".jpg").also {
        ImageProcessor.save(Bitmap.createBitmap(photo.argb, photo.w, photo.h, Bitmap.Config.ARGB_8888), it, quality = 95)
    }

    private fun noteWithSignature(): File {
        val paper = Pixels(1200, 900, IntArray(1200 * 900) { val l = 235 - 40 * (it % 1200) / 1200; 0xFF shl 24 or (l shl 16) or (l shl 8) or (l - 6) })
        val picture = Pen.picture(strokes, Stamp.BLUE)!!
        MarkPainter.paint(paper, picture, PlacedMark("x", 0.5f, 0.5f, 0.6f, picture.h / picture.w.toFloat()))
        return file(paper)
    }

    private fun answer(photo: File) {
        waitUntil("the gallery opens") { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        val result = Intent().apply {
            data = Uri.fromFile(photo)
            clipData = ClipData.newRawUri("photo", Uri.fromFile(photo))
        }
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, result) }
        ui.waitForIdle()
    }
}
