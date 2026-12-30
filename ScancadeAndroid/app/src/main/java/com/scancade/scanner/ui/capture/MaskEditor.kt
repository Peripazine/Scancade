package com.scancade.scanner.ui.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.delay
import kotlin.math.min

// This file is the same in both apps.

/**
 * A page on which parts are marked by painting over them. Two fingers or the mouse wheel zoom, and move it then, as the
 * right mouse button does. Without a [mask], it is only shown.
 */
@Composable
internal fun MaskEditor(
    picture: ImageBitmap,
    description: String,
    mask: PageMask?,
    /** Whether painting marks a place, or takes the mark away. */
    marks: Boolean,
    /** After each stroke. */
    onPainted: (PageMask) -> Unit,
    /** A touch at a place on the page, both from 0 to 1, and how many cells of the mask the brush reaches there. */
    onTouch: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    /** For the area that is touched. */
    area: Modifier = Modifier,
    /** How far a stroke reaches to each side on the screen. When it changes, it is shown for a moment, as it is under a mouse. */
    reach: Dp = MarkWidth.USUAL.dp,
) {
    // As it is after the last stroke, even if the next one begins before the screen was drawn again.
    val newest = remember { arrayOf(mask) }
    SideEffect { newest[0] = mask }
    val currentMarks by rememberUpdatedState(marks)
    val currentOnPainted by rememberUpdatedState(onPainted)
    val currentOnTouch by rememberUpdatedState(onTouch)
    var drawing by remember(picture) { mutableStateOf<PageMask?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val currentReach by rememberUpdatedState(with(LocalDensity.current) { reach.toPx() })
    var mouse by remember { mutableStateOf<Offset?>(null) }
    val lastReach = remember { arrayOf(reach) }
    var hasChanged by remember { mutableStateOf(false) }
    LaunchedEffect(reach) {
        if (reach == lastReach[0]) return@LaunchedEffect
        lastReach[0] = reach
        hasChanged = true
        delay(1000)
        hasChanged = false
    }

    /** Zooms around [focus], measured from the middle, without letting the page leave the screen. */
    fun change(times: Float, focus: Offset, pan: Offset, size: IntSize) {
        val next = (scale * times).coerceIn(1f, 8f)
        val moved = focus + (offset - focus) * (next / scale) + pan
        val (limitX, limitY) = size.width * (next - 1) / 2 to size.height * (next - 1) / 2
        offset = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
        scale = next
    }

    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val k = min(maxWidth.value / picture.width, maxHeight.value / picture.height)
        val shown = Size(picture.width * k, picture.height * k)
        Box(
            Modifier.size(shown.width.dp, shown.height.dp).graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        ) {
            Image(picture, description, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Medium)
            val marked = drawing ?: mask
            if (marked != null) {
                val red = remember(marked) { pixelsToImage(IntArray(marked.cells.size) { if (marked.cells[it]) MARK else 0 }, marked.w, marked.h) }
                Canvas(Modifier.fillMaxSize()) {
                    drawImage(red, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
                }
            }
        }
        Box(
            area
                .fillMaxSize()
                .pointerInput(picture) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val wheel = event.changes.first()
                            if (wheel.type == PointerType.Mouse) mouse = wheel.position.takeIf { event.type != PointerEventType.Exit }
                            if (event.type != PointerEventType.Scroll) continue
                            change(if (wheel.scrollDelta.y < 0) 1.2f else 1 / 1.2f, wheel.position - Offset(size.width / 2f, size.height / 2f), Offset.Zero, size)
                            wheel.consume()
                        }
                    }
                }
                .pointerInput(picture) {
                    /** Where a point of the screen is on the page, from 0 to 1. */
                    fun placeOf(at: Offset): Offset {
                        val onPage = (at - Offset(size.width / 2f, size.height / 2f) - offset) / scale
                        return Offset(onPage.x / shown.width.dp.toPx() + 0.5f, onPage.y / shown.height.dp.toPx() + 0.5f)
                    }
                    awaitEachGesture {
                        /** In cells of the mask. Zoomed in, a stroke is thinner, but never so thin that it marks nothing. */
                        fun radius(of: PageMask) = (currentReach / scale / shown.width.dp.toPx() * of.w).coerceAtLeast(0.75f)
                        var event = awaitPointerEvent()
                        while (event.changes.none { it.changedToDown() }) event = awaitPointerEvent()
                        val start = event.changes.first().position
                        // Another mouse button than the left one moves the page.
                        val paints = newest[0] != null && event.buttons.let { it.isPrimaryPressed || event.changes.first().type != PointerType.Mouse }
                        val before = newest[0]
                        var last = start
                        var moving = false
                        var several = false
                        event.changes.forEach { it.consume() }
                        while (event.changes.any { it.pressed }) {
                            event = awaitPointerEvent()
                            val fingers = event.changes.filter { it.pressed }
                            if (fingers.size > 1) {
                                several = true
                                drawing = null
                            }
                            if (fingers.isEmpty()) break
                            if (several || !paints) {
                                if (fingers.size > 1 || !several) {
                                    change(event.calculateZoom(), event.calculateCentroid() - Offset(size.width / 2f, size.height / 2f), event.calculatePan(), size)
                                }
                            } else {
                                val to = fingers.first().position
                                if (!moving && (to - start).getDistance() > viewConfiguration.touchSlop) moving = true
                                if (moving && before != null) {
                                    val (a, b) = placeOf(last) to placeOf(to)
                                    drawing = (drawing ?: before).stroke(a.x * before.w, a.y * before.h, b.x * before.w, b.y * before.h, radius(before), erase = !currentMarks)
                                    last = to
                                }
                            }
                            event.changes.forEach { it.consume() }
                        }
                        val painted = drawing
                        drawing = null
                        if (several || !paints || before == null) return@awaitEachGesture
                        if (painted != null) {
                            newest[0] = painted
                            currentOnPainted(painted)
                        } else placeOf(start).let { if (it.x in 0f..1f && it.y in 0f..1f) currentOnTouch(it.x, it.y, radius(before)) }
                    }
                },
        )
        if (mask != null) Canvas(Modifier.fillMaxSize()) {
            val at = mouse ?: if (hasChanged) center else return@Canvas
            // Dark and light, so that it can be seen on everything.
            drawCircle(Color.Black, currentReach + 1.dp.toPx(), at, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, currentReach, at, style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** Red that lets the page show through. The colours of a picture already contain how much shows of them. */
private const val MARK = 0x99FF4D5E.toInt()
