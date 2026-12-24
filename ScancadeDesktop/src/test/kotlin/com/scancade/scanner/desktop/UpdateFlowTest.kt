package com.scancade.scanner.desktop

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.ui.VERSION
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.update.News
import com.scancade.scanner.update.TestRelease
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.UpdateState
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The update check in the real app screen. GitHub's answer and the browser are played by the test. */
@OptIn(ExperimentalTestApi::class)
class UpdateFlowTest {

    private lateinit var home: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel
    private val file get() = home.resolve("updates.properties")
    private val opened = mutableListOf<String>()
    @Volatile private var newest: String? = null

    private fun updates() = Updates("desktop", VERSION, UpdateFile(file), read = {
        """{"android": "0.1.0", "desktop": "${newest ?: throw UnknownHostException("github.com")}"}"""
    })

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-update-home")
        SettingsStore(home.resolve("settings.properties")).save(Prefs("Test PC", home.resolve("inbox"), remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = ReceiverModel(SettingsStore(home.resolve("settings.properties")), HistoryStore(home.resolve("history.json")), scope, loopbackOnly = true)
        model.start()
    }

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        home.toFile().deleteRecursively()
    }

    private fun ComposeUiTest.shown(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.waitFor(text: String) = waitUntil("\"$text\" is shown", 10_000) { shown(text) }

    @Test
    fun aNewerVersionIsAnnouncedOnceAndCanWait() = runComposeUiTest {
        newest = "99.1.0"
        setContent { ScancadeApp(model, null, updates(), openWeb = { address, _ -> opened += address }) }
        waitFor("Scancade Desktop 99.1.0 is here")
        // The message at the bottom goes away after a few seconds of the test's own, faster clock.
        mainClock.autoAdvance = false
        onNodeWithText("Update").performClick()
        assertEquals(listOf("https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Portable.zip"), opened)
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertTrue(shown("replace its folder with the one in the zip."), "a portable copy is replaced by hand")
        mainClock.autoAdvance = true
        onNodeWithText("What's new").performClick()
        assertEquals("https://github.com/Peripazine/Scancade/releases/latest", opened.last())
        onNodeWithText("Later").performClick()
        waitUntil("the notice is gone", 10_000) { !shown("99.1.0 is here") }
        assertNull(updates().notice.value, "nor after a restart")
        assertEquals(UpdateState.Available("99.1.0"), updates().state.value)
    }

    /** The news of a newer version, and those of this one: in the window, not in the browser. */
    @Test
    fun tellsWhatIsNewBeforeAndAfterAnUpdate() = runComposeUiTest {
        val before = Updates("desktop", VERSION, UpdateFile(file), key = { TestRelease.keys.public }, ownNews = UpdateFile::ownNews, read = {
            TestRelease("99.1.0", "Scancade-Windows-Setup.exe", ByteArray(10), news = "99.1.0\n- Something wonderful").answer()
        })
        assertEquals(emptyList(), before.sinceLastTime.value, "Scancade is new here")
        val (_, skipped, had) = News.read(UpdateFile.ownNews()).map { it.version }
        UpdateFile(file).seen = had
        val updates = Updates("desktop", VERSION, UpdateFile(file), key = { TestRelease.keys.public }, ownNews = UpdateFile::ownNews, read = {
            TestRelease("99.1.0", "Scancade-Windows-Setup.exe", ByteArray(10), news = "99.1.0\n- Something wonderful").answer()
        })
        setContent { ScancadeApp(model, null, updates, openWeb = { address, _ -> opened += address }) }
        waitFor("Version $VERSION")
        assertTrue(shown("Version $skipped"))
        assertFalse(shown("Version $had"), "that one was here before")
        onNodeWithText("OK").performClick()
        waitUntil("the news are gone", 10_000) { !shown("Version $VERSION") }
        assertEquals(VERSION, UpdateFile(file).seen)
        waitFor("Scancade Desktop 99.1.0 is here")
        onNodeWithText("What's new").performClick()
        waitFor("What's new in 99.1.0")
        assertTrue(shown("Something wonderful"))
        onNodeWithText("OK").performClick()
        waitUntil("the news are gone", 10_000) { !shown("Something wonderful") }
        assertEquals(emptyList(), opened, "no browser")
    }

    @Test
    fun theNewsBeginWithThisVersion() {
        val news = News.read(UpdateFile.ownNews())
        assertEquals(VERSION, news.first().version)
        news.zipWithNext { newer, older -> assertTrue(Updates.isNewer(newer.version, older.version), "newest first") }
    }

    private val setup = ByteArray(300_000) { it.toByte() }
    @Volatile private var mayArrive = CountDownLatch(0)
    @Volatile private var served = setup
    private val started = CopyOnWriteArrayList<File>()
    @Volatile private var closed = 0

    /** An installed Scancade that hears of 99.1.0. Its installer and its closing are played by the test. */
    private fun ComposeUiTest.showInstalled(startInstaller: (File) -> Unit = { started += it }): UpdateDownload {
        newest = "99.1.0"
        val download = UpdateDownload(
            "desktop", "Scancade-Windows-Setup.exe", VERSION, home.resolve("updates").toFile(), scope,
            read = { TestRelease(newest!!, "Scancade-Windows-Setup.exe", setup).answer() },
            open = { mayArrive.await(20, TimeUnit.SECONDS); ByteArrayInputStream(served) },
            key = { TestRelease.keys.public },
        )
        setContent {
            ScancadeApp(model, null, updates(), download, close = { closed++ }, startInstaller = startInstaller, openWeb = { address, _ -> opened += address })
        }
        waitFor("Scancade Desktop 99.1.0 is here")
        return download
    }

    @Test
    fun updatesItselfWithOneClick() = runComposeUiTest {
        mayArrive = CountDownLatch(1)
        showInstalled()
        onNodeWithText("Update").performClick()
        waitFor("Downloading")
        assertEquals(0, closed)
        mayArrive.countDown()
        waitUntil("it closes for the installer", 10_000) { closed == 1 }
        assertEquals("99.1.0-Scancade-Windows-Setup.exe", started.single().name)
        assertTrue(started.single().readBytes().contentEquals(setup))
        assertEquals(emptyList(), opened, "no browser")
    }

    @Test
    fun aDownloadCanBeCancelled() = runComposeUiTest {
        mayArrive = CountDownLatch(1)
        val download = showInstalled()
        onNodeWithText("Update").performClick()
        waitFor("Downloading")
        onNodeWithText("Cancel").performClick()
        waitFor("Scancade Desktop 99.1.0 is here")
        mayArrive.countDown()
        waitUntil("nothing is left behind", 10_000) { home.resolve("updates").toFile().list().orEmpty().isEmpty() }
        assertEquals(DownloadState.Idle, download.state.value)
        assertEquals(0, started.size)
    }

    @Test
    fun aFakeUpdateIsNeverStarted() = runComposeUiTest {
        served = ByteArray(300_000)
        showInstalled()
        onNodeWithText("Update").performClick()
        waitFor("couldn't be confirmed as the real Scancade")
        assertFalse(shown("Use the browser"), "the browser would get the same file")
        assertEquals(0, started.size + closed)
        served = setup
        onNodeWithText("Try again").performClick()
        waitUntil("the real one is installed", 10_000) { closed == 1 }
    }

    @Test
    fun staysOpenWhenWindowsRefusesTheInstaller() = runComposeUiTest {
        showInstalled(startInstaller = { throw IOException("Access is denied") })
        onNodeWithText("Update").performClick()
        waitFor("Windows didn't start the update (Access is denied). Your Scancade is unchanged.")
        assertEquals(0, closed)
        onNodeWithText("Use the browser").performClick()
        assertEquals(listOf("https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Setup.exe"), opened)
    }

    /** Pages in the editor would be lost: the update waits, and is offered again afterwards. */
    @Test
    fun neverClosesWhilePagesAreBeingEdited() = runComposeUiTest {
        mayArrive = CountDownLatch(1)
        newest = "99.1.0"
        val picture = home.resolve("photo.png")
        ImageIO.write(BufferedImage(300, 400, BufferedImage.TYPE_INT_RGB), "png", picture.toFile())
        val download = UpdateDownload(
            "desktop", "Scancade-Windows-Setup.exe", VERSION, home.resolve("updates").toFile(), scope,
            read = { TestRelease(newest!!, "Scancade-Windows-Setup.exe", setup).answer() },
            open = { mayArrive.await(20, TimeUnit.SECONDS); ByteArrayInputStream(served) },
            key = { TestRelease.keys.public },
        )
        setContent {
            ScancadeApp(
                model, null, updates(), download, close = { closed++ }, startInstaller = { started += it },
                choosePictures = { listOf(picture) }, newWorkFolder = { Files.createDirectories(home.resolve("work")) },
            )
        }
        waitFor("Scancade Desktop 99.1.0 is here")
        onNodeWithText("Update").performClick()
        waitFor("Downloading")
        onNodeWithText("Import pictures").performClick()
        waitFor("Imported pictures")
        mayArrive.countDown()
        waitUntil("it has arrived", 10_000) { download.state.value is DownloadState.Ready }
        waitForIdle()
        assertEquals(0, started.size + closed)
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        if (shown("Leave")) onAllNodes(hasText("Leave", substring = true)).onLast().performClick()
        waitFor("Version 99.1.0 is downloaded.")
        assertEquals(0, started.size + closed, "nor by surprise afterwards")
        onNodeWithText("Update now").performClick()
        waitUntil("now it does", 10_000) { closed == 1 && started.size == 1 }
    }

    @Test
    fun theSettingsLookWhenAskedAndCanSwitchItOff() = runComposeUiTest {
        setContent { ScancadeApp(model, null, updates()) }
        waitForIdle()
        assertFalse(shown("Later"), "being offline is no news")
        onNodeWithContentDescription("Settings").performClick()
        onNodeWithText("Check now").performScrollTo().performClick()
        waitFor("There is no internet connection.")
        newest = VERSION
        onNodeWithText("Check now").performClick()
        waitFor("You have the newest version, $VERSION.")
        newest = "99.1.0"
        onNodeWithText("Check now").performClick()
        waitFor("Version 99.1.0 is here. You have $VERSION.")
        onNodeWithText("Check once a day").performScrollTo().performClick()
        waitUntil("it is switched off", 10_000) { !updates().automatic.value }
        assertNull(updates().notice.value)
    }

    @Test
    fun aDamagedOrLockedFileDoesNoHarm() {
        Files.write(file, byteArrayOf(0, 1, 2, '\\'.code.toByte(), 'u'.code.toByte(), 'x'.code.toByte()))
        assertTrue(UpdateFile(file).automatic)
        assertEquals(0, UpdateFile(file).lookedAt)
        Files.write(file, "lookedAt=soon\nquietUntil=\nautomatic=perhaps\n".toByteArray())
        assertEquals(0, UpdateFile(file).lookedAt)
        assertEquals(0, UpdateFile(file).quietUntil)
        assertTrue(UpdateFile(file).automatic)
        val nowhere = UpdateFile(home.resolve("settings.properties").resolve("updates.properties"))
        nowhere.newest = "1.0.0"
        assertEquals("1.0.0", nowhere.newest, "kept until Scancade closes")
    }
}
