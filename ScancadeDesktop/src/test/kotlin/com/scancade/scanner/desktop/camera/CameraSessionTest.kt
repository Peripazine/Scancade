package com.scancade.scanner.desktop.camera

import com.scancade.scanner.desktop.MadeUpPhotos
import com.scancade.scanner.desktop.MadeUpPerson
import com.scancade.scanner.imaging.ImageProcessor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What happens behind an open camera screen, with pretend webcams: one computer that builds this has no real one. */
class CameraSessionTest {

    private val folder = Files.createTempDirectory("scancade-camera")
    private val sessions = mutableListOf<CameraSession>()

    @After
    fun tearDown() {
        sessions.forEach { it.close() }
        ImageProcessor.forget()
        folder.toFile().deleteRecursively()
    }

    private fun session(cameras: Cameras, preferred: String? = null, watching: Boolean = false) =
        CameraSession(cameras, preferred, watching, lookAgainMs = 40).also { sessions += it }

    private fun waitFor(what: String, seconds: Int = 15, done: () -> Boolean) {
        val until = System.nanoTime() + seconds * 1_000_000_000L
        while (!done()) {
            assertTrue(System.nanoTime() < until, "waited for: $what")
            Thread.sleep(5)
        }
    }

    private val desk = MadeUpPhotos.pageOnTable(seed = 3, width = 1280, height = 960)

    @Test
    fun showsWhatTheCameraSeesAndWhereThePageIs() {
        val cameras = PretendCameras("Built-in" to desk.image)
        val session = session(cameras, watching = true)
        waitFor("a picture") { session.picture.value != null }
        assertEquals(CameraState.On(1280, 960), session.state.value)
        assertEquals("Built-in", session.used.value?.name)
        // Not drawn yet, so there is only a newer one after a while.
        val first = session.picture.value!!
        assertEquals(1280 to 960, first.image.width to first.image.height)
        session.drawn(first)
        waitFor("a newer picture") { session.picture.value!!.number > first.number }
        waitFor("the page") { session.page.value != null }
        val seen = session.page.value!!
        val found = seen.corners.list.map { it.x to it.y }
        val really = desk.corners.list.map { it.x to it.y }
        for ((a, b) in found.zip(really)) assertTrue(abs(a.first - b.first) < 0.03 && abs(a.second - b.second) < 0.03, "$found instead of $really")
        session.watch(false)
        waitFor("no corners any more") { session.page.value == null }
    }

    @Test
    fun aPhotoIsAsLargeAsTheCameraSeesAndTheSharpestOfAFew() = runBlocking {
        val cameras = PretendCameras("Built-in" to MadeUpPhotos.flatPage(5, 1920, 1080)).apply { sharpOneIn = 4 }
        val session = session(cameras)
        waitFor("the camera") { session.state.value is CameraState.On }
        val file = folder.resolve("photo.jpg")
        session.take(file)
        assertEquals(1920 to 1080, ImageProcessor.sizeOf(file))
        fun detail(raster: com.scancade.scanner.imaging.Raster): Long {
            var sum = 0L
            for (i in 1 until raster.pixels.size) sum += abs((raster.pixels[i] and 0xFF) - (raster.pixels[i - 1] and 0xFF))
            return sum
        }
        cameras.sharpOneIn = 1
        val sharp = folder.resolve("sharp.jpg").also { session.take(it) }
        val (a, b) = detail(ImageProcessor.decode(file)) to detail(ImageProcessor.decode(sharp))
        assertTrue(a > b * 0.97, "$a is not as sharp as $b")
    }

    @Test
    fun anotherCameraIsUsedWhenOneIsUnpluggedAndAnyoneCanBeChosen() {
        val cameras = PretendCameras("Built-in" to desk.image)
        val session = session(cameras, preferred = "id of USB camera")
        waitFor("the built-in one") { session.state.value is CameraState.On && session.used.value?.name == "Built-in" }
        // The one used last time is plugged in: it is taken by itself.
        cameras.plugIn("USB camera", MadeUpPerson.portrait())
        waitFor("the USB one") { session.used.value?.name == "USB camera" && session.state.value == CameraState.On(1280, 720) }
        assertEquals(listOf("Built-in", "USB camera"), session.list.value!!.map { it.name })
        session.choose(session.list.value!![0])
        waitFor("the built-in one again") { session.state.value == CameraState.On(1280, 960) }
        session.choose(session.list.value!![1])
        waitFor("the USB one again") { session.state.value == CameraState.On(1280, 720) }
        cameras.unplug("USB camera")
        waitFor("the built-in one, as the other is gone") { session.state.value == CameraState.On(1280, 960) }
        cameras.unplug("Built-in")
        waitFor("no camera") { session.state.value == CameraState.None }
        assertNull(session.picture.value)
        assertNull(session.used.value)
        cameras.plugIn("USB camera", MadeUpPerson.portrait())
        waitFor("a camera plugged in later") { session.state.value is CameraState.On }
        assertEquals(cameras.opened.get(), cameras.closed.get() + 1, "every camera that isn't used any more is closed")
    }

    @Test
    fun aComputerWithoutACameraSaysSoAndNothingHangs() = runBlocking<Unit> {
        val session = session(PretendCameras())
        waitFor("no camera") { session.state.value == CameraState.None }
        assertEquals(emptyList(), session.list.value)
        assertFailsWith<Exception> { session.take(folder.resolve("none.jpg")) }
        assertFalse(Files.exists(folder.resolve("none.jpg")))
    }

    @Test
    fun problemsAreExplainedAndOverAsSoonAsTheyAreSolved() {
        val cameras = PretendCameras("Built-in" to desk.image).apply { problem = CameraProblem.NotAllowed() }
        val session = session(cameras)
        waitFor("not allowed") { session.state.value is CameraState.Failed }
        val failed = session.state.value as CameraState.Failed
        assertTrue(failed.notAllowed)
        assertEquals(CameraProblem.NotAllowed().message, failed.reason)
        cameras.problem = CameraProblem.InUse()
        waitFor("in use") { (session.state.value as? CameraState.Failed)?.reason == CameraProblem.InUse().message }
        cameras.problem = null
        waitFor("on") { session.state.value is CameraState.On }
    }

    @Test
    fun unpluggingWhileAPhotoIsTakenEndsItAtOnce() = runBlocking<Unit> {
        val cameras = PretendCameras("USB camera" to desk.image)
        val session = session(cameras)
        waitFor("the camera") { session.state.value is CameraState.On }
        cameras.pace = 200
        Thread { Thread.sleep(250); cameras.unplug("USB camera") }.start()
        val start = System.nanoTime()
        assertFailsWith<CameraProblem.Unplugged> { session.take(folder.resolve("half.jpg")) }
        assertTrue(System.nanoTime() - start < 3_000_000_000L)
        assertFalse(Files.exists(folder.resolve("half.jpg")))
    }

    @Test
    fun closingSwitchesTheCameraOffAndEndsItsThreads() {
        val cameras = PretendCameras("Built-in" to desk.image)
        val session = CameraSession(cameras, null, watching = true, lookAgainMs = 40)
        waitFor("a picture") { session.picture.value != null }
        assertNotNull(session.used.value)
        session.close()
        waitFor("the camera is off") { cameras.closed.get() == cameras.opened.get() }
        val name = "scancade-camera"
        waitFor("its threads have ended") { Thread.getAllStackTraces().keys.none { it.name.startsWith(name) && it.isAlive } }
    }
}
