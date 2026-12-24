package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.Activity
import com.scancade.scanner.desktop.Prefs
import com.scancade.scanner.desktop.Status
import com.scancade.scanner.desktop.formatSize
import com.scancade.scanner.desktop.formatWhen
import com.scancade.scanner.desktop.isSameDay
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.HistoryEntry
import com.scancade.scanner.desktop.entriesOf
import com.scancade.scanner.desktop.id
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelArt
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelPicture
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PrizeTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.pixel.SectionTitle
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime

class ReceiveActions(
    val openSettings: () -> Unit = {},
    val newCode: () -> Unit = {},
    val retry: () -> Unit = {},
    val dismiss: () -> Unit = {},
    val openFile: (ReceivedFile) -> Unit = {},
    val showFile: (ReceivedFile) -> Unit = {},
    /** Name, type, size, where it came from and where it is. */
    val showProperties: (ReceivedFile) -> Unit = {},
    /** Asks first, then moves the files to the Recycle Bin. */
    val delete: (List<ReceivedFile>) -> Unit = {},
    /** Takes them off the list. The files themselves stay where they are. */
    val forget: (List<ReceivedFile>) -> Unit = {},
    /** Asks first, then empties the list; the files stay. */
    val clearHistory: () -> Unit = {},
    val openFolder: () -> Unit = {},
    /** The folder these files are in: their own, if they are the pictures of one scan. */
    val openFolderOf: (List<ReceivedFile>) -> Unit = {},
    val changeFolder: () -> Unit = {},
    /** Pictures (or PDFs) on this computer, into the editor. */
    val importPictures: () -> Unit = {},
    /** Pages in front of a webcam, into the editor. */
    val openCamera: () -> Unit = {},
    /** ID photos, and both sides of an ID. */
    val openIds: () -> Unit = {},
    /** A received picture or PDF, into the editor; the edited pages are saved as a new file. */
    val editFile: (ReceivedFile) -> Unit = {},
    /** Whether a file is something the editor can open. */
    val canEdit: (ReceivedFile) -> Boolean = { false },
)

/** The one main screen: the code on the left, what is arriving and the history on the right. */
@Composable
fun ReceiveScreen(
    status: Status,
    activity: Activity,
    received: List<ReceivedFile>,
    prefs: Prefs,
    actions: ReceiveActions,
    now: LocalDateTime = LocalDateTime.now(),
    exists: (Path) -> Boolean = { Files.exists(it) },
    /** The entries of several files, by their ids, that show each file. */
    unfolded: MutableState<Set<String>> = remember { mutableStateOf(emptySet()) },
    /** Something to say above everything else, such as that there is a newer version. */
    notice: (@Composable () -> Unit)? = null,
    /** With the code showing already. */
    startShowing: Boolean = false,
) {
    Column(Modifier.fillMaxSize()) {
        HomeBar(now, actions)
        if (notice != null) Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) { notice() }
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.width(352.dp).fillMaxHeight().padding(top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Showing the code never pushes the buttons out of the window: rather, what is below the code scrolls.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { PairingPanel(status, prefs, actions, startShowing) }
                NewPages(actions)
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = 4.dp)) {
                StatusBanner(status, activity, received, now, actions)
                Row(
                    Modifier.padding(top = 18.dp, bottom = 10.dp).padding(end = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle(
                        "History",
                        Modifier.weight(1f),
                        subtitle = if (received.isEmpty()) "Every file you receive is listed here" else "${plural(received.size, "file")}, newest first",
                    )
                    if (received.isNotEmpty()) {
                        PixelButton("Clear history", actions.clearHistory, icon = PixelIcons.Trash, kind = ButtonKind.SECONDARY)
                    }
                }
                if (received.isEmpty()) {
                    NothingYet()
                } else {
                    val list = rememberLazyListState()
                    val entries = remember(received) { entriesOf(received) }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        // In a small window the name of a file needs the room more than the word on a button.
                        val roomy = maxWidth >= 620.dp
                        // With every button, a name still needs some room beside them.
                        val wide = maxWidth >= 680.dp
                        LazyColumn(
                            Modifier.fillMaxSize().padding(end = 14.dp),
                            state = list,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            for (entry in entries) {
                                if (!entry.isGroup) {
                                    item(entry.id) { entry.files.single().let { FileRow(it, exists(it.path), now, roomy, wide, actions) } }
                                    continue
                                }
                                val open = entry.id in unfolded.value
                                item(entry.id) {
                                    GroupRow(entry, open, exists(entry.files.first().path), now, roomy, prefs.folder, actions) {
                                        unfolded.value = if (open) unfolded.value - entry.id else unfolded.value + entry.id
                                    }
                                }
                                if (open) items(entry.files, key = { it.id }) { file ->
                                    FileRow(file, exists(file.path), now, roomy, wide, actions, Modifier.padding(start = if (roomy) 28.dp else 10.dp))
                                }
                            }
                        }
                        VerticalScrollbar(
                            rememberScrollbarAdapter(list),
                            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = 16.dp),
                        )
                    }
                }
            }
        }
        FolderDeck(prefs.folder, actions)
    }
}

