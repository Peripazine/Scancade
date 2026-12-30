package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.Settings
import com.scancade.scanner.imaging.CoveredPage
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.MadeUpWords
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.difference
import com.scancade.scanner.ui.capture.MarkWidth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** Takes a pen off a page, on the way to a new scan and from one that is saved. The page is made up. */
@RunWith(AndroidJUnit4::class)
class ObjectFlowTest : ScreenTest() {

    private val covered = CoveredPage(0.45, 0.4)

    private fun file(photo: Pixels): File = File.createTempFile("pen", ".jpg").also {
        ImageProcessor.save(Bitmap.createBitmap(photo.argb, photo.w, photo.h, Bitmap.Config.ARGB_8888), it, quality = 96)
    }

    private fun press(text: String) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap(text)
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

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun page() = runBlocking {
        val scan = repository.observeLibrary("").first { it.isNotEmpty() }.single().document
        repository.processing.first { it.isEmpty() }
        repository.getPages(scan.id).single()
    }

    private fun pixels(path: String): Pixels {
        val size = ImageProcessor.sizeOf(path)!!
        val small = ImageProcessor.small(path, maxOf(size.first, size.second))
        return Pixels(small.w, small.h, small.pixels)
    }

    /** How dark it still is where the pen was. */
    private fun penLeft(path: String): Double {
        val page = pixels(path)
        return difference(page, Pixels(page.w, page.h, IntArray(page.w * page.h) { -1 })) { u, v -> covered.farFromPen(u, v) < -5 }
    }

    private fun importCovered() {
        waitFor("No scans yet")
        press("Import")
        answer(file(covered.photo()))
        waitFor("Photo of the page")
        waitUntil("the page was looked at") { app.reader.photosSeen >= 1 }
        press("Next")
        waitFor("Something seems to lie on the page")
        shot("ob-1-filter")
    }

    private fun photosLeft() = File(app.cacheDir, "camera").listFiles().orEmpty().map { it.name }

