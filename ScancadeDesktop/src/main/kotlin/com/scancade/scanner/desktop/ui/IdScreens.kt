package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.idphoto.part
import com.scancade.scanner.desktop.windows.FaceFinder
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.Sheet
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.fitting
import com.scancade.scanner.ui.idphoto.CountRow
import com.scancade.scanner.ui.idphoto.SheetPreview
import com.scancade.scanner.ui.idphoto.frameSide
import com.scancade.scanner.ui.idphoto.photoInFrame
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
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The two things that can be made of IDs, each from the camera or from pictures on this computer. */
@Composable
fun IdDialog(onCamera: (CameraUse) -> Unit, onPictures: (CameraUse) -> Unit, onCancel: () -> Unit) {
    PixelDialog(
        title = "IDs and ID photos",
        onDismiss = onCancel,
        icon = PixelIcons.IdCard,
        modifier = Modifier.widthIn(max = 560.dp),
        buttons = { PixelButton("Cancel", onCancel, kind = ButtonKind.SECONDARY) },
    ) {
        IdChoice(PixelIcons.Portrait, "ID photos", "A sheet of 1×1, 2×2, passport or wallet photos that prints in the right size", CameraUse.PORTRAIT, "Choose photo", onCamera, onPictures)
        IdChoice(PixelIcons.IdCard, "ID front and back", "Both sides of a card in their real size, ready to print", CameraUse.CARD, "Choose pictures", onCamera, onPictures)
    }
}

@Composable
private fun IdChoice(icon: Sprite, title: String, about: String, use: CameraUse, choose: String, onCamera: (CameraUse) -> Unit, onPictures: (CameraUse) -> Unit) {
    PixelPanel(fill = Px.Night) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(icon, contentDescription = null, tint = Px.Yellow, size = 36.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(about, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelButton(if (use == CameraUse.PORTRAIT) "Take photo" else "Use camera", { onCamera(use) }, icon = PixelIcons.Camera)
            PixelButton(choose, { onPictures(use) }, icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY)
        }
    }
}

/** A photo at screen size, as it is seen after so many [turns], and how many pixels it really has that way round. */
private class PhotoView(val raster: Raster, val turns: Int, val width: Int, val height: Int) {
    val image: ImageBitmap = raster.toImageBitmap()
}

class IdPhotoActions(
    val back: () -> Unit = {},
    val setPlan: (SheetPlan) -> Unit = {},
    val save: (PhotoFrame, SaveFormat) -> Unit = { _, _ -> },
)

/** One [photo] becomes a print sheet, as on the phone: first the head is framed, then sizes, pieces and paper are chosen. */
@Composable
fun IdPhotoScreen(
    photo: Path,
    /** It was taken with the outline, so without a face to go by the head should be where that was. */
    outlined: Boolean,
    plan: SheetPlan,
    faces: FaceFinder,
    folder: Path,
    saving: Boolean,
    problem: String?,
    actions: IdPhotoActions,
    startFramed: Boolean = false,
) {
    var frame by remember(photo) { mutableStateOf<PhotoFrame?>(null) }
    var turns by remember(photo) { mutableIntStateOf(0) }
    var framed by remember(photo) { mutableStateOf(startFramed) }
    var unusable by remember(photo) { mutableStateOf<String?>(null) }
    var view by remember(photo) { mutableStateOf<PhotoView?>(null) }
    LaunchedEffect(photo, turns) {
        try {
            view = withContext(Dispatchers.Default) {
                val (w, h) = ImageProcessor.sizeOf(photo) ?: throw IOException("This photo can't be opened. Choose another one.")
                if (min(w, h) < PhotoFrame.TOO_SMALL) throw IOException("This photo is too small to print. Choose a larger one.")
                val turned = ImageProcessor.rotate(ImageProcessor.decode(photo, VIEW_DIM), turns)
                if (turns % 2 == 0) PhotoView(turned, turns, w, h) else PhotoView(turned, turns, h, w)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unusable = e.message ?: "This photo can't be opened. Choose another one."
        }
    }
    val seen = view?.takeIf { it.turns == turns }
    LaunchedEffect(seen) {
        if (seen == null || frame != null) return@LaunchedEffect
        // Finding the face only saves some dragging, so whatever goes wrong with it doesn't matter.
        val eyes = withContext(Dispatchers.Default) { runCatching { faces.find(seen.raster) }.getOrNull() }
        frame = if (eyes == null && outlined && turns == 0) PhotoFrame.OUTLINE.inside(seen.width, seen.height)
        else PhotoFrame.around(eyes, seen.width, seen.height, seen.turns)
    }

    Column(Modifier.fillMaxSize()) {
        PixelTopBar(if (framed) "Print sheet" else "Frame the head", { if (saving) Unit else if (framed) framed = false else actions.back() }, busy = saving)
        val current = frame
        when {
            unusable != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                PixelPanel(Modifier.widthIn(max = 460.dp), border = Px.Coral) {
                    Text(unusable!!, style = MaterialTheme.typography.bodyLarge)
                    PixelButton("Back", actions.back, icon = PixelIcons.Back)
                }
            }
            seen == null || current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
            !framed -> FrameStep(seen, current, onMove = { change -> frame = frame?.let(change) }, onTurn = { turns = (turns + 1) % 4; frame = null }, onNext = { framed = true })
            else -> SheetStep(seen, current, plan, folder, !saving, problem, actions)
        }
    }
}

