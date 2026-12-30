package com.scancade.scanner.ui.capture

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.max
import kotlin.math.min

/** Something has to be done differently. */
private val WRONG = setOf(SweepWatcher.Step.FAST, SweepWatcher.Step.FAR, SweepWatcher.Step.LOST, SweepWatcher.Step.EMPTY)

/**
 * On top of what the camera sees: a colour over everything that has been photographed, and in a corner a small map of it
 * with a frame where the phone is now. Photos that can't be joined with the others are red.
 */
@Composable
internal fun SweepGuide(seen: SweepWatcher.Seen, proportion: Float, modifier: Modifier) {
    val (good, bad) = remember(seen.photos, seen.missing) { seen.photos.partition { it.name !in seen.missing }.let { areaOf(it.first, seen.tall) to areaOf(it.second, seen.tall) } }
    val place = seen.here
    // From one look of the camera to the next it glides.
    val here by animateOffsetAsState(place?.let { Offset(it.x, it.y) } ?: Offset.Zero, tween(130, easing = LinearEasing), label = "place")
    val color = when {
        seen.step in WRONG -> Px.Coral
        seen.step == SweepWatcher.Step.HOLD -> Color.White
        else -> Px.Yellow
    }
    val parts = seen.photos.size
    Canvas(modifier.semantics { contentDescription = if (parts == 0) "Nothing is photographed yet" else "$parts ${if (parts == 1) "part is" else "parts are"} photographed" }) {
        val picture = shownIn(size, proportion)
        clipRect(picture.left, picture.top, picture.right, picture.bottom) {
            if (place != null) for ((area, colour) in listOf(good to Px.Cyan, bad to Px.Coral)) {
                area(area, picture.center - here * picture.width, picture.width, colour, 0.26f, 3.dp)
            }
            if (parts > 0) map(seen, good, bad, here, picture, color)
        }
        val thick = 4.dp.toPx()
        drawRect(color, picture.topLeft + Offset(thick / 2, thick / 2), Size(picture.width - thick, picture.height - thick), style = Stroke(thick))
    }
}

/** The outline of what all of them show together. */
private fun areaOf(photos: List<SweepWatcher.Photo>, tall: Float): Path = photos.fold(Path()) { all, photo ->
    val one = Path().apply { addRect(Rect(photo.place.x - 0.5f, photo.place.y - tall / 2, photo.place.x + 0.5f, photo.place.y + tall / 2)) }
    Path.combine(PathOperation.Union, all, one)
}

private fun DrawScope.area(area: Path, origin: Offset, scale: Float, color: Color, alpha: Float, line: Dp) {
    if (area.isEmpty) return
    val moved = Path().apply {
        addPath(area)
        transform(Matrix().apply {
            translate(origin.x, origin.y)
            scale(scale, scale)
        })
    }
    drawPath(moved, color, alpha = alpha)
    drawPath(moved, color, alpha = 0.9f, style = Stroke(line.toPx()))
}

private fun DrawScope.map(seen: SweepWatcher.Seen, good: Path, bad: Path, here: Offset, picture: Rect, color: Color) {
    val half = Offset(0.5f, seen.tall / 2)
    val places = seen.photos.map { Offset(it.place.x, it.place.y) } + listOfNotNull(here.takeIf { seen.here != null })
    val (left, right) = places.minOf { it.x } - half.x to places.maxOf { it.x } + half.x
    val (top, bottom) = places.minOf { it.y } - half.y to places.maxOf { it.y } + half.y
    // At first there is room for three rows of three, so that it doesn't jump with each photo.
    val (wide, high) = max(right - left, 2.2f) to max(bottom - top, 2.2f * seen.tall)
    val room = min(picture.width, picture.height) * 0.34f
    val scale = room / max(wide, high)
    val (margin, edge) = 10.dp.toPx() to 6.dp.toPx()
    val box = Rect(picture.right - margin - wide * scale - 2 * edge, picture.top + margin, picture.right - margin, picture.top + margin + high * scale + 2 * edge)
    drawRect(Px.Night, box.topLeft, box.size, alpha = 0.78f)
    drawRect(Px.Line, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
    val origin = box.center - Offset((left + right) / 2, (top + bottom) / 2) * scale
    area(good, origin, scale, Px.Cyan, 0.55f, 1.dp)
    area(bad, origin, scale, Px.Coral, 0.55f, 1.dp)
    if (seen.here != null) drawRect(color, origin + (here - half) * scale, Size(scale, seen.tall * scale), style = Stroke(2.5.dp.toPx()))
}

/** How to sweep over a sheet. */
@Composable
internal fun SweepTips(onDismiss: () -> Unit) {
    PixelDialog(
        title = "Guided sweep",
        onDismiss = onDismiss,
        icon = PixelIcons.Sparkle,
        buttons = { PixelButton("Got it", onDismiss, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY) },
    ) {
        // On a phone that is held sideways the tips would be out of sight below a large picture.
        SweepPicture(if (LocalConfiguration.current.screenHeightDp < 480) Modifier.fillMaxWidth().height(72.dp) else Modifier.fillMaxWidth().aspectRatio(2.1f))
        for (tip in listOf(
            "Hold the phone flat above the sheet, always at about the same height.",
            "Move slowly along a row. What is coloured has been photographed. When it says so, hold still for a moment.",
            "At the end of a row go down by about half a picture, and come back along the next one.",
            "It finds its way by what is printed. Take bare parts one by one instead.",
        )) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Teal)
                Text(tip, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A sheet with the way over it: right along the first row, down, and back along the second. */
@Composable
private fun SweepPicture(modifier: Modifier) {
    Canvas(modifier) {
        val step = min(size.width / 32, size.height / 15)
        val origin = Offset((size.width - 32 * step) / 2, (size.height - 15 * step) / 2)
        fun block(x: Float, y: Float, w: Float, h: Float, color: Color, alpha: Float = 1f) = drawRect(color, origin + Offset(x * step, y * step), Size(w * step, h * step), alpha = alpha)
        block(1f, 1f, 30f, 13f, Color(0xFFF6F1E4))
        // What is drawn on it.
        for ((x, y, w, h) in listOf(listOf(3f, 3f, 9f, 1f), listOf(3f, 5f, 6f, 1f), listOf(14f, 3f, 6f, 3f), listOf(22f, 3f, 7f, 1f), listOf(22f, 5f, 5f, 1f), listOf(3f, 9f, 5f, 3f), listOf(10f, 9f, 9f, 1f), listOf(10f, 11f, 7f, 1f), listOf(21f, 9f, 8f, 1f), listOf(21f, 11f, 6f, 1f))) {
            block(x, y, w, h, Px.Night, 0.35f)
        }
        block(1f, 1f, 30f, 6.5f, Px.Cyan, 0.5f)
        block(17f, 7.5f, 14f, 6.5f, Px.Cyan, 0.5f)
        // The way.
        block(5f, 4f, 21f, 0.7f, Px.Navy)
        block(25.3f, 4f, 0.7f, 6.7f, Px.Navy)
        block(17f, 10.2f, 9f, 0.7f, Px.Navy)
        for (k in 0..2) block(17f + k * 0.7f, 10.2f - k * 0.7f, 0.7f, 0.7f + k * 1.4f, Px.Navy)
        // The phone.
        drawRect(Px.Yellow, origin + Offset(11f * step, 6.5f * step), Size(9f * step, 7.5f * step), style = Stroke(step * 0.7f))
    }
}
