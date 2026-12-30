package com.scancade.scanner.ui.sign

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// This file is the same in both apps.

/** The signatures and stamps on a page while they are placed: which one is chosen, and how it was before. */
@Stable
internal class Signing(start: List<PlacedMark>, chosen: Int? = null) {
    var marks by mutableStateOf(start)
        private set
    var chosen by mutableStateOf(chosen?.takeIf { it in start.indices })
        private set

    private val before = mutableStateListOf<List<PlacedMark>>()
    private var lastKind: Any? = null

    val canUndo: Boolean get() = before.isNotEmpty()
    val mark: PlacedMark? get() = chosen?.let(marks::getOrNull)

    fun choose(index: Int?) {
        chosen = index
        lastKind = null
    }

    fun add(mark: PlacedMark) {
        // Not exactly over another one, where it couldn't be told apart.
        var there = mark
        while (marks.any { abs(it.x - there.x) < 0.02f && abs(it.y - there.y) < 0.02f } && there.y > 0.1f) there = there.copy(x = (there.x - 0.05f).coerceAtLeast(0.1f), y = there.y - 0.06f)
        keep(null)
        marks = marks + there
        chosen = marks.lastIndex
    }

    fun remove() {
        val index = chosen ?: return
        keep(null)
        marks = marks.filterIndexed { i, _ -> i != index }
        chosen = null
    }

    /** Changes the chosen one. Changes of the same [kind] in a row, such as one drag, are undone together. */
    fun change(kind: Any?, to: PlacedMark) {
        val index = chosen ?: return
        val now = marks.getOrNull(index) ?: return
        val next = to.copy(x = to.x.coerceIn(0f, 1f), y = to.y.coerceIn(0f, 1f), wide = to.wide.coerceIn(0.03f, 1.6f))
        if (next == now) return
        keep(kind)
        marks = marks.toMutableList().also { it[index] = next }
    }

    fun undo() {
        marks = before.removeLastOrNull() ?: return
        lastKind = null
        chosen = null
    }

    private fun keep(kind: Any?) {
        if (kind == null || kind != lastKind) {
            before += marks
            if (before.size > 60) before.removeAt(0)
        }
        lastKind = kind
    }

    fun resize(kind: Any?, times: Float) = mark?.let { change(kind, it.copy(wide = it.wide * times)) }

    fun turn(kind: Any?, degrees: Float) = mark?.let { change(kind, it.copy(angle = PlacedMark.round(it.angle + degrees))) }

    companion object {
        val Saver: Saver<Signing, Any> = Saver(
            save = { arrayListOf(PlacedMark.write(it.marks).orEmpty(), it.chosen?.toString().orEmpty()) },
            restore = { saved -> (saved as List<*>).map { it as String }.let { (marks, chosen) -> Signing(PlacedMark.read(marks), chosen.toIntOrNull()) } },
        )
    }
}

/** Where the page is shown, and how large. */
private class Sight(val at: Offset, val size: Size) {
    fun middle(mark: PlacedMark) = at + Offset(mark.x * size.width, mark.y * size.height)
    fun half(mark: PlacedMark) = Offset(mark.wide * size.width / 2, mark.wide * size.width * mark.ratio / 2)

    /** A place of the screen, as seen from the middle of a mark that stands upright. */
    fun from(mark: PlacedMark, place: Offset): Offset = (place - middle(mark)).turned(-mark.angle)

    fun corner(mark: PlacedMark, right: Float, down: Float): Offset = half(mark).let { middle(mark) + Offset(it.x * right, it.y * down).turned(mark.angle) }
}

private fun Offset.turned(degrees: Float): Offset {
    val a = Math.toRadians(degrees.toDouble())
    val (c, s) = cos(a).toFloat() to sin(a).toFloat()
    return Offset(x * c - y * s, x * s + y * c)
}

private fun Density.sightOf(space: Size, page: ImageBitmap): Sight {
    val room = 14.dp.toPx()
    val k = min((space.width - 2 * room) / page.width, (space.height - 2 * room) / page.height).coerceAtLeast(0.01f)
    val size = Size(page.width * k, page.height * k)
    return Sight(Offset((space.width - size.width) / 2, (space.height - size.height) / 2), size)
}

/**
 * A [page] with signatures and stamps on it. One finger moves them; the yellow corner of the chosen one resizes and turns
 * it, as two fingers do, and the red corner takes it off.
 */
