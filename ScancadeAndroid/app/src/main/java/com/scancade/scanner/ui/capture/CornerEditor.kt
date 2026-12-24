package com.scancade.scanner.ui.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/** The whole photo with the page's four corners on it, to drag: the one nearest to the finger or the mouse moves with it. */
@Composable
internal fun CornerEditor(
    photo: ImageBitmap,
    description: String,
    corners: Corners,
    onChange: (Corners) -> Unit,
    modifier: Modifier = Modifier,
    /** Shows the place around a corner larger, as long as it is held. */
    zoom: Boolean = true,
    /** The same photo with more pixels, as soon as it has been read, for that larger view. */
    sharp: ImageBitmap? = null,
    /** With a mouse the larger view is beside the corner. A finger, and the hand it belongs to, would cover it there: then it is at the top. */
    byMouse: Boolean = false,
    /** For the area that is touched. */
    area: Modifier = Modifier,
) {
    val current by rememberUpdatedState(corners)
    val currentOnChange by rememberUpdatedState(onChange)
    var held by remember(photo) { mutableStateOf<Int?>(null) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val scale = min(maxWidth.value / photo.width, maxHeight.value / photo.height)
        val shown = Size(photo.width * scale, photo.height * scale)
        Box(Modifier.size(shown.width.dp, shown.height.dp)) {
            Image(photo, description, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High)
            Canvas(
                area
                    .fillMaxSize()
                    // On a layer of its own, so that dragging a corner does not draw the whole screen anew.
                    .graphicsLayer()
                    .pointerInput(photo) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val corner = current.nearest(Spot(down.position.x / size.width, down.position.y / size.height), size.width.toFloat(), size.height.toFloat())
                            held = corner
                            try {
                                // Counted up here rather than read back from the screen: a finger can move several
                                // times before the screen is drawn again, and the corner would fall behind.
                                var at = current.list[corner].let { Offset(it.x * size.width, it.y * size.height) }
                                fun move(by: Offset) {
                                    at += by
                                    currentOnChange(current.moved(corner, Spot((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))))
                                }
                                // The corner moves with the finger, not to it, so the finger needn't cover it. A finger is
                                // never quite still, so a mere touch moves nothing; a mouse is, and moves it at once.
                                val moving = if (byMouse) down else awaitTouchSlopOrCancellation(down.id) { change, over ->
                                    change.consume()
                                    move(over)
                                }
                                if (moving != null) drag(moving.id) { change ->
                                    move(change.positionChange())
                                    change.consume()
                                }
                            } finally {
                                held = null
                            }
                        }
                    },
            ) {
                val points = corners.list.map { Offset(it.x * size.width, it.y * size.height) }
                for (i in points.indices) drawLine(Px.Yellow, points[i], points[(i + 1) % 4], strokeWidth = 3.dp.toPx())
                val outer = if (byMouse) 22.dp.toPx() else 26.dp.toPx()
                val inner = if (byMouse) 14.dp.toPx() else 16.dp.toPx()
                for (point in points) {
                    drawRect(Px.Night, point - Offset(outer / 2, outer / 2), Size(outer, outer))
                    drawRect(Px.Yellow, point - Offset(inner / 2, inner / 2), Size(inner, inner))
                }
            }
        }
        val corner = held
        if (zoom && corner != null) Canvas(Modifier.fillMaxSize().semantics { contentDescription = "The corner, larger" }) {
            val photoSize = Size(shown.width.dp.toPx(), shown.height.dp.toPx())
            val start = Offset((size.width - photoSize.width) / 2, (size.height - photoSize.height) / 2)
            val points = corners.list.map { start + Offset(it.x * photoSize.width, it.y * photoSize.height) }
            enlarged(sharp ?: photo, Rect(start, photoSize), points, corner, enlargedAt(points[corner], 148.dp.toPx(), size, byMouse, 30.dp.toPx()))
        }
    }
}

/** Where the larger view goes, [most] wide: never over the corner itself, and always in view. */
internal fun enlargedAt(corner: Offset, most: Float, stage: Size, byMouse: Boolean, gap: Float): Rect {
    // Less than half, so that a corner in the very middle still has a free side.
    val side = min(min(most, 0.46f * stage.width), stage.height)
    val isLeft = corner.x < stage.width / 2
    if (!byMouse) return Rect(Offset(if (isLeft) stage.width - side else 0f, 0f), Size(side, side))
    // Towards the middle, where it covers nothing but the inside of the page.
    val x = if (isLeft) corner.x + gap else corner.x - gap - side
    val y = if (corner.y < stage.height / 2) corner.y + gap else corner.y - gap - side
    return Rect(Offset(x.coerceIn(0f, stage.width - side), y.coerceIn(0f, stage.height - side)), Size(side, side))
}

/** What is around a corner, [TIMES] as large: the photo, the page's sides, and a cross that leaves the very corner free. */
private fun DrawScope.enlarged(photo: ImageBitmap, shown: Rect, points: List<Offset>, corner: Int, to: Rect) {
    val edge = 3.dp.toPx()
    val at = points[corner]
    val middle = to.center
    drawRect(Px.Night, to.topLeft - Offset(edge, edge), Size(to.width + 2 * edge, to.height + 2 * edge))
    clipRect(to.left, to.top, to.right, to.bottom) {
        val topLeft = middle + (shown.topLeft - at) * TIMES
        drawImage(
            photo,
            dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
            dstSize = IntSize((shown.width * TIMES).roundToInt(), (shown.height * TIMES).roundToInt()),
            filterQuality = FilterQuality.Low,
        )
        val free = 9.dp.toPx()
        for (next in listOf(points[(corner + 1) % 4], points[(corner + 3) % 4])) {
            val way = next - at
            val far = way.getDistance()
            if (far > 1f) line(middle + way * (free / far), middle + way * TIMES, Px.Yellow, 2.dp.toPx())
        }
        val arm = 5.dp.toPx()
        for (way in listOf(Offset(1f, 0f), Offset(0f, 1f))) line(middle - way * arm, middle + way * arm, Color.White, 1.5.dp.toPx())
    }
    // Four bars rather than an outline: its corners stay square, like everything else here.
    drawRect(Px.Yellow, to.topLeft, Size(to.width, edge))
    drawRect(Px.Yellow, Offset(to.left, to.bottom - edge), Size(to.width, edge))
    drawRect(Px.Yellow, to.topLeft, Size(edge, to.height))
    drawRect(Px.Yellow, Offset(to.right - edge, to.top), Size(edge, to.height))
}

/** With a dark rim, so that it shows on white paper as well as on a dark table. */
private fun DrawScope.line(from: Offset, to: Offset, colour: Color, width: Float) {
    drawLine(Px.Night, from, to, strokeWidth = width + 2.dp.toPx())
    drawLine(colour, from, to, strokeWidth = width)
}

private const val TIMES = 3f

/** The longer side of the photo for the larger view. */
internal const val SHARP_DIM = 2800
