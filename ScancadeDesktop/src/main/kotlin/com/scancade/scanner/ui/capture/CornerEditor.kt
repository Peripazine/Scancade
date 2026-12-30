package com.scancade.scanner.ui.capture

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/**
 * The whole photo with the frame that the page is cut out along. Its four corners can be dragged, and its four sides, each
 * as a whole: what is nearest to the finger or the mouse moves with it.
 */
@Composable
internal fun CornerEditor(
    photo: ImageBitmap,
    description: String,
    corners: Corners,
    onChange: (Corners) -> Unit,
    modifier: Modifier = Modifier,
    /** The photo is shown turned to the right, this many times. The [corners] are where they are in the photo as it is. */
    turns: Int = 0,
    /** Shows the place around a corner, or the middle of a side, larger, as long as it is held. */
    zoom: Boolean = true,
    /** The same photo with more pixels, as soon as it has been read, for that larger view. */
    sharp: ImageBitmap? = null,
    /** With a mouse the larger view is beside what is held. A finger, and the hand it belongs to, would cover it there: then it is at the top. */
    byMouse: Boolean = false,
    /** For the area that is touched. */
    area: Modifier = Modifier,
) {
    /** As they are seen, so that everything here goes by what is on the screen. */
    val frame = corners.onTurned(turns)
    val current by rememberUpdatedState(frame)
    val currentOnChange by rememberUpdatedState({ moved: Corners -> onChange(moved.onTurned(-turns)) })
    /** What is dragged: a corner by its number, or [SIDES] and the number of the side that starts there. */
    var held by remember(photo, turns) { mutableStateOf<Int?>(null) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val (wide, tall) = if (turns % 2 == 0) photo.width to photo.height else photo.height to photo.width
        val scale = min(maxWidth.value / wide, maxHeight.value / tall)
        val shown = Size(wide * scale, tall * scale)
        Box(Modifier.size(shown.width.dp, shown.height.dp)) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = description; role = Role.Image }) {
                drawTurned(photo, size, center, center, 1f, turns, FilterQuality.Medium)
            }
            Canvas(
                area
                    .fillMaxSize()
                    // On a layer of its own, so that dragging does not draw the whole screen anew.
                    .graphicsLayer()
                    .pointerInput(photo, turns) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val start = current
                            val (w, h) = size.width.toFloat() to size.height.toFloat()
                            val grips = grips(start.list.map { Offset(it.x * w, it.y * h) }, SHORT_SIDE.toPx())
                            val grip = grips.minBy { (_, at) -> (at - down.position).getDistance() }.key
                            held = grip
                            try {
                                // Counted up here rather than read back from the screen: a finger can move several
                                // times before the screen is drawn again, and the corner would fall behind.
                                var far = Offset.Zero
                                fun move(by: Offset) {
                                    far += by
                                    currentOnChange(
                                        if (grip >= SIDES) start.sideMoved(grip - SIDES, far.x, far.y, w, h)
                                        else start.moved(grip, start.list[grip].let { Spot((it.x + far.x / w).coerceIn(0f, 1f), (it.y + far.y / h).coerceIn(0f, 1f)) }),
                                    )
                                }
                                // It moves with the finger, not to it, so the finger needn't cover it. A finger is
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
                val points = frame.list.map { Offset(it.x * size.width, it.y * size.height) }
                for (i in points.indices) drawLine(Px.Yellow, points[i], points[(i + 1) % 4], strokeWidth = 3.dp.toPx())
                val outer = if (byMouse) 22.dp.toPx() else 26.dp.toPx()
                val rim = if (byMouse) 4.dp.toPx() else 5.dp.toPx()
                for ((grip, at) in grips(points, SHORT_SIDE.toPx()).entries.sortedByDescending { it.key }) {
                    // A corner is square. The grip of a side is a bar that lies along it.
                    val long = if (grip < SIDES) outer else outer * 1.6f
                    val thick = if (grip < SIDES) outer else outer * 0.72f
                    val way = if (grip < SIDES) Offset(1f, 0f) else points[(grip - SIDES + 1) % 4] - points[grip - SIDES]
                    rotate(Math.toDegrees(atan2(way.y, way.x).toDouble()).toFloat(), at) {
                        drawRect(Px.Night, at - Offset(long / 2, thick / 2), Size(long, thick))
                        drawRect(if (grip == held) Color.White else Px.Yellow, at - Offset(long / 2 - rim, thick / 2 - rim), Size(long - 2 * rim, thick - 2 * rim))
                    }
                }
            }
        }
        val grip = held
        if (zoom && grip != null) Canvas(Modifier.fillMaxSize().semantics { contentDescription = "What is moved, larger" }) {
            val photoSize = Size(shown.width.dp.toPx(), shown.height.dp.toPx())
            val start = Offset((size.width - photoSize.width) / 2, (size.height - photoSize.height) / 2)
            val points = frame.list.map { start + Offset(it.x * photoSize.width, it.y * photoSize.height) }
            val at = if (grip < SIDES) points[grip] else middle(points, grip - SIDES)
            // The frame goes on from there to both sides.
            val ends = if (grip < SIDES) listOf(points[(grip + 1) % 4], points[(grip + 3) % 4]) else listOf(points[grip - SIDES], points[(grip - SIDES + 1) % 4])
            enlarged(sharp ?: photo, Rect(start, photoSize), turns, at, ends, enlargedAt(at, 148.dp.toPx(), size, byMouse, 30.dp.toPx()))
        }
    }
}

