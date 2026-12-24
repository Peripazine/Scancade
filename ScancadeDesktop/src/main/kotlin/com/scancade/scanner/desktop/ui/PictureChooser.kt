package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scancade.scanner.desktop.KnownFolders
import com.scancade.scanner.desktop.Memory
import com.scancade.scanner.desktop.edit.FolderContents
import com.scancade.scanner.desktop.edit.FoundFile
import com.scancade.scanner.desktop.edit.PictureFolders
import com.scancade.scanner.desktop.edit.Place
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.KeyboardFocus
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.nio.file.Path

/** What the window for choosing pictures starts with. */
data class ChooserStart(
    /** The folder it was in last time. */
    val last: Path? = null,
    /** Where scans from the phone are saved. */
    val received: Path,
    val byName: Boolean = false,
    /** One photo only, and no PDFs. */
    val single: Boolean = false,
)

class ChooserActions(
    val chosen: (List<Path>) -> Unit = {},
    val cancel: () -> Unit = {},
    /** Windows' own window instead, opened at this folder: it also reaches phones and network drives. */
    val useWindows: (Path) -> Unit = {},
    val sortByName: (Boolean) -> Unit = {},
)

/** Choosing pictures and PDFs to edit: the usual folders on the left, and large previews of what is in them. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PictureChooser(
    start: ChooserStart,
    actions: ChooserActions,
    clock: () -> Long = System::currentTimeMillis,
    findDrives: () -> List<Place> = KnownFolders::drives,
    findPlaces: () -> List<Place> = { PictureFolders.places(start.received) },
) {
    var usual by remember { mutableStateOf<List<Place>>(emptyList()) }
    var drives by remember { mutableStateOf<List<Place>>(emptyList()) }
    val places = usual + drives
    var folder by remember { mutableStateOf<Path?>(null) }
    var contents by remember { mutableStateOf<FolderContents?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var byName by remember { mutableStateOf(start.byName) }
    // In the order they were clicked, which is the order of the pages. They stay chosen while other folders are looked at.
    // (A path counts as a list of its folders: "+" would add those.)
    var chosen by remember { mutableStateOf<List<Path>>(emptyList()) }
    var lastClick by remember { mutableStateOf<Pair<Path, Long>?>(null) }
    val small = remember { SmallPictures() }
    DisposableEffect(Unit) { onDispose { Memory.freeSoon() } }

    LaunchedEffect(Unit) {
        // A network drive that is gone can take Windows half a minute to notice. Nothing here waits for that.
        launch { quickly(Long.MAX_VALUE) { findDrives() }?.let { drives = it } }
        val found = quickly(FIND_MS) { findPlaces() }.orEmpty()
        usual = found
        if (folder == null) folder = quickly(FIND_MS) { PictureFolders.start(start.last, found) } ?: PictureFolders.start(null, found)
    }
    // Looked at again when the person comes back from another window: there may be a new picture.
    val window = LocalWindowInfo.current
    val inFront = window.isWindowFocused
    LaunchedEffect(folder, inFront) {
        val at = folder ?: return@LaunchedEffect
        // What was there stays for a moment, so that the window doesn't flicker; most folders are read at once.
        val slow = launch {
            delay(250)
            if (contents?.folder != at) contents = null
            problem = null
        }
        try {
            contents = withContext(Dispatchers.IO) { PictureFolders.read(at, pdfs = !start.single) }
            problem = null
        } catch (e: IOException) {
            contents = null
            problem = e.message
        } finally {
            slow.cancel()
        }
    }

    val inOrder = remember(contents, byName) { PictureFolders.sorted(contents?.files.orEmpty(), byName) }
    // What is done with a click has to see the newest order, also in tiles that weren't drawn again since.
    val files by rememberUpdatedState(inOrder)
    val finish = { if (chosen.isNotEmpty()) actions.chosen(chosen) }

    fun click(file: FoundFile) {
        val now = clock()
        val before = lastClick
        lastClick = file.path to now
        when {
            // The second click of a double click opens it, whatever the first one did.
            before?.first == file.path && now - before.second < DOUBLE_CLICK_MS -> {
                if (file.path !in chosen) chosen = if (start.single) listOf(file.path) else chosen.plusElement(file.path)
                finish()
            }
            start.single -> chosen = listOf(file.path)
            window.keyboardModifiers.isShiftPressed && before != null && files.any { it.path == before.first } -> {
                val (from, to) = files.indexOfFirst { it.path == before.first } to files.indexOf(file)
                val between = if (from <= to) files.subList(from, to + 1) else files.subList(to, from + 1).asReversed()
                chosen = (chosen + between.map { it.path }).distinct()
            }
            file.path in chosen -> chosen = chosen.minusElement(file.path)
            else -> chosen = chosen.plusElement(file.path)
        }
    }

    fun open(path: Path?) {
        if (path == null) return
        lastClick = null
        folder = path
    }

    Dialog(actions.cancel, DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(
                Modifier.padding(20.dp).sizeIn(maxWidth = 1200.dp, maxHeight = 900.dp).fillMaxSize().pixelPanel(border = Px.Cyan).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelIcon(PixelIcons.Photos, contentDescription = null, tint = Px.Yellow, size = 32.dp)
                    Column(Modifier.weight(1f)) {
                        Text(if (start.single) "Choose a photo" else "Choose pictures", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        Text(
                            if (start.single) "Click the photo you want." else "Click the ones you want. The numbers show the order of the pages.",
                            style = MaterialTheme.typography.bodySmall, color = Px.Muted,
                        )
                    }
                    PixelChip("Newest", !byName, { byName = false; actions.sortByName(false) })
                    PixelChip("Name", byName, { byName = true; actions.sortByName(true) })
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Places(places, folder, ::open, Modifier.width(212.dp).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Trail(places, folder, ::open)
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val shown = contents
                            when {
                                problem != null -> Empty(PixelIcons.Warning, problem!!)
                                shown == null -> PixelLoading()
                                shown.folders.isEmpty() && files.isEmpty() -> Empty(PixelIcons.Folder, if (start.single) "No photos in this folder." else "No pictures or PDFs in this folder.")
                                else -> Contents(
                                    shown, files, chosen, start.single, small, ::open, ::click,
                                    selectAll = { if (!start.single) chosen = (chosen + files.map { it.path }).distinct() },
                                    up = { open(folder?.parent) },
                                    finish = finish,
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelButton("Windows' window", { folder?.let(actions.useWindows) }, kind = ButtonKind.SECONDARY, icon = PixelIcons.OpenOut, enabled = folder != null)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (chosen.isNotEmpty() && !start.single) {
                            Text("${chosen.size} chosen", style = MaterialTheme.typography.labelLarge, color = Px.Yellow)
                            PixelChip("Clear", false, { chosen = emptyList() })
                        }
                    }
                    PixelButton("Cancel", actions.cancel, kind = ButtonKind.SECONDARY)
                    PixelButton(if (start.single) "Use photo" else if (chosen.isEmpty()) "Open" else "Open ${plural(chosen.size, "file")}", finish, icon = PixelIcons.Check, enabled = chosen.isNotEmpty())
                }
            }
        }
    }
}

@Composable
private fun Places(places: List<Place>, folder: Path?, open: (Path) -> Unit, modifier: Modifier) {
    val at = placeOf(folder, places)
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (place in places) {
            if (place.kind == Place.Kind.DRIVE && places.firstOrNull { it.kind == Place.Kind.DRIVE } === place) {
                Text("This computer", Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = Px.Muted)
            }
            PlaceRow(place, selected = place == at) { open(place.path) }
        }
    }
}

@Composable
private fun PlaceRow(place: Place, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused = source.collectIsFocusedAsState().value && KeyboardFocus.shown
    val color = if (selected) Px.Yellow else Color.White
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).pointerHoverIcon(PointerIcon.Hand)
            .selectable(selected, source, indication = null, role = Role.Tab, onClick = onClick)
            .padding(vertical = 2.dp)
            .pixelPanel(
                fill = if (selected) Px.Night else if (hovered) Px.PanelHigh else Px.Panel,
                border = if (focused) Px.Cyan else if (selected) Px.Yellow else Px.Panel,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIcon(iconOf(place.kind), contentDescription = null, tint = if (selected) Px.Yellow else Px.Cyan, size = 18.dp)
        Text(place.name, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun iconOf(kind: Place.Kind): Sprite = when (kind) {
    Place.Kind.PICTURES -> PixelIcons.Photos
    Place.Kind.DOWNLOADS -> PixelIcons.ArrowDown
    Place.Kind.DESKTOP -> PixelIcons.Computer
    Place.Kind.DOCUMENTS -> PixelIcons.Document
    Place.Kind.SCANCADE -> PixelIcons.Phone
    Place.Kind.DRIVE -> PixelIcons.Folder
}

/** The place that [folder] is in; of several inside each other, the innermost. */
private fun placeOf(folder: Path?, places: List<Place>): Place? =
    if (folder == null) null else places.filter { folder.startsWith(it.path) }.maxByOrNull { it.path.nameCount }

