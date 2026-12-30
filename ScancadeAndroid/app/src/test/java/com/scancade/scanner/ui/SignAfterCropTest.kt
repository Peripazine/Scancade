package com.scancade.scanner.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.InkDot
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.Stamp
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
import kotlin.math.abs
import kotlin.math.sin

/** Signs a page while it is being scanned: in the step after Crop, before anything is saved. */
@RunWith(AndroidJUnit4::class)
class SignAfterCropTest : ScreenTest() {

    private val shelf get() = app.container.shelf
    private val paper get() = ui.onAllNodes(hasContentDescription("The page", substring = true)).onFirst()
    private val sign = "Put a signature or stamp on the page"

    /** Not so soon after the last tap that it could be the second half of a double one. */
    private fun press(text: String) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap(text)
    }

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun addSignature() {
        shelf.add(MarkKind.SIGNATURE, "Mine", Pen.picture(listOf(List(80) { InkDot(0.1f + it * 0.006f, 0.3f + 0.1f * sin(it / 5f), 0.004f) }), Stamp.BLACK)!!)
    }

    private fun import(vararg photos: File) {
        press("Import")
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        val chosen = Intent().apply {
            clipData = ClipData.newRawUri("photos", Uri.fromFile(photos[0])).apply { photos.drop(1).forEach { addItem(ClipData.Item(Uri.fromFile(it))) } }
        }
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, chosen) }
        ui.waitForIdle()
        looked(1)
    }

    private fun looked(photos: Int) {
        waitFor("Photo of the page")
        waitUntil("photo $photos has been looked at") { app.reader.photosSeen >= photos }
    }

    private fun photo() = Pictures.photo(File.createTempFile("gallery", ".jpg"))

    private fun toFilter() {
        press("Next")
        waitFor("Choose a filter")
        waitUntil("the page is there") { ui.onAllNodes(button(sign)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Puts the saved signature on the page, and moves it so far away from the lower right. */
    private fun signIt(byX: Float = 0f, byY: Float = 0f) {
        press(sign)
        waitFor("Tap a signature or stamp to put it on the page.")
        waitFor("The page")
        press("Use Mine")
        waitFor("Drag it into place")
        if (byX != 0f || byY != 0f) paper.performTouchInput { swipe(percentOffset(0.68f, 0.82f), percentOffset(0.68f + byX, 0.82f + byY), 300) }
        ui.waitForIdle()
        press("Done")
        waitFor("Preview with Magic color, signed")
    }

    private fun savedPages(): List<PageEntity> = runBlocking {
        val doc = repository.observeLibrary("").first().single().document
        repository.processing.first { it.isEmpty() }
        repository.getPages(doc.id)
    }

    private fun marks(page: PageEntity) = PlacedMark.read(page.marks)

    /** How much darker the page became around the middle of a mark. */
    private fun inkAt(page: PageEntity, mark: PlacedMark): Int {
        val plain = SignWork.preview(page.originalPath, page.filterEnumForTest(), null)
        val done = ImageProcessor.decode(page.imagePath, 1600)
        assertEquals(plain.width to plain.height, done.width to done.height)
        val reach = (mark.wide * done.width / 2).toInt()
        var n = 0
        fun light(from: Bitmap, x: Int, y: Int) = from.getPixel(x, y) shr 8 and 0xFF
        for (y in ((mark.y * done.height).toInt() - reach).coerceAtLeast(0) until ((mark.y * done.height).toInt() + reach).coerceAtMost(done.height))
            for (x in ((mark.x * done.width).toInt() - reach).coerceAtLeast(0) until ((mark.x * done.width).toInt() + reach).coerceAtMost(done.width))
                if (light(plain, x, y) - light(done, x, y) > 90) n++
        return n
    }

    private fun PageEntity.filterEnumForTest() = PageFilter.of(filter)

    private fun leftovers() = File(app.cacheDir, "camera").listFiles().orEmpty().map { it.name }
    private fun pictures(page: PageEntity) = app.container.files.folderOf(page.documentId).listFiles().orEmpty().filter { it.extension == "png" }

    @Test
    fun aPageIsSignedRightAfterCrop() {
        addSignature()
        import(photo())
        toFilter()
        shot("sc-1-filter")
        signIt()
        shot("sc-2-signed")
        // Android closing the app meanwhile loses nothing.
        ui.activityRule.scenario.recreate()
        waitFor("Preview with Magic color, signed")
        press("Save")
        waitFor("Add pages")
        val page = savedPages().single()
        val mark = marks(page).single()
        assertEquals(0.7f, mark.x, 0.03f)
        assertEquals(0.84f, mark.y, 0.03f)
        assertTrue("ink on the page: ${inkAt(page, mark)}", inkAt(page, mark) > 100)
        assertEquals("the page has a copy of its own", 1, pictures(page).size)
        assertEquals(emptyList<String>(), leftovers())
        assertEquals("the saved one stays", 1, shelf.marks.value.size)

        // Edit shows it, and takes it off again.
        ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("Page 1"))
        press("Page 1")
        press("Edit")
        waitFor("Preview with Magic color, signed")
        press(sign)
        waitFor("The page with 1 mark")
        val (w, h) = ImageProcessor.sizeOf(page.originalPath)!!
        paper.performTouchInput {
            // The page is in the middle of its place, with a little room around it.
            val k = minOf((width - 28.dp.toPx()) / w, (height - 28.dp.toPx()) / h)
            click(center + Offset((mark.x - 0.5f) * w * k, (mark.y - 0.5f) * h * k))
        }
        waitFor("Drag it into place")
        press("Take off the page")
        press("Done")
        waitFor("Preview with Magic color")
        press("Save")
        waitUntil("it is off the page") { savedPages().single().marks == null }
        assertEquals(emptyList<File>(), pictures(page))
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun itStaysOnThePaperWhenThePageIsTurnedOrCroppedAgain() {
        addSignature()
        import(photo())
        toFilter()
        signIt(byX = -0.3f, byY = -0.4f)
        press("Rotate")
        waitFor("Preview with Magic color, signed")
        waitUntil("the page is there") { ui.onAllNodes(button("Save")).fetchSemanticsNodes().isNotEmpty() }
        press("Save")
        waitFor("Add pages")
        val page = savedPages().single()
        val turned = marks(page).single()
        // Up a quarter and a little to the left, then a quarter turn to the right.
        assertEquals("$turned", 90f, turned.angle, 2f)
        assertTrue("$turned", turned.x in 0.45f..0.75f && turned.y in 0.25f..0.55f)
        assertTrue("ink on the page: ${inkAt(page, turned)}", inkAt(page, turned) > 100)
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun aNewCropMovesItAndWhatWasCutOffComesBack() {
        addSignature()
        import(photo())
        toFilter()
        signIt()
        press("Crop")
        press("All")
        press("Next")
        waitFor("Preview with Magic color, signed")
        shot("sc-3-all")
        press("Crop")
        press("Auto crop")
        press("Next")
        waitFor("Preview with Magic color, signed")
        press("Save")
        waitFor("Add pages")
        val mark = marks(savedPages().single()).single()
        assertEquals("back where it was", 0.7f, mark.x, 0.04f)
        assertEquals(0.84f, mark.y, 0.04f)
    }

    @Test
    fun eachPageHasItsOwnAndGoingBackAsks() {
        addSignature()
        import(photo(), photo())
        toFilter()
        press(sign)
        waitFor("The page")
        press("Use Mine")
        waitFor("Drag it into place")
        back()
        waitFor("Save your changes?")
        press("Discard")
        waitFor("Choose a filter")
        assertEquals("nothing of it stays", 2, leftovers().size)
        signIt()
        press("Next photo")
        waitFor("Crop 2 of 2")
        looked(2)
        toFilter()
        waitFor("Preview with Magic color")
        press("Save")
        waitFor("Add pages")
        assertEquals(listOf(1, 0), savedPages().map { marks(it).size })
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun leavingAnEditKeepsTheSignatureAsItWas() {
        addSignature()
        import(photo())
        toFilter()
        signIt()
        press("Save")
        waitFor("Add pages")
        val before = savedPages().single()
        ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("Page 1"))
        press("Page 1")
        press("Edit")
        waitFor("Preview with Magic color, signed")
        press(sign)
        waitFor("The page with 1 mark")
        press("Use Mine")
        press("Done")
        waitFor("Preview with Magic color, signed")
        back()
        waitFor("Save your changes?")
        press("Discard")
        waitFor("Delete")
        assertEquals(before, savedPages().single())
        assertEquals(1, pictures(before).size)
        assertEquals(emptyList<String>(), leftovers())
        // Nothing changed, nothing asked.
        press("Edit")
        waitFor("Preview with Magic color, signed")
        back()
        waitFor("Delete")
        ui.onNodeWithText("Save your changes?").assertDoesNotExist()
    }

    @Test
    fun theManagerIsOnTheHomeScreen() {
        waitFor("No scans yet")
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w400dp-h860dp-port" to 1f, "w640dp-h360dp-land" to 1f, "w860dp-h400dp-land" to 1f, "w800dp-h1200dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitUntil("the list is there") { ui.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
            val name = if (screen.startsWith("w320") || screen.startsWith("w400")) "Signatures and stamps" else "Signatures"
            ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(name))
            shot("sc-h-$screen")
            press(name)
            waitFor("Draw your signature once")
            back()
            waitFor(name)
        }
    }

    @Test
    fun theButtonFitsOnEveryScreen() {
        addSignature()
        import(photo())
        toFilter()
        signIt()
        for ((screen, letters) in listOf(
            "w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w360dp-h640dp-port" to 1f, "w400dp-h860dp-port" to 1f, "w640dp-h360dp-land" to 1f, "w800dp-h1200dp-port" to 1f,
        )) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Preview with Magic color, signed")
            Thread.sleep(300)
            shot("sc-f-$screen")
            val chips = listOf("Objects", "Sign").map { ui.onAllNodes(hasText(it)).fetchSemanticsNodes().last() }
            for (chip in chips) assertTrue("${chip.config.getOrNull(SemanticsProperties.Text)} at ${chip.boundsInRoot}", chip.boundsInRoot.width > 60 && chip.boundsInRoot.height > 40)
            assertTrue("they aren't over each other", abs(chips[0].boundsInRoot.top - chips[1].boundsInRoot.top) < 2 && chips[0].boundsInRoot.right <= chips[1].boundsInRoot.left)
            press(sign)
            waitFor("The page with 1 mark")
            ui.onNodeWithText("Done").assertIsNotEnabled()
            shot("sc-g-$screen")
            back()
            waitFor("Preview with Magic color, signed")
        }
    }
}
