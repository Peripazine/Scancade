package com.scancade.scanner.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import com.scancade.scanner.desktop.edit.PictureFolders
import com.scancade.scanner.desktop.edit.Place
import com.scancade.scanner.desktop.ui.ChooserActions
import com.scancade.scanner.desktop.ui.ChooserStart
import com.scancade.scanner.desktop.ui.PictureChooser
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.fitting
import com.scancade.scanner.ui.theme.ScancadeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.CountDownLatch
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The window in which pictures are chosen. Every file in it is made up. */
@OptIn(ExperimentalTestApi::class)
class PictureChooserTest {

    private val root: Path = Files.createTempDirectory("scancade-choose")
    private val pictures = Files.createDirectories(root.resolve("Pictures"))
    private val trip = Files.createDirectories(pictures.resolve("Trip 2026"))
    private val received = Files.createDirectories(root.resolve("Scancade"))
    private val places = listOf(
        Place("Pictures", pictures, Place.Kind.PICTURES),
        Place("From phone", received, Place.Kind.SCANCADE),
        Place("Sample disk (S:)", root, Place.Kind.DRIVE),
    )
    private var minutes = 0L

    @After
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    /** Each one newer than the one before. */
    private fun file(folder: Path, name: String, bytes: ByteArray = MadeUpScans.pageJpeg(name.length, 310, 438)): Path = folder.resolve(name).also {
        Files.write(it, bytes)
        Files.setLastModifiedTime(it, FileTime.fromMillis(1_700_000_000_000 + 60_000 * ++minutes))
    }

    private fun filled() {
        listOf("Page 10.jpg", "page 2.jpg", "Page 1.jpg").forEach { file(pictures, it) }
        file(pictures, "notes.txt", "nothing to see".toByteArray())
        file(pictures, "Scan.pdf", phonePdf(listOf(MadeUpScans.pageJpeg(5, 310, 438)), 310, 438))
        file(trip, "Beach.jpg")
    }

    // ------------------------------------------------------------------ the folders

    @Test
    fun aFolderShowsWhatCanBeOpened() {
        filled()
        val hidden = file(pictures, "hidden.jpg")
        Files.setAttribute(hidden, "dos:hidden", true)
        file(pictures, ".part.jpg")
        val all = PictureFolders.read(pictures)
        assertEquals(listOf("Trip 2026"), all.folders.map { it.fileName.toString() })
        assertEquals(listOf("Scan.pdf", "Page 1.jpg", "page 2.jpg", "Page 10.jpg"), PictureFolders.sorted(all.files, byName = false).map { it.name })
        assertEquals(listOf("Page 1.jpg", "page 2.jpg", "Page 10.jpg", "Scan.pdf"), PictureFolders.sorted(all.files, byName = true).map { it.name })
        assertFalse(PictureFolders.read(pictures, pdfs = false).files.any { it.isPdf })
        assertEquals("This folder isn't there any more.", assertFailsWith<IOException> { PictureFolders.read(root.resolve("gone")) }.message)
    }

    @Test
    fun namesAreSortedAsPeopleDo() {
        val names = listOf("a", "A1", "a01", "a2", "a10", "b", "IMG_9", "IMG_10", "IMG_100000000000000000000", "Ñ")
        val order = PictureFolders.byName
        assertEquals(names, names.shuffled(java.util.Random(3)).sortedWith(order).let { sorted -> if (sorted.indexOf("a01") < sorted.indexOf("A1")) sorted.map { if (it == "a01") "A1" else if (it == "A1") "a01" else it } else sorted })
        // Sorting breaks if the order contradicts itself anywhere.
        for (a in names) for (b in names) {
            assertEquals(Integer.signum(order.compare(a, b)), -Integer.signum(order.compare(b, a)), "$a, $b")
            for (c in names) if (order.compare(a, b) <= 0 && order.compare(b, c) <= 0) assertTrue(order.compare(a, c) <= 0, "$a, $b, $c")
        }
    }

    @Test
    fun itStartsWhereItWasOrNearThere() {
        assertEquals(trip, PictureFolders.start(trip, places))
        assertEquals(trip, PictureFolders.start(trip.resolve("deleted").resolve("deeper"), places))
        assertEquals(pictures, PictureFolders.start(null, places))
        val real = PictureFolders.places(received)
        assertTrue(real.any { it.path == received })
        val drives = KnownFolders.drives()
        assertTrue(drives.isNotEmpty() && drives.all { it.kind == Place.Kind.DRIVE })
        assertTrue((real + drives).all { Files.isDirectory(it.path) && it.name.isNotBlank() })
        assertFalse(PictureFolders.isOnlyOnline(file(pictures, "Here.jpg")))
    }