@Composable
private fun HomeBar(now: LocalDateTime, actions: ReceiveActions) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.pixelPanel(border = Px.Yellow).padding(6.dp)) { PixelPicture(PixelArt.Robot, 36.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val greeting = when (now.hour) {
                in 5..11 -> "Good morning"
                in 12..17 -> "Good afternoon"
                else -> "Good evening"
            }
            Text(greeting, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Scancade", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                PixelTag("Desktop", icon = PixelIcons.Computer, accent = Px.Cyan)
            }
        }
        PixelIconButton(PixelIcons.Gear, "Settings", actions.openSettings)
    }
}

/** Pages that don't come from the phone. */
@Composable
private fun NewPages(actions: ReceiveActions) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PixelButton("Import pictures", actions.importPictures, Modifier.fillMaxWidth(), icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelButton("Camera", actions.openCamera, Modifier.weight(1f), icon = PixelIcons.Camera, kind = ButtonKind.SECONDARY)
            PixelButton("IDs", actions.openIds, Modifier.weight(1f), icon = PixelIcons.IdCard, kind = ButtonKind.SECONDARY)
        }
    }
}

// ------------------------------------------------------------------ the code

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairingPanel(status: Status, prefs: Prefs, actions: ReceiveActions, startShowing: Boolean) {
    // Hidden again each time this screen opens: whoever sees the code can send files here.
    var showing by remember { mutableStateOf(startShowing) }
    when (status) {
        Status.Starting -> PixelPanel(border = Px.Yellow, padding = PaddingValues(24.dp)) {
            Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) { PixelLoading() }
            Text("Getting ready…", style = MaterialTheme.typography.bodyLarge, color = Px.Muted)
        }
        is Status.Unavailable -> PixelPanel(border = Px.Coral, padding = PaddingValues(18.dp), spacing = 14.dp) {
            PixelIcon(PixelIcons.Warning, contentDescription = null, tint = Px.Coral, size = 36.dp)
            Text("Can't receive right now", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(status.reason, style = MaterialTheme.typography.bodyLarge)
            PixelButton("Try again", actions.retry, Modifier.fillMaxWidth(), icon = PixelIcons.Rotate)
        }
        is Status.Ready -> PixelPanel(border = Px.Yellow, padding = PaddingValues(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 10.dp), spacing = 8.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelIcon(PixelIcons.QrCode, contentDescription = null, tint = Px.Yellow)
                Text("Scan to send", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                PixelIconButton(if (showing) PixelIcons.EyeClosed else PixelIcons.Eye, if (showing) "Hide the code" else "Show the code", { showing = !showing })
                PixelIconButton(PixelIcons.Rotate, "New code (a phone that saw this one can no longer send)", actions.newCode)
            }
            Viewfinder { if (showing) QrCode(status.payload) else HiddenCode { showing = true } }
            Steps()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelTag(prefs.name, icon = PixelIcons.Computer, accent = Px.Cyan)
                PixelTag(status.hosts.first(), icon = PixelIcons.Wifi, accent = Px.Teal)
                if (prefs.remember) PixelTag("Phone remembered", icon = PixelIcons.Lock, accent = Px.Yellow)
            }
        }
    }
}