@Composable
internal fun MarkPlacer(page: ImageBitmap, state: Signing, picture: @Composable (String) -> ImageBitmap?, modifier: Modifier = Modifier) {
    val files by remember(state) { derivedStateOf { state.marks.map { it.file }.distinct() } }
    val pictures = files.associateWith { file -> key(file) { picture(file) } }
    val description by remember(state) {
        derivedStateOf { "The page" + when (state.marks.size) { 0 -> ""; 1 -> " with 1 mark"; else -> " with ${state.marks.size} marks" } }
    }
    Canvas(
        modifier
            .semantics { contentDescription = description }
            .pointerInput(state, page) { placeMarks(state, page) }
            .pointerInput(state) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll || state.mark == null) continue
                        val by = event.changes.map { it.scrollDelta.y }.sum().coerceIn(-5f, 5f)
                        event.changes.forEach { it.consume() }
                        state.resize("wheel", 1.05f.pow(-by))
                    }
                }
            },
    ) {
        val sight = sightOf(size, page)
        drawImage(page, dstOffset = sight.at.rounded(), dstSize = IntSize(sight.size.width.roundToInt(), sight.size.height.roundToInt()), filterQuality = FilterQuality.Medium)
        for (mark in state.marks) {
            val shown = pictures[mark.file] ?: continue
            val (middle, half) = sight.middle(mark) to sight.half(mark)
            rotate(mark.angle, middle) {
                drawImage(
                    shown, dstOffset = (middle - half).rounded(),
                    dstSize = IntSize((half.x * 2).roundToInt().coerceAtLeast(1), (half.y * 2).roundToInt().coerceAtLeast(1)), filterQuality = FilterQuality.Medium,
                )
            }
        }
        state.mark?.let { drawFrame(sight, it) }
    }
}

private fun Offset.rounded() = IntOffset(x.roundToInt(), y.roundToInt())

private fun DrawScope.drawFrame(sight: Sight, mark: PlacedMark) {
    val (middle, half) = sight.middle(mark) to sight.half(mark)
    val room = 5.dp.toPx()
    val place = Rect(middle - half - Offset(room, room), middle + half + Offset(room, room))
    rotate(mark.angle, middle) {
        drawRect(Px.Night, place.topLeft, place.size, style = Stroke(3.5.dp.toPx()))
        drawRect(Px.Yellow, place.topLeft, place.size, style = Stroke(1.5.dp.toPx()))
        for ((corner, colour) in listOf(place.topLeft to Px.Coral, place.bottomRight to Px.Yellow)) {
            val reach = 11.dp.toPx()
            drawRect(Px.Night, corner - Offset(reach, reach), Size(2 * reach, 2 * reach))
            val inner = reach - 2.dp.toPx()
            drawRect(colour, corner - Offset(inner, inner), Size(2 * inner, 2 * inner))
        }
        val dot = 2.dp.toPx()
        fun dot(at: Offset, x: Int, y: Int) = drawRect(Px.Ink, at + Offset((x - 0.5f) * dot, (y - 0.5f) * dot), Size(dot * 1.05f, dot * 1.05f))
        // A cross for taking it off, and an arrow both ways for resizing.
        for (i in -2..2) {
            dot(place.topLeft, i, i)
            if (i != 0) dot(place.topLeft, i, -i)
            dot(place.bottomRight, i, i)
        }
        for ((x, y) in listOf(-2 to 0, -2 to -1, -1 to -2, 0 to -2, 2 to 0, 2 to 1, 1 to 2, 0 to 2)) dot(place.bottomRight, x, y)
    }
}

/** Close to upright or level, it is meant to be exactly that. */
private fun straightened(angle: Float): Float {
    val quarter = (angle / 90).roundToInt() * 90f
    return PlacedMark.round(if (abs(angle - quarter) < 4) quarter else angle)
}

