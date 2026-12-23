package com.scancade.scanner.ui.capture

import android.annotation.SuppressLint
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

internal val cornersSaver = listSaver<Corners?, Float>(
    save = { corners -> corners?.list.orEmpty().flatMap { listOf(it.x, it.y) } },
    restore = { numbers -> if (numbers.isEmpty()) null else Corners.of(numbers.chunked(2).map { (x, y) -> Spot(x, y) }) },
)
/** The same for corners that are always there. */
@Suppress("UNCHECKED_CAST")
private val certainCornersSaver = cornersSaver as Saver<Corners, Any>

/**
 * What was found out about the page between these [corners]: its [shape] to cut out, flat unless [flattened] was
 * asked for and the paper [isBent], and the background that still shows past its edges then, or null for none.
 */
private class Look(val corners: Corners, val flattened: Boolean, val isBent: Boolean, val shape: PageShape, val edges: PageEdges?)

/**
 * Two steps for one photo: first the corners of the page, then its filter, with a live preview. While
 * the corners are on screen, the text is read to find out which way up the page goes: a phone held
 * flat over a table can't tell, and cards are often photographed lying on their side.
 *
 * A page saved [earlier] is the photo itself: it starts at the filter, with the corners on its edges. The corners are
 * a side step there, which Back returns from, and leaving with changes asks whether to save them.
 */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@Composable
