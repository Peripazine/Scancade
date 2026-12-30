package com.scancade.scanner.ui.capture

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.findActivity
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Which way a phone is held, told from the pull of the earth. Counts quarters that it is turned to the left, as Android
 * does. Above a table a phone lies nearly flat: the less it is raised, the less it takes to be wrong, so then it stays
 * as it was.
 */
internal class Leaning {
    /** Null as long as nobody can tell. */
    var quarters: Int? = null
        private set
    var isFlat = true
        private set

    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var before = 0L
    /** What it seems to be now, and since when. */
    private var other = 0
    private var since = 0L
    /** How far it has to be raised to tell the first time. */
    private var first = RAISED

    /** What the phone feels along its width, its height and its thickness, at the time [now] in milliseconds. */
    fun feel(ax: Float, ay: Float, az: Float, now: Long) {
        // A shaking hand pulls too, so it is evened out.
        val part = if (before == 0L) 1f else 1 - exp(-(now - before).coerceAtLeast(0) / EVEN)
        before = now
        x += (ax - x) * part
        y += (ay - y) * part
        z += (az - z) * part
        val pull = sqrt(x * x + y * y + z * z)
        if (pull < 3f) return
        val raised = sqrt(x * x + y * y) / pull
        isFlat = raised < if (isFlat) RAISED else FLAT
        val angle = atan2(x, y) * 180 / PI.toFloat()
        val seems = (angle / 90).roundToInt() and 3
        val held = quarters
        if (held == null) {
            if (raised >= first) quarters = seems
            return
        }
        // Halfway between two it stays with the one it has.
        val off = abs((angle - held * 90 + 540).mod(360f) - 180)
        val needed = if (((seems - held) and 3) == 2) CLEARLY else MORE
        if (seems == held || off < 45 + EDGE || raised < needed) {
            since = 0L
            return
        }
        if (since == 0L || other != seems) {
            other = seems
            since = now
        }
        if (now - since >= LASTS) {
            quarters = seems
            since = 0L
        }
    }

    /** Something else says how it is held. That counts until the phone is raised this far. */
    fun forget(until: Float) {
        quarters = null
        first = until
        since = 0L
    }

    companion object {
        /** Milliseconds over which it is evened out, and for which it has to be held another way. */
        const val EVEN = 120f
        const val LASTS = 250L

        /** How far the phone is raised: 0 when it lies flat, 1 when it stands. */
        const val FLAT = 0.4f
        const val RAISED = 0.5f
        const val MORE = 0.57f

        /** Hardly anybody holds a phone upside down, but above a table its upper end is often the lower one. */
        const val CLEARLY = 0.87f
        const val EDGE = 12
    }
}

/**
 * How the phone is held while a camera is open. The screen stays as it is, as in other camera apps, also when it is
 * locked: only what is written and drawn on it turns, and the photos are saved the right way up.
 */
internal class HeldPhone(at: Int? = null) {
    /** Quarters to the left, both of the phone and of what its screen shows. */
    var rotation by mutableIntStateOf(at ?: 0)
        private set
    private var display by mutableIntStateOf(0)
    /** So many quarters to the right everything has to be turned to stand upright. */
    val turn get() = (rotation - display) and 3
    /** Above a table a phone can't tell how it is held. */
    var isFlat by mutableStateOf(false)
        private set
    /** For as long as photos have to fit together. */
    var isFixed by mutableStateOf(at != null)
    /** Whether somebody said how it is held, or it could be told. */
    var isKnown = at != null
        private set

    private val leaning = Leaning()

    fun show(display: Int) {
        // What the screen shows is the best guess there is.
        if (!isKnown && !isFixed) rotation = display
        this.display = display
    }

    fun feel(x: Float, y: Float, z: Float, now: Long) {
        leaning.feel(x, y, z, now)
        isFlat = leaning.isFlat
        if (isFixed) return
        val told = leaning.quarters ?: return
        isKnown = true
        rotation = told
    }

    /** There is nothing in this phone that feels how it is held. */
    fun feelsNothing() {
        isFlat = true
    }

    /** For a phone that lies flat: another quarter. */
    fun turnByHand() {
        turn((rotation + 1) and 3, Leaning.CLEARLY)
        isKnown = true
    }

    /** What is seen looks as if it is held like this. */
    private fun guess(rotation: Int) = turn(rotation, Leaning.MORE)

    /** Sideways if it seemed to be upright, and the other way round. */
    fun lieDown() = guess(if (turn % 2 == 0) (display + 1) and 3 else display)

    private fun turn(rotation: Int, until: Float) {
        if (isFixed) return
        leaning.forget(until)
        this.rotation = rotation
    }

    /** Where a place in the picture, the way it is held, is in the picture as the screen shows it. Both from 0 to 1. */
    fun onScreen(spot: Spot): Spot = when (turn) {
        0 -> spot
        1 -> Spot(1 - spot.y, spot.x)
        2 -> Spot(1 - spot.x, 1 - spot.y)
        else -> Spot(spot.y, 1 - spot.x)
    }
}

/** Tells [held] how the phone is held, for as long as this is on the screen, which stays as it is meanwhile. */
@Composable
internal fun WatchHolding(held: HeldPhone) {
    val context = LocalContext.current
    StayUpright()
    // A large screen may still turn. Turned by half, it doesn't say so in its configuration.
    DisposableEffect(held, LocalConfiguration.current) {
        val displays = context.getSystemService(DisplayManager::class.java)
        fun tell() = held.show(ContextCompat.getDisplayOrDefault(context).rotation)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) = tell()
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        tell()
        displays.registerDisplayListener(listener, null)
        onDispose { displays.unregisterDisplayListener(listener) }
    }
    LifecycleResumeEffect(held) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = held.feel(event.values[0], event.values[1], event.values[2], event.timestamp / 1_000_000)
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor == null || !sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)) held.feelsNothing()
        onPauseOrDispose { sensors?.unregisterListener(listener) }
    }
}

/** On a phone, the screen doesn't turn while a camera is open: the live picture would stop and jump each time. */
@SuppressLint("SourceLockedOrientationActivity") // Everything on it turns by itself, and a tablet's screen isn't locked.
@Composable
private fun StayUpright() {
    val activity = LocalContext.current.findActivity()
    val isPhone = LocalConfiguration.current.smallestScreenWidthDp < 600
    DisposableEffect(activity, isPhone) {
        val before = activity.requestedOrientation
        if (isPhone) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity.requestedOrientation = before }
    }
}

/** By how many degrees to turn icons that are to stand upright. They take the short way from one to the next. */
@Composable
internal fun HeldPhone.angle(): State<Float> {
    var goal by remember { mutableFloatStateOf(turn * 90f) }
    val turn = turn
    LaunchedEffect(turn) { goal += (turn * 90f - goal + 540).mod(360f) - 180 }
    return animateFloatAsState(goal, tween(220), label = "held")
}

/** Lays its content out for somebody who holds the phone so that it has to be turned by [turn] quarters to stand upright. */
internal fun Modifier.turned(turn: Int): Modifier = if (turn == 0) this else layout { content, room ->
    val lies = turn % 2 != 0
    val placed = content.measure(if (lies) Constraints(room.minHeight, room.maxHeight, room.minWidth, room.maxWidth) else room)
    val (w, h) = if (lies) placed.height to placed.width else placed.width to placed.height
    layout(w, h) { placed.placeWithLayer((w - placed.width) / 2, (h - placed.height) / 2) { rotationZ = 90f * turn } }
}
