package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.arranged
import com.scancade.scanner.desktop.Activity
import com.scancade.scanner.desktop.Prefs
import com.scancade.scanner.desktop.Status
import com.scancade.scanner.desktop.formatSize
import com.scancade.scanner.desktop.formatWhen
import com.scancade.scanner.desktop.isSameDay
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.HistoryEntry
import com.scancade.scanner.desktop.HistoryOrder
import com.scancade.scanner.desktop.entriesOf
import com.scancade.scanner.desktop.id
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DayTime
import com.scancade.scanner.ui.pixel.PixelArt
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.layout.EvenRows
import com.scancade.scanner.ui.pixel.KeyboardFocus
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelPicture
import com.scancade.scanner.ui.pixel.PixelTooltip
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PrizeTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.pixel.greetingAt
import com.scancade.scanner.ui.pixel.SectionTitle
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.Mover
import com.scancade.scanner.ui.pixel.MovingList
import com.scancade.scanner.ui.pixel.SortButton
import com.scancade.scanner.ui.pixel.movedBy
import com.scancade.scanner.ui.pixel.moves
import com.scancade.scanner.ui.pixel.movesByName
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.rearranged
import com.scancade.scanner.desktop.kind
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
    /** Sorts the list in another way. The ids are those of the entries as they are sorted now. */
    val sort: (HistoryOrder, List<String>) -> Unit = { _, _ -> },
    /** The user dragged an entry: all their ids in the new order. */
    val moved: (List<String>) -> Unit = {},
    /** Asks first, then empties the list, or takes those off it that are shown; the files stay. */
    val clearHistory: () -> Unit = {},
    /** The user says what these files are. */
    val setType: (List<ReceivedFile>, DocCategory) -> Unit = { _, _ -> },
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
    /** Receipts and invoices, for one report. */
    val openExpenses: () -> Unit = {},
    /** Several photos of one poster or plan, joined into one picture. */
    val openSheet: () -> Unit = {},
    val openSignatures: () -> Unit = {},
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
    /** The user's own order of the entries, by their ids. */
    own: List<String> = emptyList(),
    /** The entries of several files, by their ids, that show each file. */
    unfolded: MutableState<Set<String>> = remember { mutableStateOf(emptySet()) },
    /** The only type that is shown, or null for all of them. */
    typeShown: MutableState<DocCategory?> = remember { mutableStateOf(null) },
    /** How many documents are still to be read, to find out what they are. */
    toRead: Int = 0,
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
            LeftSide(
                Modifier.width(352.dp).fillMaxHeight().padding(top = 4.dp, bottom = 12.dp),
                code = { Column(Modifier.verticalScroll(rememberScrollState())) { PairingPanel(status, prefs, actions, startShowing) } },
                below = { room -> NewPages(room, actions) },
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(top = 4.dp)) {
              // In a low window, the buttons for the types would leave no room for the files.
              val tall = maxHeight >= 560.dp
              val broad = maxWidth >= 560.dp
              Column {
                StatusBanner(status, activity, received, now, actions)
                val list = rememberLazyListState()
                val type = typeShown.value
                val sorted = remember(received, prefs.historyOrder, prefs.folder, own) { prefs.historyOrder.sort(entriesOf(received), own, prefs.folder) }
                val those = remember(received, type) { if (type == null) received else received.filter { it.kind == type } }
                val chosen = remember(sorted, those) { if (type == null) sorted else prefs.historyOrder.sort(entriesOf(those), own, prefs.folder) }
                Row(
                    Modifier.padding(top = 18.dp, bottom = 10.dp).padding(end = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle(
                        "History",
                        Modifier.weight(1f),
                        subtitle = when {
                            received.isEmpty() -> "Every file you receive is listed here"
                            toRead >= WORTH_SAYING -> "Reading $toRead documents to find out what they are"
                            type != null -> "${those.size} of ${plural(received.size, "file")}, ${prefs.historyOrder.says}. Drag one to move it."
                            else -> "${plural(received.size, "file")}, ${prefs.historyOrder.says}. Drag one to move it."
                        },
                    )
                    val choose: (DocCategory?) -> Unit = {
                        typeShown.value = it
                        list.requestScrollToItem(0)
                    }
                    if (received.isNotEmpty()) {
                        if (!tall) TypeButton(type, choose)
                        SortButton(HistoryOrder.entries, prefs.historyOrder, { it.label }) { order ->
                            actions.sort(order, sorted.map { it.id })
                            // It would stay with the entry that was on top until now.
                            list.requestScrollToItem(0)
                        }
                        val clear = if (type == null) "Clear history" else "Clear these"
                        if (broad) PixelButton(clear, actions.clearHistory, icon = PixelIcons.Trash, kind = ButtonKind.SECONDARY, enabled = those.isNotEmpty())
                        else PixelIconButton(PixelIcons.Trash, clear, actions.clearHistory, enabled = those.isNotEmpty())
                    }
                }
                if (received.isEmpty()) {
                    NothingYet()
                } else {
                    val mover = remember(list) { Mover<String>(MovingRows(list)) }
                    mover.shown = { chosen.map { it.id } }
                    // Those that aren't shown now stay where they are.
                    mover.onMoved = { shown -> actions.moved(rearranged(sorted.map { it.id }, shown)) }
                    LaunchedEffect(chosen) { mover.caughtUp() }
                    val entries = mover.order?.let { moved -> chosen.arranged(moved) { it.id } } ?: chosen
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        // In a small window the name of a file needs the room more than the word on a button.
                        val roomy = maxWidth >= 620.dp
                        // With every button, a name still needs some room beside them.
                        val wide = maxWidth >= 680.dp
                        LazyColumn(
                            Modifier.fillMaxSize().padding(end = 14.dp).movedBy(mover),
                            state = list,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            if (tall) item("types") {
                                TypeChips(type) {
                                    typeShown.value = it
                                    list.requestScrollToItem(0)
                                }
                            }
                            if (type != null && entries.isEmpty()) item("none") { NoneOfThese(type) }
                            for (entry in entries) {
                                val isMoving = mover.moving == entry.id
                                val border = if (isMoving) Px.Yellow else Px.Line
                                // Only the others glide to their new places.
                                val place: @Composable LazyItemScope.() -> Modifier = {
                                    (if (mover.order != null && !isMoving) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier.moves(mover, entry.id))
                                        .movesByName(mover, entry.id).heldByMouse(mover, entry.id)
                                }
                                if (!entry.isGroup) {
                                    item(entry.id) {
                                        entry.files.single().let { FileRow(it, exists(it.path), now, roomy, wide, actions, place(), border, Modifier.heldByMouse(mover, entry.id)) }
                                    }
                                    continue
                                }
                                // Its files go with it, so they needn't be shown meanwhile.
                                val open = entry.id in unfolded.value && !isMoving
                                item(entry.id) {
                                    GroupRow(entry, open, exists(entry.files.first().path), now, roomy, prefs.folder, actions, place(), border, Modifier.heldByMouse(mover, entry.id)) {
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
        }
        FolderDeck(prefs.folder, actions)
    }
}

/** Fewer than this are read before anyone could read that they are being read. */
private const val WORTH_SAYING = 4

private class MovingRows(private val list: LazyListState) : MovingList {
    override val places get() = list.layoutInfo.run { visibleItemsInfo.map { MovingList.Place(it.key, IntOffset(0, it.offset), IntSize(viewportSize.width, it.size)) } }
    override fun stay() = list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    override suspend fun scrollBy(pixels: Float) {
        list.scrollBy(pixels)
    }
}

/** An entry is held as soon as the mouse button goes down on it, but not on one of its buttons, except the picture of its type. */
private fun Modifier.heldByMouse(mover: Mover<String>, id: String) = pointerInput(mover, id) {
    awaitEachGesture {
        awaitFirstDown()
        if (!currentEvent.buttons.isSecondaryPressed) mover.hold(id)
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
            Text(greetingAt(now.hour), style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Scancade", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                PixelTag("Desktop", icon = PixelIcons.Computer, accent = Px.Cyan)
            }
        }
        PixelIconButton(PixelIcons.Gear, "Settings", actions.openSettings)
    }
}

/**
 * The code, and [below] it whatever fits into the room it leaves, which is less while the code is showing. The code never
 * pushes the buttons out of the window: rather, what is in its panel scrolls.
 */
@Composable
private fun LeftSide(modifier: Modifier, code: @Composable () -> Unit, below: @Composable (room: Dp) -> Unit) = SubcomposeLayout(modifier) { size ->
    val width = size.maxWidth
    val height = size.maxHeight
    val gap = 12.dp.roundToPx()
    val top = subcompose("code", code).map { it.measure(Constraints(width, width, 0, maxOf(0, height - gap - SmallButtons.roundToPx()))) }
    val start = top.maxOf { it.height } + gap
    val room = maxOf(0, height - start)
    val rest = subcompose("below") { below(room.toDp()) }.map { it.measure(Constraints(width, width, 0, room)) }
    layout(width, height) {
        top.forEach { it.place(0, 0) }
        rest.forEach { it.place(0, start) }
    }
}

/** Three rows of buttons with only their names. */
private val SmallButtons = 164.dp
/** One with a few words about it, which fit on one line also at 100%. */
private val LargeButton = 80.dp
/** The least that a place to drop files on is worth showing for. */
private val DropPlaceLeast = 56.dp

/** Pages that don't come from the phone. With more [room], the buttons say more, and there is a place to drop files on. */
@Composable
private fun NewPages(room: Dp, actions: ReceiveActions) {
    // With the last button low and without its few words, if there is no room for them.
    val usual = LargeButton * 2 + 48.dp + 20.dp
    val explained = room >= usual
    val withDropPlace = room >= usual + 12.dp + DropPlaceLeast
    val allExplained = room >= LargeButton * 3 + 20.dp + if (withDropPlace) 12.dp + DropPlaceLeast else 0.dp
    val each = when {
        withDropPlace -> LargeButton
        allExplained -> ((room - 20.dp) / 3).coerceAtMost(120.dp)
        explained -> ((room - 68.dp) / 2).coerceAtMost(120.dp)
        else -> 48.dp
    }
    val last = if (allExplained) each else 48.dp
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable
            fun RowScope.button(name: String, hint: String, icon: Sprite, high: Dp = each, onClick: () -> Unit) =
                PixelButton(name, onClick, Modifier.weight(1f).height(high), icon = icon, kind = ButtonKind.SECONDARY, hint = hint.takeIf { high >= LargeButton }, beside = 6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                button("Import", "Pictures, PDFs", PixelIcons.Photos, onClick = actions.importPictures)
                button("Camera", "Use a webcam", PixelIcons.Camera, onClick = actions.openCamera)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                button("IDs", "Cards, photos", PixelIcons.IdCard, onClick = actions.openIds)
                button("Expenses", "Make a report", PixelIcons.Receipt, onClick = actions.openExpenses)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                button("Large sheet", "Posters, maps", PixelIcons.Parts, last, actions.openSheet)
                button("Signatures", "And stamps", PixelIcons.Sign, last, actions.openSignatures)
            }
        }
        if (withDropPlace) DropPlace(Modifier.fillMaxWidth().weight(1f), room - each * 2 - last - 32.dp, actions.importPictures)
    }
}

/** Files can be dropped anywhere on the window. This is where people see that they can. */
@Composable
private fun DropPlace(modifier: Modifier, height: Dp, onChoose: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused = source.collectIsFocusedAsState().value && KeyboardFocus.shown
    val line = if (focused) Px.Cyan else if (hovered) Px.Yellow else Px.Line
    Column(
        modifier
            .background(Px.Night.copy(alpha = if (hovered) 0.6f else 0.35f))
            .drawBehind {
                val edge = 2.dp.toPx()
                val dash = 10.dp.toPx()
                drawRect(line, Offset(edge / 2, edge / 2), Size(size.width - edge, size.height - edge), style = Stroke(edge, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.6f))))
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, role = Role.Button, onClick = onChoose)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        if (height >= 172.dp) Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            PixelPicture(PixelArt.Page, 40.dp)
            PixelPicture(PixelArt.Robot, 52.dp)
        }
        Text("Drop pictures or PDFs here", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        if (height >= 92.dp) Text("Or click here to choose them.", style = MaterialTheme.typography.bodySmall, color = Px.Muted, textAlign = TextAlign.Center)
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
            ScanScene(DayTime.at(now.hour))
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
private fun ColumnScope.NothingYet() = BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 12.dp)) {
    val roomy = maxHeight >= 330.dp
    val align = if (roomy) TextAlign.Center else TextAlign.Start
    Column(
        Modifier.fillMaxWidth().then(if (roomy) Modifier.fillMaxHeight() else Modifier).pixelPanel().verticalScroll(rememberScrollState()).padding(if (roomy) 28.dp else 14.dp),
        horizontalAlignment = if (roomy) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(if (roomy) 14.dp else 10.dp, if (roomy) Alignment.CenterVertically else Alignment.Top),
    ) {
        if (roomy) Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
            PixelPicture(PixelArt.Page, 56.dp)
            PixelPicture(PixelArt.Robot, 72.dp)
        }
        Text("Nothing received yet", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = align)
        Text(
            "Show the code, scan it with your phone and send a document. It will appear here and in the folder below.",
            style = MaterialTheme.typography.bodyLarge, textAlign = align,
        )
        Text("Files come straight from your phone, never through the internet.", style = MaterialTheme.typography.bodySmall, color = Px.Teal, textAlign = align)
        Text(
            "To edit pictures that are already on this computer, press Import or drop them on this window.",
            style = MaterialTheme.typography.bodySmall, color = Px.Muted, textAlign = align,
        )
    }
}

