package com.scancade.scanner.desktop

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.ui.VERSION
import com.scancade.scanner.update.UpdateState
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.Path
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
        assertEquals(listOf("https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Setup.exe"), opened)
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertTrue(shown("Open it and choose Update."))
        mainClock.autoAdvance = true
        onNodeWithText("What's new").performClick()
        assertEquals("https://github.com/Peripazine/Scancade/releases/latest", opened.last())
        onNodeWithText("Later").performClick()
        waitUntil("the notice is gone", 10_000) { !shown("99.1.0 is here") }
        assertNull(updates().notice.value, "nor after a restart")
        assertEquals(UpdateState.Available("99.1.0"), updates().state.value)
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
