package com.scancade.scanner.ui

import android.app.Application
import android.content.ComponentName
import android.graphics.Rect
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.round
import androidx.test.core.app.ApplicationProvider
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.ui.layout.PlacementEditor
import com.scancade.scanner.ui.layout.rememberPlacing
import com.scancade.scanner.ui.theme.ScancadeTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Everything in a window that fills the screen can be seen and reached, on any phone. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xxhdpi")
class FullScreenDialogTest {

    /** An empty screen that the app itself doesn't have. */
    @get:Rule(order = 0) val screen = object : TestWatcher() {
        override fun starting(description: Description) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1) val ui = createAndroidComposeRule<ComponentActivity>()

    private var fontScale by mutableFloatStateOf(1f)

    private fun show(content: @Composable () -> Unit): Window {
        ui.setContent {
            ScancadeTheme {
                FullScreenDialog({}) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) { content() }
                }
            }
        }
        ui.waitForIdle()
        return ShadowDialog.getShownDialogs().last { it.isShowing }.window!!
    }

    /** In dp, like the makers of phones give them. */
    private class Phone(val name: String, width: Int, height: Int, status: Int, navigation: Int, cutout: Boolean = true, navigationAtRight: Boolean = false) {
        val screen = PhoneScreen(width * 3, height * 3, status * 3, navigation * 3, cutout, navigationAtRight)
    }

    private val phones = listOf(
        Phone("very small, buttons", 320, 480, 24, 48, cutout = false),
        Phone("small, buttons", 320, 568, 24, 48, cutout = false),
        Phone("usual, buttons", 360, 640, 24, 48, cutout = false),
        Phone("tall, buttons", 360, 800, 32, 48),
        Phone("tall, swiping", 360, 780, 36, 16),
        Phone("large, swiping", 393, 852, 36, 19),
        Phone("very large, swiping", 412, 915, 52, 24),
        Phone("very tall and narrow", 344, 882, 40, 24),
        Phone("foldable, open", 673, 841, 32, 24),
        Phone("foldable, nearly square", 768, 822, 48, 24),
        Phone("tablet", 800, 1280, 24, 24, cutout = false),
        Phone("sideways, swiping", 852, 393, 24, 19, cutout = false),
        Phone("sideways, buttons at the right", 780, 360, 24, 48, cutout = false, navigationAtRight = true),
        Phone("half of a screen", 360, 380, 32, 16),
    )

    /** What can be seen of it, on the screen. */
    private fun SemanticsNode.on(frame: Rect) = boundsInWindow.let {
        Rect(frame.left + it.left.roundToInt(), frame.top + it.top.roundToInt(), frame.left + it.right.roundToInt(), frame.top + it.bottom.roundToInt())
    }

    private fun check(phones: List<Phone>, window: Window, what: String, scroll: Boolean, find: () -> List<SemanticsNodeInteraction>) {
        for (phone in phones) for (letters in listOf(1f, 1.3f, 2f)) {
            fontScale = letters
            val frame = phone.screen.show(window) { ui.waitForIdle() }
            val free = phone.screen.free
            for (node in find()) {
                if (scroll) node.performScrollTo()
                val it = node.fetchSemanticsNode()
                val at = it.on(frame)
                val name = "$what on ${phone.name}, text × $letters"
                assertTrue("$name, ${it.config}: $at isn't inside $free", at.height() > 0 && free.contains(at))
                assertTrue("$name: only $at of ${it.size} can be seen", abs(at.width() - it.size.width) <= 1 && abs(at.height() - it.size.height) <= 1)
            }
            assertEquals("the test tool must not have changed the size", frame.width() to frame.height(), window.decorView.width to window.decorView.height)
        }
    }

    private fun firstAndLastLine() {
        val window = show {
            Column(Modifier.fillMaxSize()) {
                Text("first line")
                Spacer(Modifier.weight(1f))
                Text("last line")
            }
        }
        check(phones, window, "a line", scroll = false) { listOf(ui.onNodeWithText("first line"), ui.onNodeWithText("last line")) }
    }

    @Test @Config(sdk = [35]) fun allOfItIsOnTheScreenOnAndroid15() = firstAndLastLine()

    @Test @Config(sdk = [34]) fun allOfItIsOnTheScreenOnAndroid14() = firstAndLastLine()

    /** An ID on two pages, for which there are the most buttons. */
    private fun everyButton() {
        val buttons = listOf("Undo", "Turn", "Center", "Real size", "Same size", "Start over", "Turn paper", "Paper: Long bond", "Done")
        val window = show {
            val start = Placement.of(List(4) { 1586 to 1000 }, PageLayout.ID_STACKED, PaperSize.LONG_BOND, CardSize.CARD)
            PlacementEditor(rememberPlacing(start), standard = { start.on(it) }, card = CardSize.CARD, hint = "Drag a scan to move it. Drag a corner, or use two fingers, to resize it.", picture = { null }, onDone = {})
        }
        check(phones, window, "a button", scroll = false) { listOf(ui.onNodeWithText("Done"), ui.onNodeWithContentDescription("Back")) }
        check(phones, window, "a button", scroll = true) {
            (buttons - "Done" + "To page 2").map { ui.onNodeWithText(it) } + listOf("Smaller", "Larger", "Next page").map { ui.onNodeWithContentDescription(it) }
        }
        // They fill the rows: each one starts at the left edge or beside another, and ends at the right edge or beside another.
        for (phone in phones.filter { it.screen.width < it.screen.height }) {
            fontScale = 1f
            val frame = phone.screen.show(window) { ui.waitForIdle() }
            // Where they are, also of those that have to be scrolled to.
            val placed = (buttons - "Done" + "To page 2").map { ui.onNodeWithText(it).fetchSemanticsNode() }.map { val at = it.positionInWindow.round(); Rect(at.x, at.y, at.x + it.size.width, at.y + it.size.height) }
            for ((top, row) in placed.groupBy { it.top }) {
                assertEquals("${phone.name}, the row at $top, left", placed.minOf { it.left }, row.minOf { it.left })
                assertEquals("${phone.name}, the row at $top, right", frame.width() - 14 * 3, row.maxOf { it.right })
                assertEquals("${phone.name}, the row at $top, one height", 1, row.map { it.height() }.distinct().size)
            }
        }
    }

    @Test @Config(sdk = [35]) fun everyButtonOfCustomCanBeReachedOnAndroid15() = everyButton()

    @Test @Config(sdk = [34]) fun everyButtonOfCustomCanBeReachedOnAndroid14() = everyButton()

    /**
     * The windows from the bottom of the screen, with little and with more in them than there is room for. They lay
     * themselves out again whenever their size changes, so here the test tool's own screen has the size of each phone.
     */
    private fun titleAndButtons() {
        for (phone in phones) for (count in listOf(60, 1)) {
            val screen = phone.screen
            RuntimeEnvironment.setQualifiers("w${screen.width / 3}dp-h${screen.height / 3}dp-${if (screen.width > screen.height) "land" else "port"}-xxhdpi")
            ui.activityRule.scenario.recreate()
            ui.activityRule.scenario.onActivity {
                it.setContent {
                    ScancadeTheme {
                        PixelSheet("Save or share", {}) {
                            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) { repeat(count) { Text("line $it") } }
                            Text("last button")
                        }
                    }
                }
            }
            ui.waitForIdle()
            val window = ShadowDialog.getShownDialogs().last { it.isShowing }.window!!
            val frame = screen.show(window) { ui.waitForIdle() }
            ui.waitForIdle()
            val name = "a sheet with $count lines on ${phone.name}"
            assertEquals("$name: the test tool has the same size", frame.width() to frame.height(), window.decorView.width to window.decorView.height)
            for (node in listOf(ui.onNodeWithText("Save or share"), ui.onNodeWithContentDescription("Close"), ui.onNodeWithText("last button"))) {
                val at = node.fetchSemanticsNode().on(frame)
                assertTrue("$name: $at isn't inside ${screen.free}, window $frame", at.height() > 0 && screen.free.contains(at))
            }
        }
    }

    @Test @Config(sdk = [35]) fun sheetsKeepClearOfTheBarsOnAndroid15() = titleAndButtons()

    @Test @Config(sdk = [34]) fun sheetsKeepClearOfTheBarsOnAndroid14() = titleAndButtons()

    @Test @Config(sdk = [35])
    fun goingBackClosesItAndWhatWasInItIsKeptWhenThePhoneIsTurned() {
        var open by mutableStateOf(true)
        val content = @Composable {
            ScancadeTheme {
                if (open) FullScreenDialog({ open = false }) {
                    var count by rememberSaveable { mutableStateOf(0) }
                    Text("pressed $count", Modifier.fillMaxSize().clickable { count++ })
                }
            }
        }
        // Both times in the same way, or nothing would be found again.
        fun show() = ui.activityRule.scenario.onActivity { it.setContent { content() } }
        show()
        ui.onNodeWithText("pressed 0").performClick()
        ui.onNodeWithText("pressed 1").assertExists()
        ui.activityRule.scenario.recreate()
        show()
        ui.onNodeWithText("pressed 1").assertExists()
        ui.runOnUiThread { ShadowDialog.getShownDialogs().last { it.isShowing }.onBackPressed() }
        ui.waitForIdle()
        ui.onNodeWithText("pressed 1").assertDoesNotExist()
        assertTrue("no window is left over", ShadowDialog.getShownDialogs().none { it.isShowing })
    }
}
