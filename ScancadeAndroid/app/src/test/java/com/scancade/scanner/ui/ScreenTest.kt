package com.scancade.scanner.ui

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.View
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import kotlin.math.cos
import kotlin.math.sin

/** Taps through the real app. Set SCANCADE_SHOTS to a folder to get a picture of every screen on the way. */
abstract class ScreenTest {

    /**
     * Unlike on a phone, what a screen loads in the background goes on in that background thread here, not in the main
     * one. Once in a few hundred times the screen is then not drawn again, and a test waits for something in vain. A
     * StandardTestDispatcher would prevent it, but never comes to rest with the app's endless animations.
     */
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before
    fun layOutWindows() = ui.runOnUiThread { layOutWindowsWhenIdle() }
    protected val app: TestApp = ApplicationProvider.getApplicationContext()
    protected val repository get() = app.container.repository

    @Before
    fun phoneHasBeenOnForAWhile() = ShadowSystemClock.advanceBy(Duration.ofHours(1))

    /** Most tests play the phone's camera app. [LiveCameraTest] is about the live view. */
    @Before
    fun useThePhonesCameraApp() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        app.container.settings.setLiveCamera(false)
    }

    private val sensors get() = shadowOf(app.getSystemService(SensorManager::class.java))
    private val pull by lazy { ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER).also { sensors.addSensor(it) } }

    /** The phone is turned to the left by so many degrees, and raised by so many from lying flat. Call it before a camera opens, too. */
    protected fun hold(left: Int, raised: Int = 80) {
        val (a, b) = Math.toRadians(left.toDouble()) to Math.toRadians(raised.toDouble())
        val values = floatArrayOf((9.81 * sin(b) * sin(a)).toFloat(), (9.81 * sin(b) * cos(a)).toFloat(), (9.81 * cos(b)).toFloat())
        val sensor = pull
        ui.runOnUiThread {
            repeat(14) {
                felt += 70_000_000
                sensors.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(sensor).setTimestamp(felt).setValues(values).build())
            }
        }
        ui.waitForIdle()
    }
    private var felt = 1_000_000_000L

    protected fun button(text: String) = (hasText(text) or hasContentDescription(text)) and hasClickAction() and isEnabled()

    protected fun tap(text: String) {
        waitUntil("\"$text\" can be tapped") { ui.onAllNodes(button(text)).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(button(text)).onLast().performClick() // The last one is on top, in a menu or dialog.
        ui.waitForIdle()
    }

    /**
     * Waits up to 20 seconds. If that isn't enough, the error also says what was on the screen instead. What the app does
     * in the main thread only goes on when that is asked to come to rest, also while a test waits for something stored.
     */
    protected fun waitUntil(what: String, condition: () -> Boolean) {
        try {
            ui.waitUntil(what, 20_000) { ui.waitForIdle(); condition() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("${e.message} On the screen: ${onScreen()}", e)
        }
    }

    private fun onScreen(): String =
        ui.onAllNodes(SemanticsMatcher("everything") { true }).fetchSemanticsNodes().mapNotNull { node ->
            val said = node.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            said?.let { if (node.config.getOrNull(SemanticsProperties.Selected) == true) "[$it]" else it }
        }.joinToString(" | ")

    protected fun waitFor(text: String) = waitUntil("\"$text\" is shown") {
        ui.onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
    }

    protected fun shot(name: String) {
        val folder = System.getenv("SCANCADE_SHOTS") ?: return
        File(folder, "$name.png").outputStream().use { picture().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** What is on the screen. */
    protected fun picture(): Bitmap {
        ui.waitForIdle()
        return ui.runOnUiThread {
            val screen = ui.activity.window.decorView
            val picture = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
            // Menus, sheets and dialogs are windows of their own.
            val global = Class.forName("android.view.WindowManagerGlobal")
            val views = global.getDeclaredField("mViews").apply { isAccessible = true }.get(global.getMethod("getInstance").invoke(null)) as List<*>
            for (view in views.filterIsInstance<View>().filter { it === screen || it.context !== screen.context }) {
                val at = IntArray(2).also(view::getLocationOnScreen)
                Canvas(picture).apply { translate(at[0].toFloat(), at[1].toFloat()) }.let(view::draw)
            }
            picture
        }
    }

    protected fun waitUntilGone(text: String) = waitUntil("\"$text\" is gone") {
        ui.onAllNodes(hasText(text, substring = true) or hasContentDescription(text)).fetchSemanticsNodes().isEmpty()
    }
}
