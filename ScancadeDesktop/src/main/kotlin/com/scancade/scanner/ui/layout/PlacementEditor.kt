package com.scancade.scanner.ui.layout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.MM
import com.scancade.scanner.export.PageLayouts
import com.scancade.scanner.export.PaperPage
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.PlacedScan
import com.scancade.scanner.export.Placement
import com.scancade.scanner.export.Snapped
import com.scancade.scanner.export.hasOverlap
import com.scancade.scanner.export.hasRealSize
import com.scancade.scanner.export.keep
import com.scancade.scanner.export.pulled
import com.scancade.scanner.export.snapped
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// This file is the same in both apps.

/** Scans while they are placed by hand: where they are now, which one is chosen, and how it was before. */
@Stable
internal class Placing(start: Placement, page: Int = 0, selected: Int? = start.pages.getOrNull(page)?.scans?.firstOrNull()?.scan) {
    var placement by mutableStateOf(start)
        private set
    var page by mutableIntStateOf(page.coerceIn(start.pages.indices))
        private set
    var selected by mutableStateOf(selected)
        private set

    /** What a scan is lined up with while it is moved. */
    var lines by mutableStateOf<Snapped?>(null)

    private val before = mutableStateListOf<Placement>()
    private var lastKind: Any? = null

    val canUndo: Boolean get() = before.isNotEmpty()
    val sheet: PaperPage get() = placement.pages[page]
    val chosen: PlacedScan? get() = sheet.scans.firstOrNull { it.scan == selected }

    fun select(scan: Int?) {
        selected = scan
        lastKind = null
    }

    fun turnTo(page: Int) {
        if (page !in placement.pages.indices) return
        this.page = page
        select(sheet.scans.first().scan)
    }

    /** Changes of the same [kind] in a row, such as one drag, are undone together. */
    fun change(kind: Any? = null, to: (Placement) -> Placement) {
        val now = to(placement)
        if (now == placement) return
        if (kind == null || kind != lastKind) {
            before += placement
            if (before.size > MOST_STEPS) before.removeAt(0)
        }
        lastKind = kind
        show(now)
    }

    fun undo() {
        val last = before.removeLastOrNull() ?: return
        lastKind = null
        show(last)
    }

    private fun show(now: Placement) {
        val on = selected?.let(now::pageOf) ?: -1
        // Never a page that isn't there any more, not even for a moment.
        if (on >= 0) {
            if (now.pages.size > placement.pages.size) placement = now
            page = on
        } else {
            page = page.coerceIn(now.pages.indices)
        }
        placement = now
    }

    companion object {
        private const val MOST_STEPS = 60

        val Saver: Saver<Placing, Any> = Saver(
            save = { arrayListOf(it.placement.asText(), it.page.toString(), it.selected?.toString().orEmpty()) },
            restore = { saved ->
                val (text, page, selected) = (saved as List<*>).map { it as String }
                Placement.parse(text)?.let { Placing(it, page.toInt(), selected.toIntOrNull()) }
            },
        )
    }
}

@Composable
internal fun rememberPlacing(start: Placement): Placing = rememberSaveable(saver = Placing.Saver) { Placing(start) }

/**
 * A page on which every scan can be dragged, resized and turned. There is nothing to confirm or to lose: leaving
 * keeps what is seen, and every step can be undone.
 */
@Composable
internal fun PlacementEditor(
    state: Placing,
    /** Where the app itself places everything on this paper, for starting over. */
    standard: (PaperSize) -> Placement,
    /** How large the ID is, or null for other scans. */
    card: CardSize?,
    /** How to move and resize here, with a finger or with a mouse. */
    hint: String,
    picture: @Composable (scan: Int) -> ImageBitmap?,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    /** The paper size of their own that people typed last. */
    ownPaper: PaperSize? = null,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BoxWithConstraints(modifier.fillMaxSize().onPreviewKeyEvent { onKey(state, it) }.focusRequester(focus).focusable()) {
        // On half of a small screen, there is no room for both beside each other.
        val beside = maxWidth > maxHeight && maxWidth >= 480.dp
        val most = maxHeight * 0.5f
        // Two buttons in a row, without taking the room for the page on a small phone.
        val sideways = minOf(360.dp, maxWidth * 0.55f)
        Column(Modifier.fillMaxSize()) {
            PixelTopBar("Custom", onBack = onDone) { PixelButton("Done", onDone, icon = PixelIcons.Check) }
            if (beside) Row(Modifier.weight(1f).fillMaxWidth()) {
                Paper(state, card, picture, Modifier.weight(1f).fillMaxHeight())
                Tools(state, standard, card, ownPaper, hint, Modifier.width(sideways).fillMaxHeight())
            } else {
                Paper(state, card, picture, Modifier.weight(1f).fillMaxWidth())
                Tools(state, standard, card, ownPaper, hint, Modifier.fillMaxWidth().heightIn(max = most))
            }
        }
    }
}

