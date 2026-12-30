package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.sign.Stamp
import com.scancade.scanner.ui.capture.MaskEditor
import com.scancade.scanner.ui.layout.EvenRows
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.pixelsToImage
import com.scancade.scanner.ui.sign.Drawing
import com.scancade.scanner.ui.sign.InkChips
import com.scancade.scanner.ui.sign.ManageMarks
import com.scancade.scanner.ui.sign.MarkPictures
import com.scancade.scanner.ui.sign.MarkPlacer
import com.scancade.scanner.ui.sign.MarkRow
import com.scancade.scanner.ui.sign.MarkTools
import com.scancade.scanner.ui.sign.SignaturePad
import com.scancade.scanner.ui.sign.Signing
import com.scancade.scanner.ui.sign.StampDialog
import com.scancade.scanner.ui.sign.inInk
import com.scancade.scanner.ui.sign.rememberMark
import com.scancade.scanner.ui.sign.signingKeys
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private const val WHERE_KEPT = "They are kept only on this computer, in Scancade's own folder, and Scancade never sends them anywhere. Only pages you signed and " +
    "files you download contain them. Whoever uses your Windows account can use them too: on a shared computer, delete them when you are done."

/** What can be done, at the right of what it is done to. */
@Composable
internal fun SidePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(modifier.width(336.dp).fillMaxHeight()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** Puts signatures and stamps on a page. Every change is on the page at once; they can be moved or taken off again later. */
@Composable
internal fun RowScope.SignTool(
    editor: Editor, page: EditPage, pictures: MarkPictures, choosePhoto: ((Path) -> Unit) -> Unit, onDownload: (SavedMark, MarkFormat) -> Unit, onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val shelf by pictures.shelf.marks.collectAsState()
    val state = remember(page.id) { Signing(editor.marksOn(page)) }
    var making by remember { mutableStateOf<MarkKind?>(null) }
    var stamping by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state) { snapshotFlow { state.marks }.drop(1).collect { editor.sign(page.id, it) } }
    // The last change of all may not have been seen yet.
    DisposableEffect(state) { onDispose { editor.sign(page.id, state.marks) } }

    val bare = page.copy(marks = emptyList(), signedOn = null)
    val shown by produceState<ImageBitmap?>(null, page.id, page.lookKey, page.filter, page.hideBackground) {
        value = null
        value = trying({ problem = it }) { editor.render(bare, Editor.PREVIEW_DIM).toImageBitmap() }
    }

    fun use(mark: SavedMark) {
        scope.launch {
            trying({ problem = it }) {
                val picture = pictures.of(mark) ?: throw IOException("This signature can't be read any more. Delete it, and make it again.")
                // A copy of its own: deleting the saved one doesn't take it off the page.
                val file = editor.newFile("Mark", "png").also { Files.write(it, MarkShelf.png(picture)) }.toString()
                pictures.show(file, picture)
                pictures.place(file, picture, mark.kind, editor.tallOf(page))
            }?.let {
                state.add(it)
                // Even if another page was chosen meanwhile.
                editor.sign(page.id, state.marks)
            }
        }
    }

    making?.let { kind ->
        NewSignature(kind, pictures.shelf, choosePhoto, onDone = { making = null; use(it) }, onCancel = { making = null })
        return
    }
    val stage = Modifier.weight(1f).fillMaxHeight()
    if (managing) {
        SavedMarks(pictures, { making = it }, { stamping = true }, onDownload, stage)
        SidePanel {
            PixelPanel(border = Px.Yellow) {
                Text("Manage signatures", style = MaterialTheme.typography.titleMedium)
                Text("Name them, download them, delete them, or add more.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
                PixelButton("Back to the page", { managing = false }, Modifier.fillMaxWidth(), icon = PixelIcons.Check)
            }
        }
    } else {
        val focus = remember { FocusRequester() }
        // So that the arrow keys move what was just put on the page.
        LaunchedEffect(state, state.chosen, shown != null) { if (state.chosen != null) runCatching { focus.requestFocus() } }
        val keys = Modifier.onKeyEvent { signingKeys(state, it) }
        Box(stage.pixelPanel(fill = Px.Night), contentAlignment = Alignment.Center) {
            val picture = shown
            if (picture == null) { if (problem == null) PixelLoading() } else MarkPlacer(
                picture, state, { file -> rememberMark(file, pictures) { of(file) } },
                Modifier.fillMaxSize().then(keys).focusRequester(focus).focusable().pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        focus.requestFocus()
                    }
                },
            )
        }
        SidePanel(keys) {
            PixelPanel(border = Px.Yellow, padding = PaddingValues(10.dp)) {
                Text("Sign and stamp", style = MaterialTheme.typography.titleMedium)
                val hint = when {
                    state.mark != null -> "Drag it into place. The yellow corner resizes and turns it. The arrow keys move it a little."
                    state.marks.isNotEmpty() -> "Click one to move it, or add another."
                    shelf.none { it.kind == MarkKind.SIGNATURE } -> "Add your signature once. From then on, one click puts it on a page."
                    else -> "Click a signature or stamp to put it on the page."
                }
                Text(problem ?: hint, style = MaterialTheme.typography.bodyMedium, color = if (problem != null) Px.Coral else Px.Muted)
                if (state.mark != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { MarkTools(state) }
                MarkRow(shelf, pictures, ::use, { making = MarkKind.SIGNATURE }, { stamping = true }, { managing = true }, wraps = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelButton("Undo", state::undo, Modifier.weight(1f), icon = PixelIcons.Undo, kind = ButtonKind.SECONDARY, enabled = state.canUndo)
                    PixelButton("Done", onDone, Modifier.weight(1f), icon = PixelIcons.Check)
                }
            }
            Text(
                "A signature here is a picture of one. It isn't a digital certificate, which some offices ask for.",
                style = MaterialTheme.typography.bodySmall, color = Px.Muted,
            )
        }
    }
    if (stamping) NewStamp(pictures, onMade = { if (!managing) use(it) }, onPhoto = { making = MarkKind.STAMP }, onProblem = { problem = it }, onClose = { stamping = false })
}