/** From here on the numbers of what can be dragged are those of the sides. */
private const val SIDES = 4

/** A side that is shorter on the screen has no grip: it would cover those of the corners. */
private val SHORT_SIDE = 84.dp

private fun middle(points: List<Offset>, side: Int): Offset = (points[side] + points[(side + 1) % 4]) / 2f

/** Everything that can be dragged, by its number, and where that is. */
private fun grips(points: List<Offset>, short: Float): Map<Int, Offset> = buildMap {
    points.forEachIndexed { i, at -> put(i, at) }
    for (i in points.indices) if ((points[(i + 1) % 4] - points[i]).getDistance() >= short) put(SIDES + i, middle(points, i))
}

/** A [photo] turned to the right, [turns] times, which is then [shown] large, or [times] that. Its place [at] comes to [to]. */
private fun DrawScope.drawTurned(photo: ImageBitmap, shown: Size, at: Offset, to: Offset, times: Float, turns: Int, quality: FilterQuality) {
    // Drawn as it is, and turned around that place.
    val asItIs = if (turns % 2 == 0) shown else Size(shown.height, shown.width)
    val from = at - Offset(shown.width / 2, shown.height / 2)
    val back = when (turns.mod(4)) {
        1 -> Offset(from.y, -from.x)
        2 -> Offset(-from.x, -from.y)
        3 -> Offset(-from.y, from.x)
        else -> from
    }
    val topLeft = to - (back + Offset(asItIs.width / 2, asItIs.height / 2)) * times
    rotate(90f * turns, to) {
        drawImage(
            photo,
            dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
            dstSize = IntSize((asItIs.width * times).roundToInt(), (asItIs.height * times).roundToInt()),
            filterQuality = quality,
        )
    }
}

/** Where the larger view of the place [at] goes, [most] wide: never over that place itself, and always in view. */
internal fun enlargedAt(at: Offset, most: Float, stage: Size, byMouse: Boolean, gap: Float): Rect {
    // Less than half, so that a place in the very middle still has a free side.
    val side = min(min(most, 0.46f * stage.width), stage.height)
    val isLeft = at.x < stage.width / 2
    if (!byMouse) return Rect(Offset(if (isLeft) stage.width - side else 0f, 0f), Size(side, side))
    // Towards the middle, where it covers nothing but the inside of the page.
    val x = if (isLeft) at.x + gap else at.x - gap - side
    val y = if (at.y < stage.height / 2) at.y + gap else at.y - gap - side
    return Rect(Offset(x.coerceIn(0f, stage.width - side), y.coerceIn(0f, stage.height - side)), Size(side, side))
}

/** What is around the place [at], [TIMES] as large: the photo, the frame towards its [ends], and a cross that leaves the very place free. */
private fun DrawScope.enlarged(photo: ImageBitmap, shown: Rect, turns: Int, at: Offset, ends: List<Offset>, to: Rect) {
    val edge = 3.dp.toPx()
    val middle = to.center
    drawRect(Px.Night, to.topLeft - Offset(edge, edge), Size(to.width + 2 * edge, to.height + 2 * edge))
    clipRect(to.left, to.top, to.right, to.bottom) {
        drawTurned(photo, shown.size, at - shown.topLeft, middle, TIMES, turns, FilterQuality.Low)
        val free = 9.dp.toPx()
        for (next in ends) {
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