internal fun CropScreen(
    photo: File,
    reader: TextReader,
    title: String,
    firstFilter: PageFilter,
    busy: Boolean,
    problem: String?,
    /** Takes this photo again; null when it wasn't taken just now. */
    onRetake: (() -> Unit)?,
    /** Goes on without this photo; null when it is the only one. */
    onLeaveOut: (() -> Unit)?,
    onCancel: () -> Unit,
    /** Saves this page and takes a photo of the next one; null when the next photo is already there. */
    onAnother: ((PageShape, PageFilter, PageEdges?) -> Unit)?,
    /** What that is called, and whether it is what most people do next. */
    anotherLabel: String = "Add page",
    anotherFirst: Boolean = false,
    doneLabel: String,
    onDone: (PageShape, PageFilter, PageEdges?) -> Unit,
    earlier: Boolean = false,
    /** Where the live view saw the page, a moment before the photo was taken. */
    seen: Corners? = null,
    hideBackgroundAtFirst: Boolean = true,
) = key(photo) {
    var corners by rememberSaveable(stateSaver = certainCornersSaver) { mutableStateOf(if (earlier) Corners.WHOLE else Corners.DEFAULT) }
    var looked by rememberSaveable { mutableStateOf(earlier) }
    var filter by rememberSaveable { mutableStateOf(firstFilter) }
    var choosingFilter by rememberSaveable { mutableStateOf(earlier) }
    /** Quarter turns to the right that bring the page upright, and whether they are settled: by its text or by hand. */
    var turns by rememberSaveable { mutableIntStateOf(0) }
    var upright by rememberSaveable { mutableStateOf(earlier) }
    var hideBackground by rememberSaveable { mutableStateOf(hideBackgroundAtFirst) }
    var flattenPaper by rememberSaveable { mutableStateOf(true) }
    /** The corners were skipped: the whole photo is the page, just as it is. */
    var whole by rememberSaveable { mutableStateOf(false) }
    fun useWhole(value: Boolean) {
        if (whole == value) return
        whole = value
        hideBackground = if (value) false else hideBackgroundAtFirst
        flattenPaper = !value
    }
    /** The corners as they were when the Corners button was tapped. */
    var cornersBefore by rememberSaveable(stateSaver = certainCornersSaver) { mutableStateOf(corners) }
    var asking by rememberSaveable { mutableStateOf(false) }
    /** Save was chosen while leaving: it happens as soon as the page has been looked at. */
    var saving by rememberSaveable { mutableStateOf(false) }
    val held = busy || saving
    var unreadable by remember { mutableStateOf<String?>(null) }
    var previewProblem by remember { mutableStateOf<String?>(null) }
    var blurry by remember { mutableStateOf(false) }
    // Turned upright by the same code that cuts the page out, so the corners mean the same to both.
    val picture by produceState<Bitmap?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { ImageProcessor.flatten(photo.path, Corners.WHOLE, PREVIEW_DIM) }.getOrNull() }
        if (value == null) unreadable = "This photo can't be read. Try another one."
    }
    LaunchedEffect(Unit) {
        if (!looked) {
            // If no page is found, the frame starts a little inside the photo.
            val found = withContext(Dispatchers.IO) { runCatching { ImageProcessor.findPage(photo.path, seen) }.getOrNull() }
            if (found != null) corners = found
            looked = true
        }
        if (!upright) {
            val needed = withContext(Dispatchers.Default) {
                runCatching {
                    val small = ImageProcessor.flatten(photo.path, corners, TURN_DIM)
                    try {
                        reader.quarterTurns(small)
                    } finally {
                        small.recycle()
                    }
                }.getOrDefault(0)
            }
            if (!upright) turns = needed
            upright = true
        }
    }
    val page = remember(corners, turns, whole) { (if (whole) Corners.WHOLE else corners).turned(turns) }
    val look by produceState<Look?>(null, page, choosingFilter, upright, flattenPaper) {
        if (choosingFilter && upright && page.isUsable()) {
            value = withContext(Dispatchers.Default) {
                // If this fails the page is simply left as it is.
                val flat = PageShape(page, null)
                val found = runCatching { ImageProcessor.shapeOf(photo.path, page, earlier) }.getOrDefault(flat)
                // A page saved earlier was cut along its edges already: unless it is to be flattened, it stays as it is.
                val shape = if (flattenPaper && (found.bend != null || !earlier)) found else flat
                Look(page, flattenPaper, found.bend != null, shape, runCatching { ImageProcessor.findEdges(photo.path, shape, earlier) }.getOrNull())
            }
        }
    }
    val searched = look?.takeIf { upright && it.corners == page && it.flattened == flattenPaper }
    val hidden = searched?.edges?.takeIf { hideBackground }
    LaunchedEffect(saving, searched) {
        if (saving && searched != null) {
            onDone(searched.shape, filter, hidden)
            saving = false
        }
    }
    val leave = {
        val changed = corners != Corners.WHOLE || turns != 0 || filter != firstFilter || hideBackground != hideBackgroundAtFirst || !flattenPaper
        if (earlier && changed) asking = true else onCancel()
    }
    val back = {
        when {
            choosingFilter && earlier -> leave()
            choosingFilter -> {
                useWhole(false)
                choosingFilter = false
            }
            earlier -> {
                if (!corners.isUsable()) corners = cornersBefore
                choosingFilter = true
            }
            else -> onCancel()
        }
    }
    BackHandler { if (!held) back() }

    Column(Modifier.fillMaxSize()) {
        PixelTopBar(title, { if (!held) back() }, busy = held) {
            if (choosingFilter) {
                PixelIconButton(PixelIcons.Rotate, "Rotate", { turns = (turns + 1) % 4; upright = true }, enabled = !held)
            } else if (onLeaveOut != null) {
                PixelIconButton(PixelIcons.Trash, "Leave this photo out", onLeaveOut, enabled = !held)
            }
        }
        val stage = Modifier.weight(1f).fillMaxWidth()
        val shown = picture
        val ready = shown != null && looked && !held && page.isUsable() && (!choosingFilter || searched != null)
        if (shown == null || !looked) {
            Box(stage, contentAlignment = Alignment.Center) { if (unreadable == null) PixelLoading() }
        } else if (choosingFilter) {
            FilterPreview(photo, searched?.shape, filter, hidden, onProblem = { previewProblem = it }, onBlurry = { blurry = it }, modifier = stage.padding(16.dp))
        } else {
            CornerEditor(
                shown, corners,
                onChange = { if (!held) corners = it },
                modifier = stage.padding(horizontal = 28.dp, vertical = 16.dp),
            )
        }
        PixelDeck {
            val warning = problem ?: unreadable ?: previewProblem.takeIf { choosingFilter }
                ?: if (page.isUsable()) null else "The sides of the page can't cross."
            val hint = when {
                !choosingFilter && earlier -> "Drag the yellow corners to trim the page. What you trim off can't be brought back."
                !choosingFilter && onRetake == null -> "Drag the yellow corners onto the page, or skip this to keep the whole photo"
                !choosingFilter -> "Drag the yellow corners onto the page"
                blurry -> "A bit blurry. Filters sharpen it, but a photo from farther away is better."
                else -> "Choose a filter"
            }
            Text(
                warning ?: hint,
                style = MaterialTheme.typography.bodySmall,
                color = if (warning != null) Px.Coral else if (choosingFilter && blurry) Px.Yellow else Px.Muted,
            )
            if (choosingFilter) {
                val showing = searched?.edges != null
                if (look?.isBent == true) {
                    PixelSwitchRow(
                        title = "Flatten page",
                        subtitle = "Straightens paper that is curved",
                        checked = flattenPaper,
                        onChange = { flattenPaper = it },
                        enabled = !held,
                    )
                }
                PixelSwitchRow(
                    title = "Remove background",
                    subtitle = if (showing || searched == null) "Hides what shows around the page" else "Nothing shows around this page",
                    checked = hideBackground && showing,
                    onChange = { hideBackground = it },
                    enabled = showing && !held,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PageFilter.entries) { option ->
                        PixelChip(option.label, selected = option == filter, onClick = { filter = option }, enabled = !held)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!choosingFilter) {
                    val left = Modifier.weight(1f)
                    when {
                        earlier -> PixelButton("Cancel", leave, left, kind = ButtonKind.SECONDARY, enabled = !held)
                        onRetake != null -> PixelButton("Retake", onRetake, left, kind = ButtonKind.SECONDARY, enabled = !held)
                        else -> PixelButton(
                            "Skip",
                            {
                                useWhole(true)
                                choosingFilter = true
                            },
                            left,
                            kind = ButtonKind.SECONDARY,
                            enabled = !held && shown != null,
                        )
                    }
                    PixelButton("Next", { choosingFilter = true }, Modifier.weight(1.3f), icon = PixelIcons.Sparkle, enabled = ready)
                } else if (onAnother != null && anotherFirst) {
                    PixelButton(doneLabel, { searched?.let { onDone(it.shape, filter, hidden) } }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, enabled = ready)
                    PixelButton(anotherLabel, { searched?.let { onAnother(it.shape, filter, hidden) } }, Modifier.weight(1.3f), icon = PixelIcons.Camera, enabled = ready)
                } else {
                    if (onAnother != null) {
                        PixelButton(anotherLabel, { searched?.let { onAnother(it.shape, filter, hidden) } }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, enabled = ready)
                    } else {
                        PixelButton(
                            "Corners",
                            {
                                cornersBefore = corners
                                useWhole(false)
                                choosingFilter = false
                            },
                            Modifier.weight(1f),
                            icon = PixelIcons.Crop,
                            kind = ButtonKind.SECONDARY,
                            enabled = !held,
                        )
                    }
                    PixelButton(doneLabel, { searched?.let { onDone(it.shape, filter, hidden) } }, Modifier.weight(1.3f), icon = PixelIcons.Check, enabled = ready)
                }
            }
        }
    }

    if (asking) {
        UnsavedDialog(
            crossed = !corners.isUsable(),
            onSave = {
                asking = false
                choosingFilter = true
                saving = true
            },
            onDiscard = {
                asking = false
                onCancel()
            },
            onDismiss = { asking = false },
        )
    }
}

