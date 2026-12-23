package com.scancade.scanner.ui.page

import android.annotation.SuppressLint
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.scancade.scanner.data.filterEnum
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ui.HandleEvents
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.CropScreen
import com.scancade.scanner.ui.document.ConfirmDialog
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PageScreen(documentId: Long, initialPageId: Long, onBack: () -> Unit) {
    val container = appContainer()
    val vm: PageViewModel = viewModel(key = "pages-$documentId") { PageViewModel(documentId, container) }
    val loaded by vm.pages.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    val processing by vm.processing.collectAsStateWithLifecycle()
    val editProblem by vm.editProblem.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    HandleEvents(vm.messages) { message -> scope.launch { snackbar.showSnackbar(message) } }

    val pages = loaded
    if (pages == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
        return
    }
    if (pages.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val initialIndex = remember { pages.indexOfFirst { it.id == initialPageId }.coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = initialIndex) { pages.size }
    val current = pages.getOrNull(pagerState.currentPage) ?: pages.last()
    var zoomed by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // By page, not position: after deleting a zoomed page another one is shown in the same place.
    LaunchedEffect(current.id) { zoomed = false }

    // The page being edited, and the file it is edited from: once the edit is saved, the page has a new one.
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var editedFrom by rememberSaveable { mutableStateOf<String?>(null) }
    HandleEvents(vm.edited) { id ->
        if (id == editing) {
            editing = null
            editedFrom = null
        }
    }
    val inEditor = pages.firstOrNull { it.id == editing }
    val from = editedFrom
    if (inEditor != null && from != null) {
        val stop = { if (!working) editing = null }
        CropScreen(
            photo = File(from),
            reader = container.reader,
            title = "Edit page ${pages.indexOf(inEditor) + 1}",
            firstFilter = inEditor.filterEnum,
            busy = working,
            problem = editProblem,
            skipLabel = "Cancel",
            onSkip = null,
            onCancel = stop,
            onAnother = null,
            doneLabel = "Save",
            onDone = { shape, filter, hidden -> vm.reshape(inEditor.id, shape, filter, hidden) },
            earlier = true,
            hideBackgroundAtFirst = inEditor.edges != null,
        )
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = { PixelTopBar("Page ${pages.indexOf(current) + 1} of ${pages.size}", onBack, busy = working) },
        bottomBar = {
            // Filters are chosen in Edit, together with the background, flattening and corners.
            PixelDeck {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DeckItem(PixelIcons.Rotate, "Rotate", { vm.rotate(current.id) }, enabled = !working)
                    DeckItem(
                        PixelIcons.Crop,
                        "Edit",
                        {
                            vm.startEditing()
                            editing = current.id
                            editedFrom = current.originalPath
                        },
                        enabled = !working,
                    )
                    DeckItem(PixelIcons.Letters, "Text", { showText = true }, tint = Px.Yellow)
                    DeckItem(PixelIcons.Trash, "Delete", { confirmDelete = true }, enabled = !working, tint = Px.Coral)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !zoomed,
            modifier = Modifier.fillMaxSize().padding(padding),
            key = { index -> pages.getOrNull(index)?.id ?: index },
        ) { index ->
            val page = pages.getOrNull(index)
            if (page != null) {
                Box(Modifier.fillMaxSize().padding(12.dp)) {
                    ZoomableImage(
                        file = File(page.imagePath),
                        onZoomChange = { zoomed = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                    val size by produceState<Pair<Int, Int>?>(null, page.imagePath) {
                        value = withContext(Dispatchers.IO) { ImageProcessor.sizeOf(page.imagePath) }
                    }
                    size?.let { (w, h) -> if (!zoomed) PixelTag("$w x $h", Modifier.align(Alignment.BottomEnd)) }
                }
            }
        }
    }

    if (showText) {
        TextSheet(
            text = current.ocrText,
            processing = processing,
            onDismiss = { showText = false },
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete this page?",
            message = "Page ${pages.indexOf(current) + 1} will be removed from the document.",
            confirmLabel = "Delete",
            onConfirm = { confirmDelete = false; vm.delete(current.id) },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Pinch or double-tap to zoom, up to the page's own pixels; drag to look around. */
@Composable
private fun ZoomableImage(file: File, onZoomChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val currentOnZoomChange by rememberUpdatedState(onZoomChange)

    /** Zooms around [focus], measured from the middle, without letting the page leave the screen. */
    fun change(newScale: Float, focus: Offset, pan: Offset, size: IntSize) {
        val next = newScale.coerceIn(1f, MAX_ZOOM)
        val moved = focus + (offset - focus) * (next / scale) + pan
        val limitX = size.width * (next - 1) / 2
        val limitY = size.height * (next - 1) / 2
        offset = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
        if ((scale > 1f) != (next > 1f)) currentOnZoomChange(next > 1f)
        scale = next
    }
    Box(
        modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { at ->
                    val focus = at - Offset(size.width / 2f, size.height / 2f)
                    change(if (scale > 1f) 1f else 2.5f, focus, Offset.Zero, size)
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moving = false
                    var moved = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // One finger on an unzoomed page is left alone: that swipes to the next page.
                        if (fingers >= 2 || (fingers == 1 && scale > 1f)) {
                            moved += event.calculatePan()
                            if (fingers >= 2 || moved.getDistance() > viewConfiguration.touchSlop) moving = true
                            if (moving) {
                                val focus = event.calculateCentroid() - Offset(size.width / 2f, size.height / 2f)
                                change(scale * event.calculateZoom(), focus, event.calculatePan(), size)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val context = LocalContext.current
        val zoomedIn by remember { derivedStateOf { scale > 1f } }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            // As many pixels as the screen has: quick to open, and it takes a quarter of the memory or less.
            AsyncImage(file, "Scanned page", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            // The detail there is to zoom in on goes over it once it is loaded, and is forgotten afterwards.
            if (zoomedIn) {
                AsyncImage(
                    model = remember(file) {
                        ImageRequest.Builder(context).data(file).size(DETAIL_DIM).precision(Precision.INEXACT)
                            .memoryCachePolicy(CachePolicy.DISABLED).build()
                    },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

private const val MAX_ZOOM = 6f
private const val DETAIL_DIM = 4096

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TextSheet(text: String?, processing: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var speaking by remember { mutableStateOf(false) }
    var noVoice by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == LAST_UTTERANCE) speaking = false
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        speaking = false
                        noVoice = true
                    }
                })
                tts = engine
            } else {
                noVoice = true
            }
        }
        onDispose {
            engine?.stop()
            engine?.shutdown()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("Text on this page")
            when {
                text == null && processing -> {
                    Text("Reading text…", color = Px.Cyan)
                    PixelProgress()
                }
                text.isNullOrBlank() -> Text("No text found on this page.", color = Px.Muted)
                else -> {
                    val engine = tts
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PixelButton("Copy", { clipboard.setText(AnnotatedString(text)) }, icon = PixelIcons.Copy, kind = ButtonKind.SECONDARY)
                        PixelButton("Share", { ShareUtil.shareText(context, text) }, icon = PixelIcons.Share, kind = ButtonKind.SECONDARY)
                        PixelButton(
                            if (speaking) "Stop" else "Read aloud",
                            onClick = {
                                if (engine != null) {
                                    if (speaking) {
                                        engine.stop()
                                        speaking = false
                                    } else {
                                        speaking = speak(engine, text)
                                        noVoice = !speaking
                                    }
                                }
                            },
                            icon = if (speaking) PixelIcons.Stop else PixelIcons.Speaker,
                            enabled = engine != null,
                        )
                    }
                    if (noVoice) {
                        Text(
                            "This phone's voice didn't start. Look for Text-to-speech in your phone's settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Px.Coral,
                        )
                    }
                    SelectionContainer {
                        Text(
                            text,
                            modifier = Modifier
                                .heightIn(max = 460.dp)
                                .verticalScroll(rememberScrollState()),
                            // A plain font here: this is for checking letters and numbers against the page.
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }
            }
        }
    }
}

private const val LAST_UTTERANCE = "last"

/** Returns false if the phone's voice could not start. */
private fun speak(engine: TextToSpeech, text: String): Boolean {
    val limit = minOf(TextToSpeech.getMaxSpeechInputLength(), 3500)
    val chunks = mutableListOf<String>()
    val current = StringBuilder()
    for (paragraph in text.split("\n")) {
        if (current.length + paragraph.length + 1 > limit && current.isNotEmpty()) {
            chunks += current.toString()
            current.clear()
        }
        paragraph.chunked(limit).forEach { piece ->
            if (current.length + piece.length + 1 > limit && current.isNotEmpty()) {
                chunks += current.toString()
                current.clear()
            }
            current.append(piece).append('\n')
        }
    }
    if (current.isNotBlank()) chunks += current.toString()
    return chunks.isNotEmpty() && chunks.withIndex().all { (i, chunk) ->
        val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val id = if (i == chunks.lastIndex) LAST_UTTERANCE else "part-$i"
        engine.speak(chunk, mode, null, id) == TextToSpeech.SUCCESS
    }
}