// ------------------------------------------------------------------ the page

/** How large a page is shown, and where. */
private class View(val scale: Float, val origin: Offset) {
    fun toPaper(at: Offset) = (at - origin) / scale
    fun rect(scan: PlacedScan) = Rect(origin + Offset(scan.x, scan.y) * scale, Size(scan.width, scan.height) * scale)
}

/** With room around the page, so that a corner at its very edge can be grabbed. */
private fun Density.viewOf(space: Size, page: PaperPage): View {
    val room = 18.dp.toPx()
    val scale = max(0.01f, min((space.width - 2 * room) / page.width, (space.height - 2 * room) / page.height))
    return View(scale, Offset((space.width - page.width * scale) / 2, (space.height - page.height * scale) / 2))
}

@Composable
private fun Paper(state: Placing, card: CardSize?, picture: @Composable (Int) -> ImageBitmap?, modifier: Modifier) {
    // Only which scans there are: where they are changes with every step of a finger, and is only drawn.
    val scans by remember(state) { derivedStateOf { state.sheet.scans.map { it.scan } } }
    val pictures = scans.associateWith { scan -> key(scan) { picture(scan) } }
    val description by remember(state) { derivedStateOf { "Page ${state.page + 1} of ${state.placement.pages.size}, with the scans to place" } }
    Canvas(
        modifier
            .semantics { contentDescription = description }
            .pointerInput(state, card) { placeByHand(state, card) }
            .pointerInput(state) { resizeWithWheel(state) },
    ) {
        val sheet = state.sheet
        val view = viewOf(size, sheet)
        val paper = Size(sheet.width, sheet.height) * view.scale
        drawRect(Color.White, view.origin, paper)
        val edge = PageLayouts.EDGE * view.scale
        // Most printers leave out what is beyond this line.
        drawRect(
            Color(0xFFD0D0D0), view.origin + Offset(edge, edge), Size(paper.width - 2 * edge, paper.height - 2 * edge),
            style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))),
        )
        for (at in sheet.scans) drawScan(pictures[at.scan], at, view.scale, view.origin)
        state.lines?.let { lines ->
            lines.down?.let { x -> drawLine(Px.Coral, view.origin + Offset(x * view.scale, 0f), view.origin + Offset(x * view.scale, paper.height), 1.5.dp.toPx()) }
            lines.across?.let { y -> drawLine(Px.Coral, view.origin + Offset(0f, y * view.scale), view.origin + Offset(paper.width, y * view.scale), 1.5.dp.toPx()) }
        }
        state.chosen?.let { drawHandles(view.rect(it)) }
    }
}

private fun DrawScope.drawHandles(place: Rect) {
    drawRect(Px.Night, place.topLeft, place.size, style = Stroke(4.dp.toPx()))
    drawRect(Px.Yellow, place.topLeft, place.size, style = Stroke(2.dp.toPx()))
    val half = 7.dp.toPx()
    val line = 2.dp.toPx()
    for (corner in listOf(place.topLeft, place.topRight, place.bottomLeft, place.bottomRight)) {
        drawRect(Px.Night, corner - Offset(half + line, half + line), Size(2 * (half + line), 2 * (half + line)))
        drawRect(Px.Yellow, corner - Offset(half, half), Size(2 * half, 2 * half))
    }
}

/** A corner of the chosen scan that is held. */
private class Corner(val right: Boolean, val bottom: Boolean)

