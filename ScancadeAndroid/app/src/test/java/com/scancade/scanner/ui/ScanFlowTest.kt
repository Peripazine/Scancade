package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.MainActivity
import com.scancade.scanner.Pictures
import com.scancade.scanner.TestApp
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.filterEnum
import com.scancade.scanner.imaging.BentPaper
import com.scancade.scanner.imaging.ImageProcessor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import kotlin.math.abs

/**
 * Uses the real app from tap to saved document. Only the camera and gallery apps are played by the
 * test.
 */
@RunWith(AndroidJUnit4::class)
class ScanFlowTest : ScreenTest() {

    private fun chooseFilter(filter: PageFilter) {
        ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(filter.label))
        tap(filter.label)
        waitFor("Preview with ${filter.label}")
    }

    /** The camera app saves a photo where it was asked to, or the user backs out of it. */
    private fun camera(takesPhoto: Boolean = true, curled: Boolean = false, bent: Boolean = false, blurry: Boolean = false, meanwhile: () -> Unit = {}) {
        ui.waitUntil("the camera opens", 20_000) { shadowOf(ui.activity).peekNextStartedActivityForResult() != null }
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, request.intent.action)
        val output = request.intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)!!
        if (takesPhoto) {
            val file = File.createTempFile("photo", ".jpg")
            val photo = if (bent) Pictures.photoOf(BentPaper(), file) else Pictures.photo(file, curled = curled)
            if (blurry) ImageProcessor.save(Pictures.outOfFocus(ImageProcessor.decode(photo.path), 4f), photo)
            photo.copyTo(File(output.path!!), overwrite = true)
            photo.delete()
        }
        meanwhile()
        ui.runOnUiThread {
            shadowOf(ui.activity).callOnActivityResult(request.requestCode, if (takesPhoto) Activity.RESULT_OK else Activity.RESULT_CANCELED, null)
        }
        ui.waitForIdle()
    }

    private fun gallery(vararg photos: File) {
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        assertEquals("image/*", request.intent.type)
        val result = Intent()
        if (photos.isNotEmpty()) {
            result.clipData = ClipData.newRawUri("photos", Uri.fromFile(photos[0])).apply {
                photos.drop(1).forEach { addItem(ClipData.Item(Uri.fromFile(it))) }
            }
        }
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, result) }
        ui.waitForIdle()
    }

    private fun savedPages() = runBlocking {
        val doc = repository.observeLibrary("").first().single().document
        repository.processing.first { it.isEmpty() }
        repository.getPages(doc.id)
    }

    /** Unlike Android, Windows can't delete a photo that the app is still looking at. */
    private fun waitUntilSeen(photos: Int) {
        waitFor("Photo of the page")
        ui.waitUntil("photo $photos has been looked at", 20_000) { app.reader.photosSeen >= photos }
    }

    private fun noPhotosLeft() = assertEquals("photos left", emptyList<String>(), File(app.cacheDir, "camera").listFiles().orEmpty().map { it.name })

    @Test
    fun scansTwoPagesWithTheCamera() {
        app.reader.lines = listOf("CITY POWER CO.", "STATEMENT OF ACCOUNT", "Due date: January 5, 2027", "Amount due: PHP 2,345.67")
        waitFor("No scans yet")
        shot("1-home")
        tap("Scan")
        camera()
        waitFor("Drag the yellow corners onto the page")
        waitFor("Photo of the page")
        shot("2-corners")
        tap("Next")
        waitFor("Preview with Magic color")
        shot("3-magic")
        for (filter in PageFilter.entries) {
            chooseFilter(filter)
            shot("4-filter-${filter.name.lowercase()}")
        }
        chooseFilter(PageFilter.INVERT)
        tap("Add page")
        camera()
        waitFor("Page 2")
        tap("Next")
        waitFor("Preview with Invert")
        tap("Save")
        waitFor("Add pages")
        waitFor("Invoice · City Power Co.")
        shot("5-document")

        val pages = savedPages()
        assertEquals("the second page starts with the first one's filter", List(2) { PageFilter.INVERT }, pages.map { it.filterEnum })
        for (page in pages) {
            // The page covers about 0.72 x 0.73 of a 1200 x 1600 photo. Its far side is shorter, so it was
            // seen at an angle, and is really a little taller than it looks.
            val (w, h) = ImageProcessor.sizeOf(page.imagePath)!!
            assertTrue("$w x $h", w in 800..1000 && h in 1200..1330)
        }
        noPhotosLeft()
    }

    private fun savedType() = runBlocking { repository.observeLibrary("").first().single().document }

    @Test
    fun scansTheFrontAndTheBackOfAnId() {
        app.reader.lines = listOf("MEMBER CARD", "Expires 3 May 2030")
        waitFor("ID front and back")
        tap("Scan ID")
        camera()
        waitFor("Front of the ID")
        waitUntilSeen(1)
        tap("Next")
        waitFor("Preview with Magic color")
        waitFor("Front only")
        shot("id-1-front")
        tap("Scan the back")
        camera()
        waitFor("Back of the ID")
        waitUntilSeen(2)
        tap("Next")
        waitFor("Preview with Magic color")
        // There is no third side.
        ui.onNodeWithText("Scan the back").assertDoesNotExist()
        ui.onNodeWithText("Add page").assertDoesNotExist()
        tap("Save")
        waitFor("Add pages")
        assertEquals(2, savedPages().size)
        assertEquals("its type is known from the start", DocCategory.ID_CARD.name to true, savedType().let { it.category to it.typeChosen })
        waitFor("ID / Card · expires 3 May 2030")
        shot("id-2-saved")
        noPhotosLeft()
    }

    @Test
    fun anIdCanHaveOnlyAFrontAndTheNextScanIsAnOrdinaryOne() {
        tap("Scan ID")
        camera()
        waitUntilSeen(1)
        tap("Next")
        waitFor("Preview with Magic color")
        tap("Scan the back")
        // Backing out of the camera keeps the front.
        camera(takesPhoto = false)
        waitFor("Add pages")
        assertEquals(1, savedPages().size)
        assertEquals(DocCategory.ID_CARD.name, savedType().category)
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Your scans")
        tap("Scan")
        camera()
        waitFor("Page 1")
        waitUntilSeen(2)
        tap("Next")
        waitFor("Add page")
        noThirdLabel()
    }

    private fun noThirdLabel() = ui.onNodeWithText("Front only").assertDoesNotExist()

    @Test
    fun aBlurryPhotoIsPointedOut() {
        val hint = "A bit blurry. Filters sharpen it, but a photo from farther away is better."
        tap("Scan")
        camera()
        waitUntilSeen(1)
        tap("Next")
        waitFor("Preview with Magic color")
        ui.waitForIdle()
        ui.onNodeWithText(hint).assertDoesNotExist()
        ui.onNodeWithText("Choose a filter").assertExists()
        tap("Add page")
        camera(blurry = true)
        waitFor("Page 2")
        waitUntilSeen(2)
        tap("Next")
        waitFor("Preview with Magic color")
        waitFor(hint)
        shot("8-blurry")
        tap("Save")
        waitFor("Add pages")
        assertEquals("it can still be saved", 2, savedPages().size)
    }

    @Test
    fun importsPhotosTakenEarlier() {
        val first = Pictures.photo(File.createTempFile("gallery", ".jpg"))
        val second = Pictures.photo(File.createTempFile("gallery", ".jpg"))
        val third = Pictures.photo(File.createTempFile("gallery", ".jpg"))
        tap("Import")
        gallery(first, second, third)
        waitFor("Photo 1 of 3")
        waitUntilSeen(1)
        shot("9-several")
        tap("Leave this photo out")
        waitFor("Photo 2 of 3")
        waitUntilSeen(2)
        tap("Next")
        chooseFilter(PageFilter.SHARPEN)
        tap("Next photo")
        waitFor("Photo 3 of 3")
        waitUntilSeen(3)
        tap("Next")
        waitFor("Preview with Sharpen")
        tap("Save")
        waitFor("Add pages")
        assertEquals(2, savedPages().size)
        assertTrue("the user's own photos stay", listOf(first, second, third).all { it.exists() })
        noPhotosLeft()
    }

    @Test
    fun skippingTheCornersKeepsTheWholePhoto() {
        val photo = Pictures.photo(File.createTempFile("gallery", ".jpg"))
        tap("Import")
        gallery(photo)
        waitFor("Photo 1 of 1")
        waitUntilSeen(1)
        ui.onNodeWithContentDescription("Leave this photo out").assertDoesNotExist()
        shot("9-import")
        tap("Skip")
        waitFor("Preview with Magic color")
        shot("9-skipped")
        // Back is for having another look at the corners, which are still where they were found.
        tap("Back")
        waitFor("Drag the yellow corners onto the page")
        tap("Next")
        waitFor("Preview with Magic color")
        tap("Corners")
        tap("Skip")
        waitFor("Preview with Magic color")
        ui.activityRule.scenario.recreate()
        waitFor("Preview with Magic color")
        tap("Save")
        waitFor("Add pages")
        val page = savedPages().single()
        assertEquals("nothing is cut off", ImageProcessor.sizeOf(photo.path), ImageProcessor.sizeOf(page.imagePath))
        assertNull("nothing is hidden", page.edges)
        noPhotosLeft()
    }

    @Test
    fun skippingEveryPhotoKeepsThemAll() {
        tap("Import")
        gallery(Pictures.photo(File.createTempFile("gallery", ".jpg")), Pictures.photo(File.createTempFile("gallery", ".jpg")))
        for ((n, save) in listOf(1 to "Next photo", 2 to "Save")) {
            waitFor("Photo $n of 2")
            waitUntilSeen(n)
            tap("Skip")
            tap(save)
        }
        waitFor("Add pages")
        assertEquals(2, savedPages().size)
        noPhotosLeft()
    }

    @Test
    fun saysWhenAPhotoCannotBeOpened() {
        tap("Import")
        gallery(File.createTempFile("broken", ".jpg").apply { writeText("not a picture") })
        waitFor("1 of 1 photos could not be opened.")
        noPhotosLeft()
    }

    @Test
    fun choosingNothingChangesNothing() {
        tap("Import")
        gallery()
        waitFor("No scans yet")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap("Scan")
        camera(takesPhoto = false)
        waitFor("No scans yet")
        noPhotosLeft()
    }

    @Test
    fun stoppingAtTheSecondPageKeepsTheFirst() {
        tap("Scan")
        camera()
        waitUntilSeen(1)
        tap("Next")
        tap("Add page")
        camera(takesPhoto = false)
        waitFor("Add pages")
        assertEquals(1, savedPages().size)
        noPhotosLeft()
    }

    @Test
    fun carriesOnWhenAndroidClosedTheAppDuringThePhoto() {
        tap("Scan")
        camera()
        tap("Next")
        chooseFilter(PageFilter.GRAYSCALE)
        tap("Add page")
        camera { ui.activityRule.scenario.recreate() }
        waitFor("Page 2")
        tap("Next")
        waitFor("Preview with Grayscale")
        ui.activityRule.scenario.recreate()
        waitFor("Preview with Grayscale")
        tap("Save")
        waitFor("Add pages")
        assertEquals(List(2) { PageFilter.GRAYSCALE }, savedPages().map { it.filterEnum })
    }

    @Test
    fun aSecondTapDoesNotOpenTheCameraTwice() {
        ui.onAllNodes(button("Scan")).onFirst().apply { performClick(); performClick() }
        ui.waitForIdle()
        camera(takesPhoto = false)
        assertNull(shadowOf(ui.activity).nextStartedActivityForResult)
    }

    @Test
    fun cornersFollowTheFingerAndRotateTurnsThePage() {
        tap("Scan")
        camera()
        waitFor("Photo of the page")
        ui.waitUntil(10_000) { ui.onAllNodes(button("Next")).fetchSemanticsNodes().isNotEmpty() }
        // Pulls both bottom corners up to the middle of the photo, for a page about half as tall.
        val photo = ui.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Photo of the page")))
        photo.performTouchInput { swipe(percentOffset(0.89f, 0.87f), percentOffset(0.87f, 0.5f), 400) }
        photo.performTouchInput { swipe(percentOffset(0.11f, 0.84f), percentOffset(0.13f, 0.5f), 400) }
        shot("6-moved-corner")
        tap("Next")
        waitFor("Preview with Magic color")
        tap("Rotate")
        tap("Save")
        waitFor("Add pages")
        val (w, h) = ImageProcessor.sizeOf(savedPages().single().imagePath)!!
        // About 0.7 x 1200 wide and 0.37 x 1600 tall, then turned on its side.
        assertTrue("the corners went as far as the finger: $w x $h", w in 530..720 && h in 780..950)
    }

    @Test
    fun aCardLyingOnItsSideIsTurnedUpright() {
        app.reader.turns = 1
        tap("Scan")
        camera()
        tap("Next")
        waitFor("Preview with Magic color")
        shot("8-turned-upright")
        tap("Add page")
        camera()
        waitFor("Page 2")
        tap("Next")
        waitFor("Preview with Magic color")
        repeat(3) { tap("Rotate") }
        waitFor("Preview with Magic color")
        ui.activityRule.scenario.recreate()
        waitFor("Preview with Magic color")
        tap("Save")
        waitFor("Add pages")
        val (turned, byHand) = savedPages().map { ImageProcessor.sizeOf(it.imagePath)!! }
        assertTrue("the tall page now lies: $turned", turned.first > turned.second)
        assertTrue("turned back by hand: $byHand", byHand.first < byHand.second)
    }

    @Test
    fun aBentPageIsFlattenedUnlessAskedNotTo() {
        tap("Scan")
        camera(bent = true)
        waitFor("Photo of the page")
        tap("Next")
        waitFor("Straightens paper that is curved")
        waitFor("Preview with Magic color")
        shot("9-flattened")
        tap("Add page")
        camera(bent = true)
        waitFor("Page 2")
        tap("Next")
        waitFor("Straightens paper that is curved")
        waitFor("Preview with Magic color")
        tap("Flatten page")
        ui.activityRule.scenario.recreate()
        waitFor("Preview with Magic color")
        shot("9-not-flattened")
        tap("Save")
        waitFor("Add pages")
        val (flat, bent) = savedPages().map { page -> ImageProcessor.sizeOf(page.imagePath)!!.let { (w, h) -> h / w.toFloat() } }
        assertEquals("A4", 1.4142f, flat, 0.01f)
        assertTrue("$bent", abs(bent - 1.4142f) > 0.03f)
    }

    @Test
    fun theBackgroundAroundACurledPageIsHiddenUnlessAskedNotTo() {
        tap("Scan")
        camera(curled = true)
        waitFor("Photo of the page")
        tap("Next")
        waitFor("Hides what shows around the page")
        waitFor("Preview with Magic color")
        shot("7-background-removed")
        tap("Remove background")
        shot("7-background-kept")
        tap("Add page")
        camera(curled = true)
        waitFor("Page 2")
        tap("Next")
        waitFor("Preview with Magic color")
        ui.activityRule.scenario.recreate()
        waitFor("Preview with Magic color")
        tap("Save")
        waitFor("Add pages")
        val (kept, hidden) = savedPages()
        assertNull("switched off for the first page", kept.edges)
        assertTrue("on again for the next", hidden.edges != null)

        // Changed later: the background around the first page is hidden after all.
        tap("Page 1")
        tap("Edit")
        waitFor("Edit page 1")
        waitFor("Preview with Magic color")
        tap("Remove background")
        shot("7-page-edited")
        tap("Save")
        waitFor("Page 1 of 2")
        ui.waitUntil("the edit is saved", 20_000) { savedPages().first().edges != null }
        assertEquals("not cut again", kept.originalPath, savedPages().first().originalPath)
    }

    @Test
    fun aPageSavedWithoutFlatteningCanBeFlattenedLater() {
        tap("Scan")
        camera(bent = true)
        waitFor("Photo of the page")
        tap("Next")
        waitFor("Straightens paper that is curved")
        waitFor("Preview with Magic color")
        tap("Flatten page")
        tap("Save")
        waitFor("Add pages")
        val before = savedPages().single()
        val savedSize = ImageProcessor.sizeOf(before.originalPath)!!

        tap("Page 1")
        tap("Edit")
        waitFor("Straightens paper that is curved")
        waitFor("Preview with Magic color")
        shot("9-flattened-later")
        // Flattening is suggested, not something the user changed: Back just leaves.
        tap("Back")
        waitFor("Page 1 of 1")
        assertEquals("left as it was", before, savedPages().single())
        tap("Edit")
        waitFor("Straightens paper that is curved")
        tap("Corners")
        waitFor("can't be brought back")
        tap("Next")
        waitFor("Straightens paper that is curved")
        waitFor("Preview with Magic color")
        tap("Save")
        waitFor("Page 1 of 1")
        ui.waitUntil("the edit is saved", 20_000) { savedPages().single().originalPath != before.originalPath }
        val (w, h) = ImageProcessor.sizeOf(savedPages().single().imagePath)!!
        val (sw, sh) = savedSize
        assertEquals("as saved", sh / sw.toFloat(), h / w.toFloat(), 0.005f)
    }
}
