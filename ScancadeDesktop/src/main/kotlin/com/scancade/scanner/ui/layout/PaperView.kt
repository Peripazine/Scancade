package com.scancade.scanner.ui.layout

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.scancade.scanner.export.PageLayouts
import com.scancade.scanner.export.PaperPage
import com.scancade.scanner.export.PlacedScan
import kotlin.math.roundToInt

// This file is the same in both apps.

/** A page as it will be printed, only smaller. [modifier] gives it the shape of its paper. */
@Composable
internal fun PaperView(page: PaperPage, picture: (scan: Int) -> ImageBitmap?, modifier: Modifier) {
    Canvas(modifier) {
        drawRect(Color.White)
        for (at in page.scans) drawScan(picture(at.scan), at, size.width / page.width)
    }
}

/** A scan where it is on a page whose top left is at [origin]; an ID with the line that is around it in the PDF. */
internal fun DrawScope.drawScan(image: ImageBitmap?, at: PlacedScan, scale: Float, origin: Offset = Offset.Zero) {
    val place = Rect(origin + Offset(at.x * scale, at.y * scale), Size(at.width * scale, at.height * scale))
    if (!at.isCard) {
        if (image != null) drawTurned(image, at, place, scale)
        return
    }
    val outline = Path().apply { addRoundRect(RoundRect(place, CornerRadius(at.round * scale))) }
    if (image != null) clipPath(outline) { drawTurned(image, at, place, scale) }
    drawPath(outline, Color(0xFF999999), style = Stroke(1f))
}

private fun DrawScope.drawTurned(image: ImageBitmap, at: PlacedScan, place: Rect, scale: Float) {
    val (wide, high) = PageLayouts.shownIn(image.width, image.height, at.ownWidth, at.ownHeight)
    val shown = Rect(place.center - Offset(wide * scale / 2, high * scale / 2), Size(wide * scale, high * scale))
    rotate(90f * at.turns, place.center) {
        drawImage(
            image,
            dstOffset = IntOffset(shown.left.roundToInt(), shown.top.roundToInt()),
            dstSize = IntSize(shown.width.roundToInt().coerceAtLeast(1), shown.height.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium,
        )
    }
}
