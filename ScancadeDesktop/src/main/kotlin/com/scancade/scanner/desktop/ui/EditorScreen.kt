package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.edit.SaveOptions
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.export.holds
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.fitting
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.ui.capture.MarkWidth
import com.scancade.scanner.ui.capture.CornerEditor
import com.scancade.scanner.ui.capture.CropTools
import com.scancade.scanner.ui.capture.SHARP_DIM
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.ui.layout.EvenRows
import com.scancade.scanner.ui.layout.PaperSizeDialog
import com.scancade.scanner.ui.layout.PlacementEditor
import com.scancade.scanner.ui.layout.rememberPlacing
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelCheckRow
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.sign.MarkPictures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.math.min

class EditorActions(
    /** Back to the main screen. The editor has already asked, if changes would be lost. */
    val leave: () -> Unit = {},
    val addPictures: () -> Unit = {},
    val useCamera: () -> Unit = {},
    val save: (name: String, format: SaveFormat, options: SaveOptions) -> Unit = { _, _, _ -> },
    /** Whether a corner is shown larger while it is dragged. */
    val setZoom: (Boolean) -> Unit = {},
    val setMarkWidth: (Int) -> Unit = {},
    /** Asks for one more picture, and hands it on if one is chosen. */
    val choosePhoto: ((Path) -> Unit) -> Unit = {},
    /** Saves a signature or stamp as a file of its own. */
    val downloadMark: (SavedMark, MarkFormat) -> Unit = { _, _ -> },
)

/** How far saving has got: [done] of [total] pages made. */
data class Saving(val done: Int, val total: Int)

enum class EditorDialog { SAVE, LEAVE, REMOVE_PAGE }

/** What takes the place of the page and of the other tools while it is used. */
enum class EditorTool { CROP, OBJECTS, SIGN }

/**
 * The phone's page editing, laid out for a wide window: the pages on the left, the page in the middle,
 * and on the right what the phone offers for it: rotate, crop along a frame, flatten curved paper,
 * remove the background, and the ten filters. Nothing is written until Save, and then as a new file.
 */
