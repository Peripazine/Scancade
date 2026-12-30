package com.scancade.scanner.ui.sign

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.sign.Stamp
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.MaskEditor
import com.scancade.scanner.ui.capture.rememberCamera
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A new signature, drawn with a finger or lifted off a photo of paper; a new stamp only off a photo. It is saved, and handed on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewSignatureScreen(kind: MarkKind, onDone: (SavedMark) -> Unit, onCancel: () -> Unit) {
    val container = appContainer()
    val files = container.files
    val scope = rememberCoroutineScope()
    val draws = kind == MarkKind.SIGNATURE
    val drawing = rememberSaveable(saver = Drawing.Saver) { Drawing() }
    var rgb by rememberSaveable { mutableStateOf<Int?>(if (draws) Stamp.BLACK else null) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf(!draws) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    /** What is written in the photo, and what of it is left out. */
    var ink by remember { mutableStateOf<Pixels?>(null) }
    var without by remember { mutableStateOf<PageMask?>(null) }

    fun drop() {
        photo?.let { File(it).delete() }
        photo = null
        ink = null
        without = null
    }

    LaunchedEffect(photo) {
        val path = photo ?: return@LaunchedEffect
        if (ink != null) return@LaunchedEffect
        problem = null
        try {
            val found = withContext(Dispatchers.Default) { SignWork.inkOf(path) }
            if (found == null) {
                problem = "Nothing written was found in this photo. Take it closely and in good light, on plain white paper."
                drop()
                if (!draws) asking = true
            } else {
                ink = found
                without = PageMask(found.w / 3, found.h / 3)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.reason()
            drop()
            if (!draws) asking = true
        }
    }

    fun use(path: String) {
        drop()
        rgb = null
        photo = path
    }
    val camera = rememberCamera(onPhoto = { if (it != null) use(it) else if (!draws && photo == null) onCancel() }, onError = { problem = it })
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) {
            if (!draws && photo == null) onCancel()
        } else scope.launch {
            val file = files.newCameraFile()
            try {
                withContext(Dispatchers.IO) { files.copyIn(uri, file) }
                use(file.path)
            } catch (e: CancellationException) {
                file.delete()
                throw e
            } catch (e: Exception) {
                file.delete()
                problem = e.reason()
            }
        }
    }

    fun back() {
        if (photo != null && draws) {
            drop()
            rgb = Stamp.BLACK
        } else {
            drop()
            onCancel()
        }
    }

    fun save() {
        if (busy) return
        busy = true
        problem = null
        val found = ink
        val left = without
        val strokes = drawing.strokes.toList()
        val colour = rgb
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    val picture = if (found != null) InkPicker.trimmed(found, left)?.inInk(colour) else Pen.picture(strokes, colour ?: Stamp.BLACK)
                    picture?.let { container.shelf.add(kind, container.shelf.freeName(kind), it) }
                }
                if (saved == null) problem = "Nothing is left to save." else {
                    drop()
                    onDone(saved)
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

    BackHandler { if (!busy) back() }
    val screen = LocalConfiguration.current
    val isTight = screen.screenWidthDp / screen.fontScale < 340
    Column(Modifier.fillMaxSize()) {
        val fromPhoto = photo != null || !draws
        PixelTopBar(if (draws) "New signature" else "New stamp", { if (!busy) back() }, busy = busy) {
            if (!fromPhoto) PixelIconButton(PixelIcons.Undo, "Undo", drawing::undo, enabled = !drawing.isEmpty)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val found = ink
            val left = without
            when {
                // Wide like the line on a form, however tall the phone is.
                !fromPhoto -> SignaturePad(
                    drawing, rgb ?: Stamp.BLACK, "Sign here with your finger",
                    Modifier.fillMaxWidth().height(minOf(maxHeight, maxWidth * 0.8f)).systemGestureExclusion(),
                )
                found != null && left != null -> {
                    val shown = remember(found, rgb) { InkPicker.onPaper(found.inInk(rgb)).let { pixelsToImage(it.argb, it.w, it.h) } }
                    MaskEditor(
                        picture = shown,
                        description = "What was found in the photo",
                        mask = left,
                        marks = true,
                        onPainted = { without = it },
                        onTouch = { x, y, radius ->
                            val at = left[(x * left.w).toInt().coerceIn(0, left.w - 1), (y * left.h).toInt().coerceIn(0, left.h - 1)]
                            without = left.stroke(x * left.w, y * left.h, x * left.w, y * left.h, radius, erase = at)
                        },
                        modifier = Modifier.fillMaxSize(),
                        area = Modifier.systemGestureExclusion(),
                    )
                }
                photo != null -> PixelLoading()
                else -> Box(Modifier.fillMaxSize())
            }
        }
        PixelDeck {
            val hint = when {
                !fromPhoto && screen.screenWidthDp > screen.screenHeightDp -> "It is saved on this phone only."
                !fromPhoto -> "It is saved on this phone only. Turn the phone sideways for more room."
                ink == null -> "Looking for what is written…"
                else -> "Paint over what doesn't belong to it. Two fingers zoom."
            }
            Text(problem ?: hint, style = MaterialTheme.typography.bodySmall, color = if (problem != null) Px.Coral else Px.Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { InkChips(rgb, { rgb = it }, withOwn = fromPhoto) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton(
                    if (fromPhoto) "Other photo" else if (isTight) "Photo" else "From a photo", { asking = true }, Modifier.weight(1.4f),
                    icon = PixelIcons.Photos.takeIf { !isTight }, kind = ButtonKind.SECONDARY, enabled = !busy,
                )
                PixelButton("Save", ::save, Modifier.weight(1f), icon = PixelIcons.Check.takeIf { !isTight }, enabled = !busy && if (fromPhoto) ink != null else !drawing.isEmpty)
            }
        }
    }

    if (asking) PixelDialog(
        title = if (draws) "Signature from a photo" else "Stamp from a photo",
        onDismiss = {
            asking = false
            if (!draws && photo == null) onCancel()
        },
        icon = PixelIcons.Photos,
        buttons = {
            PixelButton("Gallery", {
                asking = false
                try {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (e: ActivityNotFoundException) {
                    problem = "No gallery app was found on this phone."
                }
            }, Modifier.weight(1f), icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY)
            PixelButton("Camera", { asking = false; camera() }, Modifier.weight(1f), icon = PixelIcons.Camera)
        },
    ) {
        Text(
            if (draws) "Sign on plain white paper and take a photo of it from close by. Scancade takes away the paper and keeps only the ink."
            else "Stamp plain white paper and take a photo of it from close by. Scancade takes away the paper and keeps only the stamp.",
            style = MaterialTheme.typography.bodyLarge,
        )
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Px.Coral) }
    }
}
