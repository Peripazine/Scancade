package com.scancade.scanner.ui.idphoto

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ui.HandleEvents
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.NO_CAMERA
import com.scancade.scanner.ui.capture.OneTap
import com.scancade.scanner.ui.capture.rememberCamera
import com.scancade.scanner.ui.capture.rememberCameraPermission
import com.scancade.scanner.ui.document.TransferDialog
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.rememberDownload
import com.scancade.scanner.ui.scanPairingQr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.min

private val frameSaver = listSaver<PhotoFrame?, Float>(
    save = { frame -> frame?.let { listOf(it.x, it.y, it.side, it.turns.toFloat()) }.orEmpty() },
    restore = { numbers -> if (numbers.size == 4) PhotoFrame(numbers[0], numbers[1], numbers[2], numbers[3].toInt()) else null },
)

/** The photo at [path] at screen size, as it is seen after so many [turns], and how many pixels it really has that way round. */
internal class PhotoView(val path: String, val turns: Int, val picture: Bitmap, val width: Int, val height: Int)

/** One photo becomes a print sheet, in three steps: take or choose it, frame the head, and pick sizes, pieces and paper. */
@Composable
fun IdPhotoScreen(onBack: () -> Unit) {
    val container = appContainer()
    val vm: IdPhotoViewModel = viewModel { IdPhotoViewModel(container) }
    val plan by vm.plan.collectAsStateWithLifecycle()
    val paired by vm.pairedComputer.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val transfer by vm.computer.state.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val showMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    HandleEvents(vm.messages, showMessage)
    HandleEvents(vm.share) { result -> ShareUtil.shareFiles(context, result.files, result.mime, "Share print sheet") }

    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    /** A photo chosen from the gallery, not copied into the app yet. */
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var frame by rememberSaveable(stateSaver = frameSaver) { mutableStateOf<PhotoFrame?>(null) }
    /** Quarter turns to the right that bring the photo upright. */
    var turns by rememberSaveable { mutableIntStateOf(0) }
    var framed by rememberSaveable { mutableStateOf(false) }
    /** The camera is open, and whether the photo was taken with its outline. */
    var taking by rememberSaveable { mutableStateOf(false) }
    var outlined by rememberSaveable { mutableStateOf(false) }

    fun use(path: String?) {
        photo?.takeIf { it != path }?.let { File(it).delete() }
        photo = path
        turns = 0
        frame = null
        framed = false
        outlined = false
    }

    val taps = remember { OneTap() }
    val openCamera = rememberCameraPermission(onAllowed = { taking = true }, onRefused = { showMessage(NO_CAMERA) })
    val openCameraApp = rememberCamera(onPhoto = { if (it != null) use(it) }, onError = showMessage)
    val download = rememberDownload(showMessage)
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> picked = uri?.toString() }
    LaunchedEffect(picked) {
        val uri = picked ?: return@LaunchedEffect
        val file = container.files.newCameraFile()
        try {
            withContext(Dispatchers.IO) { container.files.copyIn(Uri.parse(uri), file) }
            use(file.path)
        } catch (e: CancellationException) {
            file.delete()
            throw e
        } catch (e: Exception) {
            showMessage("The photo could not be opened. ${e.reason()}")
        }
        picked = null
    }

    fun unusable(e: Exception) {
        showMessage("The photo could not be opened. ${e.reason()}")
        use(null)
    }

    /** The photo as it was taken. */
    var upright by remember { mutableStateOf<PhotoView?>(null) }
    LaunchedEffect(photo) {
        upright = null
        val path = photo ?: return@LaunchedEffect
        try {
            upright = withContext(Dispatchers.IO) {
                val (w, h) = ImageProcessor.uprightSizeOf(path) ?: throw IOException("Take or choose it again.")
                if (min(w, h) < PhotoFrame.TOO_SMALL) throw IOException("It is too small to print.")
                PhotoView(path, 0, ImageProcessor.flatten(path, Corners.WHOLE, VIEW_DIM), w, h)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unusable(e)
        }
    }
    /** The same after the turns made so far. */
    var view by remember { mutableStateOf<PhotoView?>(null) }
    LaunchedEffect(upright, turns) {
        val from = upright
        try {
            view = when {
                from == null || turns == 0 -> from
                else -> withContext(Dispatchers.Default) {
                    val turned = ImageProcessor.rotate(from.picture, 90f * turns)
                    if (turns % 2 == 0) PhotoView(from.path, turns, turned, from.width, from.height) else PhotoView(from.path, turns, turned, from.height, from.width)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unusable(e)
        }
    }
    val seen = view?.takeIf { it.path == photo && it.turns == turns }

    LaunchedEffect(seen) {
        if (seen == null || frame != null) return@LaunchedEffect
        // Finding the face only saves some dragging, so whatever goes wrong with it doesn't matter.
        val eyes = withContext(Dispatchers.Default) { runCatching { container.faces.find(seen.picture) }.getOrNull() }
        // Without one, it should be where the outline was.
        frame = if (eyes == null && outlined && seen.turns == 0) PhotoFrame.OUTLINE.inside(seen.width, seen.height)
        else PhotoFrame.around(eyes, seen.width, seen.height, seen.turns)
    }

    val working = busy || picked != null
    fun back() {
        when {
            busy -> vm.stop()
            framed -> framed = false
            photo != null -> use(null)
            else -> onBack()
        }
    }
    BackHandler(enabled = photo != null) { back() }

    if (taking) PortraitCamera(
        onPhoto = { path, guided ->
            taking = false
            use(path)
            outlined = guided
        },
        onClose = { taking = false },
        // The phone's own camera app may still get along with it.
        onProblem = {
            taking = false
            openCameraApp()
        },
    ) else Scaffold(
        containerColor = Color.Transparent,
        // The bars at the top and bottom already keep clear of the phone's own.
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal),
        topBar = {
            PixelTopBar(if (photo == null) "ID photos" else if (!framed) "Frame the head" else "Print sheet", { back() }, busy = working) {
                if (photo != null && !framed) {
                    // The head is somewhere else then, so it is looked for again.
                    PixelIconButton(PixelIcons.Rotate, "Rotate", { turns = (turns + 1) % 4; frame = null }, enabled = seen != null && frame != null)
                }
            }
        },
        bottomBar = {
            if (photo == null) PixelDeck {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PixelButton(
                        "Choose photo",
                        {
                            if (!taps.tooSoon()) try {
                                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } catch (e: ActivityNotFoundException) {
                                showMessage("No gallery app was found on this phone.")
                            }
                        },
                        Modifier.weight(1f),
                        icon = PixelIcons.Photos,
                        kind = ButtonKind.SECONDARY,
                        enabled = !working,
                    )
                    PixelButton("Take photo", { if (!taps.tooSoon()) openCamera() }, Modifier.weight(1f), icon = PixelIcons.Camera, enabled = !working)
                }
            }
        },
        // The print sheet has buttons at the bottom, and shows them above those.
        snackbarHost = { if (photo == null || !framed || frame == null) SnackbarHost(snackbar) },
    ) { padding ->
        val path = photo
        val current = frame
        when {
            path == null -> Welcome(Modifier.padding(padding))
            !framed -> FrameStep(seen, current, onMove = { change -> frame = frame?.let(change) }, onNext = { framed = true }, modifier = Modifier.padding(padding))
            current != null -> SheetStep(
                view = seen,
                frame = current,
                plan = plan,
                paired = paired,
                enabled = !working,
                onPlan = vm::setPlan,
                onShare = { format -> vm.share(path, current, format) },
                onDownload = { format -> download { vm.download(path, current, format) } },
                onSend = { format, info -> vm.send(path, current, format, info) },
                onScanQr = { format -> scanPairingQr(context, onResult = { vm.onPairingScanned(it, path, current, format) }, onError = showMessage) },
                onForget = vm.computer::forgetComputer,
                messages = { SnackbarHost(snackbar) },
                modifier = Modifier.padding(padding),
            )
        }
    }
    TransferDialog(state = transfer, onCancel = vm.computer::cancel, onDismiss = vm.computer::dismiss)
}

@Composable
private fun Welcome(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PixelPanel(border = Px.Yellow) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelIcon(PixelIcons.Portrait, contentDescription = null, tint = Px.Yellow, size = 48.dp)
                Text(
                    "Turn one photo into a sheet of 1×1, 2×2, passport or wallet photos that prints in the right size.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        PixelPanel {
            Text("For a good ID photo", style = MaterialTheme.typography.titleMedium)
            for (tip in listOf(
                "Stand in front of a plain, light wall.",
                "Face a window, so that there are no shadows.",
                "Look straight into the camera, with the shoulders in the picture.",
                "Hold the phone at eye level with your arm stretched out. It looks even better if someone else takes the photo from two steps away: tap Flip for the camera on the back.",
            )) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Teal, size = 16.dp)
                    Text(tip, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text(
            "Your photo stays on this phone. It is not added to your scans, and Scancade deletes its copy afterwards.",
            style = MaterialTheme.typography.bodySmall,
            color = Px.Muted,
        )
    }
}

/** Enough to see whether the frame is right, and to find a face in. */
private const val VIEW_DIM = 1400
