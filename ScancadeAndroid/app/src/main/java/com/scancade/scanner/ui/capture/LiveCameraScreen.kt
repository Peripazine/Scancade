package com.scancade.scanner.ui.capture

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scancade.scanner.data.PhotoChoice
import com.scancade.scanner.data.PhotoQuality
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.sqrt

/** Where the page is in a picture of the camera that is [w] x [h] large. */
private data class SeenPage(val corners: Corners, val w: Int, val h: Int) {
    /** Most of the page, but not its edges: what is behind them may be further away. */
    fun toFocusOn() = FocusArea(
        Spot(corners.list.map { it.x }.average().toFloat(), corners.list.map { it.y }.average().toFloat()),
        (sqrt(corners.area()) * 0.6f).coerceIn(0.15f, 0.5f),
    )
}

/**
 * The camera with the page's corners drawn on it, as they are found. The photo is looked at again afterwards, in more
 * detail: what is drawn here only shows that the page is seen, and is a hint for that.
 */
@Composable
internal fun LiveCameraScreen(title: String, onPhoto: (String, Corners?) -> Unit, onClose: () -> Unit, onProblem: () -> Unit) {
    val container = appContainer()
    val settings = container.settings
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentOnPhoto by rememberUpdatedState(onPhoto)
    val currentOnProblem by rememberUpdatedState(onProblem)
    val showsCorners = settings.liveCorners.collectAsStateWithLifecycle()
    val shooting = rememberShooting()
    val seen = remember { mutableStateOf<SeenPage?>(null) }
    // The screen is only drawn anew when this changes, not with every picture that is looked at.
    val found by remember { derivedStateOf { seen.value != null && showsCorners.value } }
    var choosing by remember { mutableStateOf(false) }

    DisposableEffect(owner) {
        val watcher = PageWatcher()
        val use = CameraUse(quality = settings.photoQuality.value, onPicture = { picture ->
            // While a photo is being taken, all of the phone's strength goes into that.
            if (showsCorners.value && !shooting.isBusy) {
                val corners = watcher.look(picture.pixels, picture.w, picture.h)
                if (!shooting.isBusy) seen.value = corners?.let { SeenPage(it, picture.w, picture.h) }
            }
        })
        val opened = container.camera.open(context, owner, use, onProblem = { currentOnProblem() })
        shooting.camera = opened
        onDispose {
            opened.close()
            shooting.camera = null
        }
    }
    BackHandler(onBack = onClose)

    ShootingScreen(
        title,
        shooting,
        hint = {
            when {
                !showsCorners.value -> "Point the camera at the page" to false
                found -> "Page found. Hold still and take the photo." to true
                else -> "Point the camera at the page, with a little of the background around it" to false
            }
        },
        onClose = onClose,
        onTake = {
            val page = seen.value?.takeIf { showsCorners.value }
            shooting.take(page?.toFocusOn()) { currentOnPhoto(it, page?.corners) }
        },
        first = { LightSwitch(shooting.camera) },
        second = {
            val on = showsCorners.value
            DeckItem(
                PixelIcons.Crop, if (on) "Corners on" else "Corners off",
                {
                    seen.value = null
                    settings.setLiveCorners(!on)
                },
                tint = if (on) Px.Yellow else Color.White,
            )
        },
        actions = {
            val camera = shooting.camera
            val chosen = camera?.chosen?.value
            if (chosen != null && camera.choices.value.size > 1) {
                PixelButton(chosen.label, { choosing = true }, kind = ButtonKind.SECONDARY, enabled = shooting.isReady && !shooting.isBusy)
            }
        },
        over = { if (showsCorners.value) PageOutline(seen, Modifier.fillMaxSize()) },
    )

    val camera = shooting.camera
    if (choosing && camera != null) {
        QualityDialog(
            camera.choices.value, camera.chosen.value,
            onChoose = { quality ->
                choosing = false
                settings.setPhotoQuality(quality)
                shooting.forget()
                camera.choose(quality)
            },
            onDismiss = { choosing = false },
        )
    }
}

/** Only sizes that this phone's camera has are offered. */
@Composable
private fun QualityDialog(choices: List<PhotoChoice>, chosen: PhotoChoice?, onChoose: (PhotoQuality) -> Unit, onDismiss: () -> Unit) {
    PixelDialog(title = "Photo quality", onDismiss = onDismiss, buttons = { PixelButton("Cancel", onDismiss, kind = ButtonKind.SECONDARY) }) {
        Text("Larger photos keep small print readable. Smaller ones save space.", style = MaterialTheme.typography.bodyMedium)
        val usual = choices.firstOrNull { it.quality == PhotoQuality.USUAL } ?: choices.lastOrNull()
        for (choice in choices) {
            val note = if (choice == usual) " · usual" else if (choice.size.isHuge) " · slower" else ""
            PixelChip(choice.label + note, selected = choice == chosen, onClick = { onChoose(choice.quality) }, modifier = Modifier.fillMaxWidth(), icon = PixelIcons.Camera)
        }
    }
}

/** The page's outline, gliding from where it was found to where it is found next. */
@Composable
private fun PageOutline(seen: State<SeenPage?>, modifier: Modifier) {
    val page = seen.value ?: return
    val corners = page.corners.list.mapIndexed { i, spot -> key(i) { animateOffsetAsState(Offset(spot.x * page.w, spot.y * page.h), label = "corner") } }
    val path = remember { Path() }
    // It moves in nearly every frame. On a layer of its own, the rest of the screen isn't drawn anew each time.
    Canvas(modifier.graphicsLayer().semantics { contentDescription = "Corners of the page" }) {
        val picture = shownIn(size, page.w / page.h.toFloat())
        // Read here, so that gliding only draws anew.
        val points = List(4) { picture.topLeft + corners[it].value * (picture.width / page.w) }
        path.rewind()
        path.moveTo(points[0].x, points[0].y)
        for (i in 1..3) path.lineTo(points[i].x, points[i].y)
        path.close()
        drawPath(path, Px.Yellow, alpha = 0.18f)
        for (i in points.indices) drawLine(Px.Yellow, points[i], points[(i + 1) % 4], strokeWidth = 3.dp.toPx())
        for (point in points) {
            val outer = 18.dp.toPx()
            val inner = 10.dp.toPx()
            drawRect(Px.Night, point - Offset(outer / 2, outer / 2), Size(outer, outer))
            drawRect(Px.Yellow, point - Offset(inner / 2, inner / 2), Size(inner, inner))
        }
    }
}