/** The corner at this place. On a small scan they reach less far, so that its middle can still be dragged. */
private fun Density.cornerAt(place: Rect, at: Offset): Corner? {
    val inside = min(place.width, place.height) / 3
    val outside = 26.dp.toPx()
    fun near(corner: Float, inward: Float) = if (inward > 0) inward <= min(inside, outside) else -inward <= outside && corner.isFinite()
    for (right in listOf(true, false)) for (bottom in listOf(true, false)) {
        val x = if (right) place.right else place.left
        val y = if (bottom) place.bottom else place.top
        if (near(x, if (right) x - at.x else at.x - x) && near(y, if (bottom) y - at.y else at.y - y)) return Corner(right, bottom)
    }
    return null
}

private fun List<PointerInputChange>.center(): Offset = fold(Offset.Zero) { sum, it -> sum + it.position } / size.toFloat()

private fun List<PointerInputChange>.spread(): Float = center().let { middle -> map { (it.position - middle).getDistance() }.average().toFloat() }

/** One finger or the mouse moves a scan, or resizes it by a corner; two fingers do both at once. */
private suspend fun PointerInputScope.placeByHand(state: Placing, card: CardSize?) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    fun view() = viewOf(Size(size.width.toFloat(), size.height.toFloat()), state.sheet)
    val corner = state.chosen?.let { cornerAt(view().rect(it), down.position) }
    if (corner == null) {
        // The chosen one first, if others lie over it.
        val hit = state.chosen?.takeIf { view().rect(it).contains(down.position) } ?: state.sheet.scans.lastOrNull { view().rect(it).contains(down.position) }
        if (hit == null) {
            // Beside everything: the other finger may still follow, to resize what is chosen.
            val second = awaitSecond(down.id)
            if (!second) return@awaitEachGesture state.select(null)
        } else if (hit.scan != state.selected) state.select(hit.scan)
    }
    val scan = state.selected ?: return@awaitEachGesture
    val gesture = Any()
    var fingers = emptySet<PointerId>()
    var from = down.position
    var spread = 0f
    var base = state.chosen ?: return@awaitEachGesture
    var moving = false
    try {
        while (true) {
            val pressed = awaitPointerEvent().changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            val ids = pressed.map { it.id }.toSet()
            val middle = pressed.center()
            if (ids != fingers) {
                // A finger more or less: go on from how it is now, without a jump.
                val first = fingers.isEmpty()
                fingers = ids
                from = if (first && ids.size == 1) down.position else middle
                spread = pressed.spread()
                base = state.chosen ?: break
                if (ids.size > 1) moving = true
                if (first.not() || ids.size > 1) {
                    pressed.forEach { it.consume() }
                    continue
                }
            }
            if (!moving) {
                // A finger is never quite still; a mouse is. What it took to be sure is left out, so that nothing jumps.
                val slop = if (down.type == PointerType.Mouse) 1.dp.toPx() else viewConfiguration.touchSlop
                val far = (middle - from).getDistance()
                if (far <= slop) continue
                moving = true
                from += (middle - from) * (slop / far)
            }
            pressed.forEach { it.consume() }
            val view = view()
            val within = 7.dp.toPx() / view.scale
            val sheet = state.sheet
            if (pressed.size > 1) {
                val factor = if (spread > 0) pressed.spread() / spread else 1f
                val by = (middle - from) / view.scale
                state.lines = null
                state.change(gesture) { it.with(base.scaled(factor).let { s -> s.copy(x = s.x + by.x, y = s.y + by.y) }) }
            } else if (corner != null) {
                val pull = (middle - from) / view.scale
                val x = (if (corner.right) base.right else base.x) + pull.x
                val y = (if (corner.bottom) base.bottom else base.y) + pull.y
                val sizes = sheet.scans.filter { it.scan != scan }.map { max(it.width, it.height) } + listOfNotNull(card?.takeIf { base.isCard }?.let { it.width * MM })
                state.change(gesture) { it.with(sheet.pulled(base, corner.right, corner.bottom, x, y, sizes, within)) }
            } else {
                val by = (middle - from) / view.scale
                val there = sheet.snapped(sheet.keep(base.copy(x = base.x + by.x, y = base.y + by.y)), within)
                state.lines = there
                state.change(gesture) { it.with(there.scan) }
            }
        }
    } finally {
        state.lines = null
    }
}