@Composable
internal fun EditorScreen(
    editor: Editor,
    folder: Path,
    saving: Saving?,
    saveProblem: String?,
    actions: EditorActions,
    startTool: EditorTool? = null,
    startDialog: EditorDialog? = null,
    /** The paper that is chosen already when the Save window opens, and how the last ID was laid out. */
    usual: SaveOptions = SaveOptions(layout = PageLayout.ID_STACKED),
    /** The paper size of their own that people typed last. */
    ownPaper: PaperSize? = null,
    zoomCorners: Boolean = true,
    /** How wide objects are marked by hand. */
    markWidth: Int = MarkWidth.USUAL,
    /** The saved signatures and stamps; null where there are none. */
    signatures: MarkPictures? = null,
) {
    var tool by remember(editor) { mutableStateOf(startTool) }
    val cropping = tool == EditorTool.CROP
    var splitting by remember(editor) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var dialog by remember(editor) { mutableStateOf(startDialog) }
    var problem by remember(editor) { mutableStateOf<String?>(null) }
    var blurry by remember(editor) { mutableStateOf(false) }

    // The page is looked for in each new photo, one after the other, the one on screen first.
    LaunchedEffect(editor) {
        while (true) {
            val next = editor.selected?.takeIf { !it.looked } ?: editor.pages.firstOrNull { !it.looked }
            if (next == null) {
                snapshotFlow { editor.pages.any { !it.looked } }.first { it }
                continue
            }
            val corners = withContext(pageWork) { editor.findCorners(next) }
            editor.found(next.id, corners)
        }
    }

    /** From what is written on the pages. */
    var read by remember(editor) { mutableStateOf<Editor.FromText?>(null) }
    val readFrom = editor.pages.take(3).filter { it.looked }.map { it.lookKey }
    LaunchedEffect(editor, readFrom) {
        if (!editor.canRead || readFrom.isEmpty()) return@LaunchedEffect
        // Corners move many times a second while dragged.
        delay(400)
        attempt(readingWork) { editor.readFirstPages() }?.let { read = it }
    }

    val page = editor.selected
    val busy = saving != null
    fun split(page: EditPage) {
        if (splitting) return
        splitting = true
        scope.launch {
            val halves = attempt { editor.halvesOf(page) }
            splitting = false
            if (halves == null) problem = "This picture couldn't be split."
            // Not if it was changed or removed meanwhile.
            else if (editor.pages.any { it == page }) editor.replace(page.id, halves)
        }
    }
    val back = {
        if (tool == EditorTool.OBJECTS || tool == EditorTool.SIGN) tool = null
        else if (!busy) {
            if (editor.changed && editor.pages.isNotEmpty()) dialog = EditorDialog.LEAVE else actions.leave()
        }
    }
    Column(Modifier.fillMaxSize()) {
        PixelTopBar(editor.title, back, busy = busy) {
            PixelButton("Add pictures", actions.addPictures, icon = PixelIcons.AddPage, kind = ButtonKind.SECONDARY, enabled = !busy && tool == null)
            PixelIconButton(PixelIcons.Camera, "Add pages with the camera", actions.useCamera, enabled = !busy && tool == null)
            Spacer(Modifier.width(6.dp))
            PixelButton("Save", { dialog = EditorDialog.SAVE }, icon = PixelIcons.Check, enabled = !busy && tool == null && !splitting && editor.pages.isNotEmpty())
        }
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Signing goes on with the next page.
            PageStrip(editor, enabled = !busy && !splitting && (tool == null || tool == EditorTool.SIGN), Modifier.width(150.dp).fillMaxHeight())
            if (page != null && page.looked && tool == EditorTool.OBJECTS) {
                key(page.id) { ObjectTool(editor, page, markWidth, actions.setMarkWidth, actions.choosePhoto) { tool = null } }
            } else if (page != null && page.looked && tool == EditorTool.SIGN && signatures != null) {
                SignTool(editor, page, signatures, actions.choosePhoto, actions.downloadMark) { tool = null }
            } else {
                Box(Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night), contentAlignment = Alignment.Center) {
                    when {
                        page == null -> NoPages(actions.addPictures)
                        !page.looked -> Looking()
                        cropping -> CornerStage(editor, page, zoomCorners)
                        else -> PreviewStage(editor, page, onProblem = { problem = it }, onBlurry = { blurry = it })
                    }
                }
                if (page != null) {
                    ToolPanel(
                        editor, page, cropping,
                        problem = problem.takeIf { !cropping },
                        blurry = blurry && !cropping,
                        enabled = !busy && page.looked && !splitting,
                        onTool = { tool = it },
                        onSplit = { split(page) },
                        canSign = signatures != null,
                        onRemove = { dialog = EditorDialog.REMOVE_PAGE },
                        zoomCorners, actions.setZoom,
                        modifier = Modifier.width(336.dp).fillMaxHeight(),
                    )
                }
            }
        }
    }

    when (dialog) {
        EditorDialog.SAVE -> SaveDialog(
            editor, read?.name?.takeIf { editor.isUnnamed } ?: editor.suggestedName, editor.isId || read?.isId == true, folder, usual, ownPaper, saving, saveProblem,
            onSave = actions.save,
            onCancel = { if (!busy) dialog = null },
        )
        EditorDialog.LEAVE -> PixelDialog(
            title = "Leave without saving?",
            onDismiss = { dialog = null },
            icon = PixelIcons.Warning,
            iconTint = Px.Coral,
            border = Px.Coral,
            modifier = Modifier.widthIn(max = 460.dp),
            buttons = {
                PixelButton("Keep editing", { dialog = null }, kind = ButtonKind.SECONDARY)
                PixelButton("Leave", { dialog = null; actions.leave() }, kind = ButtonKind.DANGER)
            },
        ) {
            Text("Your changes aren't saved yet.", style = MaterialTheme.typography.bodyLarge)
            Text("The files you opened stay as they were.", style = MaterialTheme.typography.bodyMedium, color = Px.Teal)
        }
        EditorDialog.REMOVE_PAGE -> {
            val shown = editor.selected
            val number = editor.pages.indexOf(shown) + 1
            PixelDialog(
                title = "Remove page $number?",
                onDismiss = { dialog = null },
                icon = PixelIcons.Trash,
                iconTint = Px.Coral,
                border = Px.Coral,
                modifier = Modifier.widthIn(max = 460.dp),
                buttons = {
                    PixelButton("Cancel", { dialog = null }, kind = ButtonKind.SECONDARY)
                    PixelButton("Remove", { dialog = null; shown?.let { editor.delete(it.id) } }, kind = ButtonKind.DANGER)
                },
            ) {
                Text("It is left out when you save.", style = MaterialTheme.typography.bodyLarge)
                Text("The file it came from is not changed.", style = MaterialTheme.typography.bodyMedium, color = Px.Teal)
            }
        }
        null -> Unit
    }
}

