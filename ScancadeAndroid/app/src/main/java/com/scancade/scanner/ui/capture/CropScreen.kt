package com.scancade.scanner.ui.capture

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.ObjectWork
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.ui.appContainer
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
import com.scancade.scanner.ui.roomForWords
import com.scancade.scanner.ui.sign.SignStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
private class Look(val photo: File, val corners: Corners, val flattened: Boolean, val isBent: Boolean, val shape: PageShape, val edges: PageEdges?)

/**
 * What was chosen for a page: where it is in the [photo], how it is to look, and the signatures and stamps on it, each
 * with the full path of its picture. If something was taken off the page, the photo is a new file. It and those pictures
 * belong to whoever gets this.
 */
internal class ChosenPage(val photo: File, val shape: PageShape, val filter: PageFilter, val edges: PageEdges?, val marks: List<PlacedMark>)

private val marksSaver = Saver<List<PlacedMark>, String>(save = { PlacedMark.write(it).orEmpty() }, restore = { PlacedMark.read(it) })

/**
 * Two steps for one photo: first Crop, a frame around the page, then its filter, with a live preview. While
 * the frame is on screen, the text is read to find out which way up the page goes: a phone held
 * flat over a table can't tell, and cards are often photographed lying on their side.
 *
 * A page saved [earlier] is the photo itself: it starts at the filter, with the frame on its edges. Crop is
 * a side step there, which Back returns from, and leaving with changes asks whether to save them. It is the same for a
 * photo whose corners are [known] already.
 *
 * Beside the filters, the page can be cleared of things that lie on it, and signed.
 */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@Composable
