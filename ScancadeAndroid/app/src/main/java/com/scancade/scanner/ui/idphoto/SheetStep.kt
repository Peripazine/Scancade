package com.scancade.scanner.ui.idphoto

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.ComputerChoice
import com.scancade.scanner.ui.DownloadDeck
import com.scancade.scanner.ui.PixelSheet
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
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
    onDownload: (ExportFormat) -> Unit,
    onShare: (ExportFormat) -> Unit,
    onSend: (ExportFormat, PairingInfo) -> Unit,
    onScanQr: (ExportFormat) -> Unit,
    onForget: () -> Unit,
    /** What has just been done or went wrong, above the buttons. */
    messages: @Composable () -> Unit,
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
        Box(Modifier.weight(1f)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val photos = if (plan.total == 1) "1 photo" else "${plan.total} photos"
                val summary = when (sheets.size) {
                    0 -> "Choose how many photos you need"
                    1 -> "$photos on 1 sheet"
                    else -> "$photos on ${sheets.size} sheets"
                }
                SheetsPreview(plan, sheets, head, summary)
                Text(
                    summary,
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (sheets.isEmpty()) Px.Coral else Px.Yellow,
                    textAlign = TextAlign.Center,
                )

                PixelPanel {
                    CountHeader(plan, enabled, onPlan)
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
            Box(Modifier.align(Alignment.BottomCenter)) { messages() }
        }
        DownloadDeck(
            download = { PixelButton("Download", { onDownload(format) }, it, icon = PixelIcons.Download, enabled = ready) },
            first = 1.3f to { PixelButton("Computer", { sending = true }, it, icon = PixelIcons.Computer, kind = ButtonKind.SECONDARY, enabled = ready) },
            second = 1f to { PixelButton("Share", { onShare(format) }, it, icon = PixelIcons.Share, kind = ButtonKind.SECONDARY, enabled = ready) },
        )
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
private fun ComputerSheet(paired: PairingInfo?, onDismiss: () -> Unit, onSend: (PairingInfo) -> Unit, onScanQr: () -> Unit, onForget: () -> Unit) {
    PixelSheet("Send to computer", onDismiss) {
        Box(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Print it from there", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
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