    @Test
    fun previewsAreQuickAndTheRightWayUp() {
        val photo = MadeUpPhotos.pageOnTable(seed = 2, degrees = 7.0).jpeg()
        val whole = PictureFiles.read(photo, "photo").fitting(240)
        val small = PictureFiles.small(photo, "photo", 240)!!
        assertEquals(whole.width to whole.height, small.width to small.height)
        fun grey(c: Int) = ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3
        assertTrue(whole.pixels.indices.map { abs(grey(whole.pixels[it]) - grey(small.pixels[it])) }.average() < 6, "it looks the same")
        // A camera's note that the photo has to be turned counts here too.
        val turned = PictureFiles.small(withExif(photo, orientation = 6, film35 = 26), "turned", 240)!!
        assertEquals(small.height to small.width, turned.width to turned.height)
        // Smaller than a preview: as it is.
        assertEquals(100 to 80, PictureFiles.small(MadeUpScans.pageJpeg(1, 100, 80), "tiny", 240)!!.let { it.width to it.height })

        filled()
        val found = PictureFolders.read(pictures).files
        assertEquals(240, PictureFolders.small(found.first { it.isPdf }, 240)!!.height)
        val broken = file(pictures, "broken.jpg", ByteArray(500) { 7 })
        val strange = file(pictures, "strange.pdf", "%PDF-1.4 something else".toByteArray())
        for (path in listOf(broken, strange)) assertNull(PictureFolders.small(PictureFolders.read(pictures).files.first { it.path == path }, 240))
    }

    // ------------------------------------------------------------------ the window

    private fun ComposeUiTest.open(start: ChooserStart, actions: ChooserActions, findDrives: () -> List<Place> = { places.takeLast(1) }) =
        setContent {
            val window = object : WindowInfo {
                override val isWindowFocused = true
                override val keyboardModifiers get() = PointerKeyboardModifiers(isShiftPressed = shift)
            }
            CompositionLocalProvider(LocalWindowInfo provides window) { ScancadeTheme { PictureChooser(start, actions, { time }, findDrives) { places.dropLast(1) } } }
        }

    private var shift by mutableStateOf(false)

    /** Goes on by itself only here: drawing a test's window can take longer than a double click. */
    private var time = 0L
        get() = field.also { field += 1_000 }

    private fun ComposeUiTest.waitFor(what: String) = waitUntil(what, 10_000) { onAllNodesWithText(what).fetchSemanticsNodes().isNotEmpty() }

    /** The picture itself, not its name below it. */
    private fun ComposeUiTest.tile(name: String) = onAllNodesWithContentDescription(name).onFirst()

    @Test
    fun picturesAreOpenedInTheOrderTheyWereClicked() = runComposeUiTest {
        filled()
        val got = mutableListOf<List<Path>>()
        var windows: Path? = null
        open(ChooserStart(received = received), ChooserActions(chosen = { got += it }, useWindows = { windows = it }))
        waitFor("page 2.jpg")
        onNodeWithText("notes.txt").assertDoesNotExist()
        onNodeWithText("Open").assertIsNotEnabled()
        tile("page 2.jpg").assertIsOff().performClick()
        tile("page 2.jpg").assertIsOn()
        onNodeWithText("Open 1 file").assertExists()
        tile("Scan.pdf").performClick()
        // They stay chosen in another folder.
        onNodeWithText("Trip 2026").performClick()
        waitFor("Beach.jpg")
        onNodeWithText("2 chosen").assertExists()
        tile("Beach.jpg").performClick()
        onNodeWithText("Windows' window").performClick()
        assertEquals(trip, windows)
        onNodeWithContentDescription("Up one folder").performClick()
        waitFor("page 2.jpg")
        tile("page 2.jpg").assertIsOn()
        onNodeWithText("Open 3 files").performClick()
        assertEquals(listOf("page 2.jpg", "Scan.pdf", "Beach.jpg"), got.single().map { it.fileName.toString() })
        tile("Scan.pdf").performClick()
        onNodeWithText("2 chosen").assertExists()
        onNodeWithText("Clear").performClick()
        onNodeWithText("Open").assertIsNotEnabled()
    }