    /** Windows doesn't delete a file while it is read. A phone does, so only these tests have to wait for that. */
    private fun waitUntilNothingIsRead() {
        waitUntil("the page can be saved") { ui.onAllNodes(button("Save")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil("no photo is being read") {
            File(app.cacheDir, "camera").listFiles().orEmpty().all { photo ->
                val other = File(photo.parentFile, "${photo.name}.moved")
                photo.renameTo(other) && other.renameTo(photo)
            }
        }
    }

    @Test
    fun aPenIsGoneFromANewScan() {
        importCovered()
        press("Remove objects from the page")
        waitFor("What is red will be removed")
        shot("ob-2-marked")
        press("Remove")
        waitFor("The page without what was marked")
        shot("ob-3-paper")
        press("Done")
        waitFor("Choose a filter")
        waitUntilGone("Something seems to lie on the page")
        press("Original")
        waitFor("Preview with Original")
        press("Save")
        waitFor("Add pages")
        val left = penLeft(page().imagePath)
        assertTrue("paper is there, but it is still $left dark", left < 60)
        waitUntil("only the page itself is kept") { photosLeft().isEmpty() }
    }

    @Test
    fun aSecondPhotoBringsTheTextBack() {
        importCovered()
        press("Objects")
        waitFor("What is red will be removed")
        press("Remove")
        waitFor("a second photo brings them back")
        // First one in which nothing was moved, then one of something else.
        press("Second photo")
        waitFor("Leave the page where it is")
        shot("ob-4-second")
        press("Gallery")
        answer(file(covered.photo(lean = 2.0, seed = 7)))
        waitFor("it is still in the same place")
        press("Second photo")
        press("Gallery")
        answer(file(CoveredPage(null, seed = 50).photo(seed = 8)))
        waitFor("wasn't recognized")
        shot("ob-5-wrong")
        press("Second photo")
        press("Gallery")
        answer(file(CoveredPage(0.6, 0.85).photo(lean = 3.0, slant = 0.04, light = 0.85, seed = 9)))
        waitFor("comes from the second photo")
        shot("ob-6-text")
        press("Done")
        press("Original")
        waitFor("Preview with Original")
        press("Save")
        waitFor("Add pages")
        val page = pixels(page().imagePath)
        /** How much of the page is ink where the pen was, and beside it. */
        fun ink(where: (Double) -> Boolean): Double {
            val there = page.argb.indices.filter { where(covered.farFromPen((it % page.w + 0.5) / page.w, (it / page.w + 0.5) / page.h)) }
            return there.count { (page.argb[it] shr 8 and 0xFF) < 110 } / there.size.toDouble()
        }
        val (under, beside) = ink { it < -5 } to ink { it in 130.0..200.0 }
        assertTrue("the text is back: $under of it is ink, beside it $beside", under in beside * 0.6..beside * 1.6)
        assertEquals(emptyList<String>(), photosLeft())
    }

    @Test
    fun aSavedPageIsCleanedAndNothingChangesWithoutSaving() {
        app.reader.lines = listOf("CITY POWER CO.", "STATEMENT OF ACCOUNT", "Amount due: PHP 2,345.67")
        val id = runBlocking {
            val scan = app.container.files.newCameraFile().also { file(covered.page()).copyTo(it) }
            repository.createFromScan(listOf(ScannedPage(Uri.fromFile(scan), PageFilter.ORIGINAL)))
        }
        val before = runBlocking { repository.processing.first { it.isEmpty() }; repository.getPages(id).single() }
        press("Invoice · City Power Co.")
        waitFor("Smart insights")
        press("Page 1")
        press("Edit")
        waitFor("Something seems to lie on the page")
        press("Objects")
        waitFor("What is red will be removed")
        press("Remove")
        press("Done")
        waitFor("Choose a filter")
        waitUntilNothingIsRead()
        back()
        waitFor("Save your changes?")
        press("Discard")
        waitFor("Page 1 of 1")
        assertEquals("nothing was changed", before, runBlocking { repository.getPages(id).single() })
        assertEquals(emptyList<String>(), photosLeft())
        press("Edit")
        waitFor("Something seems to lie on the page")
        press("Objects")
        waitFor("What is red will be removed")
        press("Remove")
        press("Done")
        waitFor("Choose a filter")
        waitUntilNothingIsRead()
        press("Save")
        waitFor("Page 1 of 1")
        waitUntil("it is saved") { runBlocking { repository.getPages(id).single().imagePath != before.imagePath } }
        val left = penLeft(runBlocking { repository.getPages(id).single() }.originalPath)
        assertTrue("paper is there, but it is still $left dark", left < 60)
        waitUntil("only the page itself is kept") { photosLeft().isEmpty() }
    }

    @Test
    fun aCutWordIsCompletedAndCanBeLeftAsItWas() {
        val words = MadeUpWords(MadeUpWords.REST + "write the following words in a notebook" + MadeUpWords.REST, 6, 6, 5, 7)
        app.reader.lines = listOf("CITY POWER CO.", "STATEMENT OF ACCOUNT", "Amount due: PHP 2,345.67")
        val id = runBlocking {
            val scan = app.container.files.newCameraFile().also { file(words.page).copyTo(it) }
            repository.createFromScan(listOf(ScannedPage(Uri.fromFile(scan), PageFilter.ORIGINAL)))
        }
        val before = runBlocking { repository.processing.first { it.isEmpty() }; repository.getPages(id).single() }
        app.reader.says = words::readIn
        press("Invoice · City Power Co.")
        waitFor("Smart insights")
        press("Page 1")
        press("Edit")
        waitFor("Choose a filter")
        press("Objects")
        waitUntil("the page can be marked") { ui.onAllNodes(hasContentDescription("The page. What is marked is red.")).fetchSemanticsNodes().isNotEmpty() }
        if (ui.onAllNodes(hasText("What is red will be removed", substring = true)).fetchSemanticsNodes().isNotEmpty()) press("Unmark all")
        waitFor("Paint over what lies on the page")
        val at = ui.onNode(hasContentDescription("The page. What is marked is red.")).fetchSemanticsNode().boundsInRoot
        fun place(x: Int, y: Int) = Offset(at.left + at.width * x / words.w, at.top + at.height * y / words.h)
        // Along its upper and its lower side.
        ui.onRoot().performTouchInput { for (y in listOf(words.top + 14, words.bottom - 14)) swipe(place(words.left + 8, y), place(words.right - 8, y), 200) }
        waitFor("What is red will be removed")
        shot("ob-10-marked")
        press("Remove")
        waitFor("The page without what was marked")
        shot("ob-10-removed")
        waitFor("Check them, and tap one that is wrong")
        val chip = ui.onNode(hasText("notebook"))
        chip.assertIsDisplayed().assertIsOn()
        shot("ob-10-completed")
        /** How dark it is on the screen where the letters were hidden. */
        fun ink(): Double {
            val picture = picture()
            val shown = ui.onNode(hasContentDescription("The page without what was marked")).fetchSemanticsNode().boundsInRoot
            var (sum, n) = 0.0 to 0
            for (y in words.top until words.bottom step 2) for (x in words.left until words.right step 2) {
                sum += 255 - (picture.getPixel((shown.left + shown.width * x / words.w).toInt(), (shown.top + shown.height * y / words.h).toInt()) shr 8 and 255)
                n++
            }
            return sum / n
        }
        val with = ink()
        press("notebook")
        chip.assertIsOff()
        waitUntil("the letters are gone: $with") { ink() < with * 0.6 }
        shot("ob-11-left-out")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w640dp-h360dp-land" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Check them, and tap one that is wrong")
            shot("ob-11-$screen")
            ui.onNode(hasText("notebook")).assertIsOff()
            for (text in listOf("notebook", "Second photo", "Done")) assertReadable(text)
        }
        RuntimeEnvironment.setQualifiers("+w411dp-h891dp-port")
        RuntimeEnvironment.setFontScale(1f)
        ui.activityRule.scenario.recreate()
        waitFor("Check them, and tap one that is wrong")
        press("notebook")
        chip.assertIsOn()
        waitUntil("the letters are back: $with") { ink() > with * 0.95 }
        press("Done")
        waitFor("Choose a filter")
        waitUntilNothingIsRead()
        press("Save")
        waitFor("Page 1 of 1")
        waitUntil("it is saved") { runBlocking { repository.getPages(id).single().imagePath != before.imagePath } }
        val saved = pixels(runBlocking { repository.getPages(id).single() }.originalPath)
        val off = difference(saved, words.clean) { u, v -> u * words.w > words.left && u * words.w < words.right && v * words.h > words.top && v * words.h < words.bottom }
        assertTrue("the word stands there as it did, but it is $off off", off < 40)
    }