/** The photo is moved and zoomed under a frame that stays where it is, until the head fills the oval. */
@Composable
private fun FrameStep(view: PhotoView, frame: PhotoFrame, onMove: ((PhotoFrame) -> PhotoFrame) -> Unit, onTurn: () -> Unit, onNext: () -> Unit) {
    val currentOnMove by rememberUpdatedState(onMove)
    fun zoom(by: Float, spot: Offset = Offset.Zero) = currentOnMove { it.moved(0f, 0f, by, spot.x, spot.y, view.width, view.height) }
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Canvas(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pixelPanel(fill = Px.Night)
                .padding(4.dp)
                .clipToBounds()
                .pointerHoverIcon(PointerIcon.Hand)
                .semantics { contentDescription = "Your photo in the frame" }
                .pointerInput(view) {
                    detectDragGestures { change, moved ->
                        change.consume()
                        val side = frameSide(size.width.toFloat(), size.height.toFloat())
                        if (side > 0f) currentOnMove { it.moved(moved.x / side, moved.y / side, 1f, 0f, 0f, view.width, view.height) }
                    }
                }
                .pointerInput(view) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type != PointerEventType.Scroll) continue
                            val wheel = event.changes.first()
                            val side = frameSide(size.width.toFloat(), size.height.toFloat())
                            if (side > 0f) zoom(1.1f.pow(-wheel.scrollDelta.y), (wheel.position - Offset(size.width / 2f, size.height / 2f)) / side)
                            wheel.consume()
                        }
                    }
                },
        ) { photoInFrame(view.image, view.width, view.height, frame) }
        Column(Modifier.width(320.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PixelPanel(border = Px.Yellow) {
                    Text("Fit the head into the oval", style = MaterialTheme.typography.titleMedium)
                    Text("Drag the photo, and turn the mouse wheel to zoom. Passport and wallet photos show what is between the dashed lines.", style = MaterialTheme.typography.bodyMedium)
                }
                if (frame.pixels(view.width, view.height) < PhotoFrame.SHARP_ENOUGH) {
                    Text("The head is small in this photo, so prints may look blurry. A photo from closer by is better.", style = MaterialTheme.typography.bodyMedium, color = Px.Yellow)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PixelButton("Larger", { zoom(1.1f) }, Modifier.weight(1f), icon = PixelIcons.Plus, kind = ButtonKind.SECONDARY)
                    PixelButton("Smaller", { zoom(1 / 1.1f) }, Modifier.weight(1f), icon = PixelIcons.Minus, kind = ButtonKind.SECONDARY)
                }
                PixelButton("Rotate", onTurn, Modifier.fillMaxWidth(), icon = PixelIcons.Rotate, kind = ButtonKind.SECONDARY)
            }
            PixelButton("Next", onNext, Modifier.fillMaxWidth(), icon = PixelIcons.Check)
        }
    }
}

