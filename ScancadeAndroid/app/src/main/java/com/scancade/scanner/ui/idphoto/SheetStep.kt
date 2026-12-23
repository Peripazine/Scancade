package com.scancade.scanner.ui.idphoto

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.Sheet
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.ComputerChoice
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/** How many pieces of each size, on which paper; the sheet above shows it at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SheetStep(
    /** Null for a moment, until the photo has been read again. */
    view: PhotoView?,
    frame: PhotoFrame,
    plan: SheetPlan,
    paired: PairingInfo?,
    enabled: Boolean,
    onPlan: (SheetPlan) -> Unit,
    onShare: (ExportFormat) -> Unit,
    onSend: (ExportFormat, PairingInfo) -> Unit,
    onScanQr: (ExportFormat) -> Unit,
    onForget: () -> Unit,
    modifier: Modifier,
) {
    var format by rememberSaveable { mutableStateOf(ExportFormat.PDF) }
    /** The size that was changed last: the rest of the sheet can be filled up with it. */
    var filler by rememberSaveable { mutableStateOf(PhotoSize.TWO) }
    var sending by rememberSaveable { mutableStateOf(false) }
    val sheets = remember(plan) { plan.sheets() }
    /** How many sheets it would take without a border, if that is fewer. */
    val withoutBorder = remember(plan) { plan.copy(toTheEdge = true).sheets().size.takeIf { it < sheets.size } }
    val filled = remember(plan, filler) { plan.filledUp(filler) }
    var head by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(view, frame) {
        if (view != null) head = withContext(Dispatchers.Default) { runCatching { headOf(view, frame) }.getOrNull() }
    }
    val ready = enabled && sheets.isNotEmpty()

    Column(modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val photos = if (plan.total == 1) "1 photo" else "${plan.total} photos"
            val summary = when (sheets.size) {
                0 -> "Choose how many photos you need"
                1 -> "$photos on 1 sheet"
                else -> "$photos on ${sheets.size} sheets"
            }
            SheetPreview(sheets.firstOrNull() ?: Sheet(plan.paper.short, plan.paper.long, emptyList()), head, summary)
            Text(
                if (sheets.size > 1) "$summary. This is the first one." else summary,
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (sheets.isEmpty()) Px.Coral else Px.Yellow,
                textAlign = TextAlign.Center,
            )

            PixelPanel {
                for (size in PhotoSize.entries) {
                    CountRow(size, plan.count(size), enabled) { count ->
                        filler = size
                        onPlan(plan.with(size, count))
                    }
                }
                PixelButton(
                    "Fill up with ${filler.label}",
                    { onPlan(filled) },
                    Modifier.fillMaxWidth(),
                    kind = ButtonKind.SECONDARY,
                    enabled = enabled && filled != plan,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Paper", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhotoPaper.entries.forEach { paper ->
                        PixelChip(paper.label, selected = plan.paper == paper, onClick = { onPlan(plan.copy(paper = paper)) }, enabled = enabled)
                    }
                }
                Text(plan.paper.about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            }
            PixelSwitchRow(
                title = "Print to the edge",
                subtitle = (withoutBorder?.let { "Needs only $it ${if (it == 1) "sheet" else "sheets"} instead of ${sheets.size}" } ?: "Fits more photos") +
                    ", but only for printers that can print without a white border",
                checked = plan.toTheEdge,
                onChange = { onPlan(plan.copy(toTheEdge = it)) },
                enabled = enabled,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("File", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (kind in listOf(ExportFormat.PDF, ExportFormat.JPEG)) {
                        PixelChip(kind.label, selected = format == kind, onClick = { format = kind }, enabled = enabled)
                    }
                }
                Text(
                    (if (format == ExportFormat.PDF) "Best for printers and print shops. " else "For photo shops and photo printers. ") +
                        "Print it on ${plan.paper.label} paper at \"Actual size\" or 100%, or the photos come out too small.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Px.Muted,
                )
            }
        }
        PixelDeck {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton("Computer", { sending = true }, Modifier.weight(1.15f), icon = PixelIcons.Computer, kind = ButtonKind.SECONDARY, enabled = ready)
                PixelButton("Share", { onShare(format) }, Modifier.weight(1f), icon = PixelIcons.Share, enabled = ready)
            }
        }
    }
    if (sending) {
        ComputerSheet(
            paired,
            onDismiss = { sending = false },
            onSend = { sending = false; onSend(format, it) },
            onScanQr = { sending = false; onScanQr(format) },
            onForget = onForget,
        )
    }
}

@Composable
private fun CountRow(size: PhotoSize, count: Int, enabled: Boolean, onCount: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(size.label, style = MaterialTheme.typography.bodyLarge, color = if (count > 0) Px.Yellow else Color.White)
            Text(size.about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
        PixelIconButton(PixelIcons.Minus, "Fewer ${size.label}", { onCount(count - 1) }, enabled = enabled && count > 0)
        Text(
            "$count",
            Modifier.widthIn(min = 36.dp).semantics { contentDescription = "$count of ${size.label}" },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        PixelIconButton(PixelIcons.Plus, "More ${size.label}", { onCount(count + 1) }, enabled = enabled && count < SheetPlan.MOST)
    }
}

/** The sheet as it will be printed, only smaller. */
@Composable
private fun SheetPreview(sheet: Sheet, head: ImageBitmap?, description: String) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(270.dp), contentAlignment = Alignment.Center) {
        val scale = min(maxWidth.value / sheet.width, maxHeight.value / sheet.height)
        Canvas(Modifier.size((sheet.width * scale).dp, (sheet.height * scale).dp).semantics { contentDescription = "Sheet: $description" }) {
            drawRect(Color.White)
            val k = size.width / sheet.width
            for ((photo, x, y) in sheet.pieces) {
                val at = Offset(x * k, y * k)
                val area = Size(photo.width * k, photo.height * k)
                if (head != null) {
                    val wide = (head.height * photo.width / photo.height).roundToInt().coerceIn(1, head.width)
                    drawImage(
                        head,
                        srcOffset = IntOffset((head.width - wide) / 2, 0),
                        srcSize = IntSize(wide, head.height),
                        dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
                        dstSize = IntSize(area.width.roundToInt(), area.height.roundToInt()),
                        filterQuality = FilterQuality.Medium,
                    )
                }
                drawRect(Color(0xFF999999), at, area, style = Stroke(1.dp.toPx()))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComputerSheet(paired: PairingInfo?, onDismiss: () -> Unit, onSend: (PairingInfo) -> Unit, onScanQr: () -> Unit, onForget: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Box(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SectionTitle("Send to computer", subtitle = "Print it from there")
                ComputerChoice(paired, enabled = true, onSend, onScanQr, onForget)
            }
        }
    }
}

/** The framed part of the photo, small, for the preview. */
private fun headOf(view: PhotoView, frame: PhotoFrame): ImageBitmap {
    val picture = view.picture
    val side = (frame.side * min(picture.width, picture.height)).roundToInt().coerceIn(1, min(picture.width, picture.height))
    val left = (frame.left(view.width, view.height) * picture.width).roundToInt().coerceIn(0, picture.width - side)
    val top = (frame.top(view.width, view.height) * picture.height).roundToInt().coerceIn(0, picture.height - side)
    val square = Bitmap.createBitmap(picture, left, top, side, side)
    return (if (side > HEAD_DIM) Bitmap.createScaledBitmap(square, HEAD_DIM, HEAD_DIM, true) else square).asImageBitmap()
}

private const val HEAD_DIM = 480