/** The way to the open folder; each part of it can be clicked. */
@Composable
private fun Trail(places: List<Place>, folder: Path?, open: (Path?) -> Unit) {
    val place = placeOf(folder, places)
    val steps = remember(place, folder) {
        when {
            folder == null -> emptyList()
            place == null -> generateSequence(folder) { it.parent }.toList().asReversed().map { (it.fileName ?: it).toString() to it }
            else -> generateSequence(folder) { it.parent }.takeWhile { it != place.path }.toList().asReversed().map { it.fileName.toString() to it }.let { listOf(place.name to place.path) + it }
        }
    }
    val scroll = rememberScrollState()
    // The end of a long way is what matters.
    LaunchedEffect(steps, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIconButton(PixelIcons.ArrowUp, "Up one folder", { open(folder?.parent) }, enabled = folder?.parent != null)
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            steps.forEachIndexed { i, (name, path) ->
                if (i > 0) Text("›", Modifier.padding(horizontal = 6.dp), color = Px.Muted, style = MaterialTheme.typography.labelLarge)
                val last = i == steps.lastIndex
                Text(
                    name,
                    (if (last) Modifier else Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button) { open(path) }).widthIn(max = 260.dp).padding(vertical = 8.dp),
                    color = if (last) Color.White else Px.Cyan,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Empty(icon: Sprite, text: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PixelIcon(icon, contentDescription = null, tint = Px.Muted, size = 48.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Px.Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Contents(
    shown: FolderContents,
    files: List<FoundFile>,
    chosen: List<Path>,
    single: Boolean,
    small: SmallPictures,
    open: (Path) -> Unit,
    click: (FoundFile) -> Unit,
    selectAll: () -> Unit,
    up: () -> Unit,
    finish: () -> Unit,
) {
    // Each folder starts at its top.
    val grid = androidx.compose.runtime.key(shown.folder) { rememberLazyGridState() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(shown.folder) { runCatching { focus.requestFocus() } }
    val places = remember(chosen) { chosen.withIndex().associate { (i, path) -> path to i + 1 } }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent {
            val action = when {
                it.key == Key.A && it.isCtrlPressed -> selectAll
                it.key == Key.Backspace -> up
                // The space bar chooses; Enter opens what is chosen.
                (it.key == Key.Enter || it.key == Key.NumPadEnter) && chosen.isNotEmpty() -> finish
                else -> return@onPreviewKeyEvent false
            }
            if (it.type == KeyEventType.KeyDown) action()
            true
        }.focusRequester(focus).focusable(),
    ) {
        LazyVerticalGrid(
            GridCells.Adaptive(136.dp),
            Modifier.fillMaxSize().padding(end = 14.dp),
            state = grid,
            contentPadding = PaddingValues(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(shown.folders, key = { it.toString() }, contentType = { "folder" }) { path -> FolderTile(path.fileName.toString()) { open(path) } }
            items(files, key = { it.path.toString() }, contentType = { "file" }) { file -> FileTile(file, places[file.path], single, small) { click(file) } }
        }
        VerticalScrollbar(rememberScrollbarAdapter(grid), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun FolderTile(name: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Tile(name, source, Px.Line, Modifier.clickable(source, indication = null, role = Role.Button, onClickLabel = "Open folder", onClick = onClick)) {
        PixelIcon(PixelIcons.Folder, contentDescription = null, tint = Px.Yellow, size = 52.dp)
    }
}

/** A picture to choose; [place] is where it comes among the chosen ones. */
@Composable
private fun FileTile(file: FoundFile, place: Int?, single: Boolean, small: SmallPictures, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    var look by remember(file) { mutableStateOf(small.kept(file)) }
    LaunchedEffect(file) { if (look == null) look = small.make(file) }
    Tile(
        file.name, source, if (place != null) Px.Yellow else Px.Line,
        Modifier.toggleable(place != null, source, indication = null, role = Role.Checkbox) { onClick() }.semantics { contentDescription = file.name },
    ) {
        when (val now = look) {
            null -> Unit
            is Look.Picture -> Image(now.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
            Look.Online, Look.None -> PixelIcon(if (file.isPdf) PixelIcons.Document else PixelIcons.Picture, contentDescription = null, tint = Px.Cyan, size = 44.dp)
        }
        Row(Modifier.align(Alignment.BottomStart).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (file.isPdf) PixelTag("PDF", accent = Px.Cyan)
            if (look == Look.Online) PixelTag("Online", icon = PixelIcons.Wifi, accent = Px.Muted)
        }
        if (place != null) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).background(Px.Yellow).sizeIn(minWidth = 26.dp, minHeight = 26.dp), contentAlignment = Alignment.Center) {
            if (single) PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Ink, size = 18.dp)
            else Text("$place", Modifier.padding(horizontal = 6.dp), color = Px.Ink, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Tile(name: String, source: MutableInteractionSource, border: Color, action: Modifier, picture: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val hovered by source.collectIsHoveredAsState()
    val focused = source.collectIsFocusedAsState().value && KeyboardFocus.shown
    Column(
        Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).then(action)
            .pixelPanel(fill = if (hovered) Px.PanelHigh else Px.Panel, border = if (focused) Px.Cyan else border)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(112.dp).background(Px.Night), contentAlignment = Alignment.Center, content = picture)
        // Two lines for every name, so that the rows stay even.
        Text(name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** How a file is shown before it is chosen. */
internal sealed interface Look {
    class Picture(val image: ImageBitmap) : Look

    /** Only in the cloud: a preview would download it, so there is none. */
    data object Online : Look

    /** Too large, damaged, or a PDF that isn't made of scanned pages. */
    data object None : Look
}

/** The previews of the files that were on the screen last; about 170 KB each. */
internal class SmallPictures {
    private val kept = object : LinkedHashMap<FoundFile, Look>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FoundFile, Look>?) = size > 120
    }

    fun kept(file: FoundFile): Look? = synchronized(kept) { kept[file] }

    /** Those that were scrolled away before their turn are never read. */
    suspend fun make(file: FoundFile): Look = withContext(work) {
        kept(file) ?: run {
            val look = if (PictureFolders.isOnlyOnline(file.path)) Look.Online
            else PictureFolders.small(file, 240)?.let { picture -> runCatching { Look.Picture(picture.toImageBitmap()) }.getOrNull() } ?: Look.None
            synchronized(kept) { kept[file] = look }
            look
        }
    }

    private companion object {
        /** Few at a time: each of them reads a whole photo from the disk. */
        val work = Dispatchers.IO.limitedParallelism(3)
    }
}

/** Asks the disk, but for no longer than this; null then. Reading a drive can't be interrupted, so it is left to finish by itself. */
internal suspend fun <T> quickly(millis: Long, ask: () -> T): T? {
    val asked = CoroutineScope(Dispatchers.IO).async { runCatching(ask).getOrNull() }
    return withTimeoutOrNull(millis) { asked.await() }
}

private const val FIND_MS = 2_000L
private const val DOUBLE_CLICK_MS = 400L
