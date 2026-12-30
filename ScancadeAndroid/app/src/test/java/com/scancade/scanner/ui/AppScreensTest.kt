package com.scancade.scanner.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import androidx.activity.ComponentDialog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scancade.scanner.Pictures
import com.scancade.scanner.PretendDownloads
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.export.hasRealSize
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.filterEnum
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.reminders.Notifications
import com.scancade.scanner.smart.NamingLanguage
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.update.News
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CountDownLatch

@RunWith(AndroidJUnit4::class)
class AppScreensTest : ScreenTest() {

    private val bill = listOf(
        "CITY POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 12/10/2026", "Due date: January 5, 2099",
        "Amount due: PHP 2,345.67", "Contact juan@example.com",
    )

    private fun save(pages: Int, text: List<String> = bill): Long = runBlocking {
        app.reader.lines = text
        val id = repository.createFromScan(
            List(pages) { ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 600, 850)), PageFilter.ORIGINAL) },
        )
        repository.processing.first { it.isEmpty() }
        id
    }

    private fun openBill() {
        tap("Invoice · City Power Co. · 10 Dec 2026")
        waitFor("Smart insights")
    }

    private fun scrollTo(text: String) {
        ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text) or hasContentDescription(text))
        ui.waitForIdle()
    }

    private val photo get() = ui.onAllNodes(hasContentDescription("Scanned page")).onFirst()

    @Test
    fun zoomsMovesAndDeletesPages() {
        val id = save(3)
        openBill()
        shot("a-document")
        tap("Page 1")
        waitFor("Page 1 of 3")
        waitFor("600 x 850")
        shot("b-page")

        photo.performTouchInput { swipeLeft() }
        waitFor("Page 2 of 3")

        photo.performTouchInput {
            pinch(center + Offset(-50f, 0f), center + Offset(-300f, 0f), center + Offset(50f, 0f), center + Offset(300f, 0f))
        }
        waitUntilGone("600 x 850")
        shot("c-zoomed")
        photo.performTouchInput { swipeLeft() }
        waitFor("Page 2 of 3")

        // Deleting a zoomed page used to leave swiping switched off.
        tap("Delete")
        shot("d-delete")
        tap("Delete")
        waitFor("of 2")
        photo.performTouchInput { swipeLeft() }
        tap("Delete")
        tap("Delete")
        waitFor("Page 1 of 1")
        tap("Rotate")
        waitFor("850 x 600")
        // Filters are chosen in Edit, not on the page itself.
        assertTrue(ui.onAllNodes(hasText(PageFilter.NO_SHADOWS.label)).fetchSemanticsNodes().isEmpty())
        tap("Edit")
        waitFor("Edit page 1")
        tap(PageFilter.NO_SHADOWS.label)
        waitFor("Preview with ${PageFilter.NO_SHADOWS.label}")
        shot("e1-edit")
        tap("Crop")
        waitFor("can't be brought back")
        shot("e2-edit-corners")
        tap("Next")
        waitFor("Preview with ${PageFilter.NO_SHADOWS.label}")
        tap("Save")
        waitFor("Page 1 of 1")
        waitUntil("it is stored") { runBlocking { repository.getPages(id).single().filterEnum == PageFilter.NO_SHADOWS } }
        waitFor("850 x 600")
        tap("Text")
        waitFor("Text on this page")
        waitFor("CITY POWER CO.")
        shot("e-text")
        swipeDownOn("CITY POWER CO.", "Copy", "Text on this page", title = "Text on this page")
        tap("Close")
        waitUntilGone("Text on this page")
    }

    @Test
    fun saysWhenThereIsANewerVersion() {
        // Offline when the app opened: nothing is said about it.
        waitFor("No scans yet")
        fun shown(text: String) = ui.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        assertFalse(shown("Later"))
        tap("Settings")
        scrollTo("Check now")
        tap("Check now")
        waitFor("There is no internet connection.")
        app.newestVersion = app.container.version
        tap("Check now")
        waitFor("You have the newest version")
        // What is in this version and the ones before, from the app itself.
        tap("What's new")
        waitFor("Version ${app.container.version}")
        shot("n1-own-news")
        tap("OK")
        waitUntilGone("Version ${app.container.version}")
        app.newestVersion = "99.1.0"
        app.newsOfNewest = "99.1.0\n- Something wonderful\n- Something else"
        tap("Check now")
        waitFor("Version 99.1.0 is here.")
        scrollTo("What's new")
        tap("What's new")
        waitFor("What's new in 99.1.0")
        waitFor("Something wonderful")
        shot("n2-news-of-update")
        tap("OK")
        waitUntilGone("Something wonderful")
        assertEquals("no browser", null, shadowOf(ui.activity).peekNextStartedActivity())
        scrollTo("Check once a day")
        shot("u1-settings")
        tap("Back")
        waitFor("Scancade 99.1.0 is here")
        shot("u2-notice")
        tap("What's new")
        waitFor("Something wonderful")
        ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        waitUntilGone("Something wonderful")
        tap("Later")
        waitUntilGone("Scancade 99.1.0 is here")
    }

    @Test
    fun tellsWhatIsNewOnceAfterAnUpdate() {
        waitFor("No scans yet")
        assertTrue("not when it is new here", ui.onAllNodes(hasText("What's new", substring = true)).fetchSemanticsNodes().isEmpty())
        app.container.settings.updates.seen = "0.13.0"
        app.startAgain()
        ui.activityRule.scenario.recreate()
        waitFor("What's new")
        waitFor("Version ${app.container.version}")
        shot("n3-after-update")
        tap("OK")
        waitUntilGone("Version ${app.container.version}")
        app.startAgain()
        ui.activityRule.scenario.recreate()
        waitFor("No scans yet")
        assertTrue("only once", ui.onAllNodes(hasText("What's new", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    /** Releasing without its news would tell people about the wrong version. */
    @Test
    fun theNewsBeginWithThisVersion() {
        val news = News.read(app.assets.open("whats-new.txt").bufferedReader().readText())
        assertEquals(app.container.version, news.first().version)
        news.zipWithNext { newer, older -> assertTrue("newest first", Updates.isNewer(newer.version, older.version)) }
    }

    private val installer = "application/vnd.android.package-archive"

    /** What was handed to Android's installer, read the way the installer reads it. */
    private fun handedOver(): ByteArray {
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val opened = shadowOf(ui.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(installer, opened.type)
        assertTrue("the installer may read it", opened.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val file = File(opened.data!!.path!!)
        assertEquals("the folder that file_paths.xml lets the installer read", File(app.cacheDir, "updates").canonicalPath, file.parentFile!!.canonicalPath)
        return file.readBytes()
    }

    @Test
    fun updatesItselfWithOneTap() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false) // Robolectric keeps this from one test to the next.
        waitFor("No scans yet")
        app.newestVersion = "99.1.0"
        runBlocking { app.container.updates.look() }
        waitFor("Scancade 99.1.0 is here")
        waitFor("allow Scancade to install apps")
        app.updateMayArrive = CountDownLatch(1)
        tap("Update")
        waitFor("Downloading")
        shot("u3-downloading")
        assertEquals("nothing opens before it is here", null, shadowOf(ui.activity).peekNextStartedActivity())
        app.updateMayArrive.countDown()
        assertTrue(handedOver().contentEquals(app.updateFile))
        // The user said no to Android: it can be tried again without another download, or left for later.
        waitFor("Version 99.1.0 is downloaded.")
        shot("u4-downloaded")
        assertEquals("opens only once by itself", null, shadowOf(ui.activity).peekNextStartedActivity())
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        tap("Install")
        assertTrue(handedOver().contentEquals(app.updateFile))
        tap("Later")
        waitUntilGone("is downloaded.")
    }

    @Test
    fun anUpdateThatIsNotRealIsNeverInstalled() {
        waitFor("No scans yet")
        app.newestVersion = "99.1.0"
        app.updateFile = ByteArray(300_000)
        tap("Settings")
        scrollTo("Check now")
        tap("Check now")
        waitFor("Version 99.1.0 is here.")
        scrollTo("Update")
        tap("Update")
        waitFor("couldn't be confirmed as the real Scancade")
        scrollTo("Try again")
        shot("u5-refused")
        assertTrue(ui.onAllNodes(hasText("Use the browser")).fetchSemanticsNodes().isEmpty())
        assertEquals(null, shadowOf(ui.activity).peekNextStartedActivity())
        app.updateFile = ByteArray(300_000) { it.toByte() }
        tap("Try again")
        assertTrue(handedOver().contentEquals(app.updateFile))
    }

    /** Android closes Scancade to update it, so it must not ask while pages are being worked on. */
    @Test
    fun waitsWithTheInstallerUntilTheUserIsBackHome() {
        save(1)
        app.newestVersion = "99.1.0"
        runBlocking { app.container.updates.look() }
        waitFor("Scancade 99.1.0 is here")
        app.updateMayArrive = CountDownLatch(1)
        tap("Update")
        waitFor("Downloading")
        scrollTo("Invoice · City Power Co. · 10 Dec 2026")
        openBill()
        app.updateMayArrive.countDown()
        waitUntil("the update is downloaded") { app.container.updateDownload.state.value is DownloadState.Ready }
        ui.waitForIdle()
        assertEquals(null, shadowOf(ui.activity).peekNextStartedActivity())
        phoneBack()
        assertTrue(handedOver().contentEquals(app.updateFile))
    }

    private val question = "Save your changes?"

    private fun savedPage(id: Long) = runBlocking { repository.getPages(id).single() }

    private fun openEditor() {
        tap("Edit")
        waitFor("Edit page 1")
        waitFor("Preview with ${PageFilter.ORIGINAL.label}")
    }

    /** The phone's own Back, by gesture or button. */
    private fun phoneBack() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun assertNotAsked() = assertTrue(ui.onAllNodes(hasText(question)).fetchSemanticsNodes().isEmpty())

    /** Drags the corner at [from] to [to], both as shares of the picture. */
    private fun dragCorner(from: Offset, to: Offset) {
        waitFor("Photo of the page")
        ui.onAllNodes(hasContentDescription("Photo of the page")).onFirst()
            .performTouchInput { swipe(percentOffset(from.x, from.y), percentOffset(to.x, to.y), 400) }
        ui.waitForIdle()
    }

    @Test
    fun backLeavesTheEditorAndAsksOnlyAboutChanges() {
        val id = save(1)
        val before = savedPage(id)
        openBill()
        tap("Page 1")

        // Nothing changed, or changed back again: straight out, not to the corners.
        openEditor()
        phoneBack()
        waitFor("Page 1 of 1")
        openEditor()
        tap(PageFilter.NO_SHADOWS.label)
        tap(PageFilter.ORIGINAL.label)
        repeat(4) { tap("Rotate") }
        tap("Back")
        waitFor("Page 1 of 1")
        assertNotAsked()

        // Changed: Back asks, and the answer can be to go on.
        openEditor()
        tap(PageFilter.NO_SHADOWS.label)
        waitFor("Preview with ${PageFilter.NO_SHADOWS.label}")
        phoneBack()
        waitFor(question)
        shot("q1-unsaved")
        ui.activityRule.scenario.recreate()
        waitFor(question)
        tap("Keep editing")
        waitUntilGone(question)
        waitFor("Preview with ${PageFilter.NO_SHADOWS.label}")
        tap("Back")
        tap("Discard")
        waitFor("Page 1 of 1")
        assertEquals("discarded", before, savedPage(id))

        // The discarded changes are gone the next time, too.
        openEditor()
        waitFor("Preview with ${PageFilter.ORIGINAL.label}")
        tap(PageFilter.NO_SHADOWS.label)
        tap("Rotate")
        tap("Back")
        waitFor(question)
        tap("Save")
        waitFor("Page 1 of 1")
        waitFor("850 x 600")
        assertEquals(PageFilter.NO_SHADOWS, savedPage(id).filterEnum)
    }

    @Test
    fun leavingTheCornersOfASavedPage() {
        val id = save(1)
        val before = savedPage(id)
        openBill()
        tap("Page 1")
        openEditor()

        // Back returns to the filters, where the corners were opened from.
        tap("Crop")
        waitFor("can't be brought back")
        phoneBack()
        waitFor("Remove background")
        // Corners that make no page are put back; otherwise there would be nothing to show.
        tap("Crop")
        dragCorner(Offset(0.01f, 0.01f), Offset(0.9f, 0.95f))
        waitFor("The sides of the page can't cross.")
        tap("Cancel")
        waitFor("it can't be saved like this")
        shot("q2-crossed")
        ui.onNode(hasText("Save")).assertIsNotEnabled()
        tap("Keep editing")
        phoneBack()
        waitFor("Remove background")
        waitFor("Preview with ${PageFilter.ORIGINAL.label}")
        phoneBack()
        waitFor("Page 1 of 1")
        assertNotAsked()
        assertEquals(before, savedPage(id))

        // Cancel on the corners leaves the editor, but doesn't lose a trim unasked.
        openEditor()
        tap("Crop")
        dragCorner(Offset(0.99f, 0.99f), Offset(0.99f, 0.5f))
        dragCorner(Offset(0.01f, 0.99f), Offset(0.01f, 0.5f))
        tap("Cancel")
        waitFor(question)
        tap("Save")
        waitFor("Page 1 of 1")
        waitUntil("the trim is saved") { savedPage(id).originalPath != before.originalPath }
        val (w, h) = ImageProcessor.sizeOf(savedPage(id).imagePath)!!
        assertTrue("trimmed to its upper half: $w x $h", w in 560..600 && h in 380..480)
    }

    private val larger = "What is moved, larger"

    private fun isLarger() = ui.onAllNodes(hasContentDescription(larger)).fetchSemanticsNodes().isNotEmpty()

    /** Puts a finger on the photo and moves it a little, without letting go. */
    private fun holdCorner(at: Offset, moved: Offset) {
        val photo = ui.onAllNodes(hasContentDescription("Photo of the page")).onFirst()
        photo.performTouchInput { down(percentOffset(at.x, at.y)) }
        photo.performTouchInput { repeat(4) { moveBy(Offset(moved.x * width / 4, moved.y * height / 4)) } }
        ui.waitForIdle()
    }

    private fun letGo() {
        ui.onAllNodes(hasContentDescription("Photo of the page")).onFirst().performTouchInput { up() }
        ui.waitForIdle()
    }

    /** On every kind of screen, and only if it is wanted. */
    @Test
    fun aCornerIsSeenLargerWhileItIsHeld() {
        save(1)
        openBill()
        tap("Page 1")
        openEditor()
        tap("Crop")
        for ((screen, letters) in listOf("w411dp-h891dp-port" to 1f, "w320dp-h480dp-port" to 1f, "w360dp-h640dp-port" to 2f, "w640dp-h360dp-land" to 1f, "w800dp-h1280dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Photo of the page")
            assertFalse(isLarger())
            for ((n, corner) in listOf(
                Offset(0.02f, 0.02f) to Offset(0.05f, 0.08f), Offset(0.98f, 0.98f) to Offset(-0.05f, -0.08f), // The two corners.
                Offset(0.5f, 0.98f) to Offset(0f, -0.06f), Offset(0.96f, 0.5f) to Offset(-0.06f, 0f), // The lower and the right side.
            ).withIndex()) {
                holdCorner(corner.first, corner.second)
                assertTrue(screen, isLarger())
                shot("z-$screen-$letters-$n")
                letGo()
                assertFalse(screen, isLarger())
            }
            val zoom = ui.onNode(hasContentDescription("Show what you move larger")).assertIsDisplayed().fetchSemanticsNode()
            assertEquals("the whole button on $screen", zoom.size.height.toFloat(), zoom.boundsInRoot.height, 1f)
            for (name in listOf("Left", "Right", "Auto crop", "All", "Zoom", "Cancel", "Next")) {
                ui.onAllNodes(hasText(name), useUnmergedTree = true).onLast().assertIsDisplayed()
                val laidOut = mutableListOf<TextLayoutResult>()
                ui.onAllNodes(hasText(name), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
                assertTrue("$name is cut off on $screen", laidOut.single().let { it.size.width >= it.multiParagraph.maxIntrinsicWidth - 1 && it.lineCount == 1 })
            }
            // There is still a page to see.
            val photo = ui.onNode(hasContentDescription("Photo of the page")).fetchSemanticsNode().size
            assertTrue("$photo on $screen", photo.height >= 110 * ui.density.density)
        }

        // Without it corners can be moved just the same, also after the app was closed.
        tap("Show what you move larger")
        ui.activityRule.scenario.recreate()
        waitFor("Photo of the page")
        holdCorner(Offset(0.02f, 0.98f), Offset(0.05f, -0.05f))
        assertFalse(isLarger())
        letGo()
        assertFalse(app.container.settings.zoomCorners.value)
    }

    @Test
    fun deletingAPageFromTheDocumentAsksFirst() {
        val id = save(2)
        openBill()
        fun hold() = ui.onAllNodes(hasContentDescription("Page 2")).onFirst().performTouchInput { longClick() }
        scrollTo("Page 2")
        hold()
        tap("Delete page")
        waitFor("Delete page 2?")
        tap("Cancel")
        waitUntilGone("Delete page 2?")
        assertEquals(2, runBlocking { repository.getPages(id).size })
        hold()
        tap("Delete page")
        tap("Delete")
        waitUntil("it is stored") { runBlocking { repository.getPages(id).size == 1 } }
        waitFor("1 page")
    }

    @Test
    fun deletingTheLastPageGoesBackToTheDocument() {
        save(1)
        openBill()
        tap("Page 1")
        tap("Delete")
        tap("Delete")
        waitFor("0 pages")
        shot("b-empty")
        ui.onNodeWithText("Download").assertIsNotEnabled()
        ui.onNodeWithText("Share").assertIsNotEnabled()
        waitFor("Add pages")
        shot("f-empty-document")
    }

    @Test
    fun sharesACopyWithPersonalInfoHidden() {
        save(1)
        openBill()
        tap("Share")
        waitFor("Save or share")
        shot("g-share")
        tap("Images (PNG)")
        waitFor("PNG keeps every detail of the saved page, but the files are several times larger than JPG.")
        shot("g-share-png")
        tap("PDF")
        ui.onNodeWithText("Hide personal info").performScrollTo()
        tap("Hide personal info")
        Thread.sleep(500)
        shot("h-share-hide")
        tap("Share…")
        waitFor("1 piece of personal info was hidden")
        val chooser = shadowOf(ui.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val sent = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("application/pdf", sent.type)
        val file = File(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!)
        val pdf = file.readText(Charsets.ISO_8859_1)
        assertTrue(file.name, file.name.startsWith("Invoice") && pdf.startsWith("%PDF"))
        assertFalse("juan" in pdf)
    }

    // ------------------------------------------------------------------ Google Drive

    private val driveUploads = ComponentName(ShareUtil.DRIVE, "sample.Upload")
    private val driveCopies = ComponentName(ShareUtil.DRIVE, "sample.CopyText")

    /** A pretend Google Drive app with two windows, of which only one uploads. */
    private fun installDrive() {
        val phone = shadowOf(app.packageManager)
        for ((window, types, actions) in listOf(
            Triple(driveCopies, "text/plain", listOf(Intent.ACTION_SEND)),
            Triple(driveUploads, "*/*", listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)),
        )) {
            phone.addOrUpdateActivity(ActivityInfo().apply { packageName = window.packageName; name = window.className; exported = true })
            for (action in actions) phone.addIntentFilterForActivity(window, IntentFilter(action, types).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
    }

    /** Robolectric keeps the apps of the phone from one test to the next. */
    @After
    fun removeDrive() {
        shadowOf(app.packageManager).run { removeActivity(driveUploads); removeActivity(driveCopies) }
        shadowOf(app).checkActivities(false)
    }

    /** What Google Drive was opened with: straight away, without Android's menu of apps. */
    private fun sentToDrive(): Pair<String?, List<File>> {
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val intent = shadowOf(ui.activity).nextStartedActivity
        assertEquals("the window that uploads", driveUploads, intent.component)
        assertTrue("Drive may read the files", intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val files = when (intent.action) {
            Intent.ACTION_SEND -> listOf(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!)
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
            else -> throw AssertionError("${intent.action}")
        }
        return intent.type to files.map { File(it.path!!) }
    }

    @Test
    fun aScanIsSavedToGoogleDrive() {
        installDrive()
        save(2)
        openBill()
        tap("Share")
        waitFor("Preview of page 1 of 2")
        shot("g-share-drive")
        ui.onNodeWithText("Hide personal info").performScrollTo()
        tap("Hide personal info")
        tap("Google Drive")
        waitFor("of personal info w")
        val (type, pdf) = sentToDrive()
        assertEquals("application/pdf", type)
        assertEquals("Invoice - City Power Co. - 10 Dec 2026.pdf", pdf.single().name)
        val text = pdf.single().readText(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF") && "juan" !in text)

        tap("Share")
        tap("Images (JPG)")
        tap("Google Drive")
        val (pictures, both) = sentToDrive()
        assertEquals("image/jpeg", pictures)
        assertEquals(listOf("_1.jpg", "_2.jpg"), both.map { it.name.takeLast(6) })
        assertTrue(both.all { it.length() > 0 })

        // Its other window takes texts, too, but doesn't save them.
        tap("Share")
        tap("Text (TXT)")
        tap("Google Drive")
        val (words, txt) = sentToDrive()
        assertEquals("text/plain", words)
        assertTrue(txt.single().readText().contains("City Power", ignoreCase = true))
        assertNull("nothing else was opened", shadowOf(ui.activity).peekNextStartedActivity())
    }

    @Test
    fun aScanIsSavedOnThePhone() {
        val phone = PretendDownloads.install()
        save(2)
        openBill()
        tap("Share")
        waitFor("Preview of page 1 of 2")
        shot("d-share")
        ui.onNodeWithText("Hide personal info").performScrollTo()
        tap("Hide personal info")
        tap("Download")
        waitFor("of personal info w")
        waitUntil("the PDF is saved") { phone.seen.size == 1 }
        val pdf = phone.seen.getValue("Download/Scancade/Invoice - City Power Co. - 10 Dec 2026.pdf").readText(Charsets.ISO_8859_1)
        assertTrue(pdf.startsWith("%PDF") && "juan" !in pdf)
        waitFor("\"Invoice - City Power Co. - 10 Dec 2026.pdf\" is now in Downloads › Scancade.")
        shot("d-saved")

        // From the menu, too, where people look for it.
        tap("More")
        shot("d-menu")
        tap("Download")
        waitFor("Save on your phone")
        tap("Images (JPG)")
        tap("Download")
        waitUntil("both pictures are saved") { phone.seen.size == 3 }
        val folder = "Download/Scancade/Invoice - City Power Co. - 10 Dec 2026"
        assertEquals(setOf("$folder/Invoice - City Power Co. - 10 Dec 2026_1.jpg", "$folder/Invoice - City Power Co. - 10 Dec 2026_2.jpg"), phone.seen.keys.filter { it.endsWith(".jpg") }.toSet())
        assertTrue(phone.seen.values.all { it.length() > 0 })
        assertNull("no other app was opened", shadowOf(ui.activity).peekNextStartedActivity())
    }

    /** On Android 8 or 9: opens a scan, taps Download, and answers what Android asks before the first one. Returns our folder. */
    private fun downloadOnAnOlderPhone(answer: Int): File {
        app.olderPhone = true
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Scancade")
        folder.deleteRecursively()
        save(1)
        openBill()
        tap("Share")
        tap("Download")
        waitUntil("Android asks") { shadowOf(ui.activity).lastRequestedPermission != null }
        val asked = shadowOf(ui.activity).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), asked.requestedPermissions.toList())
        assertFalse("not before it is allowed", folder.exists())
        if (answer == PackageManager.PERMISSION_GRANTED) shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ui.runOnUiThread { ui.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(answer)) }
        return folder
    }

    @Test
    fun olderPhonesAskBeforeTheFirstDownload() {
        val folder = downloadOnAnOlderPhone(PackageManager.PERMISSION_GRANTED)
        waitFor("is now in Downloads › Scancade.")
        tap("Share")
        tap("Download")
        waitFor("\"Invoice - City Power Co. - 10 Dec 2026 (1).pdf\" is now in Downloads › Scancade.")
        assertEquals(setOf("Invoice - City Power Co. - 10 Dec 2026.pdf", "Invoice - City Power Co. - 10 Dec 2026 (1).pdf"), folder.list().orEmpty().toSet())
    }

    @Test
    fun notAllowingItIsExplained() {
        val folder = downloadOnAnOlderPhone(PackageManager.PERMISSION_DENIED)
        waitFor("To save files, allow Scancade to use the storage")
        assertFalse(folder.exists())
    }

    /** Without the app there is no button that leads nowhere, and one that fails says so. */
    @Test
    fun withoutGoogleDriveNothingBreaks() {
        save(1)
        openBill()
        tap("Share")
        waitFor("Preview of page 1 of 1")
        waitFor("Share…")
        assertTrue(ui.onAllNodes(hasText("Google Drive")).fetchSemanticsNodes().isEmpty())
        ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        waitUntilGone("Share…")

        installDrive()
        tap("Share")
        waitFor("Google Drive")
        removeDrive() // Uninstalled while the window was open.
        tap("Google Drive")
        waitFor("Google Drive didn't open. Try Share instead.")
        assertNull(shadowOf(ui.activity).peekNextStartedActivity())
        shot("g-share-drive-gone")
    }

    /** All buttons can be read in full and tapped on every phone, with the Google Drive app and without. */
    @Test
    fun theShareButtonsFitEveryScreen() {
        save(1)
        openBill()
        for (drive in listOf(true, false)) for ((screen, letters) in listOf("w320dp-h533dp-port" to 1f, "w360dp-h640dp-port" to 1f, "w360dp-h740dp-port" to 1.3f, "w360dp-h640dp-port" to 2f, "w800dp-h360dp-land" to 1f, "w411dp-h891dp-port" to 1f)) {
            if (drive) installDrive() else removeDrive()
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Smart insights")
            tap("Share")
            waitFor("Preview of page 1 of 1")
            for (name in listOfNotNull("Download", "Google Drive".takeIf { drive }, "Share…")) {
                val button = ui.onAllNodes(hasText(name)).onLast() // In the window; the scan behind it has a Download button of its own.
                if (runCatching { button.assertIsDisplayed() }.isFailure) button.performScrollTo().assertIsDisplayed()
                val laidOut = mutableListOf<TextLayoutResult>()
                ui.onAllNodes(hasText(name), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
                val text = laidOut.single()
                assertTrue("$name is cut off on $screen with letters $letters: ${text.size.width} of ${text.multiParagraph.maxIntrinsicWidth}", text.size.width >= text.multiParagraph.maxIntrinsicWidth)
            }
            shot("g-${if (drive) "drive" else "nodrive"}-$screen-$letters")
            ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            waitUntilGone("Share…")
        }
    }

    /** Saving a scan on the phone doesn't have to be looked for: the button is on the scan's own screen. */
    @Test
    fun theScanItselfHasADownloadButton() {
        val phone = PretendDownloads.install()
        save(2)
        openBill()
        for ((screen, letters) in listOf("w360dp-h780dp-port" to 1f, "w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w360dp-h780dp-port" to 2f, "w320dp-h568dp-port" to 2f, "w800dp-h360dp-land" to 1f, "w568dp-h320dp-land" to 1.5f, "w411dp-h891dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Smart insights")
            shot("b-scan-$screen-$letters")
            // The amount is never shortened, and no word is broken in two.
            for (text in listOf("Smart insights", "Total PHP 2,345.67")) {
                val laidOut = mutableListOf<TextLayoutResult>()
                ui.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
                val lines = laidOut.single()
                assertFalse("$text is cut off on $screen with letters $letters", (0 until lines.lineCount).any { lines.isLineEllipsized(it) })
                for (line in 1 until lines.lineCount) assertEquals("$text breaks a word on $screen with letters $letters", ' ', text[lines.getLineStart(line) - 1])
            }
            val (download, share, add) = listOf("Download", "Share", "Add pages").map { name ->
                val laidOut = mutableListOf<TextLayoutResult>()
                ui.onNodeWithText(name, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
                val text = laidOut.single()
                assertTrue("$name is cut off on $screen with letters $letters", text.size.width >= text.multiParagraph.maxIntrinsicWidth)
                ui.onNodeWithText(name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            }
            val name = "$screen with letters $letters"
            if (letters == 2f || screen == "w320dp-h568dp-port") assertTrue(name, share.bottom <= add.top) else assertEquals(name, share.top, add.top)
            if (screen.endsWith("land")) assertEquals(name, share.top, download.top) else assertTrue("above the others on $name", download.bottom <= share.top)
        }
        tap("Download")
        waitFor("Save on your phone")
        waitFor("Preview of page 1 of 2")
        shot("b-window")
        for (other in listOf("Share…", "Google Drive")) ui.onNodeWithText(other).assertDoesNotExist()
        tap("Images (JPG)")
        tap("Download")
        waitFor("2 pictures are now in Downloads › Scancade › Invoice - City Power Co. - 10 Dec 2026.")
        shot("b-saved")
        assertEquals(2, phone.seen.size)
    }

    /** Swipes down, slowly and quickly, on everything that says one of [places]: people do that to scroll back up. */
    private fun swipeDownOn(vararg places: String, title: String) {
        for (place in places) for (duration in listOf(60L, 400L)) repeat(2) {
            val top = ui.onNodeWithText(title).fetchSemanticsNode().positionInWindow.y
            val node = ui.onAllNodes(hasText(place, substring = true) or hasContentDescription(place)).onLast() // In the window, which is in front.
            if (runCatching { node.assertIsDisplayed() }.isFailure) node.performScrollTo()
            node.performTouchInput { swipe(center, center + Offset(0f, 1200f), duration) }
            ui.waitForIdle()
            assertEquals("the window stays where it is after a swipe on $place in $duration ms", top, ui.onNodeWithText(title).assertIsDisplayed().fetchSemanticsNode().positionInWindow.y)
        }
    }

    /** Swiping down scrolls, and never throws people out of what they are choosing. */
    @Test
    fun swipingDownDoesNotCloseTheWindow() {
        save(1)
        openBill()
        for (screen in listOf("w411dp-h891dp-port", "w360dp-h640dp-port", "w800dp-h360dp-land")) {
            RuntimeEnvironment.setQualifiers("+$screen")
            ui.activityRule.scenario.recreate()
            waitFor("Smart insights")
            for ((open, title) in listOf("Share" to "Save or share", "Send to computer" to "Send to computer")) {
                tap(open)
                waitFor("Preview of page 1 of 1")
                tap("Images (PNG)")
                tap("PDF")
                swipeDownOn("Searchable PDF", "Hide personal info", "Paper size", "Images (JPG)", "Preview of page 1 of 1", title, title = title)
                // It still scrolls: down to the last choice, and with a swipe back up to the first.
                ui.onNodeWithText("Hide personal info").performScrollTo()
                val before = ui.onNodeWithText("Images (JPG)").fetchSemanticsNode().positionInWindow.y
                ui.onNodeWithText("Hide personal info").performTouchInput { swipe(center, center + Offset(0f, 1500f), 200) }
                ui.waitForIdle()
                val after = ui.onNodeWithText("Images (JPG)").assertIsDisplayed().fetchSemanticsNode().positionInWindow.y
                assertTrue("scrolled back up on $screen: $before, $after", after >= before)
                shot("c-${title.take(4)}-$screen")
                tap("Close")
                waitUntilGone("Searchable PDF")
            }
        }
    }

    /** Before anything is sent to the computer, its pages can be seen and opened large. */
    @Test
    fun theFileIsShownBeforeItIsSent() {
        save(3)
        openBill()
        tap("Send to computer")
        waitFor("Preview of page 1 of 3")
        waitFor("Invoice - City Power Co. - 10 Dec 2026.pdf · 3 pages")
        shot("g-send-preview")
        tap("Preview of page 2 of 3")
        waitFor("Page 2 of 3")
        waitFor("Page 2, large")
        shot("g-send-preview-large")
        ui.onNodeWithContentDescription("Page 2, large").performTouchInput { swipeLeft() }
        waitFor("Page 3 of 3")
        ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        waitUntilGone("Page 3 of 3")
        tap("Images (JPG)")
        waitFor("Invoice - City Power Co. - 10 Dec 2026_1.jpg · 3 pictures")
        tap("Text (TXT)")
        waitFor("Invoice - City Power Co. - 10 Dec 2026.txt")
        waitFor("Preview of the text")
        shot("g-send-preview-text")
        assertNull("nothing was sent yet", shadowOf(ui.activity).peekNextStartedActivity())
    }

    /** Small phones, large letters and phones on their side: the preview must leave room for the choices, and both be reached. */
    @Test
    fun thePreviewFitsEveryScreen() {
        save(2)
        openBill()
        for ((screen, letters) in listOf("w320dp-h533dp-port" to 1f, "w360dp-h640dp-port" to 1.5f, "w800dp-h360dp-land" to 1f, "w411dp-h891dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Smart insights")
            tap("Send to computer")
            waitFor("Preview of page 1 of 2")
            shot("g-preview-$screen")
            ui.onNodeWithText("Hide personal info").performScrollTo().assertIsDisplayed()
            // On tall screens it stays in view below the choices.
            val send = ui.onNodeWithText("Scan QR code on computer")
            if (runCatching { send.assertIsDisplayed() }.isFailure) send.performScrollTo().assertIsDisplayed()
            ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            waitUntilGone("Scan QR code on computer")
        }
    }

    /** What can't be shown must neither load forever nor keep the file from being sent. */
    @Test
    fun aPreviewThatFailsSaysSo() {
        save(1)
        openBill()
        tap("Share")
        waitFor("Preview of page 1 of 1")
        app.reader.fails = true
        ui.onNodeWithText("Hide personal info").performScrollTo()
        tap("Hide personal info")
        waitFor("No preview")
        app.reader.fails = false
        tap("Hide personal info")
        waitUntilGone("No preview")
        tap("Share…")
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
    }

    @Test
    fun thePaperSizeIsChosenAndRemembered() {
        save(1)
        openBill()
        tap("Share")
        waitFor("21 × 29.7 cm, the usual size in most countries.")
        tap("Images (JPG)")
        waitUntilGone("Paper size")
        tap("PDF")
        tap("Long bond")
        waitFor("8.5 × 13 inches, also called folio.")
        shot("g-share-paper")
        tap("Share…")
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val sent = shadowOf(ui.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val pdf = File(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!).readText(Charsets.ISO_8859_1)
        assertTrue("/MediaBox [0 0 612.00 936.00]" in pdf)

        tap("Share")
        waitFor("8.5 × 13 inches, also called folio.")
        assertEquals(PaperSize.LONG_BOND, com.scancade.scanner.data.Settings(app).paperSize.value)
    }

    @Test
    fun aPaperSizeOfOnesOwnIsTypedUsedAndRemembered() {
        save(1)
        openBill()
        tap("Share")
        waitFor(PaperSize.A4.about)
        tap("Custom size…")
        waitFor("Type both sides, from 2.5 to 120 cm.")
        ui.onNodeWithText("Use it").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Width in cm").performTextInput("1x0")
        ui.onNodeWithContentDescription("Height in cm").performTextInput("200")
        waitFor("Each side can be from 2.5 to 120 cm.")
        ui.onNodeWithText("Use it").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Height in cm").performTextReplacement("15,24")
        waitFor("Your own size, the same as 3.94 × 6 inches.")
        shot("g-paper-own")
        // Into the other unit and back, without losing anything.
        tap("inches")
        waitFor("Your own size, the same as 10.01 × 15.24 cm.")
        ui.onNodeWithContentDescription("Width in inches").assert(hasText("3.94"))
        tap("cm")
        ui.onNodeWithContentDescription("Width in cm").assert(hasText("10"))
        ui.onNodeWithContentDescription("Height in cm").assert(hasText("15,24"))
        tap("Use it")
        waitUntilGone("Custom paper size")
        waitFor("Your own size, the same as 3.94 × 6 inches.")
        ui.onNodeWithText("10 × 15.24 cm").performScrollTo().assertIsSelected()
        shot("g-share-paper-own")
        tap("Share…")
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val sent = shadowOf(ui.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val pdf = File(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!).readText(Charsets.ISO_8859_1)
        assertTrue("/MediaBox [0 0 283.46 432.00]" in pdf)
        // Another one is chosen: it can still be chosen again.
        tap("Share")
        waitFor("Your own size, the same as 3.94 × 6 inches.")
        tap("A5")
        waitFor(PaperSize.A5.about)
        val kept = com.scancade.scanner.data.Settings(app)
        assertEquals("A5" to "10 × 15.24 cm", kept.paperSize.value.label to kept.ownPaper.value!!.label)
        // By hand, the page lies the way it was typed.
        tap("Custom")
        waitFor("Paper: A5")
        tap("Paper: A5")
        waitFor("10 × 15.24 cm")
        tap("Custom size…")
        waitFor("Custom paper size")
        ui.onNodeWithContentDescription("Width in cm").performTextReplacement("20")
        ui.onNodeWithContentDescription("Height in cm").performTextReplacement("12")
        tap("Use it")
        waitFor("Paper: 12 × 20 cm")
        shot("g-custom-paper-own")
        tap("Done")
        waitUntilGone("Start over")
        waitFor("Your own size, the same as 4.72 × 7.87 inches.")
        tap("Share…")
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val again = shadowOf(ui.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val wide = File(again.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!).readText(Charsets.ISO_8859_1)
        assertTrue("on its side", "/MediaBox [0 0 566.93 340.16]" in wide)
    }

    @Test
    fun anIdIsSharedInItsRealSizeAndOtherScansAsFullPages() {
        save(1)
        openBill()
        tap("Share")
        waitFor("Every page is as large as the paper allows.")
        // Layouts for IDs would only confuse with a bill.
        for (id in PageLayout.entries.filter { it.isForId }) ui.onNodeWithText(id.label).assertDoesNotExist()
        ui.onNodeWithText("Size of the ID").assertDoesNotExist()
        tap("With margins")
        waitFor("White around every page, for printers that cut off the edges and for punching holes.")
        ui.onNodeWithText("Two per page").assertDoesNotExist()
        assertEquals("only IDs are remembered", PageLayout.ID_STACKED, com.scancade.scanner.data.Settings(app).idLayout.value)
        ui.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        waitUntilGone("Share…")
        runBlocking { repository.setCategory(repository.observeLibrary("").first().single().document.id, DocCategory.ID_CARD) }
        waitFor("ID / Card")
        tap("Share")
        waitFor("The ID in its real size, in the middle of the page.")
        ui.onNodeWithText("With margins").assertDoesNotExist()
        waitFor("8.6 × 5.4 cm, the size of national IDs, licenses, bank and school cards.")
        shot("g-share-id")
        tap("Large ID")
        tap("Share…")
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val sent = shadowOf(ui.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val pdf = File(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!).readText(Charsets.ISO_8859_1)
        assertTrue("a line to cut along", "0.6 G 0.5 w" in pdf)
        assertEquals(CardSize.LARGE, com.scancade.scanner.data.Settings(app).cardSize.value)
    }

    @Test
    fun bothSidesOfAnIdArePlacedByHand() {
        save(2)
        openBill()
        runBlocking { repository.setCategory(repository.observeLibrary("").first().single().document.id, DocCategory.ID_CARD) }
        waitFor("ID / Card")
        tap("Share")
        waitFor("Front and back beside each other, in their real size and in the middle of the page.")
        shot("g-share-id-both")
        tap("Custom")
        waitFor("Start over")
        shot("g-custom")
        val before = Placement.of(List(2) { 600 to 850 }, PageLayout.ID_SIDE_BY_SIDE, PaperSize.A4, CardSize.CARD)
        ui.onNode(hasContentDescription("with the scans to place", substring = true)).performTouchInput {
            // From the front, which is chosen already, down and to the left.
            val from = center - Offset(width * 0.22f, 0f)
            swipe(from, from + Offset(-width * 0.05f, height * 0.2f), 300)
        }
        ui.waitForIdle()
        shot("g-custom-moved")
        tap("Paper: A4")
        waitFor(PaperSize.LONG_BOND.about)
        shot("g-custom-paper")
        tap("Long bond")
        waitFor("Paper: Long bond")
        tap("Undo")
        waitFor("Paper: A4")
        tap("Done")
        waitUntilGone("Start over")
        waitFor("Placed by you: move and resize everything as you like.")
        val placed = com.scancade.scanner.data.Settings(app).idPlacement.value!!
        assertEquals(PaperSize.A4, com.scancade.scanner.data.Settings(app).paperSize.value)
        assertTrue("${placed.find(0)}", placed.find(0)!!.y > before.find(0)!!.y + 60 && placed.find(0)!!.x < before.find(0)!!.x - 5)
        assertEquals("the back stays", before.find(1)!!.y, placed.find(1)!!.y, 0.5f)
        assertTrue("still its real size", placed.pages.single().scans.all { it.hasRealSize(CardSize.CARD) })
        tap("Share…")
        waitUntil("another app is opened") { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val sent = shadowOf(ui.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val pdf = File(sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.path!!).readText(Charsets.ISO_8859_1)
        val at = placed.find(0)!!
        assertTrue("where it was put", String.format(java.util.Locale.US, "q 1 0 0 1 %.2f %.2f cm", at.x, placed.pages[0].height - at.bottom) in pdf)
        // The next ID starts the same way.
        tap("Share")
        waitFor("Placed by you: move and resize everything as you like.")
        shot("g-share-custom")
        // The paper chosen while placing is the paper of the file, and the usual one from now on.
        ui.onNodeWithText("Move and resize").performScrollTo().performClick()
        waitFor("Paper: A4")
        tap("Paper: A4")
        waitFor(PaperSize.LONG_BOND.about)
        tap("Long bond")
        waitFor("Paper: Long bond")
        tap("Done")
        waitUntilGone("Start over")
        waitFor(PaperSize.LONG_BOND.about.take(20))
        val kept = com.scancade.scanner.data.Settings(app)
        assertEquals(PaperSize.LONG_BOND, kept.paperSize.value)
        assertEquals(PaperSize.LONG_BOND, kept.idPlacement.value!!.paper)
        assertEquals("as far from the middle", placed.find(0)!!.centerY - 842f / 2, kept.idPlacement.value!!.find(0)!!.centerY - 936f / 2, 0.5f)
    }

    /** Small phones, large letters, a phone on its side, and one that is turned while a scan is being placed. */
    @Test
    fun placingByHandWorksOnEveryScreen() {
        save(2)
        openBill()
        runBlocking { repository.setCategory(repository.observeLibrary("").first().single().document.id, DocCategory.ID_CARD) }
        waitFor("ID / Card")
        val paper = hasContentDescription("with the scans to place", substring = true)
        fun back() = ui.runOnUiThread { (ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        for ((screen, letters) in listOf("w320dp-h533dp-port" to 1.5f, "w360dp-h640dp-port" to 1f, "w800dp-h360dp-land" to 1.3f, "w411dp-h891dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            waitFor("Smart insights")
            tap("Share")
            waitFor("Preview of page 1 of 1")
            ui.onNodeWithText("Custom").performScrollTo().performClick()
            waitFor("Start over")
            // Whatever has to be scrolled to, how it is done is seen first.
            ui.onNodeWithText("Drag a scan to move it.", substring = true).assertIsDisplayed()
            // It opens as the last ID was placed.
            ui.onNodeWithText("Start over").performScrollTo().performClick()
            waitUntilGone("Page 1 of 2")
            shot("g-custom-$screen")
            val size = ui.onNode(paper).fetchSemanticsNode().size
            val dp = app.resources.displayMetrics.density
            assertTrue("$screen: the page has $size", size.width / dp > 150 && size.height / dp > 150)
            for (text in listOf("Undo", "Turn", "Real size", "Same size", "Turn paper", "To a new page", "Paper: A4", "Start over")) ui.onNodeWithText(text).performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Turn paper").performScrollTo().performClick()
            ui.onNodeWithText("To a new page").performScrollTo().performClick()
            waitFor("Page 2 of 2")
            ui.activityRule.scenario.recreate()
            waitFor("Page 2 of 2")
            ui.onNodeWithText("Done").assertIsDisplayed()
            // Back keeps what is seen, as Done does.
            back()
            waitUntilGone("Start over")
            waitFor("Preview of page 2 of 2")
            assertEquals(2, com.scancade.scanner.data.Settings(app).idPlacement.value!!.pages.size)
            // And as it was, for the next screen.
            ui.onNodeWithText("Side by side").performScrollTo().performClick()
            waitFor("Preview of page 1 of 1")
            back()
            waitUntilGone("Side by side")
        }
    }

    @Test
    fun setsAndDeletesAReminder() {
        save(1)
        openBill()
        tap("Remind me")
        waitFor("Reminder set")
        assertEquals(1, app.alarms.set.size)
        tap("Back")
        tap("Reminders")
        waitFor("2 Jan 2099, 09:00")
        shot("i-reminders")
        tap("Delete reminder")
        waitFor("No reminders yet")
        assertTrue(app.alarms.set.isEmpty())
    }

    @Test
    fun expensesAreWithTheReceiptsAndInvoices() {
        save(1)
        save(1, listOf("SAMPLE MART", "OFFICIAL RECEIPT", "Date: December 18, 2026", "TOTAL PHP 24.80", "Thank you, come again!"))
        waitFor("Receipt · Sample Mart · 18 Dec 2026")
        fun shown(text: String) = ui.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        assertFalse("not among all scans", shown("Expenses") || shown("Make a report"))
        // The chips come before the cards, which say what they are as well.
        fun choose(type: String) = ui.onAllNodes(button(type)).onFirst().performClick()
        choose("Receipt")
        waitUntilGone("Invoice · City Power Co. · 10 Dec 2026")
        waitFor("Make a report")
        choose("Invoice")
        waitFor("Expenses")
        waitUntilGone("Receipt · Sample Mart · 18 Dec 2026")
        shot("t-expenses")
        tap("Make a report")
        waitFor("2 documents")
        waitFor("Sample Mart")
        waitFor("City Power Co.")
        tap("Back")
        waitFor("Make a report")
    }

    @Test
    fun searchesInsideThePages() {
        save(1)
        runBlocking { repository.rename(save(1, listOf("MEETING NOTES", "Bring the blue folder")), "Notes") }
        waitFor("Notes")
        shot("j-library")
        tap("Search")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("blue folder")
        waitUntilGone("Invoice · City Power Co.")
        waitFor("Notes")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("nowhere")
        waitFor("Nothing matches \"nowhere\".")
        shot("k-search")
        tap("Close search")
        waitFor("Invoice · City Power Co.")
    }

    @Test
    fun scansWithoutATypeAreKeptTogetherUntilTheyAreSorted() {
        save(1)
        val id = save(1, listOf("Bring the blue folder"))
        runBlocking { repository.rename(id, "Folder") }
        waitFor("Folder")
        ui.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("Unrecognized") and hasClickAction())
        shot("q1-chips")
        // The first one is the chip; the scan itself says it too.
        ui.onAllNodes(hasText("Unrecognized") and hasClickAction()).onFirst().performClick()
        waitUntilGone("Invoice · City Power Co.")
        waitFor("Scancade couldn't tell what these are.")
        shot("q2-unrecognized")
        ui.onAllNodes(hasText("Folder")).onFirst().performTouchInput { longClick() }
        tap("Set type")
        waitFor("Document type")
        shot("q3-set-type")
        tap("Notes")
        waitFor("Nothing to sort: every scan has a type.")
        assertEquals(DocCategory.NOTES, runBlocking { repository.getDocument(id)!!.categoryEnum })
    }

    @Test
    fun changesTypeFilterAndOrderOfADocument() { // Not the name: a text field in a dialog never settles in Robolectric.
        val id = save(2)
        openBill()
        tap("More")
        shot("l-menu")
        tap("Document type")
        shot("n-type")
        tap(DocCategory.CONTRACT.label)
        waitUntil("it is stored") { runBlocking { repository.getDocument(id)!!.categoryEnum == DocCategory.CONTRACT } }
        tap("More")
        tap("Filter all pages")
        shot("o-filter-all")
        tap(PageFilter.BLACK_WHITE.label)
        waitFor("B&W applied to all pages")
        assertTrue(runBlocking { repository.getPages(id) }.all { it.filterEnum == PageFilter.BLACK_WHITE })

        ui.onAllNodes(hasContentDescription("Page 1")).onFirst().performTouchInput { longClick() }
        waitFor("Move later")
        shot("p-page-menu")
        val before = runBlocking { repository.getPages(id) }.map { it.id }
        tap("Move later")
        waitUntil("it is stored") { runBlocking { repository.getPages(id) }.map { it.id } == before.reversed() }

        tap("More")
        tap("Delete")
        tap("Delete")
        waitFor("No scans yet")
    }

    @Test
    fun holdingAScanShowsItsPropertiesAndDeletesIt() {
        val id = save(2)
        val title = "Invoice · City Power Co. · 10 Dec 2026"
        fun hold() = ui.onAllNodes(hasText(title)).onFirst().performTouchInput { longClick() }
        waitFor(title)
        hold()
        waitFor("Properties")
        shot("r-scan-menu")
        tap("Properties")
        waitFor("Size on this phone")
        waitFor(" KB")
        shot("s-properties")
        // Not Rename: a text field in a dialog never settles in Robolectric.
        tap("Close")
        waitUntilGone("Size on this phone")

        hold()
        tap("Delete")
        waitFor("Delete this scan?")
        waitFor("its 2 pages")
        tap("Delete")
        waitFor("No scans yet")
        // It leaves the list first, and its files go right after.
        waitUntil("its files are gone") { !File(app.filesDir, "docs/$id").exists() }
    }

    @Test
    fun remembersSettings() {
        tap("Settings")
        waitFor("Auto capture")
        shot("q-settings")
        assertFalse("off unless the user wants it", app.container.settings.autoCapture.value)
        tap("Auto capture")
        scrollTo(PageFilter.NO_SHADOWS.label)
        tap(PageFilter.NO_SHADOWS.label)
        assertEquals("English to start with", setOf(NamingLanguage.ENGLISH), app.container.settings.namingLanguages.value)
        scrollTo(NamingLanguage.FILIPINO.label)
        tap(NamingLanguage.FILIPINO.label)
        val fresh = com.scancade.scanner.data.Settings(app)
        assertTrue(fresh.autoCapture.value)
        assertEquals(setOf(NamingLanguage.ENGLISH, NamingLanguage.FILIPINO), fresh.namingLanguages.value)
        assertEquals(PageFilter.NO_SHADOWS, fresh.defaultFilter.value)

        tap(NamingLanguage.ENGLISH.label)
        tap(NamingLanguage.FILIPINO.label)
        waitFor("No language chosen")
        assertEquals(emptySet<NamingLanguage>(), com.scancade.scanner.data.Settings(app).namingLanguages.value)
        tap("Smart naming")
        waitUntilGone("No language chosen")
    }

    @Test
    fun aReminderOpensItsDocument() {
        val id = save(1)
        val open = Intent(app, com.scancade.scanner.MainActivity::class.java).putExtra(Notifications.EXTRA_DOCUMENT_ID, id)
        ui.runOnUiThread { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(ui.activity, open) }
        waitFor("Smart insights")
        tap("Back")
        waitFor("Your scans")
        // A reminder for a document that was deleted in the meantime.
        runBlocking { repository.deleteDocument(id) }
        ui.runOnUiThread { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(ui.activity, open) }
        waitFor("No scans yet")
    }
}
