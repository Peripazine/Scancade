package com.scancade.scanner.ui

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.ui.licenses.licenses
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Opens the licenses like people do: Settings, then one entry, then one of its texts. */
@RunWith(AndroidJUnit4::class)
class LicensesScreenTest : ScreenTest() {

    private fun openLicenses() {
        tap("Settings")
        ui.onNodeWithText("Show the licenses").performScrollTo()
        tap("Show the licenses")
        waitFor("Choose one to read it")
    }

    /** Scrolls the page to [text]: what is further down isn't there until then. */
    private fun find(text: String) {
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
        ui.onNode(hasText(text, substring = true)).assertIsDisplayed()
    }

    private fun phoneBack() = ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun showsWhatTheAppIsMadeOf() {
        openLicenses()
        shot("l1-licenses")
        tap("Scancade")
        waitFor("Copyright (c) 2026 Peripazine")
        shot("l2-own-license")
        find("OUT OF OR IN CONNECTION WITH THE SOFTWARE")
        find("Open its web page")
        tap("Open its web page")
        val web = shadowOf(ui.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW to "https://github.com/Peripazine/Scancade", web.action to web.dataString)
        tap("Back")
        waitFor("Choose one to read it")

        find("Coil")
        tap("Coil")
        waitFor("Coil Contributors")
        tap("Show its 4 libraries")
        waitFor("io.coil-kt : coil-compose  2.7.0")
        shot("l3-libraries")
        tap("Hide its 4 libraries")
        waitUntilGone("io.coil-kt : coil-compose  2.7.0")
        find("END OF TERMS AND CONDITIONS")
        phoneBack()
        waitFor("Accompanist")

        find("Open-source parts in Google's libraries")
        tap("Open-source parts in Google's libraries")
        find("Leptonica")
        shot("l4-google")
        tap("Leptonica")
        waitFor("Copyright (C) 2001")
        shot("l5-google-text")
        phoneBack()
        // Where it was left, far down the list.
        ui.onNodeWithText("Leptonica").assertIsDisplayed()
        phoneBack()
        waitFor("Google Play services")
        phoneBack()
        waitFor("Show the licenses")
    }

    /** Below the licenses: the page for people who want to support Scancade. */
    @Test
    fun opensKoFi() {
        tap("Settings")
        ui.onNodeWithText("Opens ko-fi.com/peripazine in your browser.").performScrollTo()
        shot("l8-support")
        tap("Support on Ko-fi")
        val web = shadowOf(ui.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW to "https://ko-fi.com/peripazine", web.action to web.dataString)
    }

    /** Turning the phone keeps the page that is open. */
    @Test
    fun staysOpenWhenThePhoneIsTurned() {
        openLicenses()
        find("CameraX")
        tap("CameraX")
        waitFor("The LibYuv Project Authors")
        RuntimeEnvironment.setQualifiers("+w891dp-h411dp-land")
        ui.activityRule.scenario.recreate()
        waitFor("The LibYuv Project Authors")
        tap("Back")
        waitFor("Jetpack Compose")
    }

    /** Small phones, large letters, phones on their side and tablets: everything can be reached and read. */
    @Test
    fun fitsEveryScreen() {
        val last = licenses(app).last().name
        for ((screen, letters) in listOf("w320dp-h533dp-port" to 1f, "w360dp-h640dp-port" to 1.5f, "w800dp-h360dp-land" to 1f, "w800dp-h1280dp-port" to 1f, "w411dp-h891dp-port" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            ui.activityRule.scenario.recreate()
            openLicenses()
            shot("l6-licenses-$screen")
            find(last)
            find("OkHttp and Okio")
            tap("OkHttp and Okio")
            waitFor("Square, Inc.")
            shot("l7-entry-$screen")
            find("Mozilla Public License, v. 2.0:")
            find("Exhibit B - ")
            shot("l8-end-$screen")
            repeat(3) { phoneBack(); ui.waitForIdle() }
            waitFor("Import")
        }
    }
}
