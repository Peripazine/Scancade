package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.Prefs
import com.scancade.scanner.desktop.camera.CameraSession
import com.scancade.scanner.desktop.camera.CameraState
import com.scancade.scanner.desktop.camera.Cameras
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ui.capture.PageOutline
import com.scancade.scanner.ui.capture.shownIn
import com.scancade.scanner.ui.idphoto.FrameGuide
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.roundToInt

/** What the camera is opened for. */
enum class CameraUse(val title: String) {
    PAGES("Camera"),
    CARD("ID front and back"),
    PORTRAIT("ID photo"),
}

class CameraActions(
    /** Leaves without the photos. The screen has already asked, if there were any. */
    val leave: () -> Unit = {},
    val done: (List<Path>) -> Unit = {},
    /** Pictures that are on this computer already, in place of the camera. */
    val choosePictures: () -> Unit = {},
    /** Where Windows lets programs use the camera. */
    val openCameraSettings: () -> Unit = {},
    val remember: ((Prefs) -> Prefs) -> Unit = {},
)

/**
 * What the camera sees, with the corners of the page or an outline for the head on it, and beside it the cameras of
 * this computer. Photos go into the files that [newPhoto] names.
 */
@Composable
fun CameraScreen(use: CameraUse, cameras: Cameras, prefs: Prefs, newPhoto: () -> Path, actions: CameraActions) {
    val session = remember { CameraSession(cameras, prefs.camera, watching = use != CameraUse.PORTRAIT && prefs.showCorners) }
    DisposableEffect(session) { onDispose { session.close() } }
    val state by session.state.collectAsState()
    val list by session.list.collectAsState()
    val used by session.used.collectAsState()
    val photos = remember { mutableStateListOf<Path>() }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isOn = state is CameraState.On

    fun take() {
        if (busy || !isOn) return
        busy = true
        problem = null
        scope.launch {
            val file = newPhoto()
            try {
                session.take(file)
                photos.add(file)
                if (use == CameraUse.PORTRAIT || (use == CameraUse.CARD && photos.size == 2)) actions.done(photos.toList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { runCatching { Files.deleteIfExists(file) } }
                problem = e.message ?: "The photo couldn't be taken. Try again."
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        PixelTopBar(use.title, { if (photos.isEmpty()) actions.leave() else leaving = true }) {
            PixelButton(if (use == CameraUse.PORTRAIT) "Choose photo" else "Choose pictures", actions.choosePictures, icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY, enabled = !busy && photos.isEmpty())
        }
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night).padding(12.dp), contentAlignment = Alignment.Center) {
                when (val now = state) {
                    is CameraState.On -> {
                        LiveView(session, mirrored = use == CameraUse.PORTRAIT)
                        if (use == CameraUse.PORTRAIT) {
                            if (prefs.showGuide) FrameGuide(now.width / now.height.toFloat(), Modifier.fillMaxSize())
                        } else {
                            PageOutline(session.page.collectAsState(), Modifier.fillMaxSize())
                        }
                    }
                    CameraState.Starting -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PixelLoading()
                        Text("Starting the camera…", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
                    }
                    CameraState.None -> Message(PixelIcons.Camera, Px.Yellow, "No camera found", "Plug in a USB camera, and it appears here by itself. Phones and tablets can send their photos with the Scancade app.")
                    is CameraState.Failed -> Message(PixelIcons.Warning, Px.Coral, "The camera isn't available", now.reason) {
                        if (now.notAllowed) PixelButton("Open Windows' settings", actions.openCameraSettings, icon = PixelIcons.Gear)
                    }
                }
            }
            Column(Modifier.width(320.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PixelPanel(border = Px.Yellow) {
                        val (what, how) = whatToDo(use, photos.size, prefs)
                        Text(what, style = MaterialTheme.typography.titleMedium)
                        Text(how, style = MaterialTheme.typography.bodyMedium)
                    }
                    problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Px.Coral) }
                    if (photos.isNotEmpty() && use != CameraUse.PORTRAIT) LastPhoto(photos.last(), photos.size, use, enabled = !busy) { photos.removeAt(photos.lastIndex) }
                    if (use == CameraUse.PORTRAIT) {
                        PixelSwitchRow("Frame guide", "An outline for the head and shoulders", prefs.showGuide, { on -> actions.remember { it.copy(showGuide = on) } })
                    } else {
                        PixelSwitchRow("Show the corners", "Draws them on the ${if (use == CameraUse.CARD) "ID" else "page"} as soon as it is seen", prefs.showCorners, { on ->
                            session.watch(on)
                            actions.remember { it.copy(showCorners = on) }
                        })
                    }
                    val found = list.orEmpty()
                    if (found.isNotEmpty()) {
                        Text("Camera", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                        for (camera in found) {
                            PixelChip(
                                camera.name,
                                selected = camera.id == used?.id,
                                onClick = {
                                    session.choose(camera)
                                    actions.remember { it.copy(camera = camera.id) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy,
                                icon = PixelIcons.Camera,
                            )
                        }
                    }
                }
                if (photos.isNotEmpty() && use != CameraUse.PORTRAIT) {
                    PixelButton(
                        if (use == CameraUse.CARD) "Front only" else "Done with ${plural(photos.size, "photo")}", { actions.done(photos.toList()) },
                        Modifier.fillMaxWidth(), icon = PixelIcons.Check, kind = ButtonKind.SECONDARY, enabled = !busy,
                    )
                }
                PixelButton("Take photo", ::take, Modifier.fillMaxWidth(), icon = PixelIcons.Camera, enabled = isOn && !busy)
            }
        }
    }

    if (leaving) PixelDialog(
        title = "Leave without ${if (photos.size == 1) "this photo" else "these photos"}?",
        onDismiss = { leaving = false },
        icon = PixelIcons.Warning,
        iconTint = Px.Coral,
        border = Px.Coral,
        modifier = Modifier.widthIn(max = 460.dp),
        buttons = {
            PixelButton("Stay", { leaving = false }, kind = ButtonKind.SECONDARY)
            PixelButton("Leave", { leaving = false; actions.leave() }, kind = ButtonKind.DANGER)
        },
    ) {
        Text("${plural(photos.size, "photo")} you took will be deleted.", style = MaterialTheme.typography.bodyLarge)
    }
}

private fun whatToDo(use: CameraUse, taken: Int, prefs: Prefs): Pair<String, String> = when (use) {
    CameraUse.PAGES -> (if (taken == 0) "Show the page to the camera" else "Page ${taken + 1}") to "Hold it flat and still, with light on it. The edges are cut off afterwards, and you can move the corners yourself."
    CameraUse.CARD -> (if (taken == 0) "Front of the ID" else "Back of the ID") to
        "Hold the ID close to the camera, on a plain, dark background if you can. " + if (taken == 0) "The back comes next." else "Turn it over, and take the second photo."
    CameraUse.PORTRAIT -> "Look into the camera" to
        (if (prefs.showGuide) "Fit your head and shoulders into the outline. " else "Keep your shoulders in the picture. ") + "A plain, light wall behind you and light from the front look best."
}

/** Like a mirror if [mirrored]: moving to the left goes to the left. The photos themselves never are. */
@Composable
private fun LiveView(session: CameraSession, mirrored: Boolean) {
    val picture = session.picture.collectAsState()
    // It changes many times a second. On a layer of its own, the rest of the window isn't drawn anew each time.
    Canvas(Modifier.fillMaxSize().graphicsLayer().semantics { contentDescription = "What the camera sees" }) {
        val shown = picture.value ?: return@Canvas
        val place = shownIn(size, shown.image.width / shown.image.height.toFloat())
        scale(if (mirrored) -1f else 1f, 1f, place.center) {
            drawImage(
                shown.image,
                dstOffset = IntOffset(place.left.roundToInt(), place.top.roundToInt()),
                dstSize = IntSize(place.width.roundToInt(), place.height.roundToInt()),
            )
        }
        session.drawn(shown)
    }
}

@Composable
private fun Message(icon: Sprite, tint: Color, title: String, text: String, more: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.widthIn(max = 420.dp).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PixelIcon(icon, contentDescription = null, tint = tint, size = 48.dp)
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        more()
    }
}

@Composable
private fun LastPhoto(photo: Path, count: Int, use: CameraUse, enabled: Boolean, onRemove: () -> Unit) {
    val small by produceState<ImageBitmap?>(null, photo) {
        value = null
        value = withContext(Dispatchers.Default) { runCatching { ImageProcessor.decode(photo, 300).toImageBitmap() }.getOrNull() }
    }
    PixelPanel {
        Text(if (use == CameraUse.CARD) "The front" else "${plural(count, "photo")} taken", style = MaterialTheme.typography.labelLarge, color = Px.Teal)
        Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.CenterStart) {
            small?.let { Image(it, "The last photo", Modifier.fillMaxHeight(), contentScale = ContentScale.Fit) }
        }
        PixelButton("Remove it", onRemove, icon = PixelIcons.Trash, kind = ButtonKind.SECONDARY, enabled = enabled)
    }
}
