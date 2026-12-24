package com.scancade.scanner.desktop

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.camera.Cameras
import com.scancade.scanner.desktop.camera.PretendCameras
import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.windows.FaceFinder
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** Clicks through the camera, IDs and ID photos in the real app screen (no window), with a pretend webcam. */
@OptIn(ExperimentalTestApi::class)
class IdFlowTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel
    private var works = 0
    private val desk by lazy { MadeUpPhotos.pageOnTable(seed = 3, width = 1280, height = 960).image }

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-idflow-home")
        inbox = Files.createTempDirectory("scancade-idflow-inbox")
        SettingsStore(home.resolve("settings.properties")).save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = ReceiverModel(
            SettingsStore(home.resolve("settings.properties")), HistoryStore(home.resolve("history.json")), scope,
            loopbackOnly = true, quietMs = 200, recycle = { Files.deleteIfExists(it) }, checkMs = 100,
        )
        model.start()
    }

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        ImageProcessor.forget()
        listOf(home, inbox).forEach { it.toFile().deleteRecursively() }
    }

    private fun ComposeUiTest.open(cameras: Cameras, reader: PageReader? = null, choose: List<Path> = emptyList()) {
        // A live picture never comes to rest, so the test moves the clock itself instead of waiting for that.
        mainClock.autoAdvance = false
        setContent {
        ScancadeApp(
            model, null, cameras = cameras, reader = { reader }, faces = FaceFinder { null }, choosePictures = { choose },
            newWorkFolder = { Files.createDirectories(home.resolve("editing").resolve("work${works++}")) },
        )
        }
    }

    private fun ComposeUiTest.until(seconds: Long, done: () -> Boolean) {
        // Real seconds: waitUntil counts frames, and those can take many times longer to draw.
        val end = System.nanoTime() + seconds * 1_000_000_000
        do {
            check(System.nanoTime() < end) { "Still not so after $seconds seconds" }
            mainClock.advanceTimeByFrame()
        } while (!done())
    }

    private fun ComposeUiTest.waitFor(text: String) = until(20) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.click(text: String) {
        waitFor(text)
        onNodeWithText(text).performClick()
    }

    private fun ComposeUiTest.takePhoto() {
        until(20) { onAllNodes(hasText("Take photo") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        click("Take photo")
    }

    private fun leftOver() = Files.list(home.resolve("editing")).use { it.count() }

    private fun ComposeUiTest.save(): String {
        onAllNodesWithText("Save").onLast().performClick()
        until(60) { model.received.value.isNotEmpty() }
        until(20) { onAllNodesWithText("History").fetchSemanticsNodes().isNotEmpty() }
        return model.received.value.first().name
    }

    @Test
    fun aPhotoFromTheCameraBecomesAPrintSheet() = runComposeUiTest {
        open(PretendCameras("Webcam" to MadeUpPerson.portrait()).apply { pace = 30 })
        click("IDs")
        click("Take photo")
        waitFor("Look into the camera")
        until(20) { onAllNodesWithContentDescription("Outline for the head and shoulders").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Frame guide").performScrollTo()
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithText("Frame guide").performClick()
        until(20) { onAllNodesWithContentDescription("Outline for the head and shoulders").fetchSemanticsNodes().isEmpty() }
        assertFalse(model.prefs.value.showGuide)
        takePhoto()
        waitFor("Fit the head into the oval")
        click("Larger")
        click("Next")
        waitFor("8 photos on 1 sheet")
        onNodeWithContentDescription("More ${PhotoSize.TWO.label}").performScrollTo()
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithContentDescription("More ${PhotoSize.TWO.label}").performClick()
        waitFor("9 photos on 1 sheet")
        // Every sheet is in the preview, not only the first.
        fun sheets(text: String) = onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes()
        model.remember { it.copy(sheet = SheetPlan(counts = mapOf(PhotoSize.TWO to 25))) }
        waitFor("25 photos on 2 sheets")
        for (i in 1..2) assertEquals(1, sheets("Sheet $i of 2").size)
        assertEquals(0, sheets("Next sheets").size)
        model.remember { it.copy(sheet = SheetPlan(counts = mapOf(PhotoSize.TWO to 99))) }
        waitFor("99 photos on 7 sheets")
        assertEquals(0, sheets("Sheet 7 of 7").size)
        repeat(7) { if (sheets("Next sheets").isNotEmpty()) { onNodeWithContentDescription("Next sheets").performClick(); repeat(40) { mainClock.advanceTimeByFrame() } } }
        assertEquals(1, sheets("Sheet 7 of 7").size)
        // One click sets all counts back to zero, and there is nothing to save then.
        onNodeWithText("Clear").performScrollTo()
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithText("Clear").performClick()
        waitFor("Choose how many photos you need")
        assertEquals(0, model.prefs.value.sheet.total)
        for (off in listOf("Clear", "Save")) onAllNodesWithText(off).onLast().assertIsNotEnabled()
        model.remember { it.copy(sheet = SheetPlan(counts = SheetPlan().counts + (PhotoSize.TWO to 5))) }
        waitFor("9 photos on 1 sheet")
        assertEquals("ID photos A4.pdf", save())
        assertEquals("remembered for next time", 5, SettingsStore(home.resolve("settings.properties")).load().prefs.sheet.count(PhotoSize.TWO))
        onNodeWithText("Saved \"ID photos A4.pdf\".").assertExists()
        until(10) { leftOver() == 0L }
    }

    @Test
    fun bothSidesOfAnIdFromTheCamera() = runComposeUiTest {
        open(PretendCameras("Webcam" to desk).apply { pace = 30 })
        click("IDs")
        click("Use camera")
        waitFor("Front of the ID")
        takePhoto()
        waitFor("Back of the ID")
        onNodeWithText("Front only").assertExists()
        takePhoto()
        waitFor("Page 1 of 2")
        click("Save")
        waitFor("Save 2 pages")
        onNodeWithText("Size of the ID").assertExists()
        // The pretend cards are upright.
        waitFor("Front and back beside each other, in their real size and in the middle of the page.")
        onNodeWithText("Two per page").assertDoesNotExist()
        assertEquals("ID card.pdf", save())
        val pdf = Files.readString(inbox.resolve("ID card.pdf"), Charsets.ISO_8859_1)
        assertEquals("both on one page", 1, Regex("/MediaBox").findAll(pdf).count())
        until(10) { leftOver() == 0L }
    }

    /** Chosen pictures stay whole, the switch brings the layouts for IDs, and what was placed by hand is used again. */
    @Test
    fun anIdFromPicturesIsPlacedByHand() = runComposeUiTest {
        val sides = listOf(1, 2).map { n -> inbox.resolve("side $n.jpg").also { Files.write(it, MadeUpScans.pageJpeg(n, 1011, 638)) } }
        open(Cameras.None, choose = sides)
        click("Import")
        waitFor("Page 1 of 2")
        onAllNodesWithText("Looking for the page…").assertCountEquals(0)
        click("Save")
        waitFor("Save 2 pages")
        onNodeWithText("Two per page").assertExists()
        onNodeWithText("Back to back").assertDoesNotExist()
        onNodeWithText("This is an ID").performClick()
        waitFor("Back to back")
        onNodeWithText("Two per page").assertDoesNotExist()
        until(20) { onAllNodesWithText("The front above the back, in their real size and in the middle of the page.").fetchSemanticsNodes().isNotEmpty() }
        until(20) { onAllNodesWithContentDescription("Preview of page 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        click("Custom")
        waitFor("Start over")
        click("To a new page")
        waitFor("Page 2 of 2")
        click("Paper: A4")
        waitFor(com.scancade.scanner.export.PaperSize.LONG_BOND.about)
        onNodeWithText(com.scancade.scanner.export.PaperSize.LONG_BOND.about).performClick()
        waitFor("Paper: Long bond")
        // While the list is still fading out, a click only closes it.
        until(20) { onAllNodesWithText(com.scancade.scanner.export.PaperSize.LONG_BOND.about).fetchSemanticsNodes().isEmpty() }
        click("Done")
        until(20) { onAllNodesWithText("Start over").fetchSemanticsNodes().isEmpty() }
        waitFor("Placed by you: move and resize everything as you like.")
        // The preview follows: two sheets now, and it still shows the front, which went to the second one.
        until(20) { onAllNodesWithContentDescription("Preview of page 2 of 2").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Previous page").performClick()
        until(20) { onAllNodesWithContentDescription("Preview of page 1 of 2").fetchSemanticsNodes().isNotEmpty() }
        val name = save()
        val pdf = Files.readString(inbox.resolve(name), Charsets.ISO_8859_1)
        assertEquals(2, Regex("/MediaBox").findAll(pdf).count())
        assertEquals("the paper chosen in Custom", 2, Regex("""/MediaBox \[0 0 612(\.0+)? 936(\.0+)?]""").findAll(pdf).count())
        val kept = SettingsStore(home.resolve("settings.properties")).load().prefs
        assertEquals(PageLayout.CUSTOM, kept.idLayout)
        assertEquals(com.scancade.scanner.export.PaperSize.LONG_BOND, kept.paper)
        assertEquals(2, kept.idPlacement!!.pages.size)
    }

    @Test
    fun pagesFromTheCameraGetANameAndMoreCanBeAdded() = runComposeUiTest {
        val lines = listOf("SAMPLE CORNER STORE", "Official Receipt", "Total 120.00")
        val reader = PageReader { lines.mapIndexed { row, line -> OcrLine(line.split(" ").mapIndexed { i, word -> OcrWord(word, Box(50f + i * 90, 50f + row * 60, 130f + i * 90, 80f + row * 60)) }) } }
        open(PretendCameras("Webcam" to desk).apply { pace = 30 }, reader)
        click("Camera")
        takePhoto()
        waitFor("1 photo taken")
        takePhoto()
        waitFor("2 photos taken")
        onNodeWithText("Remove it").performScrollTo()
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithText("Remove it").performClick()
        waitFor("1 photo taken")
        // Leaving asks first.
        onNodeWithContentDescription("Back").performClick()
        waitFor("Leave without this photo?")
        click("Stay")
        click("Done with 1 photo")
        waitFor("Page 1 of 1")
        onNodeWithContentDescription("Add pages with the camera").performClick()
        takePhoto()
        waitFor("Done with 1 photo")
        click("Done with 1 photo")
        until(20) { onAllNodesWithText("Page 1 of 2").fetchSemanticsNodes().isNotEmpty() || onAllNodesWithText("Page 2 of 2").fetchSemanticsNodes().isNotEmpty() }
        until(20) { onAllNodesWithText("Looking for the page…").fetchSemanticsNodes().isEmpty() }
        click("Save")
        waitFor("Save 2 pages")
        // Reading begins 0.4 seconds after the last change. Frame by frame, that is 25 slow pictures of this window.
        until(60) {
            mainClock.advanceTimeBy(100)
            onAllNodes(hasSetTextAction() and hasText("Receipt - Sample Corner Store", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        val name = save()
        assertTrue(name, name.startsWith("Receipt - Sample Corner Store") && name.endsWith(".pdf"))
        assertEquals(2, PdfPages.read(Files.readAllBytes(inbox.resolve(name))).size)
        until(10) { leftOver() == 0L }
    }

    @Test
    fun withoutACameraPicturesCanBeChosen() = runComposeUiTest {
        val photo = inbox.resolve("portrait.png").also { ImageIO.write(MadeUpPerson.portrait(), "png", it.toFile()) }
        open(Cameras.None, choose = listOf(photo))
        click("IDs")
        click("Take photo")
        waitFor("No camera found")
        onNodeWithText("Take photo").assertIsNotEnabled()
        click("Choose photo")
        waitFor("Fit the head into the oval")
        onNodeWithContentDescription("Back").performClick()
        waitFor("History")
        assertTrue("a chosen photo is never deleted", Files.exists(photo))
        // Both sides of an ID from pictures.
        click("IDs")
        click("Choose pictures")
        waitFor("Page 1 of 1")
        onAllNodesWithText("ID front and back").onFirst().assertExists()
        until(10) { leftOver() <= 1L }
    }
}
