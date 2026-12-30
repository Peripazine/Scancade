package com.scancade.scanner.ui.capture

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.hypot

/**
 * The camera is moved over a large sheet, row by row. The first photo is taken by the button, and the next ones by
 * themselves, each as soon as the last one is only half in view.
 */
@Composable
internal fun SweepCameraScreen(
    /** The photos of the sheet so far. */
    parts: List<String>,
    /** Those whose place is known, to go on from, or null while they are looked at: also again after the phone was turned. */
    earlier: List<SweepWatcher.Earlier>?,
    misfits: Set<String>,
    /** Why no more photos can be taken, or null. */
    full: String?,
    /** How the phone was held for the first of these photos, or null. All have to be the same way up. */
    heldAt: Int?,
    onHeld: (Int) -> Unit,
    onPhoto: (String) -> Unit,
    /** Throws a photo away: the newest. */
    onUndo: (String) -> Unit,
    onClose: () -> Unit,
    onProblem: () -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnPhoto by rememberUpdatedState(onPhoto)
    val currentOnProblem by rememberUpdatedState(onProblem)
    val currentFull by rememberUpdatedState(full)
    val shooting = rememberShooting(heldAt)
    LaunchedEffect(parts.isEmpty()) { if (parts.isEmpty()) shooting.held.isFixed = false }
    val watcher = remember { SweepWatcher().apply { startFrom(earlier.orEmpty()) } }
    var seen by remember { mutableStateOf(watcher.seen) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var tips by rememberSaveable { mutableStateOf(!container.settings.knowsSweep) }
    /** What the watcher has to be told. Only the thread that looks at pictures talks to it. */
    val news = remember { ConcurrentLinkedQueue<(SweepWatcher) -> Unit>() }
    val flash = remember { Animatable(0f) }
    val signal = remember { PhotoSignal(context) }
    DisposableEffect(signal) { onDispose(signal::close) }

    LaunchedEffect(earlier) {
        if (!earlier.isNullOrEmpty()) news += { if (it.seen.photos.isEmpty()) it.startFrom(earlier) }
    }

    LaunchedEffect(misfits) { news += { it.misfits = misfits } }

    fun shoot() {
        if (currentFull != null) return
        // Without focusing first: the phone is on its way, and the camera keeps the sheet sharp by itself.
        shooting.take(null) { photo ->
            news += { it.hasTaken(photo) }
            shooting.held.isFixed = true
            onHeld(shooting.held.rotation)
            if (!signal.sound()) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                flash.snapTo(0.6f)
                flash.animateTo(0f, tween(350))
            }
            currentOnPhoto(photo)
        }
    }

    DisposableEffect(owner) {
        val use = CameraUse(quality = container.settings.photoQuality.value, onPicture = { picture ->
            if (!shooting.isBusy) {
                while (true) (news.poll() ?: break)(watcher)
                val isTime = watcher.look(picture.pixels, picture.w, picture.h, SystemClock.elapsedRealtime())
                seen = watcher.seen
                if (isTime) scope.launch { if (!paused && !tips) shoot() }
            }
        })
        val opened = container.camera.open(context, owner, use, onProblem = { currentOnProblem() })
        shooting.camera = opened
        onDispose {
            opened.close()
            shooting.camera = null
        }
    }
    // It would try again and again. Whoever is there reads what is wrong first.
    LaunchedEffect(shooting.problem) { if (shooting.problem != null) paused = true }
    BackHandler(onBack = onClose)

    val starts = seen.step == SweepWatcher.Step.START
    // With only some of them known it would take the others once more.
    val waits = starts && earlier == null
    val misfit = parts.indexOfFirst { it in seen.missing }
    // On a narrow screen, or with large letters, the buttons need the room.
    val room = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale
    ShootingScreen(
        title = if (parts.isEmpty()) "Sweep" else if (room < TIGHT) "${parts.size}" else "${parts.size} ${if (parts.size == 1) "photo" else "photos"}",
        shooting = shooting,
        hint = {
            when {
                full != null -> full to false
                waits -> "One moment, looking at the photos so far..." to false
                starts && parts.isEmpty() -> "Point at a corner of the sheet and tap the button" to false
                starts -> "Point at a part that has been photographed and tap the button" to false
                paused -> "Paused. Tap the button to go on." to false
                else -> when (seen.step) {
                    SweepWatcher.Step.HOLD -> "Hold still for a moment..." to true
                    SweepWatcher.Step.FAST -> "Slower, so that the photos get sharp" to false
                    SweepWatcher.Step.LOST -> "Where is this? Go back to a part that has been photographed." to false
                    SweepWatcher.Step.EMPTY -> "There's too little here to find the way. Go along where more is printed." to false
                    else -> when {
                        misfit >= 0 -> "Photo ${misfit + 1} doesn't fit the others. Go back a little, and over the red part once more." to false
                        seen.step == SweepWatcher.Step.FAR -> "Too far. Go back until half of the picture is coloured." to false
                        else -> "Go on slowly, row by row. The photos are taken by themselves." to true
                    }
                }
            }
        },
        onClose = onClose,
        onTake = {
            shooting.forget()
            paused = false
            if (starts && !waits) shoot()
        },
        first = { LightSwitch(shooting.camera) },
        second = { DeckItem(PixelIcons.Info, "Tips", { tips = true }) },
        onStop = if (!starts && !paused && full == null) ({ paused = true }) else null,
        actions = {
            if (parts.isNotEmpty()) {
                PixelIconButton(PixelIcons.Undo, "Delete photo ${parts.size}", {
                    val last = parts.last()
                    news += { it.forget(last) }
                    // Or it would take the same one again at once.
                    paused = true
                    onUndo(last)
                }, enabled = !shooting.isBusy)
                BarButton("Done", PixelIcons.Check, onClose, enabled = !shooting.isBusy)
            }
        },
        over = {
            SweepGuide(seen, shooting.proportion, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) { if (flash.value > 0f) drawRect(Color.White, alpha = flash.value) }
        },
    )
    if (tips) SweepTips {
        tips = false
        container.settings.knowsSweep = true
    }
}

/** Where the photos lie that have been joined so far, measured in widths of the last one. */
internal fun SheetBench.placesOf(photos: List<String>): List<SweepWatcher.Earlier> {
    val map = map ?: return emptyList()
    val (w, h) = map.image.width to map.image.height
    /** From its left to its right end, on the map. One that lies on its side is of no use here. */
    fun wide(name: String): Float? = map.outlines[name]?.let { (left, right) ->
        val (x, y) = (right.x - left.x) * w to (right.y - left.y) * h
        hypot(x, y).takeIf { x > 0.9f * it && it > 1f }
    }
    val unit = photos.asReversed().firstNotNullOfOrNull(::wide) ?: return emptyList()
    return photos.mapNotNull { name ->
        val corners = map.outlines[name]?.takeIf { wide(name) != null } ?: return@mapNotNull null
        val small = small(name) ?: return@mapNotNull null
        val middle = SweepWatcher.Place(corners.map { it.x }.average().toFloat() * w / unit, corners.map { it.y }.average().toFloat() * h / unit)
        SweepWatcher.Earlier(name, small, middle)
    }
}

private const val TIGHT = 300
