package com.scancade.scanner.ui

import android.app.Application
import android.app.Dialog
import android.content.ComponentName
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** A full-screen window must not reach under the edge of the screen, on Android versions that count the bars and on those that don't. */
@RunWith(RobolectricTestRunner::class)
class FullScreenDialogTest {

    /** An empty screen that the app itself doesn't have. */
    @get:Rule(order = 0) val screen = object : TestWatcher() {
        override fun starting(description: Description) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule(order = 1) val ui = createAndroidComposeRule<ComponentActivity>()

    private fun firstAndLastLine(): Dialog {
        ui.setContent {
            ScancadeTheme {
                FullScreenDialog({}) {
                    Column(Modifier.fillMaxSize()) {
                        Text("first line")
                        Spacer(Modifier.weight(1f))
                        Text("last line")
                    }
                }
            }
        }
        ui.waitForIdle()
        return ShadowDialog.getShownDialogs().last { it.isShowing }
    }

    private fun check(expectBarsInside: Boolean) {
        val dialog = firstAndLastLine()
        ui.onNodeWithText("first line").assertIsDisplayed()
        ui.onNodeWithText("last line").assertIsDisplayed()
        val decor = dialog.window!!.decorView
        val screen = ui.activity.resources.displayMetrics
        val content = compose(decor)!!
        val at = IntArray(2).also(content::getLocationInWindow)
        println("window ${decor.width}×${decor.height}, content at ${at.toList()} ${content.width}×${content.height}, screen ${screen.widthPixels}×${screen.heightPixels}, dp ${ui.activity.resources.configuration.screenHeightDp}")
        assertTrue("the content ends inside its window", at[1] + content.height <= decor.height)
        assertEquals("Android moves it below the bars by itself", !expectBarsInside, dialog.window!!.let { decorFits(it) })
    }

    private fun decorFits(window: android.view.Window): Boolean {
        // Set on the window by WindowCompat; there is no public way to read it.
        val field = window.javaClass.getDeclaredField("mDecorFitsSystemWindows").apply { isAccessible = true }
        return field.getBoolean(window)
    }

    private fun compose(view: View): View? =
        if (view.javaClass.name.endsWith("DialogLayout")) view
        else (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { compose(group.getChildAt(it)) } }

    @Test @Config(sdk = [35]) fun onAndroid15TheContentKeepsClearOfTheBars() = check(expectBarsInside = true)

    @Test @Config(sdk = [34]) fun beforeThatAndroidDoes() = check(expectBarsInside = false)
}
