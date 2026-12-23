package com.scancade.scanner.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.scancade.scanner.MainActivity
import com.scancade.scanner.TestApp
import org.junit.Before
import org.junit.Rule
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** Taps through the real app. Set SCANCADE_SHOTS to a folder to get a picture of every screen on the way. */
abstract class ScreenTest {

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    protected val app: TestApp = ApplicationProvider.getApplicationContext()
    protected val repository get() = app.container.repository

    @Before
    fun phoneHasBeenOnForAWhile() = ShadowSystemClock.advanceBy(Duration.ofHours(1))

    protected fun button(text: String) = (hasText(text) or hasContentDescription(text)) and hasClickAction() and isEnabled()

    protected fun tap(text: String) {
        ui.waitUntil("\"$text\" can be tapped", 20_000) { ui.onAllNodes(button(text)).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(button(text)).onLast().performClick() // The last one is on top, in a menu or dialog.
        ui.waitForIdle()
    }

    protected fun waitFor(text: String) = ui.waitUntil("\"$text\" is shown", 20_000) {
        ui.onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
    }

    protected fun shot(name: String) {
        val folder = System.getenv("SCANCADE_SHOTS") ?: return
        ui.waitForIdle()
        ui.runOnUiThread {
            val screen = ui.activity.window.decorView
            val picture = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
            // Menus, sheets and dialogs are windows of their own.
            val global = Class.forName("android.view.WindowManagerGlobal")
            val views = global.getDeclaredField("mViews").apply { isAccessible = true }.get(global.getMethod("getInstance").invoke(null)) as List<*>
            for (view in views.filterIsInstance<View>().filter { it === screen || it.context !== screen.context }) {
                val at = IntArray(2).also(view::getLocationOnScreen)
                Canvas(picture).apply { translate(at[0].toFloat(), at[1].toFloat()) }.let(view::draw)
            }
            File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    protected fun waitUntilGone(text: String) = ui.waitUntil("\"$text\" is gone", 20_000) {
        ui.onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isEmpty()
    }
}
