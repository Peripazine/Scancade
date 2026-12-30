package com.scancade.scanner.ui.idphoto

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.BarButton
import com.scancade.scanner.ui.capture.CameraUse
import com.scancade.scanner.ui.capture.FocusArea
import com.scancade.scanner.ui.capture.LightSwitch
import com.scancade.scanner.ui.capture.ShootingScreen
import com.scancade.scanner.ui.capture.rememberShooting
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DeckItem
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
        // For a photo of somebody, the phone never lies flat.
        canTurn = false,
        actions = {
            BarButton(
                if (guided) "Guide on" else "Guide off", PixelIcons.Portrait, { container.settings.setIdPhotoGuide(!guided) },
                kind = ButtonKind.SECONDARY, enabled = !shooting.isBusy, tint = if (guided) Px.Yellow else Color.White,
            )
        },
        over = { if (guided) FrameGuide(shooting.proportion, Modifier.fillMaxSize()) },
    )
}

/** The face, which has to be the sharpest part. */
private val HEAD = FocusArea(Spot(PhotoFrame.OUTLINE.x, PhotoFrame.OUTLINE.y), 0.25f)