    @Test
    fun theKeyboardAndADoubleClickWorkToo() = runComposeUiTest {
        filled()
        val got = mutableListOf<List<Path>>()
        var byName: Boolean? = null
        open(ChooserStart(last = pictures, received = received), ChooserActions(chosen = { got += it }, sortByName = { byName = it }))
        waitFor("page 2.jpg")
        onNodeWithText("Name").performClick()
        assertEquals(true, byName)
        tile("Page 10.jpg").performClick()
        onNodeWithText("Open 1 file").assertExists()
        tile("Page 1.jpg").performClick()
        time -= 900
        tile("Page 1.jpg").performClick()
        assertEquals(listOf("Page 10.jpg", "Page 1.jpg"), got.single().map { it.fileName.toString() })
        tile("Page 1.jpg").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        onNodeWithText("4 chosen").assertExists()
        tile("Page 1.jpg").performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("Page 10.jpg", "Page 1.jpg", "page 2.jpg", "Scan.pdf"), got.last().map { it.fileName.toString() })
        tile("Page 1.jpg").performKeyInput { pressKey(Key.Backspace) }
        waitFor("Scancade")
        onAllNodesWithText("Pictures").onFirst().assertExists()
    }

    @Test
    fun shiftChoosesEverythingInBetween() = runComposeUiTest {
        filled()
        open(ChooserStart(received = received, byName = true), ChooserActions())
        waitFor("page 2.jpg")
        tile("Page 1.jpg").performClick()
        shift = true
        tile("Page 10.jpg").performClick()
        onNodeWithText("3 chosen").assertExists()
        tile("page 2.jpg").assertIsOn()
        tile("Scan.pdf").assertIsOff()
        // In the order that is shown now: newest first.
        onNodeWithText("Clear").performClick()
        onNodeWithText("Newest").performClick()
        shift = false
        tile("Scan.pdf").performClick()
        shift = true
        tile("page 2.jpg").performClick()
        onNodeWithText("3 chosen").assertExists()
        tile("Page 1.jpg").assertIsOn()
        tile("Page 10.jpg").assertIsOff()
    }

    @Test
    fun onlyOnePhotoForAnIdPhoto() = runComposeUiTest {
        filled()
        val got = mutableListOf<List<Path>>()
        var cancelled = false
        open(ChooserStart(received = received, single = true), ChooserActions(chosen = { got += it }, cancel = { cancelled = true }))
        waitFor("page 2.jpg")
        onNodeWithText("Scan.pdf").assertDoesNotExist()
        tile("page 2.jpg").performClick()
        tile("Page 10.jpg").performClick()
        tile("page 2.jpg").assertIsOff()
        onNodeWithText("Use photo").performClick()
        assertEquals("Page 10.jpg", got.single().single().fileName.toString())
        onNodeWithText("Cancel").performClick()
        assertTrue(cancelled)
    }

    /** As with a network drive that is gone: Windows needs very long to say so. */
    @Test
    fun aSlowDriveHoldsNothingUp() = runComposeUiTest {
        filled()
        val answer = CountDownLatch(1)
        try {
            open(ChooserStart(received = received), ChooserActions()) { answer.await(); places.takeLast(1) }
            waitFor("page 2.jpg")
            onNodeWithText("Sample disk (S:)").assertDoesNotExist()
            tile("page 2.jpg").performClick()
            onNodeWithText("Open 1 file").assertExists()
        } finally {
            answer.countDown()
        }
        waitFor("Sample disk (S:)")
    }

    @Test
    fun emptyAndMissingFoldersSaySo() = runComposeUiTest {
        filled()
        open(ChooserStart(received = received), ChooserActions())
        waitFor("page 2.jpg")
        onNodeWithText("From phone").performClick()
        waitFor("No pictures or PDFs in this folder.")
        onNodeWithText("Sample disk (S:)").performClick()
        waitFor("Scancade")
        trip.toFile().deleteRecursively()
        onAllNodesWithText("Pictures").onFirst().performClick()
        waitFor("page 2.jpg")
        onNodeWithText("Trip 2026").assertDoesNotExist()
    }

    // ------------------------------------------------------------------ in the app

    @Test
    fun theAppImportsWhatWasChosenAndRemembersTheFolder() = runComposeUiTest {
        filled()
        val settings = SettingsStore(root.resolve("settings.properties"))
        settings.save(Prefs("Test PC", received, remember = false, pictures = trip), null, null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = ReceiverModel(settings, HistoryStore(root.resolve("history.json")), scope, loopbackOnly = true)
        try {
            setContent { ScancadeApp(model, null, windowsChooser = { emptyList() }, newWorkFolder = { root.resolve("work") }) }
            waitFor("Import pictures")
            onNodeWithText("Import pictures").performClick()
            waitFor("Beach.jpg")
            onNodeWithText("Windows' window").performClick()
            waitForIdle()
            onNodeWithContentDescription("Up one folder").performClick()
            waitFor("page 2.jpg")
            tile("page 2.jpg").performClick()
            tile("Scan.pdf").performClick()
            onNodeWithText("Open 2 files").performClick()
            waitUntil("the pages are open", 20_000) { onAllNodesWithText("Page 1 of 2").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Choose pictures").assertDoesNotExist()
            assertEquals(pictures, assertNotNull(settings.load().prefs.pictures))
        } finally {
            model.stop()
            scope.cancel()
        }
    }

    // ------------------------------------------------------------------ how it looks

    @Test
    fun pictureOfTheWindow() {
        for (i in 1..11) file(pictures, "Sample page $i.jpg", MadeUpScans.pageJpeg(i, 620, if (i % 3 == 0) 440 else 877))
        file(pictures, "Receipt - Sample Store with a rather long name 2026-03-14.pdf", phonePdf(listOf(MadeUpScans.pageJpeg(31, 620, 877)), 620, 877))
        file(pictures, "Damaged.png", ByteArray(40))
        for ((size, w, h) in listOf(Triple("usual", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP), Triple("smallest", 900, 640))) {
            val image = ScreenRender.render(1f, w, h, settled = { false }, settleMs = 2_500) { ScancadeTheme { PictureChooser(ChooserStart(received = received), ChooserActions(), findDrives = { places.takeLast(1) }) { places.dropLast(1) } } }
            ScreenRender.save(image, "45-choose-$size")
        }
    }
}
