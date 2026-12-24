package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.MadeUpSheet
import com.scancade.scanner.imaging.Pixels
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

/** Joins photos of a made-up poster, from the home screen to the saved scan. */
@RunWith(AndroidJUnit4::class)
class LargeSheetFlowTest : ScreenTest() {

    private val sheet = MadeUpSheet()

    /** Not so soon after the last tap that it could be the second half of a double one. */
    private fun press(text: String) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap(text)
    }

    private fun file(photo: Pixels): File = File.createTempFile("part", ".jpg").also {
        ImageProcessor.save(Bitmap.createBitmap(photo.argb, photo.w, photo.h, Bitmap.Config.ARGB_8888), it)
    }

    private fun answer(photos: List<File>) {
        waitUntil("the gallery opens") { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        assertEquals("image/*", request.intent.type)
        val result = Intent()
        if (photos.isNotEmpty()) result.clipData = ClipData.newRawUri("photos", Uri.fromFile(photos[0])).apply {
            photos.drop(1).forEach { addItem(ClipData.Item(Uri.fromFile(it))) }
        }
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, result) }
        ui.waitForIdle()
    }

    private fun camera(photo: File?) {
        waitUntil("the camera opens") { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, request.intent.action)
        photo?.copyTo(File(request.intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)!!.path!!), overwrite = true)
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, if (photo != null) Activity.RESULT_OK else Activity.RESULT_CANCELED, null) }
        ui.waitForIdle()
    }

    private fun photosLeft() = File(app.cacheDir, "camera").listFiles().orEmpty().size

    private fun saved() = runBlocking {
        repository.observeLibrary("").first().map { it.document }.also { repository.processing.first { it.isEmpty() } }.map { repository.getPages(it.id) }
    }

    @Test
    fun joinsPhotosFromTheGallery() {
        waitFor("Large sheet")
        shot("ls-0-home")
        press("Start")
        waitFor("For posters, plans and drawings")
        shot("ls-1-start")
        val photos = sheet.four().mapIndexed { i, shot -> file(shot.take(i)) }
        press("Gallery")
        answer(photos)
        waitFor("4 photos fit together")
        shot("ls-2-four")
        press("Photo 2")
        shot("ls-3-second")
        press("Join 4")
        waitFor("Drag the yellow corners onto the page")
        waitFor("Photo of the page")
        waitUntil("it has been looked at") { app.reader.photosSeen >= 1 }
        shot("ls-4-crop")
        // Back to the parts, and the same again.
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("4 photos fit together")
        assertEquals("the joined picture is gone, its parts are not", 4, photosLeft())
        press("Join 4")
        waitUntil("it has been looked at again") { app.reader.photosSeen >= 2 }
        press("Next")
        waitFor("Preview with Magic color")
        press("Save")
        waitFor("Add pages")
        val page = saved().single().single()
        val (w, h) = ImageProcessor.sizeOf(page.imagePath)!!
        assertTrue("$w x $h", w > 1200 && h > 1600)
        assertEquals(0, photosLeft())
        assertTrue("the user's own photos stay", photos.all { it.exists() })
    }

    @Test
    fun saysWhichPhotoDoesNotFit() {
        press("Start")
        val shots = sheet.four()
        press("Take photo")
        camera(file(shots[0].take()))
        waitFor("Now the part beside it")
        press("Take photo")
        camera(file(MadeUpSheet(seed = 5).four()[3].take()))
        waitFor("Photo 2 doesn't fit")
        shot("ls-5-misfit")
        press("Remove")
        waitFor("Now the part beside it")
        press("Take photo")
        camera(null)
        waitFor("Now the part beside it")
        press("Take photo")
        camera(file(shots[1].take()))
        waitFor("2 photos fit together")
        press("Gallery")
        answer(listOf(File.createTempFile("broken", ".jpg").apply { writeText("not a picture") }))
        waitFor("2 photos fit together")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Its 2 photos aren't kept")
        shot("ls-6-leave")
        press("Stay")
        waitFor("2 photos fit together")
        press("Back")
        press("Leave")
        waitFor("No scans yet")
        assertEquals(0, photosLeft())
        assertEquals(0, saved().size)
    }

    /** The whole word can be read, also after scrolling to it. */
    private fun readable(text: String, where: String) {
        val node = ui.onAllNodes(hasText(text), useUnmergedTree = true).onLast()
        try { node.performScrollTo() } catch (_: AssertionError) { } // Where everything fits, nothing scrolls.
        node.assertIsDisplayed()
        val laidOut = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
        val drawn = laidOut.single()
        assertTrue("$text is cut off on $where", drawn.size.width >= drawn.multiParagraph.maxIntrinsicWidth)
        val seen = node.fetchSemanticsNode()
        assertEquals("all of $text is on $where", seen.size.height.toFloat(), seen.boundsInRoot.height, 1f)
    }

    private val screens = listOf(
        "w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 2f, "w360dp-h640dp-port" to 1.5f, "w411dp-h891dp-port" to 1f,
        "w568dp-h320dp-land" to 1.5f, "w740dp-h360dp-land" to 1f, "w800dp-h1280dp-port" to 1f,
    )

    private fun onEveryScreen(check: (String) -> Unit) {
        for ((screen, letters) in screens) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Take photo")
            check("$screen-$letters")
        }
    }

    @Test
    fun everythingFitsEveryScreen() {
        press("Start")
        onEveryScreen { where ->
            waitFor("For posters, plans and drawings")
            shot("z-ls-$where-0")
            for (text in listOf("Gallery", "Take photo")) readable(text, where)
            ui.onNode(hasText("Even light is best", substring = true)).performScrollTo().assertIsDisplayed()
        }
        press("Gallery")
        answer(sheet.four().map { file(it.take()) })
        waitFor("4 photos fit together")
        onEveryScreen { where ->
            waitFor("4 photos fit together")
            shot("z-ls-$where-1")
            for (text in listOf("Gallery", "Take photo", "Remove", "Join 4")) readable(text, where)
            for (n in 1..4) ui.onNode(hasContentDescription("Photo $n")).performScrollTo().assertIsDisplayed()
        }
    }

    /** Scancade's own camera says what to do next, and doesn't look for a page: there is no whole one to be seen. */
    @Test
    fun usesScancadesOwnCamera() {
        app.container.settings.setLiveCamera(true)
        val shots = sheet.four()
        press("Start")
        app.camera.sees = file(shots[0].take())
        press("Take photo")
        waitFor("Start with a corner of the sheet")
        app.camera.look(3)
        ui.waitForIdle()
        shot("ls-7-camera")
        for (absent in listOf("Corners on", "Corners off")) assertEquals(0, ui.onAllNodes(hasText(absent)).fetchSemanticsNodes().size)
        assertEquals(0, ui.onAllNodes(hasContentDescription("Corners of the page")).fetchSemanticsNodes().size)
        press("Take photo")
        waitFor("Now the part beside it")
        app.camera.sees = file(shots[1].take())
        press("Take photo")
        waitFor("Show the next part, and a third of the last photo")
        press("Take photo")
        waitFor("2 photos fit together")
        // Closing the camera goes back to the sheet, not out of it.
        press("Take photo")
        waitFor("Show the next part")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("2 photos fit together")
        assertEquals("every camera is closed again", app.camera.opened, app.camera.closed)
        assertEquals(2, photosLeft())
        // The settings for ordinary scans are as before.
        assertTrue(app.container.settings.liveCorners.value)
    }

    @Test
    fun staysWhenThePhoneIsTurned() {
        press("Start")
        press("Gallery")
        answer(sheet.four().take(3).map { file(it.take()) })
        waitFor("3 photos fit together")
        ui.activityRule.scenario.recreate()
        waitFor("3 photos fit together")
        assertEquals(3, photosLeft())
        press("Join 3")
        waitFor("Photo of the page")
    }

    @Test
    fun becomesAnotherPageOfAScan() {
        val photos = sheet.four().map { file(it.take()) }
        press("Import")
        answer(photos.take(1))
        waitFor("Photo of the page")
        waitUntil("it has been looked at") { app.reader.photosSeen >= 1 }
        press("Next")
        waitFor("Preview with Magic color")
        press("Save")
        waitFor("Add pages")
        press("Add pages")
        press("Large sheet")
        press("Gallery")
        answer(photos.drop(2))
        waitFor("2 photos fit together")
        press("Join 2")
        waitUntil("it has been looked at") { app.reader.photosSeen >= 2 }
        press("Next")
        waitFor("Preview with Magic color")
        press("Save")
        waitUntil("it's the second page") { saved().single().size == 2 }
        // An ordinary scan afterwards is not a large sheet any more.
        press("Add pages")
        press("Import photos")
        answer(photos.take(1))
        waitFor("Drag the yellow corners onto the page")
    }
}