private suspend fun PointerInputScope.placeMarks(state: Signing, page: ImageBitmap) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val sight = sightOf(Size(size.width.toFloat(), size.height.toFloat()), page)
    val reach = 24.dp.toPx()
    val room = 5.dp.toPx()

    fun isOn(mark: PlacedMark, extra: Float): Boolean {
        val (from, half) = sight.from(mark, down.position) to sight.half(mark)
        return abs(from.x) <= half.x + extra && abs(from.y) <= half.y + extra
    }

    val first = state.mark
    fun near(right: Float, bottom: Float): Boolean {
        val it = first ?: return false
        val corner = sight.corner(it, right, bottom) + Offset(right * room, bottom * room).turned(it.angle)
        return (down.position - corner).getDistance() <= reach
    }

    val removes = near(-1f, -1f) && !near(1f, 1f)
    val resizes = near(1f, 1f)
    if (!removes && !resizes) {
        // The chosen one first, if others lie over it. Small ones are easier to hit with a little room around them.
        val hit = state.chosen?.takeIf { first != null && isOn(first, 0f) }
            ?: state.marks.indices.lastOrNull { isOn(state.marks[it], 0f) }
            ?: state.marks.indices.lastOrNull { isOn(state.marks[it], 12.dp.toPx()) }
        if (hit != null) {
            if (hit != state.chosen) state.choose(hit)
        } else if (first == null) return@awaitEachGesture
    }
    val on = removes || resizes || state.mark?.let { isOn(it, 12.dp.toPx()) } == true
    val gesture = Any()
    val base = state.mark ?: return@awaitEachGesture
    var moving = false
    var several = false
    var moved = Offset.Zero
    val middle = sight.middle(base)
    if (on) down.consume()
    while (true) {
        val event = awaitPointerEvent()
        val fingers = event.changes.filter { it.pressed }
        if (fingers.isEmpty()) break
        if (fingers.size > 1) {
            several = true
            val now = state.mark ?: break
            // Around the place between the fingers, so that what is under them stays there.
            val focus = event.calculateCentroid(useCurrent = false)
            val (zoom, turn, pan) = Triple(event.calculateZoom(), event.calculateRotation(), event.calculatePan())
            if (focus != Offset.Unspecified) {
                val to = focus + (sight.middle(now) - focus).turned(turn) * zoom + pan - sight.at
                state.change(gesture, now.copy(x = to.x / sight.size.width, y = to.y / sight.size.height, wide = now.wide * zoom, angle = PlacedMark.round(now.angle + turn)))
            }
            event.changes.forEach { it.consume() }
            continue
        }
        if (several || !on) continue
        val at = fingers.first().position
        if (!moving) {
            val slop = if (down.type == PointerType.Mouse) 1.dp.toPx() else viewConfiguration.touchSlop
            if ((at - down.position).getDistance() <= slop) continue
            moving = true
            // What it took to be sure is left out, so that nothing jumps.
            moved = at - down.position
        }
        event.changes.forEach { it.consume() }
        if (removes) continue
        if (resizes) {
            val (from, to) = down.position + moved - middle to at - middle
            val times = to.getDistance() / from.getDistance().coerceAtLeast(1f)
            val turn = Math.toDegrees((atan2(to.y, to.x) - atan2(from.y, from.x)).toDouble()).toFloat()
            state.change(gesture, base.copy(wide = base.wide * times, angle = straightened(base.angle + turn)))
        } else {
            val by = at - down.position - moved
            state.change(gesture, base.copy(x = base.x + by.x / sight.size.width, y = base.y + by.y / sight.size.height))
        }
    }
    if (several || moving) return@awaitEachGesture
    if (removes) state.remove() else if (!on) state.choose(null)
}

/** Moves, resizes and removes the chosen one with a keyboard. */
internal fun signingKeys(state: Signing, event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.isCtrlPressed) {
        if (event.key != Key.Z) return false
        state.undo()
        return true
    }
    val mark = state.mark ?: return false
    val step = if (event.isShiftPressed) 0.03f else 0.004f
    when (event.key) {
        Key.DirectionLeft -> state.change("keys", mark.copy(x = mark.x - step))
        Key.DirectionRight -> state.change("keys", mark.copy(x = mark.x + step))
        Key.DirectionUp -> state.change("keys", mark.copy(y = mark.y - step))
        Key.DirectionDown -> state.change("keys", mark.copy(y = mark.y + step))
        Key.Plus, Key.Equals, Key.NumPadAdd -> state.resize("keys", 1.05f)
        Key.Minus, Key.NumPadSubtract -> state.resize("keys", 1 / 1.05f)
        Key.Delete, Key.Backspace -> state.remove()
        else -> return false
    }
    return true
}
