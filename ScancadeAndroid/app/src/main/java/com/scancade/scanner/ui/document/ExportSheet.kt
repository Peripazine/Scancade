package com.scancade.scanner.ui.document

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.ExportOptions
import com.scancade.scanner.export.ExportQuality
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.export.holds
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.ComputerChoice
import com.scancade.scanner.ui.FullScreenDialog
import com.scancade.scanner.ui.PixelSheet
import com.scancade.scanner.ui.layout.PaperSizeDialog
import com.scancade.scanner.ui.layout.PlacementEditor
import com.scancade.scanner.ui.layout.rememberPlacing
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelCheckRow
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px

enum class ExportTarget(val title: String) { DOWNLOAD("Save on your phone"), SHARE("Save or share"), COMPUTER("Send to computer") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportSheet(
    target: ExportTarget,
    preview: PreviewSource,
    detectedTypes: Set<SensitiveType>,
    pairedComputer: PairingInfo?,
    paper: PaperSize,
    /** The size of their own that people typed last. */
    ownPaper: PaperSize?,
    onPaper: (PaperSize) -> Unit,
    /** The scan is an ID: only then are there layouts for IDs, and [idLayout] and [idPlacement] are those of the last one. */
    isId: Boolean,
    idLayout: PageLayout,
    onIdLayout: (PageLayout) -> Unit,
    idPlacement: Placement?,
    onIdPlacement: (Placement) -> Unit,
    card: CardSize,
    onCard: (CardSize) -> Unit,
    onDismiss: () -> Unit,
    /** Into the phone's own Downloads. */
    onDownload: (ExportOptions) -> Unit,
    onShare: (ExportOptions) -> Unit,
    /** Null if the Google Drive app isn't on this phone. */
    onDrive: ((ExportOptions) -> Unit)?,
    onSendToPaired: (ExportOptions, PairingInfo) -> Unit,
    onScanComputerQr: (ExportOptions) -> Unit,
    onForgetComputer: () -> Unit,
) {
    var format by rememberSaveable { mutableStateOf(ExportFormat.PDF) }
    var quality by rememberSaveable { mutableStateOf(ExportQuality.FULL) }
    val sizes = rememberSizes(preview)
    val scans = sizes.orEmpty()
    /** Null until something is chosen here. */
    var chosen by rememberSaveable { mutableStateOf<PageLayout?>(null) }
    // The one of the last ID must not change while this one is open.
    val last = rememberSaveable { idLayout }
    val layout = chosen ?: if (isId) PageLayout.usualForId(last, scans, card, idPlacement) else PageLayout.FULL
    var placed by rememberSaveable(stateSaver = PlacementSaver) { mutableStateOf(idPlacement?.takeIf { isId }) }
    /** Placed by hand, or as the app would place it until then. */
    fun placement(): Placement = Placement.forScans(placed, scans, layout, isId, paper, card)
    var placing by rememberSaveable { mutableStateOf(false) }
    var typingPaper by rememberSaveable { mutableStateOf(false) }
    var searchable by rememberSaveable { mutableStateOf(true) }
    var redact by rememberSaveable { mutableStateOf(false) }
    // Everything to start with: pages still being read may hold more than was found so far.
    var redactTypes by rememberSaveable { mutableStateOf(SensitiveType.entries.toSet()) }
    // Until the shapes of the pages are known, it isn't certain how they are laid out.
    val ready = (!redact || redactTypes.isNotEmpty()) && sizes != null
    fun options() = ExportOptions(
        format = format,
        quality = quality,
        paper = paper,
        layout = layout,
        card = card,
        custom = if (layout == PageLayout.CUSTOM && scans.isNotEmpty()) placement() else null,
        searchablePdf = searchable,
        redact = if (redact) redactTypes else emptySet(),
    )

    // What sends it stays in view below the choices, unless that would leave too little room for them.
    val screen = LocalConfiguration.current
    val pinned = screen.screenHeightDp >= 600 && screen.fontScale <= 1.3f
    val send: @Composable () -> Unit = {
        if (redact && redactTypes.isEmpty()) {
            Text("Choose at least one thing to hide.", style = MaterialTheme.typography.bodySmall, color = Px.Coral)
        }
        when (target) {
            ExportTarget.DOWNLOAD -> PixelButton("Download", { onDownload(options()) }, Modifier.fillMaxWidth(), icon = PixelIcons.Download, enabled = ready)
            ExportTarget.SHARE -> ShareChoice(ready, { onDownload(options()) }, onDrive?.let { { it(options()) } }) { onShare(options()) }
            ExportTarget.COMPUTER -> ComputerChoice(
                paired = pairedComputer,
                enabled = ready,
                onSend = { onSendToPaired(options(), it) },
                onScanQr = { onScanComputerQr(options()) },
                onForget = onForgetComputer,
            )
        }
    }

    PixelSheet(target.title, onDismiss) {
        // On a tall screen the preview stays in view, too, so that every choice is seen in it at once.
        val previewStays = pinned && screen.screenHeightDp >= 760
        val look: @Composable () -> Unit = {
            Text("How the file will look. Tap it to enlarge.", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            ExportPreview(preview, options(), sizes)
        }
        if (previewStays) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { look() }
        }
        Column(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .then(if (pinned) Modifier else Modifier.navigationBarsPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!previewStays) look()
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
                val custom = layout == PageLayout.CUSTOM
                Choice("Layout", PageLayout.choices(isId, preview.count), layout, { it.label }, layout.about) {
                    if (it == PageLayout.CUSTOM) {
                        if (scans.isEmpty()) return@Choice
                        placed = placement()
                        placing = true
                    }
                    chosen = it
                    if (isId) onIdLayout(it)
                }
                if (custom) PixelButton("Move and resize", { placing = true }, icon = PixelIcons.Pencil, kind = ButtonKind.SECONDARY, enabled = scans.isNotEmpty())
                if (layout.isForId || (custom && isId)) Choice("Size of the ID", CardSize.entries, card, { it.label }, card.about) {
                    if (custom) placed = placement().inRealSize(it).also(onIdPlacement)
                    onCard(it)
                }
                val sheet = if (custom) Placement.forHand(paper) else paper
                Choice(
                    "Paper size", PaperSize.choices(sheet.takeIf { it.isOwn } ?: ownPaper, byHand = custom), sheet, { it.label },
                    when {
                        !layout.isForId && !(custom && isId) -> sheet.about
                        sheet == PaperSize.FIT -> "The page is only as large as the ID: for card printers, or to show it on a screen."
                        !sheet.holds(card) -> sheet.about + " The ID is larger than this paper, so it is made smaller."
                        else -> sheet.about + " Print it at \"Actual size\" or 100%, or the ID comes out too small."
                    },
                    more = { PixelChip("Custom size…", selected = false, onClick = { typingPaper = true }) },
                    onChoose = onPaper,
                )
                if (typingPaper) PaperSizeDialog(ownPaper, "A scan that is wider than tall gets the paper on its side.", onDismiss = { typingPaper = false }) { size, _ ->
                    typingPaper = false
                    onPaper(size)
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

            if (!pinned) send()
        }
        if (pinned) {
            Column(
                Modifier.fillMaxWidth().background(Px.Night).padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { send() }
        }
    }

    // After the sheet, so that it is also in front of it once the phone was turned.
    if (placing && scans.isNotEmpty()) {
        val state = rememberPlacing(placement())
        val done = {
            placed = state.placement
            if (isId) onIdPlacement(state.placement)
            if (state.placement.paper != Placement.forHand(paper)) onPaper(state.placement.paper)
            placing = false
        }
        FullScreenDialog(done) {
            PlacementEditor(
                state,
                standard = { Placement.forScans(null, scans, PageLayout.FULL, isId, it, card) },
                card = card.takeIf { isId },
                ownPaper = ownPaper,
                hint = "Drag a scan to move it. Drag a corner, or use two fingers, to resize it.",
                picture = { rememberPicture(preview, it, options()) },
                onDone = done,
            )
        }
    }
}

/** To the phone's Downloads, the Google Drive app, or any app: beside each other where there is room for their names. */
@Composable
private fun ShareChoice(ready: Boolean, onDownload: () -> Unit, onDrive: (() -> Unit)?, onShare: () -> Unit) {
    val download: @Composable (Modifier) -> Unit = { PixelButton("Download", onDownload, it, icon = PixelIcons.Download, enabled = ready) }
    val drive: @Composable (Modifier) -> Unit = { modifier ->
        if (onDrive != null) PixelButton("Google Drive", onDrive, modifier, icon = PixelIcons.Drive, kind = ButtonKind.SECONDARY, enabled = ready)
    }
    val share: @Composable (Modifier) -> Unit = { PixelButton("Share…", onShare, it, icon = PixelIcons.Share, kind = ButtonKind.SECONDARY, enabled = ready) }
    val screen = LocalConfiguration.current
    val room = screen.screenWidthDp / screen.fontScale
    val both = room >= 340
    val all = both && (onDrive == null || room >= 520)
    if (!all) download(Modifier.fillMaxWidth())
    if (both) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            drive(Modifier.weight(1.3f))
            share(Modifier.weight(1f))
            if (all) download(Modifier.weight(1.1f))
        }
    } else {
        drive(Modifier.fillMaxWidth())
        share(Modifier.fillMaxWidth())
    }
}

/** Kept while the phone is turned on its side. */
private val PlacementSaver = Saver<Placement?, String>(save = { it?.asText().orEmpty() }, restore = { Placement.parse(it) })

/** One of several, with a line about the one that is chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    chosen: T,
    label: (T) -> String,
    about: String,
    /** After the options. */
    more: @Composable () -> Unit = {},
    onChoose: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) PixelChip(label(option), selected = option == chosen, onClick = { onChoose(option) })
            more()
        }
        Text(about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
    }
}