/** All saved signatures and stamps, opened from the main screen or from Settings. */
@Composable
internal fun SignaturesScreen(pictures: MarkPictures, choosePhoto: ((Path) -> Unit) -> Unit, onDownload: (SavedMark, MarkFormat) -> Unit, onBack: () -> Unit) {
    var making by remember { mutableStateOf<MarkKind?>(null) }
    var stamping by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val kind = making
    Column(Modifier.fillMaxSize()) {
        PixelTopBar(
            when (kind) { null -> "Signatures and stamps"; MarkKind.SIGNATURE -> "New signature"; MarkKind.STAMP -> "New stamp" },
            { if (kind != null) making = null else onBack() }, Modifier.padding(horizontal = 4.dp),
        )
        problem?.let { Text(it, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = Px.Coral) }
        Row(Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (kind != null) NewSignature(kind, pictures.shelf, choosePhoto, onDone = { making = null }, onCancel = { making = null })
            else SavedMarks(pictures, { making = it }, { stamping = true }, onDownload, Modifier.weight(1f).fillMaxHeight())
        }
    }
    if (stamping) NewStamp(pictures, onMade = {}, onPhoto = { making = MarkKind.STAMP }, onProblem = { problem = it }, onClose = { stamping = false })
}

@Composable
private fun SavedMarks(pictures: MarkPictures, onNew: (MarkKind) -> Unit, onNewStamp: () -> Unit, onDownload: (SavedMark, MarkFormat) -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val saved by pictures.shelf.marks.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    fun change(work: MarkShelf.() -> Unit) {
        scope.launch { trying({ problem = it }) { pictures.shelf.work() } }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Px.Coral) }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            ManageMarks(
                saved, pictures,
                onNewSignature = { onNew(MarkKind.SIGNATURE) },
                onNewStamp = onNewStamp,
                onRename = { mark, name -> change { rename(mark.id, name) } },
                onDelete = { mark -> change { delete(mark.id) } },
                onDownload = onDownload,
                note = WHERE_KEPT,
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                scroll = scroll,
            )
        }
    }
}

@Composable
private fun NewStamp(pictures: MarkPictures, onMade: (SavedMark) -> Unit, onPhoto: () -> Unit, onProblem: (String?) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    StampDialog(
        pictures.type,
        onDone = { stamp ->
            if (!busy) {
                busy = true
                scope.launch {
                    val saved = trying(onProblem) { pictures.shelf.add(stamp) }
                    onClose()
                    saved?.let(onMade)
                }
            }
        },
        onPhoto = { onClose(); onPhoto() },
        onDismiss = onClose,
        wraps = true,
    )
}