@Composable
private fun HiddenCode(onShow: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().height(128.dp).pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = "Show the code", onClick = onShow),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        PixelIcon(PixelIcons.QrCode, contentDescription = null, tint = Px.Muted, size = 48.dp)
        Text("The code is hidden. Click to show it.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted, textAlign = TextAlign.Center)
    }
}

/** Yellow corner brackets around the code, like the phone's camera frame. */
@Composable
private fun Viewfinder(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(end = 6.dp), contentAlignment = Alignment.Center) {
        ViewfinderFrame(content)
    }
}

@Composable
private fun ViewfinderFrame(content: @Composable () -> Unit) {
    Box(
        Modifier
            .drawBehind {
                val arm = 22.dp.toPx()
                val t = 4.dp.toPx()
                val w = size.width
                val h = size.height
                fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                    drawRect(Px.Yellow, Offset(if (dx > 0) x else x - arm, if (dy > 0) y else y - t), Size(arm, t))
                    drawRect(Px.Yellow, Offset(if (dx > 0) x else x - t, if (dy > 0) y else y - arm), Size(t, arm))
                }
                corner(0f, 0f, 1f, 1f)
                corner(w, 0f, -1f, 1f)
                corner(0f, h, 1f, -1f)
                corner(w, h, -1f, -1f)
            }
            .padding(8.dp),
    ) { content() }
}