/** Waits until a second finger touches (true) or the first one is lifted (false). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitSecond(first: PointerId): Boolean {
    while (true) {
        val changes = awaitPointerEvent().changes
        if (changes.count { it.pressed } > 1) return true
        if (changes.none { it.id == first && it.pressed }) return false
    }
}

private suspend fun PointerInputScope.resizeWithWheel(state: Placing) = awaitPointerEventScope {
    while (true) {
        val event = awaitPointerEvent()
        if (event.type != PointerEventType.Scroll) continue
        val by = event.changes.map { it.scrollDelta.y }.sum()
        val scan = state.chosen ?: continue
        event.changes.forEach { it.consume() }
        state.resize("wheel ${scan.scan}", 1.03f.pow(-by.coerceIn(-5f, 5f)))
    }
}

private fun Placing.resize(kind: Any?, factor: Float) {
    val scan = chosen ?: return
    change(kind) { it.with(scan.scaled(factor)) }
}

private fun Placing.moveBy(kind: Any?, x: Float, y: Float) {
    val scan = chosen ?: return
    change(kind) { it.with(scan.copy(x = scan.x + x, y = scan.y + y)) }
}

private fun onKey(state: Placing, event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.isCtrlPressed) {
        if (event.key != Key.Z) return false
        state.undo()
        return true
    }
    if (state.chosen == null) return false
    val step = if (event.isShiftPressed) 5 * MM else MM
    val kind = "keys ${state.selected}"
    when (event.key) {
        Key.DirectionLeft -> state.moveBy(kind, -step, 0f)
        Key.DirectionRight -> state.moveBy(kind, step, 0f)
        Key.DirectionUp -> state.moveBy(kind, 0f, -step)
        Key.DirectionDown -> state.moveBy(kind, 0f, step)
        Key.Plus, Key.Equals, Key.NumPadAdd -> state.resize(kind, STEP)
        Key.Minus, Key.NumPadSubtract -> state.resize(kind, 1 / STEP)
        else -> return false
    }
    return true
}

/** One press of a button. */
private const val STEP = 1.04f

// ------------------------------------------------------------------ the buttons

@Composable
private fun Tools(state: Placing, standard: (PaperSize) -> Placement, card: CardSize?, ownPaper: PaperSize?, hint: String, modifier: Modifier) {
    val scroll = rememberScrollState()
    Box(modifier) {
        ToolsOf(state, standard, card, ownPaper, hint, Modifier.verticalScroll(scroll))
        if (scroll.canScrollForward) MoreBelow(Modifier.align(Alignment.BottomCenter))
    }
}

/** Shows that there is more to scroll to. What is under it can still be pressed. */
@Composable
private fun MoreBelow(modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Px.Night.copy(alpha = 0f), Px.Night))), contentAlignment = Alignment.BottomCenter) {
        PixelIcon(PixelIcons.Back, contentDescription = null, Modifier.graphicsLayer { rotationZ = -90f }, tint = Px.Yellow, size = 20.dp)
    }
}

