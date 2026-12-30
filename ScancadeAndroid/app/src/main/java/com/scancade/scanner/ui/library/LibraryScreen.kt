package com.scancade.scanner.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.scancade.scanner.data.arranged
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentSummary
import com.scancade.scanner.data.ScanOrder
import com.scancade.scanner.data.shop
import com.scancade.scanner.smart.Money
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.DocumentScanner
import com.scancade.scanner.ui.document.CategoryDialog
import com.scancade.scanner.ui.document.ConfirmDialog
import com.scancade.scanner.ui.document.RenameDialog
import com.scancade.scanner.ui.formatDay
import com.scancade.scanner.ui.formatDayTime
import com.scancade.scanner.ui.HandleEvents
import com.scancade.scanner.ui.InstallWhenReady
import com.scancade.scanner.ui.LookForUpdates
import com.scancade.scanner.ui.NewsDialog
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.DayTime
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelArt
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.movedBy
import com.scancade.scanner.ui.pixel.Mover
import com.scancade.scanner.ui.pixel.moves
import com.scancade.scanner.ui.pixel.movesByName
import com.scancade.scanner.ui.pixel.MovingList
import com.scancade.scanner.ui.pixel.SortButton
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.PixelPicture
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PixelTick
import com.scancade.scanner.ui.pixel.PrizeTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.pixel.greetingAt
import com.scancade.scanner.ui.pixel.rememberHour
import com.scancade.scanner.ui.pixel.SectionTitle
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.rememberDocumentScanner
import com.scancade.scanner.ui.roomForWords
import com.scancade.scanner.ui.TIGHT
import com.scancade.scanner.ui.UpdateNotice
import java.io.File
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    onOpenDocument: (Long) -> Unit,
    onOpenReminders: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenIdPhotos: () -> Unit,
    onOpenSignatures: () -> Unit,
    onOpenExpenses: () -> Unit,
) {
    val container = appContainer()
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val docs by vm.documents.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val processing by vm.processing.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val asList by vm.asList.collectAsStateWithLifecycle()
    val sorted by vm.sorting.collectAsStateWithLifecycle()
    val newerVersion by container.updates.notice.collectAsStateWithLifecycle()
    LookForUpdates(container.updates)
    InstallWhenReady(container.updateDownload)
    val news by container.updates.sinceLastTime.collectAsStateWithLifecycle()
    if (news.isNotEmpty()) NewsDialog(news, container.updates::newsSeen)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var searching by rememberSaveable { mutableStateOf(false) }
    // Coming back to the search from selecting, the keyboard stays away.
    var typing by remember { mutableStateOf(true) }
    // The scan whose name is being changed or whose properties are shown.
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var showing by rememberSaveable { mutableStateOf<Long?>(null) }

    // Hold a scan to select it, and tap others to select them too. Only scans in the list count: whatever is done to
    // the selected ones, nothing happens to a scan that can't be seen.
    var picked by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    val selection = docs.orEmpty().filter { it.document.id in picked }
    val selecting = selection.isNotEmpty()
    var sorting by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val stopSelecting = { picked = emptySet(); sorting = false; deleting = false }
    LaunchedEffect(docs != null && !selecting) { if (docs != null && !selecting) stopSelecting() }
    // Taken away from its place, the one that is held gets moved instead of selected.
    val gridState = rememberLazyGridState()
    val mover = remember(gridState) { Mover<Long>(MovingGrid(gridState)) }
    var before by remember { mutableStateOf(emptySet<Long>()) }
    mover.shown = { docs.orEmpty().map { it.document.id } }
    mover.onStart = { picked = before }
    mover.onMoved = vm::moved
    LaunchedEffect(docs) { mover.caughtUp() }
    val toggle: (Long) -> Unit = { id -> typing = false; picked = if (id in picked) picked - id else picked + id }

    val closeSearch = { searching = false; vm.setQuery("") }
    BackHandler(enabled = searching) { closeSearch() }
    BackHandler(enabled = selecting) { stopSelecting() }

    val showMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    HandleEvents(vm.messages, showMessage)
    HandleEvents(vm.openDocument, onOpenDocument)
    HandleEvents(vm.sortedByHand) {
        scope.launch {
            val pressed = snackbar.showSnackbar("Your scans are in your own order now.", actionLabel = "Undo", duration = SnackbarDuration.Long)
            if (pressed == SnackbarResult.ActionPerformed) vm.undo()
        }
    }

    val scanner = rememberDocumentScanner(
        onScanned = { vm.createFromScan(it) },
        onError = showMessage,
        onCard = { vm.createFromScan(it, DocCategory.ID_CARD) },
    )
    scanner.screen?.let { screen ->
        screen()
        return
    }

    val hour = rememberHour(container.hourNow)
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                when {
                    selecting -> SelectionBar(
                        count = selection.size,
                        onAll = { picked = docs.orEmpty().map { it.document.id }.toSet() }.takeIf { selection.size < docs.orEmpty().size },
                        onClose = stopSelecting,
                    )
                    searching -> SearchBar(query, typing, vm::setQuery, closeSearch)
                    else -> HomeBar(hour, onSearch = { searching = true; typing = true }, onOpenSettings)
                }
                if (saving > 0) PixelProgress(Modifier.padding(horizontal = 12.dp))
            }
        },
        bottomBar = {
            if (selecting) SelectionDeck(
                one = selection.size == 1,
                onSetType = { sorting = true },
                onRename = { renaming = selection.first().document.id; stopSelecting() },
                onProperties = { showing = selection.first().document.id; stopSelecting() },
                onDelete = { deleting = true },
            ) else PixelDeck {
                val scan: @Composable (Modifier) -> Unit = { PixelButton("Scan", scanner.scan, it, icon = PixelIcons.Camera, large = true) }
                val beside = roomForWords() >= TIGHT
                if (!beside) scan(Modifier.fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val share = if (beside) Modifier else Modifier.weight(1f)
                    DeckItem(PixelIcons.Bell, "Reminders", onOpenReminders, share, badge = stats?.reminders ?: 0)
                    if (beside) scan(Modifier.weight(1f))
                    DeckItem(PixelIcons.Photos, "Import", scanner.importPhotos, share)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = docs?.let { docs -> mover.order?.let { moved -> docs.arranged(moved) { it.document.id } } ?: docs }
        val counts = stats
        if (list == null || counts == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { PixelLoading() }
            return@Scaffold
        }
        LazyVerticalGrid(
            // Below each other, two scans only stand side by side where both have room for their names.
            columns = GridCells.Adaptive(minSize = if (asList) 340.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) else 156.dp),
            modifier = Modifier.fillMaxSize().padding(padding).movedBy(mover),
            state = gridState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (asList) 10.dp else 14.dp),
        ) {
            if (!searching) wide { HomeBanner(counts, DayTime.at(hour)) }
            newerVersion?.takeIf { !searching }?.let { version -> wide { UpdateNotice(version, container.updateDownload, onLater = container.updates::later) } }
            if (counts.scans == 0) {
                wide { FirstScanHint() }
                wide { SpecialsPanel(onOpenIdPhotos, onOpenSignatures, scanner) }
                return@LazyVerticalGrid
            }
            if (!searching) wide { SpecialsPanel(onOpenIdPhotos, onOpenSignatures, scanner) }
            wide {
                BesideOrBelow(buttons = {
                    SortButton(ScanOrder.entries, sorted.order, { it.label }, vm::setOrder)
                    PixelIconButton(if (asList) PixelIcons.Category else PixelIcons.Rows, if (asList) "Show as grid" else "Show as list", { vm.setAsList(!asList) })
                }) {
                    SectionTitle(
                        if (searching) "Search" else "Your scans",
                        subtitle = when {
                            selecting -> "Tap others to select them too."
                            searching -> "Looks in names and inside the pages"
                            else -> "${sorted.order.label}. Hold one to select or drag it."
                        },
                    )
                }
            }
            wide { CategoryChips(selected = category, onSelect = { stopSelecting(); vm.setCategory(it) }) }
            if (!searching && (category == DocCategory.INVOICE || category == DocCategory.RECEIPT)) wide { ExpensesPanel(onOpenExpenses) }
            if (category == DocCategory.UNKNOWN && list.isNotEmpty()) wide {
                Text(
                    "Scancade couldn't tell what these are. Hold one, tap others like it, then tap Set type to sort them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Px.Muted,
                )
            }
            if (list.isEmpty()) {
                wide {
                    PixelPanel {
                        Text(
                            when {
                                query.isNotBlank() -> "Nothing matches \"$query\"."
                                category == DocCategory.UNKNOWN -> "Nothing to sort: every scan has a type."
                                else -> "No documents of this type yet."
                            },
                        )
                    }
                }
            }
            items(list, key = { it.document.id }) { summary ->
                val id = summary.document.id
                val ticked = (id in picked).takeIf { selecting }
                val taps = Modifier
                    .opensOrSelects(ticked, onOpen = { onOpenDocument(id) }, onToggle = { toggle(id) }, onHold = { before = picked; toggle(id); mover.hold(id) })
                    .movesByName(mover, id)
                // Only the others glide to their new places.
                val place = if (mover.order != null && mover.moving != id) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier.moves(mover, id)
                Box(place) {
                    val frame = if (ticked == true || mover.moving == id) Px.Yellow else Px.Line
                    if (asList) ScanRow(summary, id in processing, ticked, frame, taps) else ScanCard(summary, id in processing, ticked, frame, taps)
                }
            }
        }
    }

    fun find(id: Long?) = docs?.firstOrNull { it.document.id == id }
    find(renaming)?.let { summary ->
        RenameDialog(
            initial = summary.document.title,
            onConfirm = { vm.rename(summary.document.id, it); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    if (sorting && selecting) {
        CategoryDialog(
            selected = selection.map { it.document.categoryEnum }.distinct().singleOrNull(),
            onSelect = { vm.setCategory(selection, it); stopSelecting() },
            onDismiss = { sorting = false },
        )
    }
    find(showing)?.let { summary ->
        PropertiesDialog(
            summary = summary,
            sizeOf = vm::sizeOf,
            onRename = { showing = null; renaming = summary.document.id },
            onDismiss = { showing = null },
        )
    }
    if (deleting && selecting) {
        val pages = selection.sumOf { it.pageCount }
        val what = selection.singleOrNull()?.let { "\"${it.document.title}\" and " + if (pages == 1) "its page" else "its $pages pages" }
            ?: "The ${selection.size} scans you selected, with $pages pages,"
        ConfirmDialog(
            title = if (selection.size == 1) "Delete this scan?" else "Delete ${selection.size} scans?",
            message = "$what will be removed from this phone, with any reminders. It can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(selection); stopSelecting() },
            onDismiss = { deleting = false },
        )
    }
}

private class MovingGrid(private val grid: LazyGridState) : MovingList {
    override val places get() = grid.layoutInfo.visibleItemsInfo.map { MovingList.Place(it.key, it.offset, it.size) }
    override fun stay() = grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
    override suspend fun scrollBy(pixels: Float) {
        grid.scrollBy(pixels)
    }
}

private fun LazyGridScope.wide(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

/** The heading with its [buttons] beside it, or below it where large letters need the whole width. */
@Composable
private fun BesideOrBelow(buttons: @Composable () -> Unit, heading: @Composable () -> Unit) {
    val top = Modifier.padding(top = 6.dp)
    if (roomForWords() < 260) Column(top, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        heading()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
    } else Row(top, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { heading() }
        buttons()
    }
}

@Composable
private fun HomeBar(hour: Int, onSearch: () -> Unit, onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // On small phones the name gets smaller instead of breaking, and with very large letters it needs the robot's place.
        val room = roomForWords()
        val name = MaterialTheme.typography.run { if (room < 260) titleMedium else if (room < 350) headlineSmall else headlineMedium }
        if (room >= TIGHT) Box(Modifier.pixelPanel(border = Px.Yellow).padding(6.dp)) { PixelPicture(PixelArt.Robot, 36.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(greetingAt(hour), style = MaterialTheme.typography.bodySmall, color = Px.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Scancade", Modifier.semantics { heading() }, style = name, maxLines = 1)
        }
        PixelIconButton(PixelIcons.Search, "Search", onSearch)
        PixelIconButton(PixelIcons.Gear, "Settings", onOpenSettings)
    }
}

/** In place of the top bar while scans are selected. [onAll] is null once all of them are. */
@Composable
private fun SelectionBar(count: Int, onAll: (() -> Unit)?, onClose: () -> Unit) {
    Row(
        // As high as the bar it replaces, so that the list below stays where it is.
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIconButton(PixelIcons.Cross, "Stop selecting", onClose)
        Text("$count selected", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
        PixelButton(if (roomForWords() < 300) "All" else "Select all", onAll ?: {}, enabled = onAll != null, kind = ButtonKind.SECONDARY)
    }
}

/** In place of the buttons at the bottom while scans are selected. A name and properties belong to [one] scan. */
@Composable
private fun SelectionDeck(one: Boolean, onSetType: () -> Unit, onRename: () -> Unit, onProperties: () -> Unit, onDelete: () -> Unit) {
    val items = listOf<@Composable (Modifier) -> Unit>(
        { DeckItem(PixelIcons.Category, "Set type", onSetType, it) },
        { DeckItem(PixelIcons.Pencil, "Rename", onRename, it, enabled = one) },
        { DeckItem(PixelIcons.Info, "Properties", onProperties, it, enabled = one) },
        { DeckItem(PixelIcons.Trash, "Delete", onDelete, it, tint = Px.Coral) },
    )
    PixelDeck {
        for (row in items.chunked(if (roomForWords() < 300) 2 else 4)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { for (item in row) item(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SearchBar(query: String, typing: Boolean, onQuery: (String) -> Unit, onClose: () -> Unit) {
    // Ready to type as soon as search opens.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (typing) focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIconButton(PixelIcons.Back, "Close search", onClose)
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("Search scans", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
    }
}

@Composable
private fun HomeBanner(stats: LibraryStats, time: DayTime) {
    PixelPanel(padding = PaddingValues(2.dp), spacing = 0.dp) {
        Box(Modifier.fillMaxWidth().height(168.dp)) {
            ScanScene(time)
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelTag("No account, no ads", icon = PixelIcons.Lock, accent = Px.Cyan)
                // A hard-edged shadow keeps the words clear of the mountains behind them.
                val drop = with(LocalDensity.current) { 3.dp.toPx() }
                Text(
                    "Ready\nto scan?",
                    style = MaterialTheme.typography.displaySmall.copy(shadow = Shadow(Px.Night, Offset(drop, drop), blurRadius = 0.1f)),
                )
            }
        }
        Row(Modifier.fillMaxWidth().background(Px.Night).padding(vertical = 12.dp)) {
            Stat(stats.scans, if (stats.scans == 1) "Scan" else "Scans", Modifier.weight(1f))
            Stat(stats.pages, if (stats.pages == 1) "Page" else "Pages", Modifier.weight(1f))
            Stat(stats.reminders, if (stats.reminders == 1) "Reminder" else "Reminders", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(value: Int, label: String, modifier: Modifier) {
    Column(
        modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("$value", style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Px.Yellow)
    }
}

@Composable
private fun CategoryChips(selected: DocCategory?, onSelect: (DocCategory?) -> Unit) {
    val options: List<DocCategory?> = listOf(null) + DocCategory.entries
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option ->
            PixelChip(
                text = option?.label ?: "All",
                selected = selected == option,
                onClick = { onSelect(option) },
                icon = option?.let(PixelIcons::of) ?: PixelIcons.Category,
            )
        }
    }
}

private class Special(val icon: Sprite, val title: String, val about: String, val onOpen: () -> Unit)

/** What isn't an ordinary scan, and the signatures. The tiles are small, so that the scans below them stay in view. */
@Composable
private fun SpecialsPanel(onPhotos: () -> Unit, onSignatures: () -> Unit, scanner: DocumentScanner) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val beside = if (room >= 780.dp) 5 else if (room >= 470.dp) 3 else if (room >= 230.dp) 2 else 1
        val all = listOf(
            Special(PixelIcons.Portrait, "ID photos", "Ready to print", onPhotos),
            Special(PixelIcons.IdCard, "ID card", "Front and back", scanner.scanCard),
            Special(PixelIcons.Book, "Book", "Both pages", scanner.scanBook),
            Special(PixelIcons.Parts, "Large sheet", "Posters, plans", scanner.scanSheet),
            // It has a row for itself where no more than two stand beside each other.
            if (beside <= 2) Special(PixelIcons.Sign, "Signatures and stamps", "Make them once, use them on any page", onSignatures)
            else Special(PixelIcons.Sign, "Signatures", "And stamps", onSignatures),
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in all.chunked(beside)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (one in row) SpecialTile(one, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun SpecialTile(special: Special, modifier: Modifier) {
    Row(
        modifier.heightIn(min = 60.dp).pixelPanel().clickable(role = Role.Button, onClick = special.onOpen).padding(horizontal = 11.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIcon(special.icon, contentDescription = null, tint = Px.Yellow, size = 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(special.title, style = MaterialTheme.typography.titleMedium)
            Text(special.about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
    }
}

/** Above the receipts and above the invoices: everything that was paid or is to be paid, in one report. */
@Composable
private fun ExpensesPanel(onOpen: () -> Unit) {
    PixelPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Receipt, contentDescription = null, tint = Px.Yellow, size = 30.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Expenses", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text("Check your invoices and receipts, and make a report of them in Excel or PDF", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            }
        }
        PixelButton("Make a report", onOpen, Modifier.fillMaxWidth(), icon = PixelIcons.Document, kind = ButtonKind.SECONDARY)
    }
}

/** A tap opens the scan, and holding it ([onHold]) selects it. While others are selected ([ticked] isn't null), a tap selects it too. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.opensOrSelects(ticked: Boolean?, onOpen: () -> Unit, onToggle: () -> Unit, onHold: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return combinedClickable(
        role = if (ticked == null) Role.Button else Role.Checkbox,
        onClickLabel = when (ticked) { null -> "Open"; true -> "Unselect"; false -> "Select" },
        onLongClickLabel = if (ticked == true) "Unselect" else "Select",
        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onHold() },
        onClick = if (ticked == null) onOpen else onToggle,
    ).semantics { if (ticked != null) toggleableState = ToggleableState(ticked) }
}

@Composable
private fun Cover(path: String?, modifier: Modifier) {
    if (path != null) AsyncImage(File(path), contentDescription = null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
}

private fun pagesOf(summary: DocumentSummary): String = if (summary.pageCount == 1) "1 page" else "${summary.pageCount} pages"

private fun totalOf(summary: DocumentSummary): String? = summary.document.run { totalAmount?.let { Money(it, currency).format() } }

/** A narrow picture, as high as the [details] beside it turn out to be: with large letters they need more lines. */
@Composable
private fun BesidePicture(modifier: Modifier, picture: @Composable () -> Unit, details: @Composable () -> Unit) {
    Layout(contents = listOf(picture, details), modifier.fillMaxWidth()) { (pictures, texts), limits ->
        val wide = 64.dp.roundToPx()
        val start = wide + 6.dp.roundToPx()
        val text = texts.single().measure(Constraints.fixedWidth((limits.maxWidth - start).coerceAtLeast(0)))
        val image = pictures.single().measure(Constraints.fixed(wide, text.height))
        layout(limits.maxWidth, text.height) {
            image.placeRelative(0, 0)
            text.placeRelative(start, 0)
        }
    }
}

/** A scan in the list: a small picture and what is known about it beside that. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanRow(summary: DocumentSummary, processing: Boolean, ticked: Boolean?, border: Color, modifier: Modifier) {
    val doc = summary.document
    BesidePicture(modifier, picture = { Box(Modifier.pixelPanel(Px.Night, border)) { Cover(summary.coverPath, Modifier.fillMaxSize()) } }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).pixelPanel(border = border).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (processing) {
                    Text("Reading text…", style = MaterialTheme.typography.labelSmall, color = Px.Cyan)
                    PixelProgress()
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val small = MaterialTheme.typography.labelSmall
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(PixelIcons.of(doc.categoryEnum), contentDescription = null, tint = Px.of(doc.categoryEnum), size = 13.dp)
                        Text(doc.categoryEnum.label, color = Px.of(doc.categoryEnum), style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(formatDay(doc.docDate ?: doc.createdAt), color = Px.Muted, style = small)
                    Text(pagesOf(summary), color = Px.Muted, style = small)
                    totalOf(summary)?.let { Text(it, color = Px.Yellow, style = small) }
                }
            }
            if (ticked != null) PixelTick(ticked)
        }
    }
}

@Composable
private fun ScanCard(summary: DocumentSummary, processing: Boolean, ticked: Boolean?, border: Color, modifier: Modifier) {
    val doc = summary.document
    Column(
        Modifier
            .fillMaxWidth()
            .pixelPanel(border = border)
            .then(modifier),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.95f).background(Px.Night)) {
            Cover(summary.coverPath, Modifier.fillMaxSize())
            PixelTag(formatDay(doc.docDate ?: doc.createdAt), Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 8.dp, end = if (ticked == null) 8.dp else 40.dp))
            if (ticked != null) PixelTick(ticked, Modifier.align(Alignment.TopEnd).padding(8.dp))
            // Not before it has been read: until then nobody could tell.
            if (!processing || doc.categoryEnum != DocCategory.UNKNOWN) PixelTag(
                doc.categoryEnum.label,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                icon = PixelIcons.of(doc.categoryEnum),
                accent = Px.of(doc.categoryEnum),
            )
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                doc.title,
                Modifier.heightIn(min = 40.dp),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (processing) {
                Text("Reading text…", style = MaterialTheme.typography.labelSmall, color = Px.Cyan)
                PixelProgress()
            } else {
                val pages = pagesOf(summary)
                val total = totalOf(summary)
                Row(
                    Modifier.fillMaxWidth().background(Px.PanelHigh),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrizeTag(total ?: pages)
                    // With larger letters there is no room left for more than a dot or two of it.
                    if (LocalDensity.current.fontScale <= 1.3f) Text(
                        if (total != null) pages else when (ticked) { null -> "Open"; true -> "Selected"; false -> "Select" },
                        Modifier.weight(1f).padding(end = 2.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PropertiesDialog(summary: DocumentSummary, sizeOf: suspend (Long) -> Long?, onRename: () -> Unit, onDismiss: () -> Unit) {
    val doc = summary.document
    var size by remember(doc.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(doc.id, doc.updatedAt, summary.pageCount) {
        val bytes = sizeOf(doc.id)
        size = if (bytes == null) "Unknown" else formatSize(bytes)
    }
    PixelDialog(
        title = "Properties",
        onDismiss = onDismiss,
        icon = PixelIcons.Info,
        buttons = {
            PixelButton("Rename", onRename, kind = ButtonKind.SECONDARY)
            PixelButton("Close", onDismiss)
        },
    ) {
        Property("Name", doc.title)
        Property("Type", doc.categoryEnum.label)
        Property("Pages", "${summary.pageCount}")
        Property("Size on this phone", size ?: "Counting…")
        Property("Scanned", formatDayTime(doc.createdAt))
        Property("Last changed", formatDayTime(doc.updatedAt))
        doc.docDate?.let { Property("Date on it", formatDay(it)) }
        doc.totalAmount?.let { Property("Total", Money(it, doc.currency).format()) }
        doc.shop?.let { Property("Shop", it) }
    }
}

@Composable
private fun Property(name: String, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = Px.Muted)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.ENGLISH, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes bytes"
}

@Composable
private fun FirstScanHint() {
    PixelPanel {
        Text("No scans yet", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(
            "Press Scan to photograph your first document, or Import to use photos you already have. " +
                "Scancade finds the edges, names it for you, and reads the text so you can search it later.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text("Your scans stay on this phone until you share them.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
    }
}