/** Asked when leaving a page with changes. Corners whose sides are [crossed] leave nothing that could be saved. */
@Composable
private fun UnsavedDialog(crossed: Boolean, onSave: () -> Unit, onDiscard: () -> Unit, onDismiss: () -> Unit) {
    PixelDialog(
        title = "Save your changes?",
        onDismiss = onDismiss,
        icon = PixelIcons.Warning,
        buttons = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PixelButton("Discard", onDiscard, Modifier.weight(1f), kind = ButtonKind.DANGER)
                    PixelButton("Save", onSave, Modifier.weight(1f), enabled = !crossed)
                }
                PixelButton("Keep editing", onDismiss, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
            }
        },
    ) {
        Text(
            if (crossed) "The sides of the page cross, so it can't be saved like this." else "If you discard them, the page stays as it was.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The page as it will look, at screen size so that trying filters is quick. */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@Composable
private fun FilterPreview(
    photo: File,
    /** Null while the page is still being looked at; a preview now would flash the background around it. */
    shape: PageShape?,
    filter: PageFilter,
    hidden: PageEdges?,
    onProblem: (String?) -> Unit,
    onBlurry: (Boolean) -> Unit,
    modifier: Modifier,
) {
    suspend fun <T> attempt(work: () -> T): T? = try {
        withContext(Dispatchers.Default) { work() }.also { onProblem(null) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onProblem(e.reason())
        null
    }
    val page by produceState<Pair<PageShape, Bitmap>?>(null, photo, shape) {
        if (shape != null) value = attempt { shape to ImageProcessor.flatten(photo.path, shape, PREVIEW_DIM) }
    }
    LaunchedEffect(page) {
        page?.let { (_, picture) -> onBlurry(withContext(Dispatchers.Default) { runCatching { ImageProcessor.isBlurry(picture) }.getOrDefault(false) }) }
    }
    // The filter it shows goes with the picture: the last one stays up while the next is being made.
    val preview by produceState<Pair<PageFilter, Bitmap>?>(null, page, filter, hidden, shape) {
        page?.takeIf { it.first === shape }?.let { (_, picture) -> value = attempt { filter to ImageProcessor.applyFilter(picture, filter, hidden) } }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val shown = preview
        if (shown == null) {
            PixelLoading()
        } else {
            val (applied, picture) = shown
            Image(remember(picture) { picture.asImageBitmap() }, "Preview with ${applied.label}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun CornerEditor(photo: Bitmap, corners: Corners, onChange: (Corners) -> Unit, modifier: Modifier) {
    val current by rememberUpdatedState(corners)
    val currentOnChange by rememberUpdatedState(onChange)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val (w, h) = photo.width to photo.height
        val scale = min(maxWidth.value / w, maxHeight.value / h)
        Box(Modifier.size((w * scale).dp, (h * scale).dp)) {
            Image(remember(photo) { photo.asImageBitmap() }, "Photo of the page", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(
                Modifier
                    .fillMaxSize()
                    // On a layer of its own, so that dragging a corner does not draw the whole screen anew.
                    .graphicsLayer()
                    // Corners often sit at the screen's edge, where a drag would otherwise mean "go back".
                    .systemGestureExclusion()
                    .pointerInput(photo) {
                        var corner = 0
                        // Counted up here rather than read back from the screen: a finger can move several
                        // times before the screen is drawn again, and the corner would fall behind.
                        var at = Offset.Zero
                        // The corner moves with the finger, not to it, so the finger needn't cover it.
                        detectDragGestures(
                            onDragStart = { touch ->
                                corner = current.nearest(Spot(touch.x / size.width, touch.y / size.height), size.width.toFloat(), size.height.toFloat())
                                val start = current.list[corner]
                                at = Offset(start.x * size.width, start.y * size.height)
                            },
                        ) { change, moved ->
                            change.consume()
                            at += moved
                            val to = Spot((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
                            currentOnChange(current.moved(corner, to))
                        }
                    },
            ) {
                val points = corners.list.map { Offset(it.x * size.width, it.y * size.height) }
                for (i in points.indices) drawLine(Px.Yellow, points[i], points[(i + 1) % 4], strokeWidth = 3.dp.toPx())
                for (point in points) {
                    val outer = 26.dp.toPx()
                    val inner = 16.dp.toPx()
                    drawRect(Px.Night, point - Offset(outer / 2, outer / 2), Size(outer, outer))
                    drawRect(Px.Yellow, point - Offset(inner / 2, inner / 2), Size(inner, inner))
                }
            }
        }
    }
}

private const val PREVIEW_DIM = 1400

/** Enough to read a small card in the middle of a photo. */
private const val TURN_DIM = 2000
