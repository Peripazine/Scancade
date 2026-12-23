package com.scancade.scanner.ui.capture

import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.min

// This file is the same in both apps.

/** Where a picture that is [proportion] times as wide as tall is, when it is shown as large as fits in the middle. */
internal fun shownIn(space: Size, proportion: Float): Rect {
    val h = min(space.height, space.width / proportion)
    val w = h * proportion
    return Rect(Offset((space.width - w) / 2, (space.height - h) / 2), Size(w, h))
}

/** Where the page is in a picture of the camera that is [w] x [h] large. */
internal data class SeenPage(val corners: Corners, val w: Int, val h: Int)

/** The page's outline, gliding from where it was found to where it is found next. */
@Composable
internal fun PageOutline(seen: State<SeenPage?>, modifier: Modifier) {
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
