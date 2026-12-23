package com.scancade.scanner.ui.document

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.ExportOptions
import com.scancade.scanner.export.ExportQuality
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelCheckRow
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.SectionTitle

enum class ExportTarget { SHARE, COMPUTER }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportSheet(
    target: ExportTarget,
    detectedTypes: Set<SensitiveType>,
    pairedComputer: PairingInfo?,
    paper: PaperSize,
    onPaper: (PaperSize) -> Unit,
    onDismiss: () -> Unit,
    onShare: (ExportOptions) -> Unit,
    onSendToPaired: (ExportOptions, PairingInfo) -> Unit,
    onScanComputerQr: (ExportOptions) -> Unit,
    onForgetComputer: () -> Unit,
) {
    var format by rememberSaveable { mutableStateOf(ExportFormat.PDF) }
    var quality by rememberSaveable { mutableStateOf(ExportQuality.FULL) }
    var searchable by rememberSaveable { mutableStateOf(true) }
    var redact by rememberSaveable { mutableStateOf(false) }
    // Everything to start with: pages still being read may hold more than was found so far.
    var redactTypes by rememberSaveable { mutableStateOf(SensitiveType.entries.toSet()) }
    val ready = !redact || redactTypes.isNotEmpty()
    fun options() = ExportOptions(
        format = format,
        quality = quality,
        paper = paper,
        searchablePdf = searchable,
        redact = if (redact) redactTypes else emptySet(),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionTitle(
                if (target == ExportTarget.SHARE) "Share scan" else "Send to computer",
                subtitle = "Choose a format",
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportFormat.entries.forEach { f ->
                    PixelChip(f.label, selected = format == f, onClick = { format = f })
                }
            }

            if (format != ExportFormat.TEXT) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportQuality.entries.forEach { q ->
                        PixelChip(q.label, selected = quality == q, onClick = { quality = q })
                    }
                }
            }
            if (format == ExportFormat.PNG) {
                Text(
                    "PNG keeps every detail of the saved page, but the files are several times larger than JPG.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Px.Muted,
                )
            }

            if (format == ExportFormat.PDF) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Paper size", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaperSize.entries.forEach { size ->
                            PixelChip(size.label, selected = paper == size, onClick = { onPaper(size) })
                        }
                    }
                    Text(paper.about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                }
                PixelSwitchRow(
                    title = "Searchable PDF",
                    subtitle = "Adds the recognised text so you can search and copy it in any PDF reader.",
                    checked = searchable,
                    onChange = { searchable = it },
                )
            }

            PixelSwitchRow(
                title = "Hide personal info",
                subtitle = if (detectedTypes.isEmpty()) {
                    "Blacks out card, ID and account numbers, emails and phone numbers in the copy you send. Your saved scan is not changed."
                } else {
                    "Found on this document: " + detectedTypes.joinToString { it.label.lowercase() } +
                        ". They will be blacked out in the copy you send."
                },
                checked = redact,
                onChange = { redact = it },
            )
            if (redact) {
                Column(Modifier.padding(start = 8.dp)) {
                    SensitiveType.entries.forEach { type ->
                        PixelCheckRow(
                            type.label,
                            checked = type in redactTypes,
                            onChange = { on -> redactTypes = if (on) redactTypes + type else redactTypes - type },
                        )
                    }
                }
            }

            if (!ready) {
                Text("Choose at least one thing to hide.", style = MaterialTheme.typography.bodySmall, color = Px.Coral)
            }
            when (target) {
                ExportTarget.SHARE ->
                    PixelButton("Share…", { onShare(options()) }, Modifier.fillMaxWidth(), icon = PixelIcons.Share, enabled = ready)
                ExportTarget.COMPUTER -> {
                    if (pairedComputer != null) {
                        PixelButton(
                            "Send to ${pairedComputer.name}",
                            { onSendToPaired(options(), pairedComputer) },
                            Modifier.fillMaxWidth(),
                            icon = PixelIcons.Computer,
                            enabled = ready,
                        )
                    }
                    PixelButton(
                        "Scan QR code on computer",
                        { onScanComputerQr(options()) },
                        Modifier.fillMaxWidth(),
                        icon = PixelIcons.QrCode,
                        enabled = ready,
                        kind = if (pairedComputer == null) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                    )
                    if (pairedComputer != null) {
                        PixelButton(
                            "Forget ${pairedComputer.name}",
                            onForgetComputer,
                            Modifier.fillMaxWidth(),
                            kind = ButtonKind.SECONDARY,
                        )
                    }
                    Text(
                        "Open the Scancade desktop app and choose Receive. Your phone and computer must be on the same Wi-Fi. " +
                            "Files go straight to the computer, encrypted, never through the internet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Px.Muted,
                    )
                }
            }
        }
    }
}
