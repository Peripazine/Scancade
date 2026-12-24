package com.scancade.scanner.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.MadeUpSheet
import com.scancade.scanner.imaging.Raster
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/** Joins photos of a made-up poster in the real app screen (no window), up to the saved picture. */
@OptIn(ExperimentalTestApi::class)
class LargeSheetFlowTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel
    private var works = 0

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-sheet-home")
        inbox = Files.createTempDirectory("scancade-sheet-inbox")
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

    private fun ComposeUiTest.until(done: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        do {
            check(System.nanoTime() < end) {
                "Still not so: " + onAllNodes(SemanticsMatcher("text") { true }).fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString(" | ")
            }
            mainClock.advanceTimeByFrame()
        } while (!done())
    }

    private fun ComposeUiTest.waitFor(text: String) = until { onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.click(text: String) {
        until { onAllNodes((hasText(text) or hasContentDescription(text)) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes((hasText(text) or hasContentDescription(text)) and isEnabled())[0].performClick()
    }

    private fun ComposeUiTest.shot(name: String) {
        repeat(3) { mainClock.advanceTimeByFrame() }
        ScreenRender.save(onAllNodes(isRoot())[0].captureToImage().toAwtImage(), name)
    }

    private fun works() = home.resolve("editing").let { if (Files.isDirectory(it)) Files.list(it).use { all -> all.count() } else 0L }

    @Test
    fun photosBecomeOnePicture() {
        val sheet = MadeUpSheet()
        val photos = sheet.four().mapIndexed { i, shot -> home.resolve("part ${i + 1}.jpg").also { file -> shot.take(i).let { ImageProcessor.save(Raster(it.w, it.h, it.argb), file) } } }
        val other = home.resolve("other.jpg").also { file -> MadeUpSheet(seed = 7).four()[0].take().let { ImageProcessor.save(Raster(it.w, it.h, it.argb), file) } }
        val broken = home.resolve("broken.jpg").also { Files.writeString(it, "not a picture") }
        var next = photos
        runSkikoComposeUiTest(Size(1181f, 900f), Density(1f)) {
            mainClock.autoAdvance = false
            setContent {
                ScancadeApp(
                    model, null, choosePictures = { next },
                    newWorkFolder = { home.resolve("editing").resolve("work${works++}") },
                )
            }
            waitFor("Large sheet")
            shot("60-sheet-home")
            click("Large sheet")
            waitFor("Join photos of a poster, plan or drawing")
            shot("61-sheet-start")
            click("Add photos")
            waitFor("4 photos fit together. Add the next part, or join them if that's all.")
            shot("62-sheet-four")
            next = listOf(other, broken, photos[0])
            click("Add photos")
            waitFor("Photo 5 doesn't fit. It has to show about a third of another photo: remove it and take it again.")
            waitFor("\"broken.jpg\" can't be opened as a picture. It may be damaged.")
            shot("63-sheet-misfit")
            click("Remove photo 5")
            waitFor("4 photos fit together. Add the next part, or join them if that's all.")
            click("Photo 2")
            shot("64-sheet-second")
            click("Join 4 photos")
            waitFor("4 photos")
            waitFor("Nothing is saved until you press Save.")
            repeat(60) { mainClock.advanceTimeByFrame(); Thread.sleep(20) }
            shot("65-sheet-editor")
            assertEquals(1L, works())
            // Back to the photos: the joined picture goes, and can be made again.
            onNodeWithContentDescription("Back").performClick()
            waitFor("Join 4 photos")
            until { works() == 0L }
            click("Join 4 photos")
            waitFor("Nothing is saved until you press Save.")
        }
        assertTrue("the user's own files stay", (photos + listOf(other, broken)).all { Files.exists(it) })
    }

    @Test
    fun theJoinedPictureCanBeCutOutAndSaved() {
        val sheet = MadeUpSheet()
        val task = com.scancade.scanner.desktop.ui.SheetTask()
        val photos = sheet.four().mapIndexed { i, shot -> home.resolve("part ${i + 1}.jpg").also { file -> shot.take(i).let { ImageProcessor.save(Raster(it.w, it.h, it.argb), file) } } }
        assertEquals("Only pictures can be joined. PDFs were left out.", task.add(photos + home.resolve("a.pdf")))
        assertEquals(null, task.add(photos))
        assertEquals(4, task.photos.size)
        kotlinx.coroutines.runBlocking { task.bench.update(task.photos.map { it.toString() }) }
        val page = Opening.joined(task.bench.sheet, home.resolve("work"))
        val (w, h) = ImageProcessor.sizeOf(page.source)!!
        assertTrue("$w x $h", w in 1300..1700 && h in 1750..2250)
        assertTrue("${page.corners}", page.corners.isUsable())
        // The sheet was found on its dark table, and not all of the picture is it.
        assertTrue("${page.corners}", page.corners.list.all { it.x in 0.01f..0.99f && it.y in 0.01f..0.99f })
        assertEquals("A large sheet can have 20 photos. The others were left out.", task.add((1..30).map { home.resolve("more $it.jpg") }))
        assertEquals(20, task.photos.size)
    }
}