internal fun CropScreen(
    photo: File,
    reader: TextReader,
    title: String,
    /** The title of the first step. */
    cropTitle: String = "Crop",
    firstFilter: PageFilter,
    busy: Boolean,
    problem: String?,
    /** Takes this photo again; null when it wasn't taken just now. */
    onRetake: (() -> Unit)?,
    /** Goes on without this photo; null when it is the only one. */
    onLeaveOut: (() -> Unit)?,
    onCancel: () -> Unit,
    /** Saves this page and takes a photo of the next one; null when the next photo is already there. */
    onAnother: ((ChosenPage) -> Unit)?,
    /** What that is called, and whether it is what most people do next. */
    anotherLabel: String = "Add page",
    anotherFirst: Boolean = false,
    doneLabel: String,
    onDone: (ChosenPage) -> Unit,
    earlier: Boolean = false,
    /** Where the page is in the photo, the right way up, if that was settled before. */
    known: Corners? = null,
    /** How to flatten the page between these corners, where that takes more than looking at it. */
    shapeOf: (File, Corners) -> PageShape = { file, corners -> ImageProcessor.shapeOf(file.path, corners, earlier) },
    /** Where the live view saw the page, a moment before the photo was taken. */
    seen: Corners? = null,
    hideBackgroundAtFirst: Boolean = true,
    /** Where the frame starts if no page is found; null for a little inside the photo. */
    around: Corners? = null,
    flattenAtFirst: Boolean = true,
    /** What is signed on the page between the [known] corners, or on the one saved [earlier]. */
    signed: List<PlacedMark> = emptyList(),
) = key(photo, known) {
    /** The photo without the things that lay on the page, if there were any. */
    var cleaned by rememberSaveable { mutableStateOf<String?>(null) }
    var cleaning by rememberSaveable { mutableStateOf(false) }
    val source = cleaned?.let(::File) ?: photo
    val start = if (earlier) Corners.WHOLE else known
    var corners by rememberSaveable(stateSaver = certainCornersSaver) { mutableStateOf(start ?: Corners.DEFAULT) }
    var looked by rememberSaveable { mutableStateOf(start != null) }
    var filter by rememberSaveable { mutableStateOf(firstFilter) }
    /** Signatures and stamps, placed on the page as it was cut out along [signedOn]. */
    val signedBefore = remember { signed }
    var marks by rememberSaveable(stateSaver = marksSaver) { mutableStateOf(signedBefore) }
    var signedOn by rememberSaveable(stateSaver = certainCornersSaver) { mutableStateOf(corners) }
    var signing by rememberSaveable { mutableStateOf(false) }
    /** How tall a page of this photo is, by its corners; null until the photo was looked at. */
    var tallOf by remember(source) { mutableStateOf<((Corners) -> Float)?>(null) }
    var choosingFilter by rememberSaveable { mutableStateOf(start != null) }
    /** Quarter turns to the right that bring the page upright, and whether they are settled: by its text or by hand. */
    var turns by rememberSaveable { mutableIntStateOf(0) }
    var upright by rememberSaveable { mutableStateOf(start != null) }
    /** What the text says about that. The photo isn't turned under somebody's finger, only with the next step. */
    var textTurns by rememberSaveable { mutableStateOf<Int?>(null) }
    /** Where the page was found, for Auto crop; null while nobody has looked. */
    var auto by rememberSaveable(stateSaver = cornersSaver) { mutableStateOf(known) }
    /** No page could be seen in the photo, and whether that is still worth saying. */
    var noPage by rememberSaveable { mutableStateOf(false) }
    var unseen by rememberSaveable { mutableStateOf(false) }
    var seeking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var hideBackground by rememberSaveable { mutableStateOf(hideBackgroundAtFirst) }
    var flattenPaper by rememberSaveable { mutableStateOf(flattenAtFirst) }
    /** Crop was skipped, or All was chosen: the whole photo is the page, just as it is. */
    var whole by rememberSaveable { mutableStateOf(false) }
    fun useWhole(value: Boolean) {
        if (whole == value) return
        whole = value
        hideBackground = if (value) false else hideBackgroundAtFirst
        flattenPaper = !value && flattenAtFirst
    }
    /** The corners as they were when the Crop button was tapped. */
    var cornersBefore by rememberSaveable(stateSaver = certainCornersSaver) { mutableStateOf(corners) }
    var asking by rememberSaveable { mutableStateOf(false) }
    /** Save was chosen while leaving: it happens as soon as the page has been looked at. */
    var saving by rememberSaveable { mutableStateOf(false) }
    val held = busy || saving
    var unreadable by remember { mutableStateOf<String?>(null) }
    var previewProblem by remember { mutableStateOf<String?>(null) }
    var blurry by remember { mutableStateOf(false) }
    // Turned upright by the same code that cuts the page out, so the corners mean the same to both.
    val picture by produceState<Bitmap?>(null, source) {
        value = withContext(Dispatchers.IO) { runCatching { ImageProcessor.flatten(source.path, Corners.WHOLE, PREVIEW_DIM) }.getOrNull() }
        if (value == null) unreadable = "This photo can't be read. Try another one."
        tallOf = withContext(Dispatchers.IO) { runCatching { ImageProcessor.tallOf(source.path) }.getOrNull() }
    }
    LaunchedEffect(Unit) {
        if (!looked) {
            val found = withContext(Dispatchers.IO) { runCatching { ImageProcessor.seePage(photo.path, seen) }.getOrNull() }
            // If no page is found, the frame starts a little inside the photo.
            corners = found ?: around ?: withContext(Dispatchers.IO) { runCatching { ImageProcessor.frameFor(photo.path) }.getOrNull() } ?: Corners.DEFAULT
            auto = corners
            noPage = found == null && around == null
            unseen = noPage
            looked = true
        }
        if (!upright && textTurns == null) {
            textTurns = withContext(Dispatchers.Default) {
                runCatching {
                    val small = ImageProcessor.flatten(photo.path, corners, TURN_DIM)
                    try {
                        reader.quarterTurns(small) ?: 0
                    } finally {
                        small.recycle()
                    }
                }.getOrDefault(0)
            }
        }
    }
    LaunchedEffect(choosingFilter, textTurns) {
        if (choosingFilter && !upright) textTurns?.let {
            turns = it
            upright = true
        }
    }
    /** The frame goes back to where the page was found. A page from before was never looked for in its photo. */
    fun cropByItself() {
        auto?.let {
            corners = it
            unseen = noPage
            return
        }
        if (seeking) return
        seeking = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { ImageProcessor.seePage(source.path) }.getOrNull() }
            seeking = false
            // Nothing is left to crop where the page goes up to the edges already.
            when {
                choosingFilter -> Unit // Somebody went back meanwhile.
                found != null && found.area() < 0.97f -> {
                    corners = found
                    auto = found
                    unseen = false
                }
                else -> unseen = true
            }
        }
    }
    val page = remember(corners, turns, whole) { (if (whole) Corners.WHOLE else corners).turned(turns) }
    val look by produceState<Look?>(null, source, page, choosingFilter, upright, flattenPaper) {
        if (choosingFilter && upright && page.isUsable()) {
            value = withContext(Dispatchers.Default) {
                // If this fails the page is simply left as it is.
                val flat = PageShape(page, null)
                val found = runCatching { shapeOf(source, page) }.getOrDefault(flat)
                // A page saved earlier was cut along its edges already: unless it is to be flattened, it stays as it is.
                val shape = if (flattenPaper && (found.bend != null || !earlier)) found else flat
                Look(source, page, flattenPaper, found.bend != null, shape, runCatching { ImageProcessor.findEdges(source.path, shape, earlier) }.getOrNull())
            }
        }
    }
    val searched = look?.takeIf { upright && it.photo == source && it.corners == page && it.flattened == flattenPaper }
    val hidden = searched?.edges?.takeIf { hideBackground }
    // They stay where they are on the paper. What a new crop leaves out comes back when the corners do.
    val placed = remember(marks, signedOn, page, tallOf) {
        if (marks.isEmpty() || signedOn == page) marks else tallOf?.takeIf { page.isUsable() }?.let { PlacedMark.moved(marks, signedOn, page, it) }
    }
    val chosen = if (searched != null && placed != null) ChosenPage(source, searched.shape, filter, hidden, placed) else null
    LaunchedEffect(saving, chosen != null) {
        if (saving && chosen != null) {
            onDone(chosen)
            saving = false
        }
    }
    val cancel = {
        cleaned?.let { File(it).delete() }
        (marks.map { it.file }.toSet() - signedBefore.map { it.file }.toSet()).forEach { File(it).delete() }
        onCancel()
    }
    /** Whether something seems to lie on the page, which is said, but never decided. */
    val seesObject by produceState(false, source, page, choosingFilter, upright) {
        value = choosingFilter && upright && cleaned == null && page.isUsable() &&
            withContext(Dispatchers.Default) { runCatching { ObjectWork.seesOne(source.path, page) }.getOrDefault(false) }
    }
    val leave = {
        val changed = cleaned != null || marks != signedBefore || corners != start || turns != 0 || filter != firstFilter || hideBackground != hideBackgroundAtFirst || flattenPaper != flattenAtFirst
        if (start != null && changed) asking = true else cancel()
    }
    val back = {
        when {
            choosingFilter && start != null -> leave()
            choosingFilter -> {
                useWhole(false)
                choosingFilter = false
            }
            start != null -> {
                if (!corners.isUsable()) corners = cornersBefore
                choosingFilter = true
            }
            else -> cancel()
        }
    }
    if (signing) {
        if (chosen == null) {
            BackHandler { signing = false }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
        } else SignStep(
            source, chosen.shape, filter, hidden, chosen.marks,
            onDone = { now ->
                // The pictures of those taken off the page again.
                (marks.map { it.file }.toSet() - now.map { it.file }.toSet() - signedBefore.map { it.file }.toSet()).forEach { File(it).delete() }
                marks = now
                signedOn = page
                signing = false
            },
            onCancel = { signing = false },
        )
    } else if (cleaning) {
        ObjectScreen(
            source, page,
            onDone = { file ->
                cleaned?.let { File(it).delete() }
                cleaned = file.path
                cleaning = false
            },
            onCancel = { cleaning = false },
        )
    } else {
        BackHandler { if (!held) back() }

        val settings = appContainer().settings
        val zoomed by settings.zoomCorners.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val hasRoom = remember { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != true }
        val room = LocalConfiguration.current
        Column(Modifier.fillMaxSize()) {
            PixelTopBar(if (choosingFilter) title else cropTitle, { if (!held) back() }, busy = held || seeking) {
                if (choosingFilter) {
                    PixelIconButton(PixelIcons.Rotate, "Rotate", { turns = (turns + 1) % 4; upright = true }, enabled = !held)
                } else if (onLeaveOut != null) {
                    PixelIconButton(PixelIcons.Trash, "Leave this photo out", onLeaveOut, enabled = !held)
                }
            }
            val shown = picture
            val ready = shown != null && looked && !held && !seeking && page.isUsable() && (!choosingFilter || chosen != null)
            // On its side a phone has room beside the page and beside the buttons, but none above them.
            val isLow = room.screenHeightDp < 480 && room.screenWidthDp >= 560
            val stage: @Composable (Modifier) -> Unit = { modifier ->
                if (shown == null || !looked) {
                    Box(modifier, contentAlignment = Alignment.Center) { if (unreadable == null) PixelLoading() }
                } else if (choosingFilter) {
                    FilterPreview(source, searched?.shape, filter, hidden, placed.orEmpty(), onProblem = { previewProblem = it }, onBlurry = { blurry = it }, modifier = modifier.padding(16.dp))
                } else {
                    // Only as long as it is needed: it takes much more memory than what is on the screen.
                    val sharp by produceState<Bitmap?>(null, source, zoomed) {
                        if (zoomed && hasRoom) value = withContext(Dispatchers.IO) {
                            runCatching { ImageProcessor.flatten(source.path, Corners.WHOLE, SHARP_DIM).also { it.prepareToDraw() } }.getOrNull()
                        }
                    }
                    CornerEditor(
                        remember(shown) { shown.asImageBitmap() }, "Photo of the page", corners,
                        onChange = {
                            if (!held && !seeking) {
                                corners = it
                                unseen = false
                            }
                        },
                        modifier = modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                        turns = turns,
                        zoom = zoomed,
                        sharp = remember(sharp) { sharp?.asImageBitmap() },
                        // The frame often reaches to the screen's edge, where a drag would otherwise mean "go back".
                        area = Modifier.systemGestureExclusion(),
                    )
                }
            }
            val deck: @Composable (Modifier) -> Unit = { modifier ->
                PixelDeck(modifier) {
                    val warning = problem ?: unreadable ?: previewProblem.takeIf { choosingFilter }
                        ?: if (page.isUsable()) null else "The sides of the page can't cross."
                    val hint = when {
                        !choosingFilter && unseen && earlier -> "Nothing to crop was found around this page. You can still drag the frame."
                        !choosingFilter && unseen -> "No page was found. Drag the frame onto it, or choose All."
                        !choosingFilter && earlier -> "Drag a corner or a side to trim the page. What you trim off can't be brought back."
                        !choosingFilter && onRetake == null && start == null -> "Drag the corners and sides onto the page, or skip this to keep the whole photo."
                        !choosingFilter -> "Drag the corners and sides onto the page."
                        seesObject -> "Something seems to lie on the page. Objects takes it off."
                        blurry -> "A bit blurry. Filters sharpen it, but a photo from farther away is better."
                        else -> "Choose a filter"
                    }
                    val words: @Composable (Modifier) -> Unit = { modifier ->
                        Text(
                            warning ?: hint,
                            modifier,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (warning != null) Px.Coral else if (if (choosingFilter) blurry || seesObject else unseen) Px.Yellow else Px.Muted,
                        )
                    }
                    val changes: @Composable (Modifier) -> Unit = { each ->
                        PixelChip(
                            "Objects", seesObject, { cleaning = true },
                            each.semantics { contentDescription = "Remove objects from the page" },
                            icon = PixelIcons.Eraser, enabled = !held && searched != null, button = true,
                        )
                        PixelChip(
                            "Sign", !placed.isNullOrEmpty(), { signing = true },
                            each.semantics { contentDescription = "Put a signature or stamp on the page" },
                            icon = PixelIcons.Sign, enabled = !held && chosen != null, button = true,
                        )
                    }
                    val beside = !isLow && roomForWords() >= 400
                    if (!choosingFilter || !beside) words(Modifier)
                    if (choosingFilter) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (beside) words(Modifier.weight(1f))
                        changes(if (beside) Modifier else Modifier.weight(1f))
                    }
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
                    val tools: @Composable (Modifier) -> Unit = { modifier ->
                        Row(modifier) {
                            CropTools(
                                onTurn = {
                                    turns = (turns + it).mod(4)
                                    upright = true
                                },
                                onAuto = ::cropByItself,
                                isAuto = corners == auto && !noPage,
                                onAll = {
                                    corners = Corners.WHOLE
                                    unseen = false
                                },
                                isAll = corners == Corners.WHOLE,
                                enabled = !held && !seeking && looked && shown != null,
                            )
                            CropTool(
                                PixelIcons.Search, "Zoom", zoomed, { settings.setZoomCorners(!zoomed) },
                                Modifier.weight(1f).semantics { contentDescription = "Show what you move larger" },
                            )
                        }
                    }
                    if (!choosingFilter && !isLow) tools(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!choosingFilter) {
                            if (isLow) tools(Modifier.weight(3f))
                            val left = Modifier.weight(1f)
                            when {
                                start != null -> PixelButton("Cancel", leave, left, kind = ButtonKind.SECONDARY, enabled = !held)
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
                            PixelButton(
                                "Next",
                                {
                                    if (start == null) useWhole(corners == Corners.WHOLE)
                                    choosingFilter = true
                                },
                                Modifier.weight(1.3f),
                                icon = PixelIcons.Sparkle.takeIf { !isLow },
                                enabled = ready,
                            )
                        } else if (onAnother != null && anotherFirst) {
                            PixelButton(doneLabel, { chosen?.let(onDone) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, enabled = ready)
                            PixelButton(anotherLabel, { chosen?.let(onAnother) }, Modifier.weight(1.3f), icon = PixelIcons.Camera, enabled = ready)
                        } else {
                            if (onAnother != null) {
                                PixelButton(anotherLabel, { chosen?.let(onAnother) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY, enabled = ready)
                            } else {
                                PixelButton(
                                    "Crop",
                                    {
                                        cornersBefore = corners
                                        unseen = false
                                        useWhole(false)
                                        choosingFilter = false
                                    },
                                    Modifier.weight(1f),
                                    icon = PixelIcons.Crop,
                                    kind = ButtonKind.SECONDARY,
                                    enabled = !held,
                                )
                            }
                            PixelButton(doneLabel, { chosen?.let(onDone) }, Modifier.weight(1.3f), icon = PixelIcons.Check, enabled = ready)
                        }
                    }
                }
            }
            if (isLow && choosingFilter) Row(Modifier.weight(1f).fillMaxWidth()) {
                stage(Modifier.weight(1f).fillMaxHeight())
                deck(Modifier.width(minOf(360, room.screenWidthDp / 2).dp).fillMaxHeight().verticalScroll(rememberScrollState()))
            } else {
                stage(Modifier.weight(1f).fillMaxWidth())
                deck(Modifier)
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
                    cancel()
                },
                onDismiss = { asking = false },
            )
        }
    }
}

/** Asked when leaving a page with changes. Corners whose sides are [crossed] leave nothing that could be saved. */
@Composable
internal fun UnsavedDialog(crossed: Boolean, onSave: () -> Unit, onDiscard: () -> Unit, onDismiss: () -> Unit) {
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
    marks: List<PlacedMark>,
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
    val preview by produceState<Pair<PageFilter, Bitmap>?>(null, page, filter, hidden, shape, marks) {
        page?.takeIf { it.first === shape }?.let { (_, picture) ->
            value = attempt {
                val filtered = ImageProcessor.applyFilter(picture, filter, hidden)
                // The page without its filter is still needed, so nothing may be written on it.
                filter to if (marks.isEmpty()) filtered else SignWork.signed(if (filtered === picture) picture.copy(Bitmap.Config.ARGB_8888, true) else filtered, marks)
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val shown = preview
        if (shown == null) {
            PixelLoading()
        } else {
            val (applied, picture) = shown
            Image(remember(picture) { picture.asImageBitmap() }, "Preview with ${applied.label}" + if (marks.isEmpty()) "" else ", signed", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

private const val PREVIEW_DIM = 1400

/** Enough to read a small card in the middle of a photo. */
private const val TURN_DIM = 2000