/** How many pieces of each size, on which paper; the sheet beside it shows it at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetStep(view: PhotoView, frame: PhotoFrame, plan: SheetPlan, folder: Path, enabled: Boolean, problem: String?, actions: IdPhotoActions) {
    var format by remember { mutableStateOf(SaveFormat.PDF) }
    /** The size that was changed last: the rest of the sheet can be filled up with it. */
    var filler by remember { mutableStateOf(PhotoSize.TWO) }
    val sheets = remember(plan) { plan.sheets() }
    /** How many sheets it would take without a border, if that is fewer. */
    val withoutBorder = remember(plan) { plan.copy(toTheEdge = true).sheets().size.takeIf { it < sheets.size } }
    val filled = remember(plan, filler) { plan.filledUp(filler) }
    var head by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(view, frame) { head = withContext(Dispatchers.Default) { runCatching { headOf(view, frame) }.getOrNull() } }
    val photos = if (plan.total == 1) "1 photo" else "${plan.total} photos"
    val summary = when (sheets.size) {
        0 -> "Choose how many photos you need"
        1 -> "$photos on 1 sheet"
        else -> "$photos on ${sheets.size} sheets"
    }
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetPreview(sheets.firstOrNull() ?: Sheet(plan.paper.short, plan.paper.long, emptyList()), head, summary, Modifier.weight(1f).fillMaxWidth())
            Text(
                if (sheets.size > 1) "$summary. This is the first one." else summary,
                style = MaterialTheme.typography.bodyMedium,
                color = if (sheets.isEmpty()) Px.Coral else Px.Yellow,
            )
        }
        Column(Modifier.width(360.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PixelPanel {
                    for (size in PhotoSize.entries) {
                        CountRow(size, plan.count(size), enabled) { count ->
                            filler = size
                            actions.setPlan(plan.with(size, count))
                        }
                    }
                    PixelButton("Fill up with ${filler.label}", { actions.setPlan(filled) }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, enabled = enabled && filled != plan)
                }
                Choice("Paper", PhotoPaper.entries, plan.paper, { it.label }, plan.paper.about, enabled) { actions.setPlan(plan.copy(paper = it)) }
                PixelSwitchRow(
                    title = "Print to the edge",
                    subtitle = (withoutBorder?.let { "Needs only $it ${if (it == 1) "sheet" else "sheets"} instead of ${sheets.size}" } ?: "Fits more photos") +
                        ", but only for printers that can print without a white border",
                    checked = plan.toTheEdge,
                    onChange = { actions.setPlan(plan.copy(toTheEdge = it)) },
                    enabled = enabled,
                )
                Choice(
                    "Save as", listOf(SaveFormat.PDF, SaveFormat.JPG), format, { it.label },
                    (if (format == SaveFormat.PDF) "Best for printers and print shops. " else "For photo shops and photo printers. ") +
                        "Print it on ${plan.paper.label} paper at \"Actual size\" or 100%, or the photos come out too small.",
                    enabled,
                ) { format = it }
                Text("Saved in $folder.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
            }
            if (problem != null) Text(problem, style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
            PixelButton("Save", { actions.save(frame, format) }, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = enabled && sheets.isNotEmpty())
        }
    }
}

/** A heading, a few options in a row, and a line about the chosen one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choice(
    title: String,
    options: List<T>,
    chosen: T,
    label: (T) -> String,
    about: String,
    enabled: Boolean = true,
    /** After the options. */
    more: @Composable () -> Unit = {},
    onChoose: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) PixelChip(label(option), selected = option == chosen, onClick = { onChoose(option) }, enabled = enabled)
            more()
        }
        Text(about, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The framed part of the photo, small, for the preview. */
private fun headOf(view: PhotoView, frame: PhotoFrame): ImageBitmap {
    val picture = view.raster
    val side = (frame.side * min(picture.width, picture.height)).roundToInt().coerceIn(1, min(picture.width, picture.height))
    val left = (frame.left(view.width, view.height) * picture.width).roundToInt().coerceIn(0, picture.width - side)
    val top = (frame.top(view.width, view.height) * picture.height).roundToInt().coerceIn(0, picture.height - side)
    return picture.part(left, top, side, side).fitting(HEAD_DIM).toImageBitmap()
}

private const val HEAD_DIM = 480
/** Enough to see whether the frame is right, and to find a face in. */
private const val VIEW_DIM = 1400
