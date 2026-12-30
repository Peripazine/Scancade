package com.scancade.scanner.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.provider.MediaStore
import android.view.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PhotoQuality
import com.scancade.scanner.data.PictureSize
import com.scancade.scanner.data.Settings
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ui.capture.CameraUse
import com.scancade.scanner.ui.capture.LiveCamera
import com.scancade.scanner.ui.capture.PhoneCamera
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import java.util.Collections

/** Scancade's own camera, with the page's corners drawn on what it sees. The tests play the camera. */
@RunWith(AndroidJUnit4::class)
class LiveCameraTest : ScreenTest() {

    private val camera get() = app.camera
    private val found = "Page found. Hold still and take the photo."
    private val outline = "Corners of the page"

    @Before
    fun useTheLiveView() {
        app.container.settings.setLiveCamera(true)
        camera.sees = Pictures.photo(File.createTempFile("scene", ".jpg"))
    }

    /** The same page as somebody sees it who holds the phone sideways: smaller, and with more of the table on both sides. */
    private fun sideways(): File {
        val upright = BitmapFactory.decodeFile(camera.sees!!.path)
        val (w, h) = 1280 to 960
        val wide = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val seen = upright.width * h / upright.height
        Canvas(wide).apply {
            drawColor(upright.getPixel(3, upright.height / 2))
            drawBitmap(upright, null, Rect((w - seen) / 2, 0, (w + seen) / 2, h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return File.createTempFile("sideways", ".jpg").also { file -> file.outputStream().use { wide.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
    }

    private fun savedPages() = runBlocking {
        val doc = repository.observeLibrary("").first().single().document
        repository.processing.first { it.isEmpty() }
        repository.getPages(doc.id)
    }

    private fun nothingLeft() {
        assertEquals("photos left", emptyList<String>(), File(app.cacheDir, "camera").listFiles().orEmpty().map { it.name })
        assertEquals("every camera is closed again", camera.opened, camera.closed)
    }

    private fun openAndFind() {
        tap("Scan")
        waitFor("Point the camera at the page")
        camera.look(2)
        waitFor(found)
    }

    private fun waitUntilSeen(photos: Int) = waitUntil("photo $photos has been looked at") { app.reader.photosSeen >= photos }

    @Test
    fun drawsTheCornersAndTakesTwoPages() {
        tap("Scan")
        waitFor("Point the camera at the page")
        shot("l1-looking")
        camera.look()
        ui.waitForIdle()
        ui.onNodeWithContentDescription(outline).assertDoesNotExist()
        camera.look()
        waitFor(found)
        waitFor(outline)
        shot("l2-found")
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(1)
        shot("l3-corners")
        tap("Next")
        waitFor("Preview with Magic color")
        tap("Add page")
        waitFor("Page 2")
        camera.look(2)
        waitFor(found)
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(2)
        tap("Next")
        tap("Save")
        waitFor("Add pages")
        val pages = savedPages()
        assertEquals(2, pages.size)
        for (page in pages) {
            val (w, h) = ImageProcessor.sizeOf(page.imagePath)!!
            assertTrue("$w x $h", w in 800..1000 && h in 1200..1330)
        }
        assertEquals(2, camera.opened)
        nothingLeft()
    }

    @Test
    fun retakingOpensItAgain() {
        openAndFind()
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(1)
        tap("Retake")
        waitFor("Point the camera at the page")
        tap("Back")
        waitFor("No scans yet")
        nothingLeft()
    }

    @Test
    fun theCornersCanBeSwitchedOff() {
        openAndFind()
        tap("Corners on")
        waitUntilGone(found)
        camera.look(3)
        ui.waitForIdle()
        ui.onNodeWithContentDescription(outline).assertDoesNotExist()
        shot("l4-corners-off")
        // A photo can be taken all the same, and next time they are still off.
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(1)
        tap("Retake")
        waitFor("Corners off")
        tap("Corners off")
        camera.look(2)
        waitFor(found)
    }

    @Test
    fun theLightCanBeSwitchedOn() {
        openAndFind()
        tap("Light off")
        waitFor("Light on")
        assertTrue(camera.lit.value)
        tap("Light on")
        waitFor("Light off")
    }

    @Test
    fun aPhotoThatFailsCanBeTakenAgain() {
        openAndFind()
        camera.photoFails = true
        tap("Take photo")
        waitFor("The photo could not be taken. Try again.")
        camera.photoFails = false
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(1)
        tap("Back")
        waitFor("No scans yet")
        nothingLeft()
    }

    @Test
    fun thePhotoSizeCanBeChosenAndIsRemembered() {
        openAndFind()
        tap("4K · 12 MP")
        waitFor("Photo quality")
        waitFor("HD · 1.6 MP")
        waitFor("4K · 12 MP · usual")
        shot("l7-quality")
        tap("FHD · 2.8 MP")
        waitUntilGone("Photo quality")
        assertEquals("FHD · 2.8 MP", camera.chosen!!.label)
        shot("l8-chosen")
        tap("Back")
        waitFor("No scans yet")
        camera.chosen = null
        scanAgain()
        waitFor("FHD · 2.8 MP")
        assertEquals(PhotoQuality.FULL_HD, camera.chosen!!.quality)
        assertEquals(PhotoQuality.FULL_HD, Settings(app).photoQuality.value)
    }

    /** With 50 MP it can be chosen, and with one size only there is nothing to choose. */
    @Test
    fun onlySizesThatThePhoneHasAreOffered() {
        camera.sizes = listOf(PictureSize(8160, 6120), PictureSize(4080, 3060))
        tap("Scan")
        tap("4K · 12 MP")
        waitFor("Max · 50 MP · slower")
        tap("Max · 50 MP · slower")
        waitFor("Max · 50 MP")
        tap("Back")
        waitFor("No scans yet")
        camera.sizes = listOf(PictureSize(3264, 2448))
        scanAgain()
        waitFor("Point the camera at the page")
        assertEquals("the best it has", "Max · 8 MP", camera.chosen!!.label)
        ui.onNodeWithText("MP", substring = true).assertDoesNotExist()
    }

    /** A second tap right after the first is taken for a mistake. */
    private fun scanAgain() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap("Scan")
    }

    private fun touch(x: Float, y: Float) {
        // What the camera sees is a view of its own, just below the bar at the top.
        ui.onRoot().performTouchInput { click(Offset(width * x, height * y)) }
        ui.waitForIdle()
    }

    @Test
    fun touchingMakesAPlaceSharpAlsoInThePhoto() {
        openAndFind()
        camera.focusTakesLong = true
        touch(0.3f, 0.4f)
        waitFor("Focusing...")
        waitFor("Focus mark")
        shot("l9-focusing")
        camera.finishFocus()
        waitFor("This spot is sharp.")
        shot("l10-sharp")
        assertEquals(0.3f, camera.focused.single().first, 0.02f)
        // Taking the photo makes the same place sharp once more: the phone may have moved since.
        ui.onNodeWithContentDescription("Take photo").performClick()
        waitFor("Focusing. Hold still...")
        ui.onNodeWithContentDescription("Take photo").assertIsNotEnabled()
        assertEquals(2, camera.focused.size)
        assertEquals(camera.focused[0], camera.focused[1])
        camera.finishFocus()
        waitFor("Photo of the page")
        waitUntilSeen(1)
        assertEquals(0, camera.leftFree)
    }

    @Test
    fun touchingASharpPlaceAgainLeavesItToTheCamera() {
        openAndFind()
        touch(0.5f, 0.4f)
        waitFor("This spot is sharp.")
        touch(0.51f, 0.4f)
        waitUntilGone("Focus mark")
        waitFor(found)
        assertEquals(1, camera.leftFree)
        // One that didn't get sharp is tried again instead.
        camera.getsSharp = false
        touch(0.5f, 0.4f)
        waitFor("This spot doesn't get sharp.")
        shot("l11-not-sharp")
        camera.getsSharp = true
        touch(0.5f, 0.4f)
        waitFor("This spot is sharp.")
        assertEquals(1, camera.leftFree)
    }

    @Test
    fun thePageIsMadeSharpBeforeThePhoto() {
        openAndFind()
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(1)
        val (x, y, size) = camera.focused.single()
        assertTrue("in the middle of the page: $x $y", x in 0.3f..0.7f && y in 0.3f..0.7f)
        assertTrue("$size", size in 0.15f..0.5f)
        tap("Retake")
        // If that doesn't work, or no page is seen, the camera decides, and the photo is taken all the same.
        waitFor("Point the camera at the page")
        camera.getsSharp = false
        camera.look(2)
        waitFor(found)
        tap("Take photo")
        waitFor("Photo of the page")
        waitUntilSeen(2)
        assertEquals(1, camera.leftFree)
        tap("Retake")
        waitFor("Point the camera at the page")
        tap("Take photo")
        waitFor("Photo of the page")
        assertEquals(2, camera.focused.size)
    }

    /** A camera that never says whether it is sharp must not keep the user waiting. */
    @Test
    fun waitsOnlyALittleForFocus() {
        openAndFind()
        camera.focusTakesLong = true
        ui.onNodeWithContentDescription("Take photo").performClick()
        waitFor("Focusing. Hold still...")
        ui.mainClock.advanceTimeBy(2500)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2500))
        waitFor("Photo of the page")
        assertEquals(1, camera.leftFree)
    }

    @Test
    fun leavingWhileFocusingLeavesNothingBehind() {
        openAndFind()
        camera.focusTakesLong = true
        ui.onNodeWithContentDescription("Take photo").performClick()
        waitFor("Focusing. Hold still...")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("No scans yet")
        camera.finishFocus()
        ui.waitForIdle()
        nothingLeft()
    }

    @Test
    fun leavingWhileThePhotoIsTakenLeavesNothingBehind() {
        openAndFind()
        camera.photoTakesLong = true
        ui.onNodeWithContentDescription("Take photo").performClick()
        waitFor("Hold still...")
        ui.onNodeWithContentDescription("Take photo", useUnmergedTree = false).assertIsNotEnabled()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("No scans yet")
        camera.finishPhoto()
        ui.waitForIdle()
        ui.onNodeWithText("Drag the corners and sides onto the page").assertDoesNotExist()
        nothingLeft()
    }

    @Test
    fun withoutAUsableCameraThePhonesOwnAppOpens() {
        camera.fails = true
        tap("Scan")
        waitUntil("the camera app opens") { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, shadowOf(ui.activity).nextStartedActivityForResult.intent.action)
    }

    @Test
    fun saysThatAnotherAppHasTheCamera() {
        camera.taken.value = true
        tap("Scan")
        waitFor("Another app is using the camera. Close that app to go on.")
        ui.onNodeWithContentDescription("Take photo").assertIsNotEnabled()
        tap("Back")
        waitFor("No scans yet")
        nothingLeft()
    }

    /** The real thing, as far as it goes without a camera: it says so instead of crashing, and can be closed at any time. */
    @Test
    fun aDeviceWithoutACameraIsToldSo() {
        val problems = Collections.synchronizedList(mutableListOf<Throwable>())
        lateinit var early: LiveCamera
        lateinit var real: LiveCamera
        ui.runOnUiThread {
            early = PhoneCamera.open(ui.activity, ui.activity, CameraUse(), { problems += AssertionError("closed before", it) })
            early.close()
            real = PhoneCamera.open(ui.activity, ui.activity, CameraUse(), { problems += it })
            assertFalse(real.isReady.value)
        }
        ui.waitUntil("it says there is no camera", 30_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            problems.isNotEmpty()
        }
        ui.runOnUiThread {
            real.setLight(true)
            real.close()
            early.close()
        }
        assertEquals("told once: $problems", 1, problems.size)
        assertFalse("$problems", problems.single() is AssertionError)
    }

    @Test
    fun carriesOnAfterThePhoneIsTurned() {
        openAndFind()
        RuntimeEnvironment.setQualifiers("+land")
        ui.activityRule.scenario.recreate()
        waitFor("Point the camera at the page")
        camera.look(2)
        waitFor(found)
        shot("l5-sideways")
        tap("Take photo")
        waitFor("Photo of the page")
        assertEquals(camera.opened, camera.closed)
    }

    /** As in other camera apps: the screen stays as it is, and what is on it turns. */
    @Test
    fun everythingOnTheScreenTurnsWithThePhone() {
        hold(0)
        openAndFind()
        assertEquals(Surface.ROTATION_0, camera.held)
        assertTrue("it can tell how it is held", ui.onAllNodes(button("Turn")).fetchSemanticsNodes().isEmpty())
        shot("t1-upright")
        // What the camera sees is turned upright from now on, so it is wider than tall.
        camera.sees = sideways()
        for ((n, degrees) in listOf(90, 270).withIndex()) {
            hold(degrees)
            assertEquals(if (degrees == 90) Surface.ROTATION_90 else Surface.ROTATION_270, camera.held)
            waitFor("Point the camera at the page")
            camera.look(3)
            waitFor(found)
            shot("t${n + 2}-turned-$degrees")
            val words = ui.onNode(hasText(found, substring = true)).fetchSemanticsNode().boundsInRoot
            assertTrue("the words stand on their side: $words", words.height > words.width)
        }
        tap("4K · 12 MP")
        waitFor("Photo quality")
        tap("Cancel")
        assertEquals("the camera stays open", 1, camera.opened - camera.closed)
        tap("Take photo")
        // The middle of the page, where it is on the screen.
        val (x, y) = camera.focused.last()
        assertEquals(0.5f, x, 0.06f)
        assertEquals(0.5f, y, 0.06f)
        waitFor("Photo of the page")
        assertEquals(camera.opened, camera.closed)
    }

    /** Flat above a table a phone feels no difference. */
    @Test
    fun aPhoneThatLiesFlatIsTurnedByAButton() {
        hold(0, raised = 4)
        openAndFind()
        hold(0, raised = 4)
        for (rotation in listOf(Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270, Surface.ROTATION_0)) {
            tap("Turn")
            assertEquals(rotation, camera.held)
        }
        tap("Turn")
        shot("t4-flat")
        hold(0, raised = 30)
        assertEquals("leaning a little changes nothing", Surface.ROTATION_90, camera.held)
        hold(0)
        assertEquals(Surface.ROTATION_0, camera.held)
    }

    /** An old phone, held either way, with the largest text that Android offers. */
    @Test
    fun theButtonsAreInReachOnSmallScreensWithLargeText() {
        camera.getsSharp = false
        for (screen in listOf("w320dp-h480dp-port", "w568dp-h320dp-land")) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(1.5f)
            ui.activityRule.scenario.recreate()
            waitFor("Import")
            scanAgain()
            waitFor("Point the camera at the page")
            // The longest words there are.
            touch(0.3f, 0.4f)
            waitFor("This spot doesn't get sharp.")
            shot("small-${screen.takeLast(4)}-live")
            for (needed in listOf("Take photo", "Back", "4K · 12 MP")) {
                val node = ui.onAllNodes(button(needed)).fetchSemanticsNodes().last()
                assertEquals("$needed is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
                assertEquals("$needed is cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
            }
            tap("4K · 12 MP")
            waitFor("Photo quality")
            shot("small-${screen.takeLast(4)}-quality")
            tap("Cancel")
            tap("Back")
            waitFor("Import")
        }
    }

    private fun answer(allowed: Boolean) {
        waitUntil("the permission is asked for") { shadowOf(ui.activity).lastRequestedPermission != null }
        val asked = shadowOf(ui.activity).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.CAMERA), asked.requestedPermissions.toList())
        if (allowed) shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        val answer = if (allowed) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        ui.runOnUiThread { ui.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(answer)) }
        ui.waitForIdle()
    }

    @Test
    fun asksForTheCameraOnce() {
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        tap("Scan")
        answer(allowed = true)
        waitFor("Point the camera at the page")
        tap("Back")
        waitFor("No scans yet")
        nothingLeft()
    }

    @Test
    fun saysWhatToDoWithoutThePermission() {
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        tap("Scan")
        answer(allowed = false)
        waitFor("Scancade may not use the camera.")
        waitFor("No scans yet")
        assertEquals(0, camera.opened)
        assertNull("nor the camera app, which would crash", shadowOf(ui.activity).peekNextStartedActivityForResult()?.intent?.takeIf { it.action == MediaStore.ACTION_IMAGE_CAPTURE })
        nothingLeft()
    }

    @Test
    fun canBeSwitchedOffInTheSettings() {
        tap("Settings")
        val row = isToggleable() and hasText("Live view")
        ui.onNode(row).performScrollTo().assertIsOn()
        shot("l6-settings")
        ui.onNode(row).performClick().assertIsOff()
        assertFalse(app.container.settings.liveCamera.value)
        tap("Back")
        tap("Scan")
        waitUntil("the camera app opens") { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        assertEquals(0, camera.opened)
    }
}
