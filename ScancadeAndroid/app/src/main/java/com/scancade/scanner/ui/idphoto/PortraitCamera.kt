package com.scancade.scanner.ui.idphoto

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.CameraUse
import com.scancade.scanner.ui.capture.FocusArea
import com.scancade.scanner.ui.capture.LightSwitch
import com.scancade.scanner.ui.capture.ShootingScreen
import com.scancade.scanner.ui.capture.rememberShooting
import com.scancade.scanner.ui.capture.shownIn
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px

/**
 * A camera with an outline for the head and shoulders: the one beside the screen for a photo of oneself, or the one on
 * the back. The photo itself isn't mirrored: it shows the face as others see it, as an ID should. [onPhoto] is also
 * told whether the outline was shown.
 */
@Composable
internal fun PortraitCamera(onPhoto: (String, Boolean) -> Unit, onClose: () -> Unit, onProblem: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentOnPhoto by rememberUpdatedState(onPhoto)
    val currentOnProblem by rememberUpdatedState(onProblem)
    val shooting = rememberShooting()
    val guided by container.settings.idPhotoGuide.collectAsStateWithLifecycle()
    var front by rememberSaveable { mutableStateOf(container.settings.idPhotoFront.value) }
    /** One of the two may not work, or not exist: then the other one is used. This is whether it was the front one. */
    var broken by rememberSaveable { mutableStateOf<Boolean?>(null) }

    DisposableEffect(owner, front) {
        val opened = container.camera.open(context, owner, CameraUse(front)) {
            if (broken == null) {
                broken = front
                front = !front
            } else {
                currentOnProblem()
            }
        }
        shooting.camera = opened
        onDispose {
            opened.close()
            shooting.camera = null
            shooting.forget()
        }
    }
    BackHandler(onBack = onClose)

    ShootingScreen(
        title = "ID photo",
        shooting = shooting,
        hint = {
            when {
                guided && front -> "Fit your head and shoulders into the outline, and look into the front camera"
                guided -> "Fit the head and shoulders into the outline"
                front -> "Keep your shoulders in the picture, and look into the front camera"
                else -> "Keep the head and shoulders in the picture"
            } to false
        },
        onClose = onClose,
        onTake = {
            val withGuide = guided
            shooting.take(HEAD) { currentOnPhoto(it, withGuide) }
        },
        first = { LightSwitch(shooting.camera) },
        second = {
            if (shooting.camera?.hasOther?.value == true && broken == null) {
                DeckItem(PixelIcons.Rotate, "Flip", { front = !front; container.settings.setIdPhotoFront(front) }, enabled = !shooting.isBusy)
            }
        },
        actions = {
            PixelButton(
                if (guided) "Guide on" else "Guide off", { container.settings.setIdPhotoGuide(!guided) },
                icon = PixelIcons.Portrait, kind = ButtonKind.SECONDARY, enabled = !shooting.isBusy,
            )
        },
        over = { if (guided) FrameGuide(shooting.camera?.proportion?.value ?: (3 / 4f), Modifier.fillMaxSize()) },
    )
}

/** The part of the photo that will be printed, with outlines for the head and the shoulders. */
@Composable
private fun FrameGuide(proportion: Float, modifier: Modifier) {
    Canvas(modifier.semantics { contentDescription = "Outline for the head and shoulders" }) {
        val picture = shownIn(size, proportion)
        val (w, h) = (proportion * 1000).toInt() to 1000
        val frame = PhotoFrame.OUTLINE.inside(w, h)
        val corner = picture.topLeft + Offset(frame.left(w, h) * picture.width, frame.top(w, h) * picture.height)
        val side = frame.side * minOf(picture.width, picture.height)
        if (side <= 0f) return@Canvas
        clipRect(picture.left, picture.top, picture.right, picture.bottom) {
            clipRect(corner.x, corner.y, corner.x + side, corner.y + side, ClipOp.Difference) { drawRect(Px.Night.copy(alpha = 0.6f)) }
        }
        headOval(corner, side)
        val shoulders = Path().apply {
            for (way in floatArrayOf(-1f, 1f)) {
                fun x(share: Float) = corner.x + side * (0.5f + way * share)
                fun y(share: Float) = corner.y + side * share
                moveTo(x(0.13f), y(0.76f))
                cubicTo(x(0.14f), y(0.86f), x(0.40f), y(0.82f), x(0.44f), y(1f))
            }
        }
        drawPath(shoulders, Px.Cyan, style = Stroke(2.dp.toPx(), pathEffect = dashes()))
        drawRect(Px.Yellow, corner, Size(side, side), style = Stroke(3.dp.toPx()))
    }
}

internal fun DrawScope.dashes(): PathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))

/** Where the head belongs in a frame that has its top left [corner] here and is so long on each [side]. */
internal fun DrawScope.headOval(corner: Offset, side: Float) = drawOval(
    Px.Cyan,
    corner + Offset(side * (1 - PhotoFrame.HEAD_WIDTH) / 2, side * PhotoFrame.HEAD_TOP),
    Size(side * PhotoFrame.HEAD_WIDTH, side * (PhotoFrame.HEAD_BOTTOM - PhotoFrame.HEAD_TOP)),
    style = Stroke(2.dp.toPx(), pathEffect = dashes()),
)

/** The face, which has to be the sharpest part. */
private val HEAD = FocusArea(Spot(PhotoFrame.OUTLINE.x, PhotoFrame.OUTLINE.y), 0.25f)
