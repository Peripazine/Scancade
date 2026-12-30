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
        shot("ls-0-home")
        press("Large sheet")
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
        waitFor("Drag the corners and sides onto the page")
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
        press("Large sheet")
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
        press("Large sheet")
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
        press("Large sheet")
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

    /** Scancade's camera is held over this place of the sheet, and has been for a moment. */
    private fun hold(x: Double, y: Double, looks: Int = 1) {
        app.camera.sees = file(sheet.Shot(x, y, 0.5).take())
        repeat(looks) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(150))
            app.camera.look()
            ui.waitForIdle()
        }
    }

    /** Moves on in small steps until the next photo is taken by itself. */
    private fun sweep(x: Double, y: Double, dx: Double, dy: Double, photos: Int): Pair<Double, Double> {
        var at = x to y
        repeat(60) {
            at = at.first + dx to at.second + dy
            hold(at.first, at.second)
            if (ui.onAllNodes(hasText("Hold still for a moment...")).fetchSemanticsNodes().isNotEmpty()) {
                if (photos == 2) shot("sw-3-hold")
                hold(at.first, at.second, looks = 4)
                waitUntil("photo $photos is taken") { photosLeft() == photos }
                waitFor("$photos photos")
                return at
            }
        }
        throw AssertionError("no photo $photos was taken on the way from $x, $y")
    }

    /** The other way: the camera is moved over the sheet and takes the photos by itself. */
    @Test
    fun sweepsOverTheSheet() {
        press("Large sheet")
        waitFor("For posters, plans and drawings")
        app.camera.sees = file(sheet.Shot(0.27, 0.27, 0.5).take())
        press("Guided sweep")
        waitFor("Hold the phone flat above the sheet")
        shot("sw-0-tips")
        press("Got it")
        hold(0.27, 0.27, looks = 3)
        waitFor("Point at a corner of the sheet and tap the button")
        shot("sw-1-start")
        assertEquals("nothing is taken before the button is pressed", 0, photosLeft())
        press("Take photo")
        waitUntil("the first photo") { photosLeft() == 1 }
        hold(0.30, 0.27)
        waitFor("Go on slowly, row by row")
        shot("sw-2-first")
        val (right, _) = sweep(0.30, 0.27, 0.01, 0.0, photos = 2)
        val (_, down) = sweep(right, 0.27, 0.0, 0.008, photos = 3)
        shot("sw-4-three")
        val (left, _) = sweep(right, down, -0.01, 0.0, photos = 4)
        hold(0.3, down)
        waitUntil("they are looked at") { ui.onAllNodes(hasContentDescription("4 parts are photographed")).fetchSemanticsNodes().isNotEmpty() }
        shot("sw-5-four")
        // The last one is taken back, and nothing more is taken until the button is pressed.
        press("Delete photo 4")
        waitFor("Paused. Tap the button to go on.")
        waitFor("3 photos")
        hold(left, down, looks = 5)
        assertEquals(3, photosLeft())
        shot("sw-6-paused")
        press("Take photo")
        hold(left, down, looks = 5)
        waitUntil("it is taken again") { photosLeft() == 4 }
        press("Done")
        waitFor("4 photos fit together")
        shot("sw-7-sheet")
        assertEquals("the camera is closed", app.camera.opened, app.camera.closed)
        // The tips were read. It goes on from where the photos are.
        app.camera.sees = file(sheet.Shot(right, down, 0.5).take())
        press("Guided sweep")
        hold(right, down, looks = 3)
        waitFor("Go on slowly, row by row")
        assertEquals(0, ui.onAllNodes(hasText("Got it")).fetchSemanticsNodes().size)
        shot("sw-8-again")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("4 photos fit together")
        press("Join 4")
        waitFor("Photo of the page")
        waitUntil("it has been looked at") { app.reader.photosSeen >= 1 }
        press("Next")
        waitFor("Preview with Magic color")
        press("Save")
        waitFor("Add pages")
        val (w, h) = ImageProcessor.sizeOf(saved().single().single().imagePath)!!
        assertTrue("$w x $h", w > 1000 && h > 1000)
        assertEquals(0, photosLeft())
    }

    @Test
    fun sweepSaysWhatIsWrong() {
        app.container.settings.knowsSweep = true
        press("Large sheet")
        app.camera.sees = file(sheet.Shot(0.27, 0.27, 0.5).take())
        press("Guided sweep")
        hold(0.27, 0.27, looks = 2)
        press("Take photo")
        waitUntil("the first photo") { photosLeft() == 1 }
        hold(0.27, 0.27)
        hold(0.33, 0.27)
        hold(0.39, 0.27)
        waitFor("Slower, so that the photos get sharp")
        shot("sw-w-fast")
        app.camera.sees = file(MadeUpSheet(seed = 7).Shot(0.6, 0.6, 0.5).take())
        repeat(3) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(150))
            app.camera.look()
        }
        waitFor("Where is this?")
        shot("sw-w-lost")
        hold(0.27, 0.27, looks = 3)
        waitFor("Go on slowly, row by row")
        // A photo that fails: it says why, and stops.
        app.camera.photoFails = true
        var x = 0.27
        while (ui.onAllNodes(hasText("The photo could not be taken", substring = true)).fetchSemanticsNodes().isEmpty()) {
            x += 0.01
            assertTrue("no photo was tried", x < 0.7)
            hold(x, 0.27)
            if (ui.onAllNodes(hasText("Hold still for a moment...")).fetchSemanticsNodes().isNotEmpty()) hold(x, 0.27, looks = 3)
        }
        shot("sw-w-failed")
        hold(x, 0.27, looks = 4)
        assertEquals(1, photosLeft())
        app.camera.photoFails = false
        press("Take photo")
        hold(x, 0.27, looks = 4)
        waitUntil("the second photo") { photosLeft() == 2 }
        // The phone is turned: it looks at the photos again and finds its way by itself.
        ui.activityRule.scenario.recreate()
        waitFor("2 photos")
        waitUntil("it knows its way") {
            hold(x, 0.27)
            ui.onAllNodes(hasText("Go on slowly, row by row", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, photosLeft())
        press("Done")
        waitFor("2 photos fit together")
    }

    /** Its photos only fit together if all of them are the same way up. */
    @Test
    fun aSweepGoesOnTheWayItBegan() {
        app.container.settings.knowsSweep = true
        hold(0, raised = 5)
        press("Large sheet")
        app.camera.sees = file(sheet.Shot(0.27, 0.27, 0.5).take())
        press("Guided sweep")
        hold(0, raised = 5)
        press("Turn")
        assertEquals(1, app.camera.held)
        app.camera.sees = file(sheet.Shot(0.27, 0.27, 0.5, w = 1200, h = 900).take())
        repeat(2) { ShadowSystemClock.advanceBy(Duration.ofMillis(150)); app.camera.look() }
        press("Take photo")
        waitUntil("the first photo") { photosLeft() == 1 }
        repeat(3) { ShadowSystemClock.advanceBy(Duration.ofMillis(150)); app.camera.look() }
        waitFor("Go on slowly, row by row")
        shot("sw-w-turned")
        assertTrue(ui.onAllNodes(hasText("Turn")).fetchSemanticsNodes().isEmpty())
        hold(0)
        assertEquals(1, app.camera.held)
        // Also later on, and for as long as there is a photo.
        press("Done")
        waitFor("Guided sweep")
        press("Guided sweep")
        waitFor("1 photo")
        hold(0)
        waitUntil("it is as before") { app.camera.held == 1 }
        press("Delete photo 1")
        waitUntil("it is gone") { photosLeft() == 0 }
        hold(0)
        assertEquals(0, app.camera.held)
    }

    /** Such as one that got blurred. It is taken once more when the camera comes by again. */
    @Test
    fun sweepTakesAMisfitOnceMore() {
        app.container.settings.knowsSweep = true
        press("Large sheet")
        app.camera.sees = file(sheet.Shot(0.27, 0.27, 0.5).take())
        press("Guided sweep")
        hold(0.27, 0.27, looks = 2)
        press("Take photo")
        waitUntil("the first photo") { photosLeft() == 1 }
        // The camera is over the second place, but its photo shows something else.
        app.camera.photoTakesLong = true
        var x = 0.27
        while (ui.onAllNodes(hasText("Hold still for a moment...")).fetchSemanticsNodes().isEmpty()) {
            x += 0.01
            hold(x, 0.27)
        }
        hold(x, 0.27, looks = 4)
        val right = app.camera.sees
        app.camera.sees = file(MadeUpSheet(seed = 5).four()[3].take())
        app.camera.finishPhoto()
        app.camera.photoTakesLong = false
        app.camera.sees = right
        waitUntil("the second photo") { photosLeft() == 2 }
        // Already on its way when that is found out.
        val far = x + 0.27
        waitUntil("it doesn't fit") {
            x = minOf(x + 0.01, far)
            if (photosLeft() == 2) hold(x, 0.27)
            // If it is found out soon enough, the camera is still there and takes it at once.
            photosLeft() == 3 || ui.onAllNodes(hasText("Photo 2 doesn't fit the others", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        shot("sw-w-misfit")
        waitUntil("it is taken once more") {
            if (photosLeft() == 2 && ui.onAllNodes(hasText("Hold still for a moment...")).fetchSemanticsNodes().isEmpty()) x -= 0.01
            if (photosLeft() == 2) hold(x, 0.27)
            photosLeft() == 3
        }
        press("Done")
        waitFor("Photo 2 doesn't fit")
        press("Photo 2, doesn't fit")
        press("Remove")
        waitFor("2 photos fit together")
    }

    @Test
    fun sweepFitsEveryScreen() {
        press("Large sheet")
        for ((screen, letters) in screens) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Take photo")
            val where = "$screen-$letters"
            readable("Guided sweep", where)
            app.container.settings.knowsSweep = false
            app.camera.shape = if ("land" in screen) 4 / 3f else 3 / 4f
            val shape = if ("land" in screen) 1200 to 900 else 900 to 1200
            app.camera.sees = file(sheet.Shot(0.3, 0.3, 0.5, w = shape.first, h = shape.second).take())
            ui.onAllNodes(hasText("Guided sweep"), useUnmergedTree = true).onLast().let { try { it.performScrollTo() } catch (_: AssertionError) { } }
            press("Guided sweep")
            waitFor("Hold the phone flat above the sheet")
            shot("z-sw-$where-0")
            readable("Got it", where)
            press("Got it")
            repeat(2) { ShadowSystemClock.advanceBy(Duration.ofMillis(150)); app.camera.look() }
            press("Take photo")
            waitUntil("a photo") { photosLeft() == 1 }
            repeat(2) { ShadowSystemClock.advanceBy(Duration.ofMillis(150)); app.camera.look() }
            waitFor("Go on slowly, row by row")
            shot("z-sw-$where-1")
            for (button in listOf("Stop auto capture", "Delete photo 1", "Tips", "Back")) ui.onNode(hasContentDescription(button).or(hasText(button))).assertIsDisplayed()
            readable("Done", where)
            press("Delete photo 1")
            waitUntil("it is gone") { photosLeft() == 0 }
            press("Back")
            waitFor("For posters, plans and drawings")
        }
    }

    @Test
    fun staysWhenThePhoneIsTurned() {
        press("Large sheet")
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
        waitFor("Drag the corners and sides onto the page")
    }
}
