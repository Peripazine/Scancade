package com.scancade.scanner.ui.capture

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.SystemClock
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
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
    val importPhotos: () -> Unit,
    /** While photos are being turned into pages, the screen to show instead of the caller's own. */
    val screen: (@Composable () -> Unit)?,
)

/**
 * Turns photos into pages: new ones from the phone's own camera app (so a good camera is used at
 * its full resolution, and this app needs no camera permission), or ones taken earlier.
 *
 * Camera apps need a lot of memory, so Android may close this app while one is open. Everything
 * needed to carry on afterwards is therefore kept as saved state.
 */
@Composable
fun rememberPhotoScanner(onScanned: (List<ScannedPage>) -> Unit, onError: (String) -> Unit): PhotoScanner {
    val context = LocalContext.current
    val container = appContainer()
    val files = container.files
    val scope = rememberCoroutineScope()
    val currentOnScanned by rememberUpdatedState(onScanned)
    val currentOnError by rememberUpdatedState(onError)

    /** The file the camera app is writing to. */
    var awaited by rememberSaveable { mutableStateOf<String?>(null) }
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
    var busy by remember { mutableStateOf(false) }
    var lastLaunch by remember { mutableLongStateOf(0L) }
    var problem by remember { mutableStateOf<String?>(null) }

    /** Hands over the pages finished so far, so stopping early never throws away earlier ones. */
    fun finish() {
        photos.forEach { File(it).delete() }
        photos = emptyList()
        problem = null
        val done = pages.indices.map { i -> ScannedPage(Uri.fromFile(File(pages[i])), PageFilter.of(filters[i]), PageEdges.parse(edges[i])) }
        pages = emptyList()
        filters = emptyList()
        edges = emptyList()
        if (done.isNotEmpty()) currentOnScanned(done)
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val path = awaited
        awaited = null
        if (path != null && taken && File(path).length() > 0) {
            fromCamera = true
            photos = listOf(path)
        } else {
            path?.let { File(it).delete() }
            finish()
        }
    }

    /** The camera and gallery take a moment to open; a second tap in that time must not open them twice. */
    fun justLaunched(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunch < 1000) return true
        lastLaunch = now
        return false
    }

    fun openCamera() {
        val file = files.newCameraFile()
        awaited = file.path
        try {
            camera.launch(ShareUtil.uriFor(context, file))
        } catch (e: ActivityNotFoundException) {
            awaited = null
            finish()
            currentOnError("No camera app was found on this phone.")
        } catch (e: SecurityException) {
            awaited = null
            finish()
            currentOnError("The camera app could not be opened.")
        }
    }

    fun takePhoto() {
        if (!justLaunched()) openCamera()
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        picked = uris.map { it.toString() }
    }

    fun importPhotos() {
        if (justLaunched()) return
        try {
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            currentOnError("No gallery app was found on this phone.")
        }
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
        fromCamera = false
        total = copied.size
        photos = copied
        picked = emptyList()
    }

    val shown = photos.firstOrNull()
    val screen: (@Composable () -> Unit)? = when {
        picked.isNotEmpty() -> {
            {
                BackHandler { picked = emptyList() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
            }
        }
        shown != null -> {
            {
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
                    title = if (fromCamera) "Page ${pages.size + 1}" else "Photo ${total - photos.size + 1} of $total",
                    // The next page of a document most likely wants the same filter as the last one.
                    firstFilter = filters.lastOrNull()?.let(PageFilter::of) ?: defaultFilter,
                    busy = busy,
                    problem = problem,
                    skipLabel = if (fromCamera) "Retake" else "Skip",
                    onSkip = {
                        File(shown).delete()
                        photos = photos.drop(1)
                        problem = null
                        when {
                            fromCamera -> openCamera()
                            photos.isEmpty() -> finish()
                        }
                    },
                    onCancel = { if (!busy) finish() },
                    onAnother = if (fromCamera) { shape, filter, hidden -> keep(shape, filter, hidden, another = true) } else null,
                    doneLabel = if (photos.size > 1) "Next photo" else "Save",
                    onDone = { shape, filter, hidden -> keep(shape, filter, hidden, another = false) },
                )
            }
        }
        else -> null
    }
    return PhotoScanner(::takePhoto, ::importPhotos, screen)
}

private const val MAX_PHOTOS = 50