/** A new signature, drawn with the mouse or lifted off a picture of paper; a new stamp only off a picture. It is saved, and handed on. */
@Composable
private fun RowScope.NewSignature(kind: MarkKind, shelf: MarkShelf, choosePhoto: ((Path) -> Unit) -> Unit, onDone: (SavedMark) -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    val draws = kind == MarkKind.SIGNATURE
    val drawing = remember { Drawing() }
    var rgb by remember { mutableStateOf<Int?>(if (draws) Stamp.BLACK else null) }
    var photo by remember { mutableStateOf<Path?>(null) }
    /** It may be the same picture that is chosen again. */
    var tries by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    /** What is written in the picture, and what of it is left out. */
    var ink by remember { mutableStateOf<Pixels?>(null) }
    var without by remember { mutableStateOf<PageMask?>(null) }

    fun drop() {
        photo = null
        ink = null
        without = null
        rgb = if (draws) Stamp.BLACK else null
    }

    LaunchedEffect(photo, tries) {
        val path = photo ?: return@LaunchedEffect
        val found = trying({ problem = it }) { SignWork.inkOf(path) }
        if (found != null) {
            ink = found
            without = PageMask(found.w / 3, found.h / 3)
        } else {
            if (problem == null) problem = "Nothing written was found in this picture. It should be close and in good light, on plain white paper."
            drop()
        }
    }
    val choose = {
        choosePhoto { path ->
            drop()
            problem = null
            rgb = null
            photo = path
            tries++
        }
    }

    fun save() {
        if (busy) return
        busy = true
        problem = null
        val (found, left) = ink to without
        val (strokes, colour) = drawing.strokes.toList() to rgb
        scope.launch {
            var isEmpty = false
            val saved = trying({ problem = it }) {
                val picture = if (found != null) InkPicker.trimmed(found, left)?.inInk(colour) else Pen.picture(strokes, colour ?: Stamp.BLACK)
                if (picture == null) isEmpty = true
                picture?.let { shelf.add(kind, shelf.freeName(kind), it) }
            }
            busy = false
            if (isEmpty) problem = "Nothing is left to save."
            saved?.let(onDone)
        }
    }

    val fromPhoto = photo != null || !draws
    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night).padding(16.dp), contentAlignment = Alignment.Center) {
        val (found, left) = ink to without
        when {
            // Wide like the line on a form, however tall the window is.
            !fromPhoto -> SignaturePad(
                drawing, rgb ?: Stamp.BLACK, "Sign here with the mouse, a pen or your finger",
                Modifier.fillMaxWidth().height(minOf(maxHeight, maxWidth * 0.5f)).pointerHoverIcon(PointerIcon.Crosshair),
            )
            found != null && left != null -> {
                val shown = remember(found, rgb) { InkPicker.onPaper(found.inInk(rgb)).let { pixelsToImage(it.argb, it.w, it.h) } }
                MaskEditor(
                    picture = shown,
                    description = "What was found in the picture",
                    mask = left,
                    marks = true,
                    onPainted = { without = it },
                    onTouch = { x, y, radius ->
                        val at = left[(x * left.w).toInt().coerceIn(0, left.w - 1), (y * left.h).toInt().coerceIn(0, left.h - 1)]
                        without = left.stroke(x * left.w, y * left.h, x * left.w, y * left.h, radius, erase = at)
                    },
                    modifier = Modifier.fillMaxSize(),
                    area = Modifier.pointerHoverIcon(PointerIcon.Crosshair),
                )
            }
            photo != null -> PixelLoading()
            else -> Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                PixelPanel {
                    Text("A stamp from a picture", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Stamp plain white paper, and take a photo of it from close by or scan it. Scancade takes away the paper and keeps only the stamp.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    PixelButton("Choose a picture", choose, icon = PixelIcons.Photos)
                }
            }
        }
    }
    SidePanel {
        PixelPanel(border = Px.Yellow) {
            Text(if (draws) "New signature" else "New stamp", style = MaterialTheme.typography.titleMedium)
            val hint = when {
                !fromPhoto -> "It is saved on this computer, so one click is enough the next time. A photo of your signature on white paper looks best."
                photo == null -> "It is saved on this computer, so one click is enough the next time."
                ink == null -> "Looking for what is written…"
                else -> "Paint over what doesn't belong to it. The mouse wheel zooms."
            }
            Text(problem ?: hint, style = MaterialTheme.typography.bodyMedium, color = if (problem != null) Px.Coral else Px.Muted)
            if (!fromPhoto || ink != null) EvenRows(Modifier.fillMaxWidth(), between = 0.dp) { InkChips(rgb, { rgb = it }, withOwn = fromPhoto) }
            if (!fromPhoto) PixelButton("Undo", drawing::undo, Modifier.fillMaxWidth(), icon = PixelIcons.Undo, kind = ButtonKind.SECONDARY, enabled = !drawing.isEmpty)
            if (fromPhoto && draws) PixelButton("Draw it instead", { drop(); problem = null }, Modifier.fillMaxWidth(), icon = PixelIcons.Pencil, kind = ButtonKind.SECONDARY, enabled = !busy)
            if (draws || photo != null) {
                PixelButton(if (photo == null) "From a picture" else "Other picture", choose, Modifier.fillMaxWidth(), icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY, enabled = !busy)
            }
            PixelButton("Save", ::save, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = !busy && if (fromPhoto) ink != null else !drawing.isEmpty)
            PixelButton("Cancel", onCancel, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, enabled = !busy)
        }
    }
}
