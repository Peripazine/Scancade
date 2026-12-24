package com.scancade.scanner.ui.capture

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.LargeSheet
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.SheetWork
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.pixel.PixelLoading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class PhotoScanner internal constructor(
    val takePhoto: () -> Unit,
    /** Takes the front of an ID, and then its back. */
    val takeCard: () -> Unit,
    /** Joins several photos of a sheet that is too large for one. */
    val takeSheet: () -> Unit,
    val importPhotos: () -> Unit,
    /** While photos are being turned into pages, the screen to show instead of the caller's own. */
    val screen: (@Composable () -> Unit)?,
)

/**
 * Turns photos into pages: new ones, or ones taken earlier. New ones are taken in the live view, which shows the
 * page's corners, or with the phone's own camera app, as chosen in the settings.
 *
 * Camera apps need a lot of memory, so Android may close this app while one is open. Everything
 * needed to carry on afterwards is therefore kept as saved state.
 */
@Composable
fun rememberPhotoScanner(onScanned: (List<ScannedPage>) -> Unit, onError: (String) -> Unit, onCard: (List<ScannedPage>) -> Unit = onScanned): PhotoScanner {
    val container = appContainer()
    val files = container.files
    val scope = rememberCoroutineScope()
    val currentOnScanned by rememberUpdatedState(onScanned)
    val currentOnCard by rememberUpdatedState(onCard)
    val currentOnError by rememberUpdatedState(onError)

    /** Photos chosen from the gallery, not copied into the app yet. */
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    /** Photos to turn into pages; the first is on screen. */
    var photos by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var fromCamera by rememberSaveable { mutableStateOf(true) }
    var total by rememberSaveable { mutableIntStateOf(0) }
    /** Finished pages, and the filter chosen for each. */
    var pages by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var filters by rememberSaveable { mutableStateOf(emptyList<String>()) }
    /** The background to hide around each of them, as text; empty for none. */
    var edges by rememberSaveable { mutableStateOf(emptyList<String>()) }
    /** An ID is being scanned: two pages at most, its front and its back. */
    var card by rememberSaveable { mutableStateOf(false) }
    /** The live view is open. */
    var live by rememberSaveable { mutableStateOf(false) }
    /** Where it saw the page when the photo was taken. */
    var seen by rememberSaveable(stateSaver = cornersSaver) { mutableStateOf<Corners?>(null) }
    /** A large sheet is being photographed: the photos of its parts, and where to start once they are joined. */
    var isSheet by rememberSaveable { mutableStateOf(false) }
    var parts by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var around by rememberSaveable(stateSaver = cornersSaver) { mutableStateOf<Corners?>(null) }
    val bench = remember { SheetBench(SheetWork::look) }
    var busy by remember { mutableStateOf(false) }
    val taps = remember { OneTap() }
    var problem by remember { mutableStateOf<String?>(null) }

    /** Hands over the pages finished so far, so stopping early never throws away earlier ones. */
    fun finish() {
        (photos + parts).forEach { File(it).delete() }
        photos = emptyList()
        parts = emptyList()
        isSheet = false
        problem = null
        live = false
        val done = pages.indices.map { i -> ScannedPage(Uri.fromFile(File(pages[i])), PageFilter.of(filters[i]), PageEdges.parse(edges[i])) }
        pages = emptyList()
        filters = emptyList()
        edges = emptyList()
        if (done.isNotEmpty()) (if (card) currentOnCard else currentOnScanned)(done)
        card = false
    }

    fun use(photo: String, corners: Corners?) {
        live = false
        if (isSheet) {
            parts = parts + photo
            return
        }
        seen = corners
        fromCamera = true
        photos = listOf(photo)
    }

    val openCameraApp = rememberCamera(
        onPhoto = { path -> if (path != null) use(path, null) else if (!isSheet) finish() },
        onError = { currentOnError(it) },
    )
    val openLiveView = rememberCameraPermission(
        onAllowed = { live = true },
        onRefused = {
            if (!isSheet) finish()
            currentOnError(NO_CAMERA)
        },
    )

    fun openCamera() = if (container.settings.liveCamera.value) openLiveView() else openCameraApp()

    fun takePhoto() {
        if (taps.tooSoon()) return
        card = false
        openCamera()
    }

    fun takeCard() {
        if (taps.tooSoon()) return
        card = true
        openCamera()
    }

    fun takeSheet() {
        if (taps.tooSoon()) return
        card = false
        problem = null
        isSheet = true
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        picked = uris.map { it.toString() }
    }

    fun openGallery() {
        try {
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            currentOnError("No gallery app was found on this phone.")
        }
    }

    fun importPhotos() {
        if (taps.tooSoon()) return
        card = false
        openGallery()
    }

    // Copied right away: our permission to read a chosen photo doesn't outlive the app.
    LaunchedEffect(picked) {
        if (picked.isEmpty()) return@LaunchedEffect
        val copied = mutableListOf<String>()
        var failed: Exception? = null
        try {
            withContext(Dispatchers.IO) {
                for (uri in picked) {
                    ensureActive()
                    val file = files.newCameraFile()
                    try {
                        files.copyIn(Uri.parse(uri), file)
                        copied += file.path
                    } catch (e: Exception) {
                        file.delete()
                        failed = e
                    }
                }
            }
        } catch (e: CancellationException) {
            copied.forEach { File(it).delete() }
            throw e
        }
        failed?.let { currentOnError("${picked.size - copied.size} of ${picked.size} photos could not be opened. ${it.reason()}") }
        if (isSheet) {
            val room = LargeSheet.MOST_PHOTOS - parts.size
            copied.drop(room).forEach { File(it).delete() }
            parts = parts + copied.take(room)
            if (copied.size > room) currentOnError("A large sheet can have ${LargeSheet.MOST_PHOTOS} photos. The others were left out.")
        } else {
            fromCamera = false
            seen = null
            total = copied.size
            photos = copied
        }
        picked = emptyList()
    }

    val shown = photos.firstOrNull()
    val nextTitle = if (isSheet) "Photo ${parts.size + 1}" else if (!card) "Page ${pages.size + 1}" else if (pages.isEmpty()) "Front of the ID" else "Back of the ID"
    val screen: (@Composable () -> Unit)? = when {
        picked.isNotEmpty() -> {
            {
                BackHandler { picked = emptyList() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
            }
        }
        live -> {
            {
                LiveCameraScreen(
                    title = nextTitle,
                    subject = if (card) "ID" else "page",
                    advice = when {
                        !isSheet -> null
                        parts.isEmpty() -> "Start with a corner of the sheet"
                        else -> "Show the next part, and a third of the last photo"
                    },
                    onPhoto = ::use,
                    onClose = { if (isSheet) live = false else finish() },
                    // The phone's own camera app may still work.
                    onProblem = {
                        live = false
                        openCameraApp()
                    },
                )
            }
        }
        shown != null -> {
            {
                fun drop() {
                    File(shown).delete()
                    photos = photos.drop(1)
                    problem = null
                }

                fun keep(shape: PageShape, filter: PageFilter, hidden: PageEdges?, another: Boolean) {
                    if (busy) return
                    busy = true
                    problem = null
                    scope.launch {
                        try {
                            val page = files.newCameraFile()
                            withContext(Dispatchers.IO) { ImageProcessor.cutOut(shown, shape, page) }
                            File(shown).delete()
                            pages = pages + page.path
                            filters = filters + filter.name
                            edges = edges + hidden?.asText().orEmpty()
                            photos = photos.drop(1)
                            when {
                                photos.isNotEmpty() -> Unit
                                another -> openCamera()
                                else -> finish()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            problem = e.reason()
                        } finally {
                            busy = false
                        }
                    }
                }
                val defaultFilter = container.settings.defaultFilter.value
                CropScreen(
                    photo = File(shown),
                    reader = container.reader,
                    seen = seen,
                    title = if (isSheet) "Large sheet" else if (fromCamera) nextTitle else "Photo ${total - photos.size + 1} of $total",
                    // The next page of a document most likely wants the same filter as the last one.
                    firstFilter = filters.lastOrNull()?.let(PageFilter::of) ?: defaultFilter,
                    busy = busy,
                    problem = problem,
                    onRetake = if (!fromCamera || isSheet) null else {
                        {
                            drop()
                            openCamera()
                        }
                    },
                    onLeaveOut = if (fromCamera || isSheet || total < 2) null else {
                        {
                            drop()
                            if (photos.isEmpty()) finish()
                        }
                    },
                    // From a large sheet it goes back to its parts.
                    onCancel = { if (!busy) if (isSheet) drop() else finish() },
                    // An ID has no more sides than two.
                    onAnother = if (fromCamera && !isSheet && !(card && pages.isNotEmpty())) { shape, filter, hidden -> keep(shape, filter, hidden, another = true) } else null,
                    anotherLabel = if (card) "Scan the back" else "Add page",
                    anotherFirst = card,
                    doneLabel = if (photos.size > 1) "Next photo" else if (card && pages.isEmpty()) "Front only" else "Save",
                    onDone = { shape, filter, hidden -> keep(shape, filter, hidden, another = false) },
                    around = if (isSheet) around else null,
                    flattenAtFirst = !isSheet,
                )
            }
        }
        isSheet -> {
            {
                fun remove(gone: List<String>) {
                    problem = null
                    gone.forEach { File(it).delete() }
                    parts = parts - gone.toSet()
                }

                fun join() {
                    if (busy) return
                    busy = true
                    problem = null
                    scope.launch {
                        val joined = files.newCameraFile()
                        try {
                            around = withContext(Dispatchers.Default) { SheetWork.join(bench.sheet, joined) }
                            photos = listOf(joined.path)
                        } catch (e: CancellationException) {
                            joined.delete()
                            throw e
                        } catch (e: Exception) {
                            joined.delete()
                            problem = e.reason()
                        } finally {
                            busy = false
                        }
                    }
                }
                LargeSheetScreen(
                    bench, parts,
                    joining = busy,
                    problem = problem,
                    onTake = { if (!taps.tooSoon()) openCamera() },
                    onChoose = { if (!taps.tooSoon()) openGallery() },
                    onRemove = { remove(listOf(it)) },
                    onUnreadable = { unreadable ->
                        remove(unreadable)
                        problem = if (unreadable.size == 1) "A photo can't be read, so it was left out." else "${unreadable.size} photos can't be read, so they were left out."
                    },
                    onJoin = ::join,
                    onCancel = ::finish,
                )
            }
        }
        else -> null
    }
    return PhotoScanner(::takePhoto, ::takeCard, ::takeSheet, ::importPhotos, screen)
}

private const val MAX_PHOTOS = 50
