package com.scancade.scanner.ui.capture

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.scancade.scanner.data.FileStore
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.LocalIconAngle
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelCorners
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A part of the picture that should be sharp: its middle, and how much of the picture's width it takes up. */
internal class FocusArea(val middle: Spot, val size: Float)

/** Takes photos on the screen that shows the [camera], and makes them sharp. */
internal class Shooting(private val files: FileStore, private val scope: CoroutineScope, val held: HeldPhone) {

    enum class Step { IDLE, FOCUSING, TAKING }

    /** A place that the user touched, on the screen. [sharp] is null until the camera knows. */
    class Mark(val place: Offset, val sharp: Boolean?)

    var camera by mutableStateOf<LiveCamera?>(null)
    var step by mutableStateOf(Step.IDLE)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var mark by mutableStateOf<Mark?>(null)
        private set

    val isReady get() = camera?.isReady?.value == true
    /** Also asked from the thread that looks at pictures. */
    val isBusy get() = step != Step.IDLE

    /** How many times as wide as tall the picture is for somebody who holds the phone like this. */
    val proportion get() = (camera?.proportion?.value ?: (3 / 4f)).let { if (held.turn % 2 == 0) it else 1 / it }

    private var focusing: Job? = null

    /** Touching a place makes it sharp; touching a sharp one again leaves it to the camera. */
    fun touch(place: Offset, reach: Float) {
        val open = camera ?: return
        if (!isReady || isBusy) return
        focusing?.cancel()
        val old = mark
        if (old?.sharp == true && (old.place - place).getDistance() < reach) {
            mark = null
            open.focusFreely()
            return
        }
        mark = Mark(place, null)
        focusing = scope.launch { mark = open.focus(place.x, place.y, TOUCHED)?.let { Mark(place, it) } }
    }

    /**
     * Takes a photo once the touched place is sharp, or else the [area] that matters. If that can't be made sharp, for
     * example on an empty page, the camera finds something for itself.
     */
    fun take(area: FocusArea?, onPhoto: (String) -> Unit) {
        val open = camera ?: return
        if (!isReady || isBusy) return
        val touched = mark
        val (place, size) = when {
            touched != null -> touched.place to TOUCHED
            area != null -> {
                val picture = shownIn(Size(open.view.width.toFloat(), open.view.height.toFloat()), open.proportion.value)
                val spot = held.onScreen(area.middle)
                Offset(picture.left + spot.x * picture.width, picture.top + spot.y * picture.height) to area.size
            }
            else -> null to 0f
        }
        focusing?.cancel()
        problem = null
        step = if (place != null) Step.FOCUSING else Step.TAKING
        scope.launch {
            val file = files.newCameraFile()
            try {
                if (place != null) {
                    val sharp = withTimeoutOrNull(FOCUS_TIME) { open.focus(place.x, place.y, size) }
                    if (sharp != true) open.focusFreely()
                    if (touched != null) mark = Mark(touched.place, sharp == true)
                    step = Step.TAKING
                }
                open.takePhoto(file)
                onPhoto(file.path)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                file.delete()
                problem = e.reason()
            } finally {
                step = Step.IDLE
            }
        }
    }

    /** Another camera or size: whatever was touched is somewhere else now. */
    fun forget() {
        focusing?.cancel()
        mark = null
        problem = null
    }

    private companion object {
        /** How much of the picture's width is made sharp around a touch. */
        const val TOUCHED = 0.12f

        /** Milliseconds; nobody can hold still for longer, and most cameras need less than half of one second. */
        const val FOCUS_TIME = 2000L
    }
}

/** With [at], the phone is taken to be held like that from the beginning to the end. */
@Composable
internal fun rememberShooting(at: Int? = null): Shooting {
    val files = appContainer().files
    val scope = rememberCoroutineScope()
    return remember { Shooting(files, scope, HeldPhone(at)) }
}

/**
 * A camera in the middle of the screen, with a hint and the button that takes the photo below it, or beside it on a
 * wide screen. [over] is drawn on top of what the camera sees; [first] and [second] stand on both sides of the button.
 *
 * The screen of a phone doesn't turn here. Held sideways, everything has its place where it was, but icons and words
 * stand upright, and so do the photos.
 */