    /** How much of the page is shown red, in thousandths. */
    private fun red(name: String): Int {
        val at = ui.onNode(hasContentDescription("The page. What is marked is red.")).fetchSemanticsNode().boundsInRoot
        shot(name)
        val picture = picture()
        var red = 0
        var all = 0
        for (y in at.top.toInt() + 3 until at.bottom.toInt() - 3 step 2) for (x in at.left.toInt() + 3 until at.right.toInt() - 3 step 2) {
            val p = picture.getPixel(x, y)
            if ((p shr 16 and 255) - (p shr 8 and 255) > 60) red++
            all++
        }
        return red * 1000 / all
    }

    @Test
    fun allMarksAreTakenAwayAtOnceAndTheWidthIsChosen() {
        importCovered()
        press("Objects")
        waitFor("What is red will be removed")
        val found = red("ob-8-found")
        press("Unmark all")
        waitFor("Paint over what lies on the page")
        // The pen itself is a little red, too.
        val pen = red("ob-8-none")
        assertTrue("the pen is marked: $found, without the mark $pen", found > pen * 3 + 10)
        ui.onNode(hasText("Unmark all")).assertIsNotEnabled()
        ui.onNode(hasText("Remove")).assertIsNotEnabled()
        press("Undo")
        waitFor("What is red will be removed")
        press("Unmark all")
        waitFor("Paint over what lies on the page")

        fun paint(width: Float, name: String): Int {
            ui.onNode(hasContentDescription("Width of the mark")).performTouchInput { down(center); moveTo(Offset(visibleSize.width * width, centerY)); up() }
            // It shows how wide that is, and then no more.
            shot("$name-size")
            ui.mainClock.advanceTimeBy(1500)
            val at = ui.onNode(hasContentDescription("The page. What is marked is red.")).fetchSemanticsNode().boundsInRoot
            ui.onRoot().performTouchInput { swipe(Offset(at.left + at.width * 0.3f, at.top + at.height * 0.3f), Offset(at.left + at.width * 0.7f, at.top + at.height * 0.3f), 200) }
            waitFor("What is red will be removed")
            return (red(name) - pen).also { press("Unmark all"); waitFor("Paint over what lies on the page") }
        }
        val thin = paint(0.02f, "ob-9-thin")
        val usual = paint(0.47f, "ob-9-usual")
        val wide = paint(0.98f, "ob-9-wide")
        assertTrue("thin $thin, usual $usual, wide $wide", thin in 1..usual / 2 && wide > usual * 2)
        assertEquals("it is remembered", MarkWidth.WIDE, Settings(app).markWidth.value)
    }

    /** The whole word can be seen, and nothing of it is cut off. */
    private fun assertReadable(text: String) {
        val node = ui.onAllNodes(hasText(text), useUnmergedTree = true).onLast()
        node.assertIsDisplayed()
        val laidOut = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
        val drawn = laidOut.single()
        assertTrue("$text is cut off", drawn.size.width >= drawn.multiParagraph.maxIntrinsicWidth)
    }

    @Test
    fun marksArePaintedUndoneAndKept() {
        importCovered()
        press("Objects")
        waitFor("What is red will be removed")
        press("Unmark")
        val at = ui.onNode(hasContentDescription("The page. What is marked is red.")).fetchSemanticsNode().boundsInRoot
        // Over everything, from side to side.
        ui.onRoot().performTouchInput {
            var y = at.top
            while (y < at.bottom) {
                swipe(Offset(at.left + 2, y), Offset(at.right - 2, y), 60)
                y += 24
            }
        }
        waitFor("Paint over what lies on the page")
        // The last strokes went over bare paper, which was no change.
        press("Undo")
        waitFor("What is red will be removed")
        press("Mark")
        ui.onRoot().performTouchInput { swipe(Offset(at.left + 30, at.bottom - 60), Offset(at.right - 30, at.bottom - 90), 200) }
        shot("ob-7-painted")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w640dp-h360dp-land" to 1f, "w800dp-h1200dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("What is red will be removed")
            shot("ob-z-$screen-marked")
            for (control in listOf("Unmark all", "Width of the mark", "Mark", "Unmark", "Remove")) ui.onNode(hasContentDescription(control).or(hasText(control))).assertIsDisplayed()
            press("Remove")
            waitFor("The page without what was marked")
            shot("ob-z-$screen-gone")
            for (text in listOf("Second photo", "Done")) assertReadable(text)
            back()
            waitFor("What is red will be removed")
            back()
            waitFor("Something seems to lie on the page")
            shot("ob-z-$screen-filter")
            press("Objects")
            waitFor("What is red will be removed")
        }
    }
}
