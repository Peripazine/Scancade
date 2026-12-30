package com.scancade.scanner.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.PretendDownloads
import com.scancade.scanner.data.Settings
import com.scancade.scanner.idphoto.Eyes
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class IdPhotoFlowTest : ScreenTest() {

    private val plan get() = app.container.settings.sheetPlan.value

    private fun answer(result: Int, data: Intent?, before: (Intent) -> Unit = {}) {
        val request = shadowOf(ui.activity).nextStartedActivityForResult
        before(request.intent)
        @Suppress("DEPRECATION")
        ui.runOnUiThread { shadowOf(ui.activity).callOnActivityResult(request.requestCode, result, data) }
        ui.waitForIdle()
    }

    private fun portrait(): File = File.createTempFile("portrait", ".jpg").also { ImageProcessor.save(Pictures.portrait(), it) }

    private fun choose(photo: File) {
        tap("Choose photo")
        answer(Activity.RESULT_OK, Intent().setData(Uri.fromFile(photo)))
    }

    private fun waitForCameraApp() = waitUntil("the camera app is opened") {
        shadowOf(ui.activity).peekNextStartedActivityForResult()?.intent?.action == MediaStore.ACTION_IMAGE_CAPTURE
    }

    private fun scrollTo(text: String) {
        ui.onAllNodes(hasText(text) or hasContentDescription(text)).onFirst().performScrollTo()
        ui.waitForIdle()
    }

    /** The home screen, down to the ID photos: on a small screen they start out of sight. */
    private fun home() {
        waitFor("Reminders")
        waitUntil("the list is there") { ui.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size == 1 }
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("ID photos"))
        ui.waitForIdle()
    }

    private fun shown(text: String) = ui.onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()

    private val photos get() = File(app.cacheDir, "camera").listFiles().orEmpty().toList()

    @Test
    fun makesAPrintSheetFromAPhoto() {
        app.eyes = Eyes(Spot(0.5f, 0.36f), 0.16f)
        waitFor("No scans yet")
        shot("p0-home")
        tap("ID photos")
        waitFor("For a good ID photo")
        shot("p1-start")
        choose(portrait())
        waitFor("Your photo in the frame")
        shot("p2-frame")
        assertEquals("the app has a copy of its own", 1, photos.size)
        tap("Next")
        waitFor("8 photos on 1 sheet")
        Thread.sleep(300); ui.waitForIdle()
        shot("p3-sheet")

        scrollTo("More Passport")
        tap("More Passport")
        waitFor("9 photos on 1 sheet")
        tap("Fewer 1×1 inch")
        waitFor("8 photos on 1 sheet")
        tap("More 2×2 inch")
        assertEquals(5, plan.count(PhotoSize.TWO))
        scrollTo("Fill up with 2×2 inch")
        tap("Fill up with 2×2 inch")
        assertTrue("$plan", plan.count(PhotoSize.TWO) > 5 && plan.sheets().size == 1)
        scrollTo("4R")
        tap("4R")
        waitFor("on 8 sheets")
        assertTrue("the first of them is in the preview", sheet("Sheet 1 of 8:") != null)
        assertTrue("says how to save paper", shown("Needs only 3 sheets instead of 8"))
        scrollTo("Images (JPG)")
        shot("p4-options")
        tap("Share")
        val sent = sharedFiles()
        assertEquals("application/pdf", sent.first)
        assertTrue(sent.second.single().endsWith("ID photos 4R.pdf"))
        assertEquals("remembered for the next time", plan, SheetPlan.parse(plan.asText()))

        // Back goes one step at a time, and the photo is gone at the end.
        tap("Back")
        waitFor("Your photo in the frame")
        tap("Back")
        waitFor("For a good ID photo")
        assertEquals("the copy is deleted", 0, photos.size)
        tap("Back")
        waitFor("No scans yet")
    }

    /** What was shared last: its type and the addresses of the files. */
    private fun sharedFiles(): Pair<String?, List<String>> {
        // The gallery was opened before that.
        var chooser: Intent? = null
        waitUntil("another app is opened") { shadowOf(ui.activity).nextStartedActivity?.let { chooser = it }; chooser?.action == Intent.ACTION_CHOOSER }
        @Suppress("DEPRECATION") val intent = chooser!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        @Suppress("DEPRECATION") val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: listOf(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!)
        return intent.type to uris.map { Uri.decode(it.toString()) }
    }

    /** Neither camera can be used here, so the phone's camera app is opened instead. */
    @Test
    fun takesAPhotoWithTheCameraAppMovesItAndTurnsIt() {
        app.camera.fails = true
        waitFor("No scans yet")
        tap("ID photos")
        tap("Take photo")
        waitForCameraApp()
        assertEquals("both were tried", 2, app.camera.opened)
        assertEquals(2, app.camera.closed)
        // Nothing taken: still on the first step, and no empty file stays behind.
        answer(Activity.RESULT_CANCELED, null)
        waitFor("For a good ID photo")
        assertEquals(0, photos.size)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap("Take photo")
        waitForCameraApp()
        answer(Activity.RESULT_OK, null) { request ->
            @Suppress("DEPRECATION") val output = request.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)!!
            app.contentResolver.openOutputStream(output)!!.use { it.write(portrait().readBytes()) }
        }
        waitFor("Your photo in the frame")
        val editor = ui.onAllNodes(hasContentDescription("Your photo in the frame")).onFirst()
        editor.performTouchInput { swipe(center, center + Offset(400f, 300f)) }
        editor.performTouchInput { pinch(center + Offset(-60f, 0f), center + Offset(-350f, 0f), center + Offset(60f, 0f), center + Offset(350f, 0f)) }
        ui.waitForIdle()
        shot("p5-moved")
        tap("Rotate")
        waitFor("Your photo in the frame")
        shot("p6-turned")
        // Turning the phone, or Android closing the app for a moment, keeps the photo and the step.
        ui.activityRule.scenario.recreate()
        waitFor("Your photo in the frame")
        tap("Next")
        waitFor("photos on 1 sheet")
        ui.activityRule.scenario.recreate()
        waitFor("photos on 1 sheet")
    }

    @Test
    fun takesAPhotoInsideTheOutline() {
        app.camera.sees = portrait()
        waitFor("No scans yet")
        tap("ID photos")
        shot("p9-start")
        tap("Take photo")
        waitFor("Fit your head and shoulders into the outline")
        waitFor("Outline for the head and shoulders")
        assertTrue("beside the screen", app.camera.front)
        shot("p10-selfie")
        // The other camera, for someone else, and back again.
        tap("Flip")
        waitFor("Fit the head and shoulders into the outline")
        assertFalse(app.camera.front)
        tap("Flip")
        waitFor("Fit your head and shoulders into the outline")
        assertEquals(3, app.camera.opened)
        assertEquals(2, app.camera.closed)

        tap("Take photo")
        waitFor("Your photo in the frame")
        assertEquals(3, app.camera.closed)
        assertEquals("the face is made sharp", 0.5f, app.camera.focused.single().first, 0.02f)
        // No face was found in it, so the frame is where the outline was.
        shot("p11-framed")
        tap("Next")
        waitFor("photos on 1 sheet")
        tap("Back")
        tap("Back")
        waitFor("For a good ID photo")
        assertEquals(0, photos.size)
    }

    @Test
    fun leavingTheCameraLeavesNothingBehind() {
        hold(0)
        app.camera.sees = portrait()
        waitFor("No scans yet")
        tap("ID photos")
        tap("Take photo")
        waitFor("Outline for the head and shoulders")
        // The screen stays as it is, and what is on it turns.
        hold(90)
        shot("p12-selfie-turned")
        assertTrue(ui.onAllNodes(button("Turn")).fetchSemanticsNodes().isEmpty())
        hold(0)
        // On a wide screen, everything is still in reach.
        RuntimeEnvironment.setQualifiers("+land")
        ui.activityRule.scenario.recreate()
        waitFor("Outline for the head and shoulders")
        shot("p12-selfie-sideways")
        tap("Back")
        waitFor("For a good ID photo")
        assertEquals(app.camera.opened, app.camera.closed)
        assertEquals(0, photos.size)
    }

    @Test
    fun aPhoneWithoutAFrontCameraUsesTheOtherOneWithTheOutline() {
        app.camera.frontFails = true
        app.camera.sees = portrait()
        waitFor("No scans yet")
        tap("ID photos")
        tap("Take photo")
        waitFor("Fit the head and shoulders into the outline")
        assertFalse(app.camera.front)
        assertTrue("there is nothing to flip to", ui.onAllNodes(button("Flip")).fetchSemanticsNodes().isEmpty())
        tap("Take photo")
        waitFor("Your photo in the frame")
        assertEquals(app.camera.opened, app.camera.closed)
        assertTrue("that was not the user's choice", app.container.settings.idPhotoFront.value)
    }

    @Test
    fun theOutlineCanBeSwitchedOffAndStaysOff() {
        app.camera.sees = portrait()
        waitFor("No scans yet")
        tap("ID photos")
        tap("Take photo")
        waitFor("Outline for the head and shoulders")
        tap("Guide on")
        waitUntilGone("Outline for the head and shoulders")
        waitFor("Keep your shoulders in the picture")
        shot("p13-no-guide")
        assertEquals("the camera stays open", 1, app.camera.opened)
        tap("Flip")
        waitFor("Keep the head and shoulders in the picture")
        tap("Back")
        waitFor("For a good ID photo")
        assertFalse(Settings(app).idPhotoGuide.value)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap("Take photo")
        waitFor("Guide off")
        waitUntilGone("Outline for the head and shoulders")
        tap("Take photo")
        waitFor("Your photo in the frame")
        shot("p14-framed-without")
        tap("Back")
        waitFor("For a good ID photo")
        assertEquals(0, photos.size)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap("Take photo")
        tap("Guide off")
        waitFor("Outline for the head and shoulders")
        assertTrue(Settings(app).idPhotoGuide.value)
    }

    @Test
    fun startsWithTheCameraThatWasUsedLast() {
        app.camera.sees = portrait()
        waitFor("No scans yet")
        tap("ID photos")
        tap("Take photo")
        waitFor("Fit your head and shoulders into the outline")
        tap("Flip")
        waitFor("Fit the head and shoulders into the outline")
        tap("Back")
        waitFor("For a good ID photo")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap("Take photo")
        waitFor("Fit the head and shoulders into the outline")
        assertFalse(app.camera.front)
        assertFalse(Settings(app).idPhotoFront.value)
    }

    @Test
    fun theSheetIsSavedOnThePhone() {
        val phone = PretendDownloads.install()
        app.container.settings.setSheetPlan(SheetPlan(PhotoPaper.A4, false, mapOf(PhotoSize.TWO to 30)))
        waitFor("No scans yet")
        tap("ID photos")
        choose(portrait())
        tap("Next")
        waitFor("30 photos on 2 sheets")
        shot("p9-download")
        tap("Download")
        waitFor("\"ID photos A4.pdf\" is now in Downloads › Scancade.")
        shot("p9-saved")
        assertTrue(phone.seen.getValue("Download/Scancade/ID photos A4.pdf").readText(Charsets.ISO_8859_1).startsWith("%PDF"))
        // It is in front of the choices for a moment.
        waitUntil("the message is gone") { !shown("is now in Downloads") }
        scrollTo("Images (JPG)")
        tap("Images (JPG)")
        tap("Download")
        waitFor("2 pictures are now in Downloads › Scancade › ID photos A4.")
        assertEquals((1..2).map { "Download/Scancade/ID photos A4/ID photos A4_$it.jpg" }.toSet(), phone.seen.keys.filter { it.endsWith(".jpg") }.toSet())
        for (sheet in phone.seen.filterKeys { it.endsWith(".jpg") }.values) assertEquals(2480 to 3508, ImageProcessor.sizeOf(sheet.path))
        val opened = generateSequence { shadowOf(ui.activity).nextStartedActivity }.map { it.action }.toList()
        assertFalse("nothing was shared: $opened", Intent.ACTION_CHOOSER in opened)
    }

    private fun sheet(name: String) = ui.onAllNodes(hasContentDescription(name, substring = true)).fetchSemanticsNodes().singleOrNull()

    /** From side to side. On a low screen, people scroll down to its lower edge. */
    private fun inFullView(name: String) = sheet(name)?.let { it.boundsInRoot.height > 0 && abs(it.size.width - it.boundsInRoot.width) <= 1 } ?: false

    @Test
    fun thePreviewShowsEverySheet() {
        app.container.settings.setSheetPlan(SheetPlan(PhotoPaper.A4, false, mapOf(PhotoSize.TWO to 14)))
        waitFor("No scans yet")
        tap("ID photos")
        choose(portrait())
        tap("Next")
        waitFor("14 photos on 1 sheet")
        fun plus() = ui.onNode(hasContentDescription("More 2×2 inch")).fetchSemanticsNode().positionInRoot
        val before = plus()
        while (plan.sheets().size < 2) tap("More 2×2 inch")
        waitFor("on 2 sheets")
        for (i in 1..2) assertTrue("sheet $i of 2 is there at once", inFullView("Sheet $i of 2"))
        assertFalse("no arrows when all can be seen", shown("Next sheets") || shown("Previous sheets"))
        shot("s1-two")
        while (plan.sheets().size < 3) tap("More 2×2 inch")
        waitFor("on 3 sheets")
        assertEquals("the button stays under the finger", before, plus())
        shot("s2-three")

        // Swiping goes on and back.
        ui.onNode(hasContentDescription("Sheet 1 of 3", substring = true)).performTouchInput { swipeLeft() }
        ui.waitForIdle()
        assertTrue(inFullView("Sheet 3 of 3"))
        assertFalse(shown("Next sheets"))
        ui.onNode(hasContentDescription("Sheet 3 of 3", substring = true)).performTouchInput { swipeRight(endX = right + 1500f) }
        ui.waitForIdle()
        assertTrue(inFullView("Sheet 1 of 3"))

        // Fewer photos while the last sheet is shown.
        tap("Next sheets")
        while (plan.sheets().size > 1) tap("Fewer 2×2 inch")
        waitFor("on 1 sheet")
        assertTrue(inFullView("Sheet: "))

        // The number of sheets changes while the arrows are in use.
        for (count in listOf(99, 31, 99, 16, 70, 1, 99, 46, 0, 99)) {
            ui.runOnUiThread { app.container.settings.setSheetPlan(SheetPlan(PhotoPaper.A4, false, mapOf(PhotoSize.TWO to count))) }
            repeat(4) { round ->
                for (arrow in listOf("Next sheets", "Next sheets", "Previous sheets")) {
                    ui.onAllNodes(button(arrow)).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsActions.OnClick)?.action?.let { press ->
                        ui.runOnUiThread { press(); app.container.settings.setSheetPlan(plan.copy(paper = if (round == 0) PhotoPaper.R5 else PhotoPaper.A4)); press() }
                    }
                }
            }
            ui.waitForIdle()
        }
        waitFor("99 photos on 7 sheets")
    }

    @Test
    fun everySheetCanBeReachedOnAnyScreen() {
        val plans = listOf(
            PhotoPaper.A4 to mapOf(PhotoSize.TWO to 25), PhotoPaper.A4 to mapOf(PhotoSize.WALLET to 25),
            PhotoPaper.R4 to mapOf(PhotoSize.WALLET to 7), PhotoPaper.LONG_BOND to mapOf(PhotoSize.PASSPORT to 99, PhotoSize.ONE to 99),
        )
        val letters = listOf(1f, 2f, 1.5f, 1f)
        for ((n, screen) in listOf("w360dp-h780dp-port", "w320dp-h568dp-port", "w740dp-h360dp-land", "w800dp-h1280dp-port").withIndex()) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters[n])
            ui.activityRule.scenario.recreate()
            home()
            tap("ID photos")
            ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
            choose(portrait())
            waitFor("Your photo in the frame")
            tap("Next")
            for ((i, wanted) in plans.withIndex()) {
                val (paper, counts) = wanted
                ui.runOnUiThread { app.container.settings.setSheetPlan(SheetPlan(paper, false, counts)) }
                val count = plan.sheets().size
                waitFor("on $count sheets")
                shot("s3-$screen-$i")
                if (i == 0) for (needed in listOf("Download", "Computer", "Share")) {
                    assertWhollyVisible(needed)
                    assertReadable(needed)
                }
                for (sheet in 1..count) {
                    val name = "Sheet $sheet of $count:"
                    if (!inFullView(name)) tap("Next sheets")
                    assertTrue("$name of $wanted on $screen", inFullView(name))
                    if (sheet == 3 && count > 3) shot("s4-$screen-$i-middle")
                }
                assertFalse("nothing comes after the last one", shown("Next sheets"))
                repeat(count) { if (shown("Previous sheets")) tap("Previous sheets") }
                assertTrue("back at the first on $screen", inFullView("Sheet 1 of $count:"))
            }
            repeat(3) { tap("Back") }
            home()
        }
    }

    @Test
    fun nothingToPrintCanNotBeShared() {
        app.container.settings.setSheetPlan(SheetPlan(PhotoPaper.A4, false, mapOf(PhotoSize.ONE to 1)))
        waitFor("No scans yet")
        tap("ID photos")
        choose(portrait())
        tap("Next")
        waitFor("1 photo on 1 sheet")
        tap("Fewer 1×1 inch")
        waitFor("Choose how many photos you need")
        assertTrue(ui.onAllNodes(button("Share")).fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodes(button("Computer")).fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodes(button("Download")).fetchSemanticsNodes().isEmpty())
        tap("More 1×1 inch")
        tap("Computer")
        waitFor("Print it from there")
        shot("p7-computer")
        for (text in listOf("Print it from there", "Send to computer")) {
            ui.onNodeWithText(text).performTouchInput { swipeDown(endY = bottom + 1500f) }
            ui.waitForIdle()
            ui.onNodeWithText(text).assertIsDisplayed()
        }
        tap("Close")
        waitUntilGone("Print it from there")
    }

    @Test
    fun oneTapClearsAllCounts() {
        val full = SheetPlan(PhotoPaper.R4, true, mapOf(PhotoSize.ONE to 12, PhotoSize.TWO to 9, PhotoSize.WALLET to 3))
        app.container.settings.setSheetPlan(full)
        waitFor("No scans yet")
        tap("ID photos")
        choose(portrait())
        tap("Next")
        waitFor("24 photos on ${full.sheets().size} sheets")
        shot("clear-0-before")
        scrollTo("Clear")
        shot("clear-1-button")
        tap("Clear")
        waitFor("Choose how many photos you need")
        shot("clear-2-after")
        for (size in PhotoSize.entries) assertTrue(size.label, shown("0 of ${size.label}"))
        for (gone in listOf("Clear", "Download", "Share", "Computer")) assertTrue(gone, ui.onAllNodes(button(gone)).fetchSemanticsNodes().isEmpty())
        // The paper stays as it was, and the empty sheet is remembered like any other.
        assertEquals(full.cleared(), app.container.settings.sheetPlan.value)
        tap("More 1×1 inch")
        waitFor("1 photo on 1 sheet")
        tap("Clear")
        waitFor("Choose how many photos you need")
        // From there, one more tap makes a full sheet of the size that was changed last.
        scrollTo("Fill up with 1×1 inch")
        tap("Fill up with 1×1 inch")
        waitFor("photos on 1 sheet")
        assertEquals(setOf(PhotoSize.ONE), app.container.settings.sheetPlan.value.counts.filterValues { it > 0 }.keys)
        assertTrue(ui.onAllNodes(button("Download")).fetchSemanticsNodes().isNotEmpty())
    }

    /** The names of the buttons, not shortened. */
    private fun assertReadable(text: String) {
        val laidOut = mutableListOf<TextLayoutResult>()
        ui.onAllNodes(hasText(text), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
        val name = laidOut.single()
        assertTrue("$text is shortened: ${name.size.width} of ${name.multiParagraph.maxIntrinsicWidth}", name.size.width >= name.multiParagraph.maxIntrinsicWidth)
    }

    private fun assertWhollyVisible(text: String) {
        val node = ui.onAllNodes(button(text)).fetchSemanticsNodes().last()
        assertEquals("$text is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        assertEquals("$text is cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    }

    /** An old phone, held either way, with the largest text that Android offers. */
    @Test
    fun everythingCanBeReachedOnSmallScreensWithLargeText() {
        for (screen in listOf("w320dp-h480dp-port", "w568dp-h320dp-land")) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(1.5f)
            ui.activityRule.scenario.recreate()
            home()
            tap("ID photos")
            tap("Take photo")
            waitFor("Outline for the head and shoulders")
            shot("small-${screen.takeLast(4)}-selfie")
            for (needed in listOf("Take photo", "Flip", "Back", "Guide on")) assertWhollyVisible(needed)
            tap("Back")
            // A second tap right after the first is taken for a mistake.
            ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
            choose(portrait())
            waitFor("Your photo in the frame")
            shot("small-${screen.takeLast(4)}-frame")
            tap("Next")
            waitFor("on 1 sheet")
            shot("small-${screen.takeLast(4)}-sheet")
            for (needed in listOf("Download", "Computer", "Share")) {
                assertWhollyVisible(needed)
                assertReadable(needed)
            }
            scrollTo("Clear")
            shot("small-${screen.takeLast(4)}-clear")
            assertWhollyVisible("Clear")
            assertReadable("Clear")
            for (end in listOf("Fewer 1×1 inch", "More Wallet", "Long bond", "Images (JPG)")) {
                scrollTo(end)
                ui.onAllNodes(hasText(end) or hasContentDescription(end)).onFirst().assertIsDisplayed()
            }
            shot("small-${screen.takeLast(4)}-end")
            repeat(3) { tap("Back") }
            home()
        }
    }

    /** Phones with buttons at the bottom of the screen: ours stay clear of them, without a gap in between. */
    @Test
    fun buttonsStandRightAboveThoseOfThePhone() {
        val dp = ui.activity.resources.displayMetrics.density
        val bars = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (24 * dp).toInt(), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (48 * dp).toInt()))
            .build()
        fun gapBelow(text: String): Float {
            ui.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(ui.activity.window.decorView, bars) }
            ui.waitForIdle()
            val button = ui.onAllNodes(button(text)).fetchSemanticsNodes().last()
            return (ui.activity.window.decorView.height - button.boundsInRoot.bottom) / dp
        }
        waitFor("No scans yet")
        tap("ID photos")
        val usual = gapBelow("Take photo")
        assertTrue("$usual", usual in 48f..70f)
        choose(portrait())
        waitFor("Your photo in the frame")
        assertEquals(usual, gapBelow("Next"), 1f)
        tap("Next")
        waitFor("on 1 sheet")
        assertEquals(usual, gapBelow("Share"), 1f)
        shot("p8-bars")
    }

    @Test
    fun aPhotoWithoutEnoughPixelsIsExplained() {
        waitFor("No scans yet")
        tap("ID photos")
        choose(File.createTempFile("tiny", ".jpg").also { ImageProcessor.save(Pictures.portrait(100, 140), it) })
        waitFor("It is too small to print")
        assertTrue(shown("For a good ID photo"))
        assertEquals(0, photos.size)
    }

    @Test
    fun aBrokenPhotoIsExplained() {
        waitFor("No scans yet")
        tap("ID photos")
        choose(File.createTempFile("not-a-photo", ".jpg").apply { writeText("hello") })
        waitFor("The photo could not be opened")
        assertTrue(shown("For a good ID photo"))
        assertEquals(0, photos.size)
    }
}