// ------------------------------------------------------------------ the pages

@Composable
private fun PageStrip(editor: Editor, enabled: Boolean, modifier: Modifier) {
    val list = rememberLazyListState()
    Box(modifier) {
        LazyColumn(
            Modifier.fillMaxSize().padding(end = 10.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            itemsIndexed(editor.pages, key = { _, page -> page.id }) { index, page ->
                val selected = page.id == editor.selected?.id
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PageThumb(editor, page, index + 1, selected, enabled) { editor.select(page.id) }
                    if (selected && editor.pages.size > 1) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            PixelIconButton(PixelIcons.ArrowUp, "Move page earlier", { editor.move(page.id, -1) }, enabled = enabled && index > 0)
                            PixelIconButton(PixelIcons.ArrowDown, "Move page later", { editor.move(page.id, 1) }, enabled = enabled && index < editor.pages.lastIndex)
                        }
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun PageThumb(editor: Editor, page: EditPage, number: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val image by produceState(
        remember(page.id) { editor.cachedRender(page, Editor.THUMB_DIM)?.toImageBitmap() },
        page.lookKey, page.filter, page.hideBackground, page.looked, page.marks, page.signedOn,
    ) {
        if (!page.looked) return@produceState
        // Corners move many times a second while dragged: only the last place is drawn.
        if (value != null) delay(350)
        attempt(thumbnailWork) { editor.render(page, Editor.THUMB_DIM).toImageBitmap() }?.let { value = it }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(160.dp)
            .pixelPanel(fill = Px.Night, border = if (selected) Px.Yellow else Px.Line)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = "Page $number" }
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val shown = image
        if (shown == null) {
            PixelProgress(Modifier.width(80.dp))
        } else {
            Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
        }
        PixelTag("$number", Modifier.align(Alignment.TopStart), accent = if (selected) Px.Yellow else Color.White)
    }
}

@Composable
private fun NoPages(onAdd: () -> Unit) {
    PixelPanel(Modifier.widthIn(max = 420.dp).padding(24.dp)) {
        Text("No pages left", style = MaterialTheme.typography.headlineSmall)
        Text("Add pictures to go on, or go back.", style = MaterialTheme.typography.bodyLarge)
        PixelButton("Add pictures", onAdd, icon = PixelIcons.AddPage)
    }
}

@Composable
private fun Looking() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PixelLoading()
        Text("Looking for the page…", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
    }
}

// ------------------------------------------------------------------ the page in the middle

/** The page as it will be saved, at screen size so that trying filters is quick. */
@Composable
private fun PreviewStage(editor: Editor, page: EditPage, onProblem: (String?) -> Unit, onBlurry: (Boolean) -> Unit) {
    val problem by rememberUpdatedState(onProblem)
    // The page shown goes with its look: the last one stays up while the next is being made.
    val preview by produceState(
        remember(page.id) { editor.cachedRender(page, Editor.PREVIEW_DIM)?.let { page.filter to it.toImageBitmap() } },
        page.lookKey, page.filter, page.hideBackground, page.marks, page.signedOn,
    ) {
        try {
            value = page.filter to withContext(pageWork) { editor.render(page, Editor.PREVIEW_DIM).toImageBitmap() }
            problem(null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem(e.message ?: "This page can't be shown.")
        }
    }
    LaunchedEffect(page.lookKey) {
        onBlurry(attempt { editor.isBlurry(page) } ?: false)
    }
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        val shown = preview
        if (shown == null) {
            PixelLoading()
        } else {
            val (filter, picture) = shown
            Image(picture, "Page with ${filter.label}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
        }
    }
}

/** The whole picture with the frame that the page is cut out along, to drag. */
@Composable
private fun CornerStage(editor: Editor, page: EditPage, zoom: Boolean) {
    val photo by produceState<ImageBitmap?>(null, page.source) {
        value = attempt { ImageProcessor.decode(page.source, Editor.PREVIEW_DIM).toImageBitmap() }
    }
    // Only as long as it is needed: it takes much more memory than what is on the screen.
    val sharp by produceState<ImageBitmap?>(null, page.source, zoom) {
        value = if (zoom) attempt { PictureFiles.read(page.source, SHARP_DIM).fitting(SHARP_DIM).toImageBitmap() } else null
    }
    val shown = photo
    if (shown == null) {
        PixelLoading()
    } else {
        CornerEditor(
            shown, "The whole picture", page.corners,
            onChange = { corners -> editor.change(page.id) { it.copy(corners = corners) } },
            Modifier.fillMaxSize().padding(28.dp),
            page.turns, zoom, sharp, byMouse = true, Modifier.pointerHoverIcon(PointerIcon.Crosshair),
        )
    }
}

// ------------------------------------------------------------------ what can be done to it

@Composable
private fun ToolPanel(
    editor: Editor,
    page: EditPage,
    cropping: Boolean,
    problem: String?,
    blurry: Boolean,
    enabled: Boolean,
    onTool: (EditorTool?) -> Unit,
    onSplit: () -> Unit,
    canSign: Boolean,
    onRemove: () -> Unit,
    zoomCorners: Boolean,
    setZoom: (Boolean) -> Unit,
    modifier: Modifier,
) {
    /** The corners are somewhere else now, so nobody knows of a fold beside them. */
    fun unfolded(change: (EditPage) -> EditPage) = editor.change(page.id) { change(it).copy(foldAt = null) }
    val look by produceState(
        remember(page.lookKey) { editor.cachedLook(page)?.let { page.lookKey to it } },
        page.lookKey, cropping, page.looked,
    ) {
        if (!cropping && page.looked && page.frame.isUsable()) attempt { editor.look(page) }?.let { value = page.lookKey to it }
    }
    val searched = look?.takeIf { it.first == page.lookKey }?.second
    val index = editor.pages.indexOfFirst { it.id == page.id }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    /** Where Auto crop found the page; whether it is looking, and whether it saw none. */
    var found by remember(page.id) { mutableStateOf<Corners?>(null) }
    var seeking by remember(page.id) { mutableStateOf(false) }
    var unseen by remember(page.id, page.corners) { mutableStateOf(false) }
    fun cropByItself() {
        page.half?.let { (corners, fold) ->
            // In the picture there are both pages of the book, but only one of them is meant.
            editor.change(page.id) { it.copy(corners = corners, foldAt = fold) }
            return
        }
        if (seeking) return
        seeking = true
        scope.launch {
            val seen = attempt { editor.seeCorners(page) }
            seeking = false
            if (seen == null) {
                unseen = true
                return@launch
            }
            found = seen
            unfolded { it.copy(corners = seen, hideBackground = it.hideBackground || !it.earlier) }
        }
    }
    Box(modifier) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PixelPanel(spacing = 4.dp) {
                Text("Page ${index + 1} of ${editor.pages.size}", style = MaterialTheme.typography.titleMedium)
                Text(page.from, style = MaterialTheme.typography.bodySmall, color = Px.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val warning = problem ?: if (page.corners.isUsable()) null else "The sides of the page can't cross."
            if (cropping) {
                PixelPanel(border = Px.Yellow) {
                    Text(
                        if (page.earlier) "Drag a corner or a side to trim the page." else "Drag the corners and sides onto the page.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text("The file it came from is not changed.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
                    val usable = enabled && !seeking
                    Row(Modifier.fillMaxWidth()) {
                        CropTools(
                            onTurn = { by -> editor.change(page.id) { it.copy(turns = (it.turns + by).mod(4)) } },
                            onAuto = ::cropByItself,
                            isAuto = page.corners == (page.half?.first ?: found),
                            onAll = { unfolded { it.copy(corners = Corners.WHOLE) } },
                            isAll = page.corners == Corners.WHOLE,
                            enabled = usable,
                            each = if (usable) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier,
                        )
                    }
                    if (unseen) Text(
                        if (page.earlier) "Nothing to crop was found around this page. You can still drag the frame." else "No page was found. Drag the frame onto it.",
                        style = MaterialTheme.typography.bodySmall, color = Px.Yellow,
                    )
                    PixelSwitchRow("Zoom", "Shows what you drag larger", zoomCorners, setZoom)
                    PixelButton("Done", { onTool(null) }, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = usable && page.corners.isUsable())
                    if (canSign) PixelButton(
                        "Sign or stamp it", { onTool(EditorTool.SIGN) }, Modifier.fillMaxWidth(),
                        icon = PixelIcons.Sign, kind = ButtonKind.SECONDARY, enabled = usable && page.corners.isUsable(),
                    )
                }
            } else {
                PixelPanel(padding = PaddingValues(horizontal = 6.dp, vertical = 4.dp), spacing = 0.dp) {
                    val each = Modifier.weight(1f).then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                    Row(Modifier.fillMaxWidth()) {
                        DeckItem(PixelIcons.Rotate, "Rotate", { editor.change(page.id) { it.copy(turns = (it.turns + 1) % 4) } }, each, enabled = enabled)
                        DeckItem(PixelIcons.Crop, "Crop", { onTool(EditorTool.CROP) }, each, enabled = enabled)
                        DeckItem(PixelIcons.Sign, "Sign", { onTool(EditorTool.SIGN) }, each, enabled = enabled && canSign)
                    }
                    Row(Modifier.fillMaxWidth()) {
                        DeckItem(PixelIcons.Eraser, "Objects", { onTool(EditorTool.OBJECTS) }, each, enabled = enabled)
                        if (page.both == null) DeckItem(PixelIcons.Book, "Split book", onSplit, each, enabled = enabled)
                        else DeckItem(PixelIcons.Book, "Join pages", { editor.rejoin(page) }, each, enabled = enabled)
                        DeckItem(PixelIcons.Trash, "Remove page", onRemove, each, enabled = enabled, tint = Px.Coral)
                    }
                }
                if (page.before != null) {
                    PixelButton("Put the objects back", { editor.putObjectsBack(page.id) }, Modifier.fillMaxWidth(), icon = PixelIcons.Undo, kind = ButtonKind.SECONDARY, enabled = enabled)
                }
                PixelPanel {
                    val showing = searched?.edges != null
                    if (searched?.isBent == true) {
                        PixelSwitchRow(
                            title = "Flatten page",
                            subtitle = "Straightens paper that is curved",
                            checked = page.flatten,
                            onChange = { on -> editor.change(page.id) { it.copy(flatten = on) } },
                            enabled = enabled,
                        )
                    }
                    PixelSwitchRow(
                        title = "Remove background",
                        subtitle = if (showing || searched == null) "Hides what shows around the page" else "Nothing shows around this page",
                        checked = page.hideBackground && showing,
                        onChange = { on -> editor.change(page.id) { it.copy(hideBackground = on) } },
                        enabled = showing && enabled,
                    )
                }
                PixelPanel {
                    Text("Filter", style = MaterialTheme.typography.titleSmall)
                    // The buttons already have room above and below them.
                    EvenRows(Modifier.fillMaxWidth(), between = 0.dp) {
                        PageFilter.entries.forEach { option ->
                            PixelChip(option.label, selected = option == page.filter, onClick = { editor.change(page.id) { it.copy(filter = option) } }, enabled = enabled)
                        }
                    }
                    if (editor.pages.size > 1) {
                        PixelButton(
                            "Use on every page",
                            { editor.filterAll(page.filter) },
                            Modifier.fillMaxWidth(),
                            kind = ButtonKind.SECONDARY,
                            enabled = enabled && editor.pages.any { it.filter != page.filter },
                        )
                    }
                }
            }
            val hint = when {
                cropping -> null
                blurry -> "A bit blurry. Filters sharpen it, but a sharper photo is better."
                else -> "Nothing is saved until you press Save."
            }
            (warning ?: hint)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (warning != null) Px.Coral else if (blurry) Px.Yellow else Px.Muted,
                )
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

// ------------------------------------------------------------------ saving

@Composable
private fun SaveDialog(
    editor: Editor,
    suggested: String,
    /** The pages look like the front and the back of an ID. */
    seemsId: Boolean,
    folder: Path,
    usual: SaveOptions,
    ownPaper: PaperSize?,
    saving: Saving?,
    problem: String?,
    onSave: (String, SaveFormat, SaveOptions) -> Unit,
    onCancel: () -> Unit,
) {
    val pages = editor.pages.size
    /** Whether the text on the pages can be read, to save it or to find what should be hidden. */
    val canRead = editor.canRead
    /** Null until the user types: a better name may still be read from the pages. */
    var typed by remember { mutableStateOf<String?>(null) }
    val name = typed ?: suggested
    var format by remember { mutableStateOf(SaveFormat.PDF) }
    var paper by remember { mutableStateOf(usual.paper) }
    var own by remember { mutableStateOf(usual.paper.takeIf { it.isOwn } ?: ownPaper) }
    var typingPaper by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf(usual.card) }
    /** Null until the user says so: the text may still tell. */
    var saidId by remember { mutableStateOf<Boolean?>(null) }
    val isId = saidId ?: seemsId
    /** The shapes of the pages; null while they are looked up. */
    var shapes by remember { mutableStateOf<List<Pair<Int, Int>>?>(null) }
    val now = editor.pages.toList()
    LaunchedEffect(now) { shapes = attempt(thumbnailWork) { editor.shapes() }.orEmpty() }
    val scans = shapes.orEmpty()
    /** Null until something is chosen here. */
    var chosen by remember { mutableStateOf<PageLayout?>(null) }
    val layout = chosen ?: if (isId) PageLayout.usualForId(usual.layout, scans, card, usual.custom) else PageLayout.FULL
    val custom = layout == PageLayout.CUSTOM
    var placed by remember { mutableStateOf<Placement?>(null) }
    /** Placed by hand, or as the app would place it until then. */
    fun placement() = Placement.forScans(placed ?: usual.custom?.takeIf { isId }, scans, layout, isId, paper, card)
    var placing by remember { mutableStateOf(false) }
    val options = SaveOptions(paper, layout, card, if (custom && scans.isNotEmpty()) placement() else null, isId)
    var hide by remember { mutableStateOf(false) }
    var kinds by remember { mutableStateOf(SensitiveType.entries.toSet()) }
    val hidden = if (hide) kinds else emptySet()
    val save = { onSave(name.trim(), format, options.copy(redact = hidden)) }
    // Until the shapes of the pages are known, it isn't certain how an ID is laid out.
    val ready = saving == null && name.isNotBlank() && (format != SaveFormat.PDF || layout == PageLayout.FULL || shapes != null)
    PixelDialog(
        title = "Save ${plural(pages, "page")}",
        onDismiss = onCancel,
        icon = PixelIcons.Document,
        modifier = Modifier.widthIn(max = 940.dp),
        // How the file will look, beside every choice that changes it.
        beside = if (saving != null) null else ({
            SavePreview(editor, shapes?.let { sheetsOf(it, format, options) }, format == SaveFormat.TEXT, hidden, Modifier.width(300.dp))
        }),
        buttons = {
            PixelButton("Cancel", onCancel, kind = ButtonKind.SECONDARY, enabled = saving == null)
            PixelButton("Save", save, icon = PixelIcons.Check, enabled = ready)
        },
    ) {
        // Only this while saving, and a problem first of all: in a low window the rest reaches below the edge.
        if (saving != null) {
            Text(listOfNotNull(name.trim(), format.label, options.paper.label.takeIf { format == SaveFormat.PDF }).joinToString(" · "), style = MaterialTheme.typography.bodyLarge)
            Text("Saving page ${min(saving.done + 1, saving.total)} of ${saving.total}…", style = MaterialTheme.typography.bodyMedium, color = Px.Yellow)
            PixelProgress(progress = if (saving.total == 0) null else saving.done / saving.total.toFloat())
            return@PixelDialog
        }
        if (problem != null) Text(problem, style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
        Text("Name", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        FileNameField(name, onChange = { typed = it }, onDone = { if (ready) save() })
        Text("Save as", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SaveFormat.entries.filter { canRead || it != SaveFormat.TEXT }.forEach { option ->
                PixelChip(option.label, selected = option == format, onClick = { format = option })
            }
        }
        Text(
            when {
                format == SaveFormat.PDF -> "One PDF with every page, like the phone makes." + if (canRead) " You can search it and copy its text." else ""
                format == SaveFormat.TEXT -> "Only the text that can be read on ${if (pages == 1) "the page" else "the pages"}. Printed text works best."
                pages == 1 -> "One ${format.label} picture."
                else -> "One ${format.label} picture for each page, in a folder of their own."
            } + if (format == SaveFormat.PNG) " PNG keeps every detail, but the files are much larger than JPG." else "",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (format == SaveFormat.PDF) {
            PixelSwitchRow("This is an ID", "Offers layouts that print the front and the back in their real size", isId, { saidId = it; chosen = null })
            Choice("Layout", PageLayout.choices(isId, pages), layout, { it.label }, layout.about) {
                if (it == PageLayout.CUSTOM) {
                    if (scans.isEmpty()) return@Choice
                    placed = placement()
                    placing = true
                }
                chosen = it
                // What the text still says must not take away the layouts this was chosen from.
                saidId = isId
            }
            if (custom) PixelButton("Move and resize", { placing = true }, icon = PixelIcons.Pencil, kind = ButtonKind.SECONDARY, enabled = scans.isNotEmpty())
            if (layout.isForId || (custom && isId)) Choice("Size of the ID", CardSize.entries, card, { it.label }, card.about) {
                if (custom) placed = placement().inRealSize(it)
                card = it
            }
            val sheet = if (custom) Placement.forHand(paper) else paper
            Choice(
                "Paper size", PaperSize.choices(own, byHand = custom), sheet, { it.label },
                when {
                    !layout.isForId && !(custom && isId) -> sheet.about
                    sheet == PaperSize.FIT -> "The page is only as large as the ID: for card printers, or to show it on a screen."
                    !sheet.holds(card) -> sheet.about + " The ID is larger than this paper, so it is made smaller."
                    else -> sheet.about + " Print it at \"Actual size\" or 100%, or the ID comes out too small."
                },
                more = { PixelChip("Custom size…", selected = false, onClick = { typingPaper = true }) },
            ) { paper = it }
            if (typingPaper) PaperSizeDialog(own, "A scan that is wider than tall gets the paper on its side.", onDismiss = { typingPaper = false }) { size, _ ->
                typingPaper = false
                own = size
                paper = size
            }
        }
        if (canRead) {
            PixelSwitchRow("Hide personal info", "Blacks out card, ID and account numbers, emails and phone numbers", hide, { hide = it })
            if (hide) {
                for (pair in SensitiveType.entries.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (type in pair) Box(Modifier.weight(1f)) {
                        PixelCheckRow(type.label, type in kinds, { on -> kinds = if (on) kinds + type else kinds - type })
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                Text("What can't be read, such as handwriting, isn't found. Look at the result before you share it.", style = MaterialTheme.typography.bodyMedium, color = Px.Yellow)
            }
        }
        Text("Saves to $folder. The files you opened are not changed.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
    }

    if (placing && scans.isNotEmpty() && saving == null) {
        val state = rememberPlacing(placement())
        val done = {
            placed = state.placement
            if (state.placement.paper != Placement.forHand(paper)) paper = state.placement.paper
            if (paper.isOwn) own = paper
            placing = false
        }
        Dialog(onDismissRequest = done, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                PlacementEditor(
                    state,
                    standard = { Placement.forScans(null, scans, PageLayout.FULL, isId, it, card) },
                    card = card.takeIf { isId },
                    ownPaper = own,
                    hint = "Drag a scan to move it. Drag a corner, or turn the mouse wheel, to resize it. The arrow keys move it by 1 mm.",
                    picture = { rememberPicture(editor, it, Editor.PREVIEW_DIM) },
                    onDone = done,
                    modifier = Modifier.background(Px.Night),
                )
            }
        }
    }
}

/** A page of the editor as it is placed by hand; null while it is made. */
@Composable
private fun rememberPicture(editor: Editor, index: Int, maxDim: Int): ImageBitmap? = rememberPreview(editor, index, maxDim, emptySet()).picture

@Composable
private fun FileNameField(name: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    BasicTextField(
        value = name,
        onValueChange = { onChange(it.filter { c -> c >= ' ' }.take(120)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
        cursorBrush = SolidColor(Px.Yellow),
        interactionSource = source,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "File name" },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .pixelPanel(fill = Px.Night, border = if (focused) Px.Yellow else Px.Line)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) { inner() }
        },
    )
}

// ------------------------------------------------------------------ helpers

/**
 * The slow work on pages, off the window's thread. Only a few pages at a time: each takes tens of megabytes
 * while it is made, and uses every processor core already. The thumbnails have a queue of their own, so the
 * page in the middle never waits for them.
 */
internal val pageWork = Dispatchers.Default.limitedParallelism(2)
internal val thumbnailWork = Dispatchers.Default.limitedParallelism(1)
internal val readingWork = Dispatchers.Default.limitedParallelism(1)

/** Does [work] in the background; null if it fails (the screen then keeps what it shows). */
internal suspend fun <T> attempt(on: CoroutineDispatcher = pageWork, work: () -> T): T? = try {
    withContext(on) { work() }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

fun Raster.toImageBitmap(): ImageBitmap = ImageProcessor.withMemory { PictureFiles.bitmapOf(this).asComposeImageBitmap() }