@Composable
private fun ToolsOf(state: Placing, standard: (PaperSize) -> Placement, card: CardSize?, ownPaper: PaperSize?, hint: String, modifier: Modifier) {
    val pages by remember(state) { derivedStateOf { state.placement.pages.size } }
    val here by remember(state) { derivedStateOf { state.sheet.scans.size } }
    val all by remember(state) { derivedStateOf { state.placement.pages.sumOf { it.scans.size } } }
    val covered by remember(state) { derivedStateOf { state.sheet.hasOverlap() } }
    val chosen = state.selected
    Column(modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // First, as whatever comes last may have to be scrolled to.
        Text(if (chosen == null) "Tap a scan to choose it." else hint, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        if (pages > 1) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIconButton(PixelIcons.Back, "Previous page", { state.turnTo(state.page - 1) }, enabled = state.page > 0)
            Text("Page ${state.page + 1} of $pages", style = MaterialTheme.typography.labelLarge)
            PixelIconButton(PixelIcons.Back, "Next page", { state.turnTo(state.page + 1) }, Modifier.graphicsLayer { scaleX = -1f }, enabled = state.page < pages - 1)
        }
        Row(Modifier.fillMaxWidth().pixelPanel(fill = Px.Panel).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIconButton(PixelIcons.Minus, "Smaller", { state.resize("buttons $chosen", 1 / STEP) }, enabled = chosen != null)
            SizeOfChosen(state, card, Modifier.weight(1f))
            PixelIconButton(PixelIcons.Plus, "Larger", { state.resize("buttons $chosen", STEP) }, enabled = chosen != null)
        }
        if (covered) Text("Two scans cover each other.", style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
        // The scans first, then the paper.
        EvenRows(Modifier.fillMaxWidth()) {
            @Composable
            fun tool(text: String, enabled: Boolean = true, onClick: () -> Unit) = PixelButton(text, onClick, kind = ButtonKind.SECONDARY, enabled = enabled)
            tool("Undo", state.canUndo) { state.undo() }
            tool("Turn", chosen != null) { chosen?.let { scan -> state.change { it.turned(scan) } } }
            tool("Center") { state.change { it.centered(state.page) } }
            if (card != null) tool("Real size") { state.change { it.inRealSize(card) } }
            if (all > 1) tool("Same size", chosen != null) { chosen?.let { scan -> state.change { it.allAsLargeAs(scan) } } }
            if (state.page > 0) tool("To page ${state.page}", chosen != null) { chosen?.let { scan -> state.change { it.moved(scan, state.page - 1) } } }
            if (state.page < pages - 1) tool("To page ${state.page + 2}", chosen != null) { chosen?.let { scan -> state.change { it.moved(scan, state.page + 1) } } }
            else if (here > 1) tool("To a new page", chosen != null) { chosen?.let { scan -> state.change { it.moved(scan, pages) } } }
            tool("Start over") { state.change { standard(it.paper) } }
        }
        EvenRows(Modifier.fillMaxWidth()) {
            PaperButton(state, ownPaper)
            PixelButton("Turn paper", { state.change { it.turnedPaper(state.page) } }, kind = ButtonKind.SECONDARY)
        }
    }
}

/** What all pages are printed on. Everything stays as far from the middle as it was. */
@Composable
private fun PaperButton(state: Placing, ownPaper: PaperSize?) {
    var open by remember { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }
    val paper by remember(state) { derivedStateOf { state.placement.paper } }
    // Still offered after another one was chosen.
    var own by remember { mutableStateOf(paper.takeIf { it.isOwn } ?: ownPaper) }
    Box(propagateMinConstraints = true) {
        PixelButton("Paper: ${paper.label}", { open = true }, kind = ButtonKind.SECONDARY)
        DropdownMenu(open, onDismissRequest = { open = false }, border = BorderStroke(2.dp, Px.Line)) {
            @Composable
            fun choice(label: String, about: String, chosen: Boolean, onClick: () -> Unit) = DropdownMenuItem(
                text = {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge, color = if (chosen) Px.Yellow else Color.White)
                        Text(about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                    }
                },
                onClick = {
                    open = false
                    onClick()
                },
                modifier = Modifier.semantics { selected = chosen },
            )
            for (size in PaperSize.choices(own, byHand = true)) choice(size.label, size.about, size == paper) { state.change { it.on(size) } }
            choice("Custom size…", "Type any width and height, in cm or inches.", false) { typing = true }
        }
    }
    if (typing) PaperSizeDialog(own, "The pages get this width and this height. Turn paper swaps them.", onDismiss = { typing = false }) { size, wide ->
        typing = false
        own = size
        state.change { it.on(size, wide) }
    }
}

/** On its own, as it changes with every step while a corner is dragged. */
@Composable
private fun SizeOfChosen(state: Placing, card: CardSize?, modifier: Modifier) {
    val size by remember(state, card) {
        derivedStateOf {
            state.chosen?.let {
                fun cm(points: Float) = String.format(Locale.US, "%.1f", points / MM / 10)
                "${cm(it.width)} × ${cm(it.height)} cm" + if (card != null && it.hasRealSize(card)) "\nreal size" else ""
            }.orEmpty()
        }
    }
    Text(size, modifier.semantics { contentDescription = "Size: $size" }, style = MaterialTheme.typography.bodySmall, color = Px.Yellow, textAlign = TextAlign.Center)
}