internal fun iconFor(file: ReceivedFile): Pair<Sprite, Color> = when {
    file.mime == "application/pdf" || file.name.endsWith(".pdf", true) -> PixelIcons.Document to Px.Yellow
    file.mime.startsWith("image/") -> PixelIcons.Picture to Px.Cyan
    file.name.endsWith(".xlsx", true) -> PixelIcons.Receipt to Px.Teal
    file.mime.startsWith("text/") -> PixelIcons.Letters to Px.Teal
    else -> PixelIcons.Document to Px.Muted
}

/** All types, as in the phone app: only those that are of the chosen one are listed. */
@Composable
private fun TypeChips(chosen: DocCategory?, onChoose: (DocCategory?) -> Unit) = EvenRows(Modifier.fillMaxWidth(), between = 0.dp) {
    for (type in listOf(null) + DocCategory.entries) {
        PixelChip(type?.label ?: "All", selected = type == chosen, onClick = { onChoose(type) }, icon = type?.let(PixelIcons::of) ?: PixelIcons.Category)
    }
}

@Composable
private fun NoneOfThese(type: DocCategory) = PixelPanel {
    Text("Nothing under ${type.label}", style = MaterialTheme.typography.titleMedium)
    Text("Is a file under the wrong type? Press All, then click the picture on its left to change it.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
}

/** The same in a low window. */
@Composable
private fun TypeButton(chosen: DocCategory?, onChoose: (DocCategory?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val tint = if (chosen == null) Color.White else Px.Yellow
        PixelIconButton(chosen?.let(PixelIcons::of) ?: PixelIcons.Category, "Show: ${chosen?.label ?: "All"}", { open = true }, tint = tint)
        TypeMenu(open, listOf(null) + DocCategory.entries, chosen, { open = false }, onChoose)
    }
}

/** Types to choose from; null among them is for all. */
@Composable
private fun <T : DocCategory?> TypeMenu(open: Boolean, types: List<T>, chosen: DocCategory?, onDismiss: () -> Unit, onChoose: (T) -> Unit) {
    DropdownMenu(open, onDismissRequest = onDismiss, border = BorderStroke(2.dp, Px.Line)) {
        for (type in types) {
            val isChosen = type == chosen
            DropdownMenuItem(
                text = { Text(type?.label ?: "All", style = MaterialTheme.typography.bodyLarge, color = if (isChosen) Px.Yellow else Color.White) },
                leadingIcon = { PixelIcon(type?.let(PixelIcons::of) ?: PixelIcons.Category, contentDescription = null, tint = type?.let(Px::of) ?: Color.White) },
                onClick = {
                    onDismiss()
                    onChoose(type)
                },
                modifier = Modifier.semantics { selected = isChosen },
            )
        }
    }
}

/** What an entry is ([kind], or null for several types), to be changed with a click. [grip] is for dragging the entry by it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TypeBox(kind: DocCategory?, grip: Modifier, onChoose: (DocCategory) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused = source.collectIsFocusedAsState().value && KeyboardFocus.shown
    val accent = kind?.let(Px::of) ?: Px.Yellow
    val says = "${kind?.label ?: "Several types"}: change the type"
    Box {
        TooltipArea(tooltip = { PixelTooltip(says) }, delayMillis = 450) {
            Box(
                Modifier.size(52.dp).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(source, indication = null, role = Role.Button) { open = true }
                    .then(grip)
                    .semantics { contentDescription = says }
                    .pixelPanel(fill = if (hovered) Px.PanelHigh else Px.Night, border = if (focused) Px.Cyan else if (hovered) Px.Yellow else accent),
                contentAlignment = Alignment.Center,
            ) { PixelIcon(kind?.let(PixelIcons::of) ?: PixelIcons.Category, contentDescription = null, tint = accent, size = 24.dp) }
        }
        TypeMenu(open, DocCategory.toChoose, kind, { open = false }, onChoose)
    }
}

/** One line of the History: what it is, and the buttons for it. */
@Composable
private fun EntryRow(
    kind: DocCategory?,
    grip: Modifier,
    setType: (DocCategory) -> Unit,
    name: String,
    size: Long,
    /** When it came and from whom; null if it can't be found. */
    about: String?,
    roomy: Boolean,
    modifier: Modifier,
    border: Color,
    buttons: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().pixelPanel(border = border).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (roomy) 12.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TypeBox(kind, grip, setType)
        Column(Modifier.weight(1f).padding(horizontal = if (roomy) 0.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.background(Px.PanelHigh), verticalAlignment = Alignment.CenterVertically) {
                PrizeTag(formatSize(size))
                // In a small window its picture must do.
                if (kind != null && roomy) {
                    Text(kind.label, Modifier.padding(start = 4.dp, end = 6.dp), style = MaterialTheme.typography.labelSmall, color = Px.of(kind), maxLines = 1)
                }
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
    modifier: Modifier,
    border: Color,
    grip: Modifier,
    toggle: () -> Unit,
) {
    val about = if (exists) "${entry.count} · ${formatWhen(entry.arrived, now)} · ${entry.device}" else null
    EntryRow(entry.kind, grip, { actions.setType(entry.files, it) }, entry.title(saveFolder), entry.size, about, roomy, modifier, border) {
        val (arrow, says) = if (open) PixelIcons.ArrowUp to "Hide files" else PixelIcons.ArrowDown to "Show files"
        if (roomy) PixelButton(says, toggle, icon = arrow, kind = ButtonKind.SECONDARY) else PixelIconButton(arrow, says, toggle, tint = Px.Yellow)
        PixelIconButton(PixelIcons.Folder, "Open their folder", { actions.openFolderOf(entry.files) }, enabled = exists)
        PixelIconButton(PixelIcons.Cross, "Clear from history (the ${entry.files.size} files stay)", { actions.forget(entry.files) })
        if (exists) PixelIconButton(PixelIcons.Trash, "Delete all ${entry.files.size}", { actions.delete(entry.files) }, tint = Px.Coral)
    }
}

@Composable
private fun FileRow(
    file: ReceivedFile,
    exists: Boolean,
    now: LocalDateTime,
    roomy: Boolean,
    wide: Boolean,
    actions: ReceiveActions,
    modifier: Modifier,
    border: Color = Px.Line,
    grip: Modifier = Modifier,
) {
    val about = if (exists) "${formatWhen(file.receivedAt, now)} · ${file.device}" else null
    EntryRow(file.kind, grip, { actions.setType(listOf(file), it) }, file.name, file.size, about, roomy, modifier, border) {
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