@Composable
internal fun ShootingScreen(
    title: String,
    shooting: Shooting,
    /** What to do, and whether all is well. Only asked for while the camera is fine. */
    hint: () -> Pair<String, Boolean>,
    onClose: () -> Unit,
    onTake: () -> Unit,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    /** Two more, between those and the button: both or none. */
    nextToFirst: (@Composable () -> Unit)? = null,
    nextToSecond: (@Composable () -> Unit)? = null,
    /** While photos are taken by themselves, the button stops that instead. */
    onStop: (() -> Unit)? = null,
    /** Whether people can say how they hold the phone while it lies too flat to tell. */
    canTurn: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    over: @Composable () -> Unit,
) {
    val camera = shooting.camera
    val held = shooting.held
    val turn = held.turn
    WatchHolding(held)
    LaunchedEffect(camera, held.rotation) { camera?.hold(held.rotation) }
    // What was touched may be somewhere else now.
    LaunchedEffect(turn) { shooting.forget() }
    val angle by held.angle()
    val offersTurn = canTurn && held.isFlat && !held.isFixed
    val upright = Modifier.graphicsLayer { rotationZ = angle }
    val words: @Composable (Modifier, Int) -> Unit = { modifier, lines ->
        val mark = shooting.mark
        val problem = shooting.problem
        val (text, color) = when {
            problem != null -> problem to Px.Coral
            camera?.isTaken?.value == true -> "Another app is using the camera. Close that app to go on." to Px.Muted
            !shooting.isReady -> "Opening the camera..." to Px.Muted
            shooting.step == Shooting.Step.FOCUSING -> "Focusing. Hold still..." to Px.Muted
            shooting.step == Shooting.Step.TAKING -> "Hold still..." to Px.Muted
            mark != null && mark.sharp == null -> "Focusing..." to Px.Muted
            mark?.sharp == true -> "This spot is sharp. Tap it again for automatic focus." to Px.Teal
            mark != null -> "This spot doesn't get sharp. Move the phone back a little, or tap another one." to Px.Coral
            else -> hint().let { (words, fine) -> words to if (fine) Px.Yellow else Px.Muted }
        }
        Text(
            text,
            modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = color,
            textAlign = TextAlign.Center,
            minLines = lines,
        )
    }
    // Large print on a small phone that lies on its side leaves it less room.
    val shutterSize = LocalConfiguration.current.let { if (it.orientation == Configuration.ORIENTATION_LANDSCAPE && it.screenHeightDp / it.fontScale < 300) 60.dp else 76.dp }
    val shutter: @Composable () -> Unit = {
        if (onStop != null) Shutter(onStop, enabled = true, shutterSize, upright, stops = true)
        else Shutter(onTake, enabled = shooting.isReady && !shooting.isBusy, shutterSize, upright)
    }
    // Their labels don't touch each other.
    val apart = Modifier.padding(horizontal = 2.dp).then(upright)
    val pair: @Composable (@Composable () -> Unit, @Composable () -> Unit) -> Unit = { left, right ->
        Row {
            Box(Modifier.weight(1f).then(apart), contentAlignment = Alignment.Center) { left() }
            Box(Modifier.weight(1f).then(apart), contentAlignment = Alignment.Center) { right() }
        }
    }

    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    CompositionLocalProvider(LocalIconAngle provides { angle }, LocalTurn provides turn) {
        Column(Modifier.fillMaxSize()) {
            PixelTopBar(if (turn == 0) title else "", onClose, busy = shooting.isBusy, actions = actions)
            // The camera's view has only this one place, whichever way the screen is: it can't be in two at once.
            Beside(
                wide, Modifier.weight(1f).fillMaxWidth(),
                stage = {
                    Box(Modifier.fillMaxSize().padding(if (wide) 8.dp else 0.dp), contentAlignment = Alignment.Center) {
                        camera?.let { shown ->
                            key(shown) {
                                AndroidView({ shown.view }, Modifier.fillMaxSize().pointerInput(shown) { detectTapGestures { shooting.touch(it, 32.dp.toPx()) } })
                            }
                        }
                        Box(Modifier.turned(turn).fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                            over()
                            if (turn != 0) Row(
                                // Beside the button in that corner.
                                Modifier.padding(6.dp).padding(end = if (turn == 1 && offersTurn) 78.dp else 0.dp).clip(PixelCorners(4.dp)).background(Px.Night.copy(alpha = 0.72f)).padding(horizontal = 10.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(title, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
                                words(Modifier.weight(1f, fill = false), 1)
                            }
                        }
                        shooting.mark?.let { FocusMark(it, Modifier.fillMaxSize()) }
                        if (offersTurn) DeckItem(
                            PixelIcons.Rotate, "Turn", held::turnByHand,
                            Modifier.align(Alignment.BottomStart).padding(6.dp).clip(PixelCorners(4.dp)).background(Px.Night.copy(alpha = 0.72f)).then(upright),
                            enabled = !shooting.isBusy,
                        )
                    }
                },
            ) {
                if (wide) Column(
                    Modifier.width(190.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)).fillMaxHeight().background(Px.Night).navigationBarsPadding().padding(8.dp),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Long words in large print scroll, so that the buttons always have their place.
                    if (turn == 0) words(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()), 2)
                    if (nextToFirst != null) pair(first, nextToFirst)
                    shutter()
                    pair(nextToSecond ?: first, second)
                } else Column(
                    Modifier.fillMaxWidth().background(Px.Night).navigationBarsPadding().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Their place stays free, so that the picture doesn't jump.
                    if (turn == 0) words(Modifier.fillMaxWidth(), 2) else Text("", style = MaterialTheme.typography.bodySmall, minLines = 2)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).then(apart), contentAlignment = Alignment.Center) { first() }
                        if (nextToFirst != null) Box(Modifier.weight(1f).then(apart), contentAlignment = Alignment.Center) { nextToFirst() }
                        shutter()
                        if (nextToSecond != null) Box(Modifier.weight(1f).then(apart), contentAlignment = Alignment.Center) { nextToSecond() }
                        Box(Modifier.weight(1f).then(apart), contentAlignment = Alignment.Center) { second() }
                    }
                }
            }
        }
    }
}

