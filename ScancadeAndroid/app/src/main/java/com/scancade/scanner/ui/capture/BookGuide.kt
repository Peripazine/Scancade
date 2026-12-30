package com.scancade.scanner.ui.capture

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.min

/** How the pages of a book become pages of the scan. */
internal enum class BookOrder(val label: String, val about: String) {
    LEFT_FIRST("Pages 1 | 2", "Two pages on each photo, the left one first."),
    RIGHT_FIRST("Pages 2 | 1", "Two pages on each photo, the right one first: for books that are read from right to left."),
    ONE("One page", "Each photo becomes one page."),
    ;

    val next get() = entries[(ordinal + 1) % entries.size]
}

/** Where the frame is in a picture that is [proportion] times as wide as tall, as long as no book is found: there it belongs. */
internal fun bookFrame(proportion: Float, order: BookOrder): Corners {
    // Two pages of the usual shape beside each other, or one of them.
    val shape = if (order == BookOrder.ONE) 0.71f else 1.41f
    val h = min(0.88f, 0.92f * proportion / shape)
    val w = h * shape / proportion
    val (left, top) = (1 - w) / 2 to (1 - h) / 2
    return Corners.of(listOf(Spot(left, top), Spot(left + w, top), Spot(left + w, top + h), Spot(left, top + h)))
}

/**
 * Four brackets around the book, a dashed line where its fold belongs, and which page comes first. They lie in the middle
 * until a book is [seen], and then glide to it.
 */
@Composable
internal fun BookGuide(seen: State<SeenPage?>, proportion: Float, order: BookOrder, modifier: Modifier) {
    val page = seen.value
    val shape = if (page != null) page.w / page.h.toFloat() else proportion
    val color = if (page != null) Px.Yellow else Color.White
    val goal = (page?.corners ?: bookFrame(proportion, order)).list
    val corners = goal.mapIndexed { i, spot -> key(i) { animateOffsetAsState(Offset(spot.x, spot.y), label = "bracket") } }
    val letters = rememberTextMeasurer()
    val style = MaterialTheme.typography.displaySmall
    Canvas(modifier.graphicsLayer().semantics { contentDescription = "Frame for the book" }) {
        val picture = shownIn(size, shape)
        val points = List(4) { Offset(picture.left + corners[it].value.x * picture.width, picture.top + corners[it].value.y * picture.height) }
        for (i in points.indices) bracket(points[i], points[(i + 3) % 4], points[(i + 1) % 4], color)
        if (order == BookOrder.ONE) return@Canvas
        // Held sideways while the screen stays upright, the book lies on its side in the picture.
        val wide = (points[1] - points[0]).getDistance() + (points[2] - points[3]).getDistance()
        val tall = (points[3] - points[0]).getDistance() + (points[2] - points[1]).getDistance()
        val lies = wide >= tall
        val (from, to) = if (lies) middle(points[0], points[1]) to middle(points[3], points[2]) else middle(points[0], points[3]) to middle(points[1], points[2])
        val dashes = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 8.dp.toPx()))
        // A dark edge keeps it visible on white paper.
        drawLine(Px.Night, from, to, 5.dp.toPx(), pathEffect = dashes, alpha = 0.55f)
        drawLine(color, from, to, 2.5.dp.toPx(), pathEffect = dashes)
        // Which way up a book on its side is, nobody knows yet.
        if (!lies) return@Canvas
        val high = min(tall / 2 * 0.32f, wide / 4 * 0.5f)
        val numbers = if (order == BookOrder.LEFT_FIRST) "1" to "2" else "2" to "1"
        for ((text, a, b) in listOf(Triple(numbers.first, points[0], points[3]), Triple(numbers.second, points[1], points[2]))) {
            number(letters, text, (a + b + from + to) / 4f, high, style)
        }
    }
}

private fun middle(a: Offset, b: Offset) = (a + b) / 2f

/** An angle at a [corner], with an arm towards each of its neighbours. */
private fun DrawScope.bracket(corner: Offset, one: Offset, other: Offset, color: Color) {
    val long = 26.dp.toPx()
    val thick = 4.dp.toPx()
    for ((colour, more) in listOf(Px.Night to 1.5.dp.toPx(), color to 0f)) {
        for (towards in listOf(one, other)) {
            val way = towards - corner
            val length = way.getDistance()
            if (length < 1f) continue
            val step = way / length
            drawLine(colour, corner - step * (thick / 2 + more), corner + step * (min(long, length / 3) + more), thick + 2 * more)
        }
    }
}

private fun DrawScope.number(letters: TextMeasurer, text: String, middle: Offset, high: Float, style: TextStyle) {
    // As large as the pages allow, whatever size of letters is set on the phone.
    val drawn = letters.measure(text, style.copy(fontSize = (high.toDp().value / fontScale).coerceAtLeast(8f).sp))
    val at = middle - Offset(drawn.size.width / 2f, drawn.size.height / 2f)
    // On a plate, or white numbers would be lost on white paper.
    val half = high * 0.72f
    drawPath(plate(middle, half), Px.Night, alpha = 0.6f)
    drawText(drawn, Color.White, at)
}

/** A square whose corners are cut like those of the buttons. */
private fun DrawScope.plate(middle: Offset, half: Float) = Path().apply {
    val step = min(half / 4, 6.dp.toPx())
    addRect(Rect(middle.x - half + step, middle.y - half, middle.x + half - step, middle.y + half))
    addRect(Rect(middle.x - half, middle.y - half + step, middle.x - half + step, middle.y + half - step))
    addRect(Rect(middle.x + half - step, middle.y - half + step, middle.x + half, middle.y + half - step))
}

/** A border around what the camera sees, which glows for as long as photos are taken by themselves. */
@Composable
internal fun AutoGlow(proportion: Float, modifier: Modifier) {
    val glow by rememberInfiniteTransition(label = "auto").animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow")
    Canvas(modifier.graphicsLayer().semantics { contentDescription = "Auto capture is running" }) {
        val picture: Rect = shownIn(size, proportion)
        for ((wide, alpha) in listOf(14.dp to 0.25f, 9.dp to 0.4f, 4.dp to 1f)) {
            val w = wide.toPx()
            drawRect(Px.Cyan, picture.topLeft + Offset(w / 2, w / 2), Size(picture.width - w, picture.height - w), alpha = alpha * glow, style = Stroke(w))
        }
    }
}
