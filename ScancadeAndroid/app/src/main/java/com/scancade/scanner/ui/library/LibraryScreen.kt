package com.scancade.scanner.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentSummary
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.shop
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.smart.Money
import com.scancade.scanner.ui.HandleEvents
import com.scancade.scanner.ui.InstallWhenReady
import com.scancade.scanner.ui.LookForUpdates
import com.scancade.scanner.ui.NewsDialog
import com.scancade.scanner.ui.UpdateNotice
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.document.CategoryDialog
import com.scancade.scanner.ui.document.ConfirmDialog
import com.scancade.scanner.ui.document.MenuItem
import com.scancade.scanner.ui.document.RenameDialog
import com.scancade.scanner.ui.formatDay
import com.scancade.scanner.ui.formatDayTime
import com.scancade.scanner.ui.pixel.ButtonKind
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
import com.scancade.scanner.ui.pixel.PixelPicture
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PrizeTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.pixel.SectionTitle
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.rememberDocumentScanner
import com.scancade.scanner.ui.rememberDownload
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import java.util.Locale

@Composable
fun LibraryScreen(
    onOpenDocument: (Long) -> Unit,
    onOpenReminders: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenIdPhotos: () -> Unit,
) {
    val container = appContainer()
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val docs by vm.documents.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val processing by vm.processing.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val newerVersion by container.updates.notice.collectAsStateWithLifecycle()
    LookForUpdates(container.updates)
    InstallWhenReady(container.updateDownload)
    val news by container.updates.sinceLastTime.collectAsStateWithLifecycle()
    if (news.isNotEmpty()) NewsDialog(news, container.updates::newsSeen)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var searching by rememberSaveable { mutableStateOf(false) }
    // The scan whose name is being changed, whose properties are shown, or that is about to be deleted.
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var sorting by rememberSaveable { mutableStateOf<Long?>(null) }
    var showing by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }

    val closeSearch = { searching = false; vm.setQuery("") }
    BackHandler(enabled = searching) { closeSearch() }

    val showMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    HandleEvents(vm.messages, showMessage)
    HandleEvents(vm.openDocument, onOpenDocument)
    HandleEvents(vm.share) { result -> ShareUtil.shareFiles(context, result.files, result.mime, "Share expenses") }
    val download = rememberDownload(showMessage)

    val gridState = rememberLazyGridState()
    val scanner = rememberDocumentScanner(
        onScanned = { vm.createFromScan(it) },
        onError = showMessage,
        onCard = { vm.createFromScan(it, DocCategory.ID_CARD) },
    )
    scanner.screen?.let { screen ->
        screen()
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                if (searching) SearchBar(query, vm::setQuery, closeSearch) else HomeBar(onSearch = { searching = true }, onOpenSettings)
                if (saving > 0) PixelProgress(Modifier.padding(horizontal = 12.dp))
            }
        },
        bottomBar = {
            PixelDeck {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DeckItem(PixelIcons.Bell, "Reminders", onOpenReminders, badge = stats?.reminders ?: 0)
                    PixelButton("Scan", scanner.scan, Modifier.weight(1f), icon = PixelIcons.Camera, large = true)
                    DeckItem(PixelIcons.Photos, "Import", scanner.importPhotos)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = docs
        val counts = stats
        if (list == null || counts == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { PixelLoading() }
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            state = gridState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!searching) wide { HomeBanner(counts) }
            newerVersion?.takeIf { !searching }?.let { version -> wide { UpdateNotice(version, container.updateDownload, onLater = container.updates::later) } }
            if (counts.scans == 0) {
                wide { FirstScanHint() }
                wide { IdPanel(onOpenIdPhotos, scanner.scanCard) }
                return@LazyVerticalGrid
            }
            if (!searching) wide { IdPanel(onOpenIdPhotos, scanner.scanCard) }
            wide {
                SectionTitle(
                    if (searching) "Search" else "Your scans",
                    Modifier.padding(top = 6.dp),
                    subtitle = if (searching) "Looks in names and inside the pages" else "Last changed first. Hold one for more.",
                )
            }
            wide { CategoryChips(selected = category, onSelect = vm::setCategory) }
            if (!searching && category == DocCategory.INVOICE) wide { ExpensesPanel(onShare = vm::shareExpenses, onDownload = { download(vm::downloadExpenses) }) }
            if (category == DocCategory.UNKNOWN && list.isNotEmpty()) wide {
                Text(
                    "Scancade couldn't tell what these are. Hold one and tap Set type to sort it.",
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
                DocumentCard(
                    summary = summary,
                    processing = id in processing,
                    onClick = { onOpenDocument(id) },
                    onRename = { renaming = id },
                    onSetType = { sorting = id },
                    onProperties = { showing = id },
                    onDelete = { deleting = id },
                )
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
    find(sorting)?.let { summary ->
        CategoryDialog(
            selected = summary.document.categoryEnum,
            onSelect = { vm.setCategory(summary.document.id, it); sorting = null },
            onDismiss = { sorting = null },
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
    find(deleting)?.let { summary ->
        val doc = summary.document
        ConfirmDialog(
            title = "Delete this scan?",
            message = "\"${doc.title}\" and " + (if (summary.pageCount == 1) "its page" else "its ${summary.pageCount} pages") +
                " will be removed from this phone, with any reminders. It can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { deleting = null; vm.delete(doc.id, doc.title) },
            onDismiss = { deleting = null },
        )
    }
}

private fun LazyGridScope.wide(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun HomeBar(onSearch: () -> Unit, onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.pixelPanel(border = Px.Yellow).padding(6.dp)) { PixelPicture(PixelArt.Robot, 36.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val greeting = when (LocalTime.now().hour) {
                in 5..11 -> "Good morning"
                in 12..17 -> "Good afternoon"
                else -> "Good evening"
            }
            Text(greeting, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            Text("Scancade", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        PixelIconButton(PixelIcons.Search, "Search", onSearch)
        PixelIconButton(PixelIcons.Gear, "Settings", onOpenSettings)
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    // Ready to type as soon as search opens.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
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
private fun HomeBanner(stats: LibraryStats) {
    PixelPanel(padding = PaddingValues(2.dp), spacing = 0.dp) {
        Box(Modifier.fillMaxWidth().height(168.dp)) {
            ScanScene()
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

/** The way to a print sheet of ID photos, which need no scan, and to both sides of an ID in one scan. */
@Composable
private fun IdPanel(onPhotos: () -> Unit, onScanCard: () -> Unit) {
    PixelPanel {
        IdRow(PixelIcons.Portrait, "ID photos", "1×1, 2×2 and passport size, ready to print", "Make", onPhotos)
        IdRow(PixelIcons.IdCard, "ID front and back", "Both sides in one scan, printed in their real size", "Scan ID", onScanCard)
    }
}

@Composable
private fun IdRow(icon: Sprite, title: String, about: String, action: String, onAction: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIcon(icon, contentDescription = null, tint = Px.Yellow, size = 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
        PixelButton(action, onAction, kind = ButtonKind.SECONDARY)
    }
}

/** Above the invoices: everything that was paid or is to be paid, in one spreadsheet. */
@Composable
private fun ExpensesPanel(onShare: () -> Unit, onDownload: () -> Unit) {
    PixelPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Receipt, contentDescription = null, tint = Px.Yellow, size = 30.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Expenses", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text("Your invoices and receipts in one spreadsheet", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelButton("Share", onShare, Modifier.weight(1f), icon = PixelIcons.Share, kind = ButtonKind.SECONDARY)
            PixelButton("Download", onDownload, Modifier.weight(1.2f), icon = PixelIcons.Download, kind = ButtonKind.SECONDARY)
        }
    }
}

/** Tap to open it; hold it for everything else. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentCard(
    summary: DocumentSummary,
    processing: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onSetType: () -> Unit,
    onProperties: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        DocumentCardFace(
            summary,
            processing,
            Modifier.combinedClickable(
                role = Role.Button,
                onClickLabel = "Open",
                onLongClickLabel = "More",
                onLongClick = { menu = true },
                onClick = onClick,
            ),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, border = BorderStroke(2.dp, Px.Line)) {
            MenuItem("Open", PixelIcons.Document) { menu = false; onClick() }
            MenuItem("Rename", PixelIcons.Pencil) { menu = false; onRename() }
            MenuItem("Set type", PixelIcons.Category) { menu = false; onSetType() }
            MenuItem("Properties", PixelIcons.Info) { menu = false; onProperties() }
            MenuItem("Delete", PixelIcons.Trash, Px.Coral) { menu = false; onDelete() }
        }
    }
}

@Composable
private fun DocumentCardFace(summary: DocumentSummary, processing: Boolean, modifier: Modifier) {
    val doc = summary.document
    Column(
        Modifier
            .fillMaxWidth()
            .pixelPanel()
            .then(modifier),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.95f).background(Px.Night)) {
            summary.coverPath?.let { path ->
                AsyncImage(
                    model = File(path),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            PixelTag(formatDay(doc.docDate ?: doc.createdAt), Modifier.align(Alignment.TopStart).padding(8.dp))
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
                val pages = if (summary.pageCount == 1) "1 page" else "${summary.pageCount} pages"
                val total = doc.totalAmount?.let { Money(it, doc.currency).format() }
                Row(
                    Modifier.fillMaxWidth().background(Px.PanelHigh),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrizeTag(total ?: pages)
                    Text(
                        if (total != null) pages else "Open",
                        Modifier.weight(1f).padding(end = 6.dp),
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
