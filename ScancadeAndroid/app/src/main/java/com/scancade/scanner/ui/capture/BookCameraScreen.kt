package com.scancade.scanner.ui.capture

import android.content.Context
import android.media.AudioManager
import android.media.MediaActionSound
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.LocalIconAngle
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The camera above a book. The button takes a photo of the pages that lie open. With auto capture, which starts switched
 * off, it takes one by itself each time a page has been turned: whoever leafs through a book has no hand free. A sound
 * and a flash on the screen say when to go on.
 */
@Composable
internal fun BookCameraScreen(
    /** How many photos there are already, and the newest of them. */
    taken: Int,
    newest: String?,
    /** Only one photo is taken again. */
    again: Boolean,
    /** Why no more photos can be taken, or null. */
    full: String?,
    order: BookOrder,
    onOrder: (BookOrder) -> Unit,
    onPhoto: (String, Corners?) -> Unit,
    /** Throws the newest photo away. */
    onUndo: () -> Unit,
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
    val currentOrder by rememberUpdatedState(order)
    val shooting = rememberShooting()
    val guided by container.settings.bookGuide.collectAsStateWithLifecycle()
    val seen = remember { mutableStateOf<SeenPage?>(null) }
    val step = remember { mutableStateOf(BookWatcher.Step.LOOKING) }
    var auto by rememberSaveable { mutableStateOf(false) }
    /** What was just changed, for a moment. */
    var news by remember { mutableStateOf<String?>(null) }
    /** The watcher has to be told about the last photo, or to forget it. It is only ever used by the thread that looks at pictures. */
    val tookOne = remember { AtomicBoolean() }
    val startsOver = remember { AtomicBoolean() }
    val isAuto = remember { AtomicBoolean() }
    val flash = remember { Animatable(0f) }
    val signal = remember { PhotoSignal(context) }
    DisposableEffect(signal) { onDispose(signal::close) }

    fun shoot() {
        if (currentFull != null) return
        val page = seen.value
        news = null
        shooting.take(page?.toFocusOn()) { photo ->
            tookOne.set(true)
            if (!signal.sound()) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                flash.snapTo(0.8f)
                flash.animateTo(0f, tween(450))
            }
            currentOnPhoto(photo, page?.corners)
        }
    }

    DisposableEffect(owner) {
        val outline = PageWatcher()
        val watcher = BookWatcher()
        var onItsSide = 0
        val use = CameraUse(quality = container.settings.photoQuality.value, onPicture = { picture ->
            if (!shooting.isBusy) {
                if (startsOver.getAndSet(false)) watcher.startOver()
                if (tookOne.getAndSet(false)) watcher.hasTaken()
                val book = outline.look(picture.pixels, picture.w, picture.h)
                // Whoever switches it on has the book in front of the camera, even if its edges can't be told from the table.
                val isTime = watcher.look(picture.pixels, picture.w, picture.h, SystemClock.elapsedRealtime(), book, mayBeHidden = isAuto.get())
                if (!shooting.isBusy) {
                    seen.value = book?.let { SeenPage(it, picture.w, picture.h) }
                    step.value = watcher.step
                    if (isTime) scope.launch { if (auto) shoot() }
                    // Two pages side by side are wider than tall. If not, a phone that lies flat is held sideways.
                    val shape = book?.let { shapeOf(it, picture.w, picture.h) } ?: 0f
                    onItsSide = if (currentOrder != BookOrder.ONE && shooting.held.isFlat && !shooting.held.isKnown && shape > 1.15f) onItsSide + 1 else 0
                    if (onItsSide >= 5) {
                        onItsSide = 0
                        scope.launch { shooting.held.lieDown() }
                    }
                }
            }
        })
        val opened = container.camera.open(context, owner, use, onProblem = { currentOnProblem() })
        shooting.camera = opened
        onDispose {
            opened.close()
            shooting.camera = null
        }
    }
    LaunchedEffect(auto) { isAuto.set(auto) }
    // It is somewhere else in the picture now.
    LaunchedEffect(shooting.held.rotation) { seen.value = null }
    // It would try again and again. Whoever is there reads what is wrong first.
    LaunchedEffect(shooting.problem) { if (shooting.problem != null) auto = false }
    LaunchedEffect(full) { if (full != null) auto = false }
    LaunchedEffect(news) {
        if (news != null) {
            delay(NEWS_TIME)
            news = null
        }
    }
    BackHandler(onBack = onClose)

    // On a narrow screen, or with large letters, the buttons need the room.
    val room = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale
    ShootingScreen(
        title = if (again) "Take it again" else if (taken == 0) "Book" else if (room < TIGHT) "$taken" else "$taken ${if (taken == 1) "photo" else "photos"}",
        shooting = shooting,
        hint = {
            val changed = news
            when {
                full != null -> full to false
                changed != null -> changed to true
                again -> "Show these two pages again and tap the button" to false
                !auto && taken == 0 -> (if (guided) "Fit the open book into the frame and tap the button" else "Show the whole open book and tap the button") to (seen.value != null)
                !auto -> "Turn the page and tap the button. Or switch Auto on, and just turn the pages." to false
                step.value == BookWatcher.Step.TURN -> "Turn the page. The photo is taken by itself." to true
                step.value == BookWatcher.Step.LOOKING -> "Looking for the book. Keep all of it in the picture..." to false
                else -> "Let the pages lie still..." to false
            }
        },
        onClose = onClose,
        onTake = ::shoot,
        first = { LightSwitch(shooting.camera) },
        nextToFirst = {
            DeckItem(
                PixelIcons.Crop, if (guided) "Guide on" else "Guide off", { container.settings.setBookGuide(!guided) },
                tint = if (guided) Px.Yellow else Color.White,
            )
        },
        nextToSecond = {
            if (!again) DeckItem(PixelIcons.Book, order.label, {
                onOrder(order.next)
                news = order.next.about
            })
        },
        second = {
            if (!again) DeckItem(
                PixelIcons.Sparkle, if (auto) "Auto on" else "Auto off",
                {
                    shooting.forget()
                    news = null
                    auto = !auto
                },
                enabled = full == null,
                tint = if (auto) Px.Cyan else Color.White,
            )
        },
        onStop = if (auto) ({ auto = false }) else null,
        actions = {
            val angle = LocalIconAngle.current
            if (taken > 0 && !again) {
                PixelIconButton(PixelIcons.Undo, "Delete photo $taken", {
                    // What is wrong with it may still lie there, so the next one waits for a tap.
                    auto = false
                    startsOver.set(true)
                    news = "Photo $taken is deleted."
                    onUndo()
                }, enabled = !shooting.isBusy)
                if (room >= WIDE && newest != null) AsyncImage(
                    File(newest), contentDescription = "Photo $taken",
                    Modifier.size(48.dp).graphicsLayer { rotationZ = angle() }.padding(3.dp).border(2.dp, Px.Line).background(Px.Night).clickable(role = Role.Button, enabled = !shooting.isBusy, onClick = onClose).padding(2.dp),
                    contentScale = ContentScale.Crop,
                )
                BarButton("Done", PixelIcons.Check, onClose, enabled = !shooting.isBusy)
            }
        },
        over = {
            val proportion = shooting.proportion
            if (guided) BookGuide(seen, proportion, if (again) BookOrder.LEFT_FIRST else order, Modifier.fillMaxSize())
            if (auto) AutoGlow(proportion, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) { if (flash.value > 0f) drawRect(Color.White, alpha = flash.value) }
        },
    )
}

/** How many times as tall as wide a book is in a picture of [w] x [h]. */
internal fun shapeOf(book: Corners, w: Int, h: Int): Float {
    val c = book.list.map { Offset(it.x * w, it.y * h) }
    val wide = (c[1] - c[0]).getDistance() + (c[2] - c[3]).getDistance()
    return ((c[3] - c[0]).getDistance() + (c[2] - c[1]).getDistance()) / wide.coerceAtLeast(1f)
}

/** The sound of a camera, unless the phone is muted. */
internal class PhotoSignal(context: Context) {
    private val player = if (context.getSystemService(AudioManager::class.java)?.ringerMode != AudioManager.RINGER_MODE_NORMAL) null else {
        runCatching { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }.getOrNull()
    }

    /** False if there was nothing to hear. */
    fun sound(): Boolean = player?.let { runCatching { it.play(MediaActionSound.SHUTTER_CLICK) }.isSuccess } ?: false

    fun close() {
        runCatching { player?.release() }
    }
}

/** So many milliseconds a change is explained. */
private const val NEWS_TIME = 4000L

/** From so many dp of width on, for letters of the usual size, there is room for the newest photo beside the buttons. */
private const val WIDE = 380
private const val TIGHT = 300