@Composable
private fun Steps() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Step(1, "On your phone, open a scan.")
        Step(2, "Tap the computer icon.")
        Step(3, "Tap Scan QR code on computer.")
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).background(Px.Yellow, com.scancade.scanner.ui.pixel.PixelCorners(4.dp)), contentAlignment = Alignment.Center) {
            Text("$number", color = Px.Ink, style = MaterialTheme.typography.labelMedium)
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

// ------------------------------------------------------------------ what is happening

@Composable
private fun StatusBanner(status: Status, activity: Activity, received: List<ReceivedFile>, now: LocalDateTime, actions: ReceiveActions) {
    // While the code can't be shown, nothing can arrive: say so instead of "Ready".
    val offline = activity == Activity.Waiting && status !is Status.Ready
    PixelPanel(padding = PaddingValues(2.dp), spacing = 0.dp, border = if (offline) Px.Coral else bannerBorder(activity)) {
        Box(Modifier.fillMaxWidth().height(176.dp)) {
            ScanScene()
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val (tag, icon, accent) = when {
                    status is Status.Starting && offline -> Triple("Starting", PixelIcons.Wifi, Px.Cyan)
                    offline -> Triple("Not listening", PixelIcons.Wifi, Px.Coral)
                    else -> bannerTag(activity)
                }
                PixelTag(tag, icon = icon, accent = accent)
                val drop = with(LocalDensity.current) { 3.dp.toPx() }
                Text(
                    if (offline) "Not ready\nyet" else bannerTitle(activity),
                    style = MaterialTheme.typography.displaySmall.copy(shadow = Shadow(Px.Night, Offset(drop, drop), blurRadius = 0.1f)),
                    maxLines = 2,
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().background(Px.Night).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (activity) {
                Activity.Waiting -> if (received.isNotEmpty()) HistoryStats(received, now) else FirstTimeTip()
                is Activity.Connected -> {
                    Text("Waiting for the first file…", style = MaterialTheme.typography.bodyLarge)
                    PixelProgress()
                }
                is Activity.Receiving -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(activity.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${(activity.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = Px.Yellow)
                    }
                    PixelProgress(progress = activity.progress)
                    Text(
                        "${formatSize(activity.received)} of ${formatSize(activity.size)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Px.Muted,
                    )
                }
                is Activity.Done -> {
                    Text(
                        "${plural(activity.files.size, "file")} saved from ${activity.device}.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PixelButton("Open folder", { actions.openFolderOf(activity.files) }, icon = PixelIcons.Folder)
                        PixelButton("OK", actions.dismiss, kind = ButtonKind.SECONDARY)
                    }
                }
                is Activity.Failed -> {
                    Text(activity.reason, style = MaterialTheme.typography.bodyLarge)
                    PixelButton("OK", actions.dismiss, kind = ButtonKind.SECONDARY)
                }
            }
        }
    }
}

private fun bannerBorder(activity: Activity) = when (activity) {
    is Activity.Failed -> Px.Coral
    is Activity.Done -> Px.Teal
    is Activity.Receiving, is Activity.Connected -> Px.Cyan
    Activity.Waiting -> Px.Line
}

private fun bannerTag(activity: Activity): Triple<String, Sprite, Color> = when (activity) {
    Activity.Waiting -> Triple("Waiting for your phone", PixelIcons.Phone, Px.Cyan)
    is Activity.Connected -> Triple("Connected: ${activity.device}", PixelIcons.Phone, Px.Teal)
    is Activity.Receiving -> Triple("Receiving from ${activity.device}", PixelIcons.Phone, Px.Teal)
    is Activity.Done -> Triple("All done", PixelIcons.Check, Px.Teal)
    is Activity.Failed -> Triple("Not received", PixelIcons.Warning, Px.Coral)
}

private fun bannerTitle(activity: Activity) = when (activity) {
    Activity.Waiting -> "Ready\nto receive"
    is Activity.Connected -> "Phone\nconnected"
    is Activity.Receiving -> "Receiving\nfile ${activity.number}"
    is Activity.Done -> if (activity.files.size == 1) "1 file\nreceived" else "${activity.files.size} files\nreceived"
    is Activity.Failed -> "Something\nwent wrong"
}

/** Until something has arrived, the one thing worth knowing: Windows will ask about the firewall. */
@Composable
private fun FirstTimeTip() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIcon(PixelIcons.Shield, contentDescription = null, tint = Px.Yellow)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("First time?", style = MaterialTheme.typography.labelLarge, color = Px.Yellow)
            Text(
                "If Windows asks whether to allow Scancade on networks, allow it on private networks, or the phone can't reach this computer.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** What the history holds: how many files, how big together, and how many came today. */
@Composable
private fun HistoryStats(received: List<ReceivedFile>, now: LocalDateTime) {
    Row(Modifier.fillMaxWidth()) {
        Stat("${received.size}", if (received.size == 1) "File" else "Files", Modifier.weight(1f))
        val bytes = received.sumOf { it.size }
        val mb = bytes / 1_000_000.0
        val shown = when {
            bytes == 0L -> "0"
            mb < 10 -> "%.1f".format(java.util.Locale.ROOT, mb)
            else -> "%.0f".format(java.util.Locale.ROOT, mb)
        }
        Stat(shown, "MB", Modifier.weight(1f))
        Stat("${received.count { isSameDay(it.receivedAt, now) }}", "Today", Modifier.weight(1f))
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(
        modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Px.Yellow)
    }
}

// ------------------------------------------------------------------ what has arrived

@Composable
private fun ColumnScope.NothingYet() {
    PixelPanel {
        Text("Nothing received yet", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(
            "Show the code, scan it with your phone and send a document. It will appear here and in the folder below.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text("Files come straight from your phone, never through the internet.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
        Text(
            "To edit pictures that are already on this computer, press Import pictures or drop them on this window.",
            style = MaterialTheme.typography.bodySmall,
            color = Px.Muted,
        )
    }
    Spacer(Modifier.weight(1f))
}

internal fun iconFor(file: ReceivedFile): Pair<Sprite, Color> = when {
    file.mime == "application/pdf" || file.name.endsWith(".pdf", true) -> PixelIcons.Document to Px.Yellow
    file.mime.startsWith("image/") -> PixelIcons.Picture to Px.Cyan
    file.mime.startsWith("text/") -> PixelIcons.Letters to Px.Teal
    else -> PixelIcons.Document to Px.Muted
}

/** One line of the History: what it is, and the buttons for it. */
@Composable
private fun EntryRow(
    icon: Pair<Sprite, Color>,
    name: String,
    size: Long,
    /** When it came and from whom; null if it can't be found. */
    about: String?,
    roomy: Boolean,
    modifier: Modifier = Modifier,
    buttons: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().pixelPanel().padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (roomy) 12.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (sprite, accent) = icon
        Box(Modifier.size(52.dp).pixelPanel(fill = Px.Night, border = accent), contentAlignment = Alignment.Center) {
            PixelIcon(sprite, contentDescription = null, tint = accent, size = 24.dp)
        }
        Column(Modifier.weight(1f).padding(horizontal = if (roomy) 0.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.background(Px.PanelHigh), verticalAlignment = Alignment.CenterVertically) {
                PrizeTag(formatSize(size))
                Text(
                    // Files deleted or moved leave the list by themselves; this is a drive that isn't there.
                    about ?: "Not found: is its drive plugged in?",
                    Modifier.padding(start = 4.dp, end = 10.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (about != null) Color.White else Px.Coral,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(if (roomy) 6.dp else 4.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
    }
}

/** Files that were sent together. [open] shows each of them below, with buttons of its own. */
@Composable
private fun GroupRow(
    entry: HistoryEntry,
    open: Boolean,
    exists: Boolean,
    now: LocalDateTime,
    roomy: Boolean,
    saveFolder: Path,
    actions: ReceiveActions,
    toggle: () -> Unit,
) {
    val icon = when (val kind = entry.files.map(::iconFor).distinct().singleOrNull()) {
        null -> PixelIcons.Document to Px.Yellow
        else -> if (kind.first == PixelIcons.Picture) PixelIcons.Photos to kind.second else kind
    }
    val about = if (exists) "${entry.count} · ${formatWhen(entry.arrived, now)} · ${entry.device}" else null
    EntryRow(icon, entry.title(saveFolder), entry.size, about, roomy) {
        val (arrow, says) = if (open) PixelIcons.ArrowUp to "Hide files" else PixelIcons.ArrowDown to "Show files"
        if (roomy) PixelButton(says, toggle, icon = arrow, kind = ButtonKind.SECONDARY) else PixelIconButton(arrow, says, toggle, tint = Px.Yellow)
        PixelIconButton(PixelIcons.Folder, "Open their folder", { actions.openFolderOf(entry.files) }, enabled = exists)
        PixelIconButton(PixelIcons.Cross, "Clear from history (the ${entry.files.size} files stay)", { actions.forget(entry.files) })
        if (exists) PixelIconButton(PixelIcons.Trash, "Delete all ${entry.files.size}", { actions.delete(entry.files) }, tint = Px.Coral)
    }
}

@Composable
private fun FileRow(file: ReceivedFile, exists: Boolean, now: LocalDateTime, roomy: Boolean, wide: Boolean, actions: ReceiveActions, modifier: Modifier = Modifier) {
    val about = if (exists) "${formatWhen(file.receivedAt, now)} · ${file.device}" else null
    EntryRow(iconFor(file), file.name, file.size, about, roomy, modifier) {
        if (roomy) {
            PixelButton("Open", { actions.openFile(file) }, icon = PixelIcons.OpenOut, enabled = exists)
        } else {
            PixelIconButton(PixelIcons.OpenOut, "Open", { actions.openFile(file) }, enabled = exists, tint = Px.Yellow)
        }
        if (actions.canEdit(file)) {
            PixelIconButton(PixelIcons.Pencil, "Edit (saved as a new file)", { actions.editFile(file) }, enabled = exists)
        }
        // In a small window the name needs the room, and Properties can show the folder, too.
        if (wide) PixelIconButton(PixelIcons.Folder, "Show in folder", { actions.showFile(file) }, enabled = exists)
        PixelIconButton(PixelIcons.Info, "Properties", { actions.showProperties(file) })
        PixelIconButton(PixelIcons.Cross, "Clear from history (the file stays)", { actions.forget(listOf(file)) })
        if (exists) PixelIconButton(PixelIcons.Trash, "Delete", { actions.delete(listOf(file)) }, tint = Px.Coral)
    }
}

@Composable
private fun FolderDeck(folder: Path, actions: ReceiveActions) {
    PixelDeck {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIcon(PixelIcons.Folder, contentDescription = null, tint = Px.Yellow)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Saving to", style = MaterialTheme.typography.labelSmall, color = Px.Muted)
                Text(folder.toString(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PixelButton("Change…", actions.changeFolder, kind = ButtonKind.SECONDARY)
            PixelButton("Open folder", actions.openFolder, icon = PixelIcons.Folder)
        }
    }
}