/** The [stage] gets all the room that the [panel] leaves it, above it or, on a [wide] screen, on its left. */
@Composable
private fun Beside(wide: Boolean, modifier: Modifier, stage: @Composable () -> Unit, panel: @Composable () -> Unit) {
    Layout(contents = listOf(stage, panel), modifier) { (one, other), room ->
        val controls = other.single().measure(if (wide) room.copy(minWidth = 0) else room.copy(minHeight = 0))
        val (w, h) = if (wide) (room.maxWidth - controls.width).coerceAtLeast(0) to room.maxHeight else room.maxWidth to (room.maxHeight - controls.height).coerceAtLeast(0)
        val shown = one.single().measure(Constraints.fixed(w, h))
        layout(room.maxWidth, room.maxHeight) {
            shown.place(0, 0)
            if (wide) controls.place(w, 0) else controls.place(0, h)
        }
    }
}

/** By how many quarters to the right what is on a camera's screen is turned. */
internal val LocalTurn = compositionLocalOf { 0 }

/** A button in the bar of a camera. Words would stand on their side when the phone does, so then it shows its [icon]. */
@Composable
internal fun BarButton(text: String, icon: Sprite, onClick: () -> Unit, enabled: Boolean = true, kind: ButtonKind = ButtonKind.PRIMARY, tint: Color = Color.White) {
    val turn = LocalTurn.current
    if (turn % 2 != 0) PixelIconButton(icon, text, onClick, enabled = enabled, tint = tint)
    else PixelButton(text, onClick, Modifier.graphicsLayer { rotationZ = turn * 90f }, kind = kind, enabled = enabled)
}

/** Switches the light beside the camera, on phones that have one. */
@Composable
internal fun LightSwitch(camera: LiveCamera?) {
    if (camera?.hasLight?.value != true) return
    val on = camera.isLit.value
    DeckItem(PixelIcons.Light, if (on) "Light on" else "Light off", { camera.setLight(!on) }, tint = if (on) Px.Yellow else Color.White)
}

@Composable
private fun Shutter(onClick: () -> Unit, enabled: Boolean, size: Dp, upright: Modifier, stops: Boolean = false) {
    Box(
        Modifier.size(size).alpha(if (enabled) 1f else 0.45f).clip(PixelCorners(8.dp)).background(Color.White)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(5.dp)
            .clip(PixelCorners(6.dp)).background(Px.Night).padding(4.dp)
            .clip(PixelCorners(6.dp)).background(if (stops) Px.Coral else Px.Yellow),
        contentAlignment = Alignment.Center,
    ) {
        if (stops) Box(Modifier.size(24.dp).background(Px.Ink).semantics { contentDescription = "Stop auto capture" })
        else PixelIcon(PixelIcons.Camera, "Take photo", upright, tint = Px.Ink, size = if (size < 70.dp) 24.dp else 36.dp)
    }
}

/** Four corners around the place that was touched, closing in on it while the camera looks for the right distance. */
@Composable
private fun FocusMark(mark: Shooting.Mark, modifier: Modifier) {
    val spread = remember(mark.place) { Animatable(1.5f) }
    LaunchedEffect(mark.place) { spread.animateTo(1f) }
    val color = when (mark.sharp) { null -> Color.White; true -> Px.Teal; false -> Px.Coral }
    Canvas(modifier.graphicsLayer().semantics { contentDescription = "Focus mark" }) {
        val half = 30.dp.toPx() * spread.value
        val arm = 14.dp.toPx()
        val thick = 4.dp.toPx()
        for (x in intArrayOf(-1, 1)) for (y in intArrayOf(-1, 1)) {
            val corner = mark.place + Offset(x * half, y * half)
            // A dark edge keeps it visible on white paper.
            for ((colour, more) in listOf(Px.Night to 1.dp.toPx(), color to 0f)) {
                fun bar(w: Float, h: Float) = drawRect(
                    colour,
                    Offset(if (x < 0) corner.x - more else corner.x - w - more, if (y < 0) corner.y - more else corner.y - h - more),
                    Size(w + 2 * more, h + 2 * more),
                )
                bar(arm, thick)
                bar(thick, arm)
            }
        }
    }
}
