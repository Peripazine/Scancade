package com.scancade.scanner.ui.idphoto

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.ui.capture.shownIn
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/** The part of the photo that will be printed, with outlines for the head and the shoulders. */
@Composable
internal fun FrameGuide(proportion: Float, modifier: Modifier) {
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

/** A [picture] of a photo that really has [w] x [h] pixels, moved and zoomed so that its [frame] is in the middle. */
internal fun DrawScope.photoInFrame(picture: ImageBitmap, w: Int, h: Int, frame: PhotoFrame) {
    val side = frameSide(size.width, size.height)
    if (side <= 0f) return
    val corner = Offset((size.width - side) / 2, (size.height - side) / 2)
    val scale = side / (frame.side * min(w, h))
    val shown = Size(w * scale, h * scale)
    val at = Offset(corner.x - frame.left(w, h) * shown.width, corner.y - frame.top(w, h) * shown.height)
    drawImage(
        picture,
        dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
        dstSize = IntSize(shown.width.roundToInt(), shown.height.roundToInt()),
    )
    clipRect(corner.x, corner.y, corner.x + side, corner.y + side, ClipOp.Difference) { drawRect(Px.Night.copy(alpha = 0.72f)) }

    val dashes = dashes()
    // What the narrowest size leaves out on both sides.
    val inset = side * (1 - NARROWEST) / 2
    for (x in listOf(corner.x + inset, corner.x + side - inset)) {
        drawLine(Px.Yellow, Offset(x, corner.y), Offset(x, corner.y + side), 2.dp.toPx(), pathEffect = dashes)
    }
    headOval(corner, side)
    drawRect(Px.Yellow, corner, Size(side, side), style = Stroke(3.dp.toPx()))
}

internal fun Density.frameSide(width: Float, height: Float): Float = min(width, height) - 40.dp.toPx()

private val NARROWEST = PhotoSize.entries.minOf { it.width / it.height }
