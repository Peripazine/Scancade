package com.scancade.scanner.ui.idphoto

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.Px

/** The photo is moved and zoomed under a frame that stays where it is, until the head fills the oval. */
@Composable
internal fun FrameStep(view: PhotoView?, frame: PhotoFrame?, onMove: ((PhotoFrame) -> PhotoFrame) -> Unit, onNext: () -> Unit, modifier: Modifier) {
    val editor = @Composable { place: Modifier ->
        Box(place, contentAlignment = Alignment.Center) {
            if (view == null || frame == null) PixelLoading() else FrameEditor(view, frame, onMove)
        }
    }
    val hint = @Composable {
        val small = view != null && frame != null && frame.pixels(view.width, view.height) < PhotoFrame.SHARP_ENOUGH
        Text(
            if (small) "The head is small in this photo, so prints may look blurry. A photo from closer by is better."
            else "Drag and pinch until the head fits the oval. Passport and wallet photos show what is between the dashed lines.",
            style = MaterialTheme.typography.bodySmall,
            color = if (small) Px.Yellow else Px.Muted,
        )
    }
    val next = @Composable {
        PixelButton("Next", onNext, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = view != null && frame != null)
    }
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        // Held sideways, there would be hardly any room left for the photo above them.
        Row(modifier.fillMaxSize()) {
            editor(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(240.dp).fillMaxHeight().padding(12.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { hint() }
                next()
            }
        }
    } else {
        Column(modifier.fillMaxSize()) {
            editor(Modifier.weight(1f).fillMaxWidth())
            PixelDeck {
                hint()
                next()
            }
        }
    }
}

@Composable
private fun FrameEditor(view: PhotoView, frame: PhotoFrame, onMove: ((PhotoFrame) -> PhotoFrame) -> Unit) {
    val currentOnMove by rememberUpdatedState(onMove)
    val picture = remember(view) { view.picture.asImageBitmap() }
    Canvas(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .systemGestureExclusion()
            .semantics { contentDescription = "Your photo in the frame" }
            .pointerInput(view) {
                detectTransformGestures { fingers, pan, zoom, _ ->
                    val side = frameSide(size.width.toFloat(), size.height.toFloat())
                    if (side <= 0f || zoom <= 0f) return@detectTransformGestures
                    val spot = (fingers - Offset(size.width / 2f, size.height / 2f)) / side
                    // Handed over as a change rather than a result: fingers can move several times before the next drawing.
                    currentOnMove { it.moved(pan.x / side, pan.y / side, zoom, spot.x, spot.y, view.width, view.height) }
                }
            },
    ) {
        photoInFrame(picture, view.width, view.height, frame)
    }
}

