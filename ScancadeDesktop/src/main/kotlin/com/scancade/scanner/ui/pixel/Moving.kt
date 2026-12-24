package com.scancade.scanner.ui.pixel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex

/** A list or grid in which things can be moved. */
interface MovingList {

    class Place(val key: Any, val at: IntOffset, val size: IntSize)

    /** What can be seen of it now. */
    val places: List<Place>

    /** Keeps the list from scrolling along with the first thing in it when that one is moved. */
    fun stay()

    suspend fun scrollBy(pixels: Float)
}

/**
 * Moves one thing in a list to where the finger or the mouse takes it, while the others make room for it. It begins
 * once the one that is being held ([hold]) is taken away from its place. [shown] are the keys as they are listed,
 * [onStart] is told when one is taken along, and [onMoved] gets the new order when it is let go.
 */
@Stable
class Mover<K : Any>(private val list: MovingList) {

    var shown: () -> List<K> = { emptyList() }
    var onStart: () -> Unit = {}
    var onMoved: (List<K>) -> Unit = {}

    /** The new order, from the moment one is taken along until the list itself has it. */
    var order by mutableStateOf<List<K>?>(null)
        private set

    /** The one that is being moved. */
    var moving by mutableStateOf<K?>(null)
        private set

    private var held: K? = null
    private var heldAt = Offset.Zero
    private var finger by mutableStateOf(Offset.Zero)

    /** Where on it the finger is. */
    private var grip = Offset.Zero

    /** The one it changed places with last. It must get away from that one before they change places again. */
    private var last: Any? = null

    private var height by mutableFloatStateOf(0f)

    /** From -1, quickly up, to 1, quickly down: how the list scrolls while something is held near its edge. */
    internal val pull by derivedStateOf {
        val edge = height / 7
        when {
            moving == null || edge <= 0 -> 0f
            finger.y < edge -> ((finger.y - edge) / edge).coerceAtLeast(-1f)
            finger.y > height - edge -> ((finger.y - height + edge) / edge).coerceAtMost(1f)
            else -> 0f
        }
    }

    fun hold(key: K) {
        held = key
        heldAt = finger
    }

    /** The list has got the new order. */
    fun caughtUp() {
        if (moving == null) order = null
    }

    /** The same without dragging, for those who can't: [by] places down the list, or up if it's negative. */
    fun step(key: K, by: Int): Boolean {
        val now = shown()
        val from = now.indexOf(key)
        if (from < 0 || from + by !in now.indices) return false
        onMoved(now.toMutableList().apply { add(from + by, removeAt(from)) })
        return true
    }

    /** How far [key] is from its place in the list. */
    internal fun away(key: K): Offset {
        val place = if (key == moving) place(key) else null
        return if (place == null) Offset.Zero else finger - grip - place.at.toOffset()
    }

    private fun place(key: Any) = list.places.firstOrNull { it.key == key }

    internal fun down(at: Offset, height: Int) {
        finger = at
        this.height = height.toFloat()
    }

    /** Whether one is being moved, so that nothing else takes notice of the finger. */
    internal fun to(at: Offset, slop: Float): Boolean {
        finger = at
        val key = held ?: return false
        if (moving == null) {
            if ((at - heldAt).getDistance() < slop) return false
            val place = place(key) ?: return false
            grip = heldAt - place.at.toOffset()
            order = shown()
            moving = key
            onStart()
        }
        makeRoom()
        return true
    }

    private fun makeRoom() {
        val key = moving ?: return
        val now = order ?: return
        val own = place(key) ?: return
        val middle = finger - grip + Offset(own.size.width / 2f, own.size.height / 2f)
        val over = list.places.firstOrNull { place ->
            val inside = middle - place.at.toOffset()
            place.key != key && inside.x >= 0 && inside.y >= 0 && inside.x < place.size.width && inside.y < place.size.height
        }
        val from = now.indexOf(key)
        val to = if (over == null) -1 else now.indexOfFirst { it == over.key }
        if (from < 0 || to < 0) {
            last = null
            return
        }
        if (over?.key == last) return
        last = over?.key
        list.stay()
        order = now.toMutableList().apply { add(to, removeAt(from)) }
    }

    internal suspend fun scrollWhilePulled() {
        var before = withFrameNanos { it }
        while (pull != 0f) {
            val time = withFrameNanos { it }
            // What is above the first one of them is no place for any.
            val first = order?.firstOrNull()?.let(::place)
            if (pull > 0 || first == null || first.at.y < 0) list.scrollBy(pull * height * SCREENS_A_SECOND * (time - before) / 1e9f)
            before = time
            makeRoom()
        }
    }

    internal fun letGo() {
        val new = order
        val was = moving
        held = null
        last = null
        moving = null
        if (was == null || new == null) return
        if (new == shown()) order = null else onMoved(new)
    }

    private companion object {
        const val SCREENS_A_SECOND = 1.4f
    }
}

/** For the list itself. It watches the finger before anything in the list does, and keeps it from them while one is moved. */
@Composable
fun Modifier.movedBy(mover: Mover<*>): Modifier {
    val pulled by remember(mover) { derivedStateOf { mover.pull != 0f } }
    LaunchedEffect(mover, pulled) { if (pulled) mover.scrollWhilePulled() }
    return pointerInput(mover) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            mover.down(down.position, size.height)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (mover.to(change.position, viewConfiguration.touchSlop)) change.consume()
                    if (!change.pressed) break
                }
            } finally {
                mover.letGo()
            }
        }
    }
}

/** For everything in the list that can be moved: draws it where the finger is while it is moved. */
fun <K : Any> Modifier.moves(mover: Mover<K>, key: K): Modifier = if (mover.moving != key) this else zIndex(1f).graphicsLayer {
    val away = mover.away(key)
    translationX = away.x
    translationY = away.y
    alpha = 0.92f
}

/** The same for screen readers, which offer these when the thing itself is chosen. */
fun <K : Any> Modifier.movesByName(mover: Mover<K>, key: K): Modifier = semantics {
    customActions = listOf(
        CustomAccessibilityAction("Move earlier") { mover.step(key, -1) },
        CustomAccessibilityAction("Move later") { mover.step(key, 1) },
    )
}

/** A button that shows the ways in which a list can be sorted. */
@Composable
fun <T> SortButton(ways: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PixelIconButton(PixelIcons.Sort, "Sort", { open = true })
        DropdownMenu(open, onDismissRequest = { open = false }, border = BorderStroke(2.dp, Px.Line)) {
            for (way in ways) {
                val isChosen = way == chosen
                DropdownMenuItem(
                    text = { Text(label(way), style = MaterialTheme.typography.bodyLarge, color = if (isChosen) Px.Yellow else Color.White) },
                    leadingIcon = { PixelIcon(PixelIcons.Check, contentDescription = null, Modifier.alpha(if (isChosen) 1f else 0f), tint = Px.Yellow) },
                    onClick = {
                        open = false
                        onChoose(way)
                    },
                    modifier = Modifier.semantics { selected = isChosen },
                )
            }
        }
    }
}
