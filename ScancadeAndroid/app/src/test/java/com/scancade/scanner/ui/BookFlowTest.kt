package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.Surface
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.MadeUpBook
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.Stamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** Leafs through a made-up book, from the home screen to the saved scan. The tests play the camera. */
@RunWith(AndroidJUnit4::class)
class BookFlowTest : ScreenTest() {

    private val camera get() = app.camera

    private fun file(photo: Pixels): File = File.createTempFile("book", ".jpg").also {
        ImageProcessor.save(Bitmap.createBitmap(photo.argb, photo.w, photo.h, Bitmap.Config.ARGB_8888), it)
    }

    private fun spread(n: Int) = file(MadeUpBook(7, n).photo(1280, 960))

    @Before
    fun openTheBook() {
        camera.sees = spread(0)
        camera.shape = 4 / 3f
        waitFor("Both pages")
        press("Book")
        waitFor("Scan a whole book")
    }

    private fun shows(text: String) = ui.onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()

    /** Not so soon after the last tap that it could be the second half of a double one. */
    private fun press(text: String) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap(text)
    }

    /** What the camera sees now, lying still for so long. */
    private fun lies(times: Int = 10) = repeat(times) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(150))
        camera.look()
    }

    /** Somebody turns the page, and lets it lie. */
    private fun turnTo(n: Int) {
        val book = MadeUpBook(7, n).photo(1280, 960)
        for (way in 1..3) {
            // The page on its way, as a grey shape that wanders across.
            camera.sees = file(Pixels(1280, 960, IntArray(1280 * 960) { i -> if (i % 1280 in 1100 - way * 300 until 1400 - way * 300) 0xFFA09A90.toInt() else book.argb[i] }))
            lies(1)
        }
        camera.sees = spread(n)
        lies()
    }

    private fun photosLeft() = File(app.cacheDir, "camera").listFiles().orEmpty().map { it.name }

    private fun saved() = runBlocking {
        repository.observeLibrary("").first().map { it.document }.also { repository.processing.first { it.isEmpty() } }.map { repository.getPages(it.id) }
    }

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    @Test
    fun takesThePhotosByItselfAndSavesEveryPage() {
        shot("bk-1-start")
        press("Start camera")
        waitFor("Fit the open book into the frame and tap the button")
        shot("bk-2-camera-empty")
        // It starts switched off: nothing happens without a tap.
        waitFor("Auto off")
        lies(30)
        waitFor("Fit the open book into the frame and tap the button")
        assertEquals(0, photosLeft().size)
        shot("bk-2-camera-found")
        press("Auto off")
        waitFor("Auto capture is running")
        lies()
        waitFor("Turn the page. The photo is taken by itself.")
        waitFor("1 photo")
        shot("bk-2-camera")
        lies(20)
        waitFor("1 photo")
        turnTo(1)
        waitFor("2 photos")
        press("Done")
        waitFor("Save 4 pages")
        waitFor("Pages 3 and 4")
        shot("bk-3-pages")
        // One of them with another filter.
        press("Right page of photo 2")
        waitFor("Preview with Magic color")
        shot("bk-4-page")
        press("No shadows")
        waitFor("Preview with No shadows")
        // And signed.
        app.container.shelf.add(Stamp("PAID", Stamp.RED))
        press("Put a signature or stamp on the page")
        waitFor("The page")
        press("Use PAID")
        waitFor("Drag it into place")
        press("Done")
        waitFor("Preview with No shadows, signed")
        press("Save")
        waitFor("Save 4 pages")
        waitFor("Signed")
        shot("bk-6-signed")
        press("Right page of photo 2")
        waitFor("Preview with No shadows, signed")
        press("Back")
        waitFor("Save 4 pages")
        press("Save 4 pages")
        waitFor("Add pages")
        val pages = saved().single()
        assertEquals(4, pages.size)
        assertEquals(listOf("MAGIC", "MAGIC", "MAGIC", "NO_SHADOWS"), pages.map { it.filter })
        assertEquals(listOf(0, 0, 0, 1), pages.map { PlacedMark.read(it.marks).size })
        for (page in pages) ImageProcessor.sizeOf(page.imagePath)!!.let { (w, h) -> assertTrue("$w x $h", h > w && w > 400) }
        assertEquals(emptyList<String>(), photosLeft())
        assertEquals("every camera is closed again", camera.opened, camera.closed)
    }

    @Test
    fun eachPairOfPagesByATapAndSomeOfThemAgain() {
        press("Start camera")
        waitFor("Fit the open book")
        lies(2)
        press("Take photo")
        waitFor("1 photo")
        waitFor("Turn the page and tap the button")
        press("Done")
        waitFor("Save 2 pages")
        press("Go on")
        waitFor("Auto off")
        lies(20)
        waitFor("1 photo")
        // The camera sees the new pages before anybody can tap the button.
        camera.sees = spread(1)
        lies(1)
        press("Take photo")
        waitFor("2 photos")
        lies(1)
        // It knows the photo taken by hand, and only goes on once the page is turned.
        press("Auto off")
        lies(20)
        waitFor("Turn the page. The photo is taken by itself.")
        waitFor("2 photos")
        turnTo(2)
        waitFor("3 photos")
        back()
        waitFor("Save 6 pages")
        press("Take photo 2 again")
        waitFor("Show these two pages again and tap the button")
        assertFalse("nothing here takes photos by itself", shows("Auto off"))
        lies(20)
        camera.sees = spread(3)
        press("Take photo")
        waitFor("Save 6 pages")
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Delete photo 1"))
        press("Delete photo 1")
        waitFor("Delete photo 1?")
        press("Delete")
        waitFor("Save 4 pages")
        assertEquals("two photos, their notes and their pages", 2 + 2 + 4, photosLeft().size)
    }

    @Test
    fun oneOrTwoPagesAndAWayOut() {
        press("Gallery")
        answer(listOf(spread(0), spread(1), File.createTempFile("broken", ".jpg").apply { writeText("not a picture") }))
        waitFor("Save 4 pages")
        press("Two pages")
        waitFor("Save 3 pages")
        back()
        waitFor("Its 2 photos aren't kept")
        shot("bk-5-leave")
        press("Stay")
        waitFor("Save 3 pages")
        press("Back")
        press("Leave")
        waitFor("Both pages")
        assertEquals(emptyList<String>(), photosLeft())
        assertTrue(saved().isEmpty())
    }

    @Test
    fun aPhotoThatFailsStopsTheAutomatic() {
        camera.photoFails = true
        press("Start camera")
        waitFor("Fit the open book")
        press("Auto off")
        lies()
        waitFor("The photo could not be taken. Try again.")
        waitFor("Auto off")
        lies(30)
        camera.photoFails = false
        press("Auto off")
        waitFor("Auto on")
        lies()
        waitFor("1 photo")
        press("Stop auto capture")
        waitFor("Auto off")
        waitFor("Take photo")
        turnTo(1)
        lies(10)
        waitFor("1 photo")
        back()
        waitFor("Save 2 pages")
    }

    @Test
    fun theFrameCanBeSwitchedOffAndStaysSo() {
        press("Start camera")
        waitFor("Frame for the book")
        press("Guide on")
        waitFor("Guide off")
        waitFor("Show the whole open book and tap the button")
        assertFalse(shows("Frame for the book"))
        shot("bk-2-camera-no-guide")
        back()
        waitFor("Scan a whole book")
        press("Start camera")
        waitFor("Guide off")
        assertFalse(app.container.settings.bookGuide.value)
        press("Guide off")
        waitFor("Frame for the book")
    }

    @Test
    fun aBookReadFromTheRightAndSinglePages() {
        press("Start camera")
        waitFor("Pages 1 | 2")
        press("Pages 1 | 2")
        waitFor("the right one first")
        shot("bk-2-camera-right")
        press("Take photo")
        waitFor("1 photo")
        press("Pages 2 | 1")
        waitFor("Each photo becomes one page.")
        shot("bk-2-camera-one")
        camera.sees = spread(1)
        press("Take photo")
        waitFor("2 photos")
        press("One page")
        waitFor("Pages 1 | 2")
        press("Done")
        waitFor("Save 3 pages")
        waitFor("Pages 1 and 2")
        press("The right page comes first")
        waitFor("Pages 2 and 1")
        shot("bk-3-pages-right")
        val left = File(app.cacheDir, "camera").listFiles().orEmpty().first { it.name.endsWith(".pages") && it.readLines().size == 3 }.readLines()[1].substringBefore('|')
        val leftPage = File(left).readBytes()
        press("Save 3 pages")
        waitFor("Add pages")
        val pages = saved().single()
        assertEquals(3, pages.size)
        assertTrue("the left page of the first photo comes second", File(pages[1].imagePath).readBytes().contentEquals(leftPage) || ImageProcessor.sizeOf(pages[1].imagePath) == ImageProcessor.sizeOf(File.createTempFile("left", ".jpg").apply { writeBytes(leftPage) }.path))
        assertEquals(emptyList<String>(), photosLeft())
    }

    @Test
    fun theNewestPhotoCanBeThrownAway() {
        press("Start camera")
        waitFor("Fit the open book")
        press("Auto off")
        lies()
        waitFor("1 photo")
        turnTo(1)
        waitFor("2 photos")
        press("Delete photo 2")
        waitFor("Photo 2 is deleted.")
        waitFor("1 photo")
        // The next one waits for a tap: whatever was wrong may still lie there.
        waitFor("Auto off")
        lies(30)
        waitFor("1 photo")
        press("Auto off")
        lies()
        waitFor("2 photos")
        press("Done")
        waitFor("Save 4 pages")
    }

    /** The phone lies flat above it, so only the book itself can tell which way it is held. */
    @Test
    fun aBookOnItsSideTurnsEverythingOnTheScreen() {
        val book = MadeUpBook(7, 0).photo(1280, 960)
        hold(0, raised = 5)
        camera.shape = 3 / 4f
        camera.sees = file(Pixels(960, 1280, IntArray(960 * 1280) { i -> book.argb[(959 - i % 960) * 1280 + i / 960] }))
        press("Start camera")
        hold(0, raised = 5)
        waitFor("Fit the open book")
        assertEquals(0, camera.held)
        lies(8)
        waitUntil("it is turned") { camera.held == Surface.ROTATION_90 }
        // From now on the camera's pictures are turned upright.
        camera.sees = spread(0)
        lies(3)
        shot("bk-5-turned")
        assertEquals(Surface.ROTATION_90, camera.held)
        press("Take photo")
        waitFor("1 photo")
        press("Auto off")
        lies(3)
        shot("bk-5-turned-auto")
        // It was the other way round.
        press("Turn")
        press("Turn")
        assertEquals(Surface.ROTATION_270, camera.held)
        press("Done")
        waitFor("Save 2 pages")
    }

    @Test
    fun aBookThatCanHardlyBeSeenNeedsATap() {
        camera.sees = file(Pixels(1280, 960, IntArray(1280 * 960) { 0xFFEFEFEF.toInt() }))
        press("Start camera")
        waitFor("Fit the open book")
        press("Auto off")
        lies(6)
        waitFor("Looking for the book")
        // Whoever switched it on has a book there, so it doesn't wait for ever.
        lies(20)
        waitFor("1 photo")
        waitFor("Turn the page. The photo is taken by itself.")
    }

    @Test
    fun fitsOnEveryScreen() {
        press("Gallery")
        answer(listOf(spread(0), spread(1)))
        waitFor("Save 4 pages")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w640dp-h360dp-land" to 1f, "w800dp-h1200dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            // Nothing is lost, and nothing is done twice.
            waitFor("Save 4 pages")
            shot("bk-z-$screen-pages")
            press("Go on")
            waitFor("Turn the page and tap the button")
            shot("bk-z-$screen-camera")
            press("Auto off")
            waitFor("Stop auto capture")
            lies(1)
            shot("bk-z-$screen-auto")
            press("Stop auto capture")
            back()
            waitFor("Save 4 pages")
        }
        assertFalse(ui.onAllNodes(hasContentDescription("Left page of photo 3")).fetchSemanticsNodes().isNotEmpty())
    }

    private fun answer(photos: List<File>) {
        waitUntil("the gallery opens") { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        val result = Intent()
        result.clipData = ClipData.newRawUri("photos", Uri.fromFile(photos[0])).apply { photos.drop(1).forEach { addItem(ClipData.Item(Uri.fromFile(it))) } }
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, result) }
        ui.waitForIdle()
    }
}
