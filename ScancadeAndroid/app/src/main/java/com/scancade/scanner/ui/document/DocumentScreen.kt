package com.scancade.scanner.ui.document

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.asExpense
import com.scancade.scanner.data.correctedBy
import com.scancade.scanner.data.shop
import com.scancade.scanner.expenses.Currencies
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.ui.expenses.CorrectionWindow
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.reminders.Notifications
import com.scancade.scanner.ui.HandleEvents
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.formatDayTime
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.SectionTitle
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.rememberDocumentScanner
import com.scancade.scanner.ui.DownloadDeck
import com.scancade.scanner.ui.rememberDownload
import com.scancade.scanner.ui.scanPairingQr
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

private const val NOTIFICATIONS_OFF = "Scancade can't alert you yet. Turn on its notifications in your phone's settings."

private enum class DocDialog { RENAME, CATEGORY, DETAILS, FILTER_ALL, DELETE, REMINDER_DATE, DATE }

private val dateSaver = listSaver<DetectedDate?, Any>(
    save = { date -> if (date == null) emptyList() else listOf(date.date.toEpochDay(), date.kind.name, date.context, date.unsure) },
    restore = { if (it.isEmpty()) null else DetectedDate(LocalDate.ofEpochDay(it[0] as Long), DateKind.valueOf(it[1] as String), it[2] as String, it[3] as Boolean) },
)

@Composable
fun DocumentScreen(documentId: Long, onBack: () -> Unit, onOpenPage: (Long) -> Unit, onSign: (Long) -> Unit) {
    val container = appContainer()
    val vm: DocumentViewModel = viewModel(key = "document-$documentId") { DocumentViewModel(documentId, container) }
    val doc by vm.document.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val insights by vm.insights.collectAsStateWithLifecycle()
    val processing by vm.processing.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val paired by vm.pairedComputer.collectAsStateWithLifecycle()
    val paper by vm.paperSize.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var dialog by rememberSaveable { mutableStateOf<DocDialog?>(null) }
    /** The one that is put right; none if one is added. */
    var date by rememberSaveable(stateSaver = dateSaver) { mutableStateOf(null) }
    var pageToDelete by remember { mutableStateOf<Long?>(null) }
    var exportTarget by rememberSaveable { mutableStateOf<ExportTarget?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }

    val showMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    HandleEvents(vm.messages, showMessage)
    val download = rememberDownload(showMessage)
    HandleEvents(vm.share) { result -> ShareUtil.shareFiles(context, result.files, result.mime) }
    HandleEvents(vm.drive) { result ->
        if (!ShareUtil.saveToDrive(context, result.files, result.mime)) showMessage("Google Drive didn't open. Try Share instead.")
    }
    // Deleted here, or before a reminder for it was tapped.
    LaunchedEffect(missing) { if (missing) onBack() }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) showMessage(NOTIFICATIONS_OFF)
    }
    val askForNotifications = {
        when {
            Notifications.canNotify(context) -> Unit
            Build.VERSION.SDK_INT >= 33 -> notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> showMessage(NOTIFICATIONS_OFF)
        }
    }
    val gridState = rememberLazyGridState()
    val scanner = rememberDocumentScanner(onScanned = vm::addPages, onError = showMessage)
    scanner.screen?.let { screen ->
        screen()
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            PixelTopBar(
                title = doc?.title.orEmpty(),
                onBack = onBack,
                busy = busy,
                onTitleClick = { dialog = DocDialog.RENAME },
            ) {
                PixelIconButton(
                    PixelIcons.Computer,
                    "Send to computer",
                    onClick = { exportTarget = ExportTarget.COMPUTER },
                    enabled = pages.isNotEmpty(),
                )
                Box {
                    PixelIconButton(PixelIcons.More, "More", onClick = { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, border = BorderStroke(2.dp, Px.Line)) {
                        if (pages.isNotEmpty()) MenuItem("Download", PixelIcons.Download) { menuOpen = false; exportTarget = ExportTarget.DOWNLOAD }
                        MenuItem("Rename", PixelIcons.Pencil) { menuOpen = false; dialog = DocDialog.RENAME }
                        MenuItem("Document type", PixelIcons.Category) { menuOpen = false; dialog = DocDialog.CATEGORY }
                        MenuItem("Filter all pages", PixelIcons.Sparkle) { menuOpen = false; dialog = DocDialog.FILTER_ALL }
                        MenuItem("Add reminder", PixelIcons.Bell) {
                            menuOpen = false
                            askForNotifications()
                            dialog = DocDialog.REMINDER_DATE
                        }
                        MenuItem("Delete", PixelIcons.Trash, Px.Coral) { menuOpen = false; dialog = DocDialog.DELETE }
                    }
                }
            }
        },
        bottomBar = {
            // Without pages there is only one thing to do.
            val filled = pages.isNotEmpty()
            DownloadDeck(
                download = {
                    PixelButton("Download", { exportTarget = ExportTarget.DOWNLOAD }, it, icon = PixelIcons.Download, kind = if (filled) ButtonKind.PRIMARY else ButtonKind.SECONDARY, enabled = filled)
                },
                first = 1f to { PixelButton("Share", { exportTarget = ExportTarget.SHARE }, it, icon = PixelIcons.Share, kind = ButtonKind.SECONDARY, enabled = filled) },
                second = 1.3f to { place ->
                    Box(place) {
                        PixelButton("Add pages", { addOpen = true }, Modifier.fillMaxWidth(), icon = PixelIcons.AddPage, kind = if (filled) ButtonKind.SECONDARY else ButtonKind.PRIMARY)
                        DropdownMenu(expanded = addOpen, onDismissRequest = { addOpen = false }, border = BorderStroke(2.dp, Px.Line)) {
                            MenuItem("Use camera", PixelIcons.Camera) { addOpen = false; scanner.scan() }
                            MenuItem("Import photos", PixelIcons.Photos) { addOpen = false; scanner.importPhotos() }
                            MenuItem("Book", PixelIcons.Book) { addOpen = false; scanner.scanBook() }
                            MenuItem("Large sheet", PixelIcons.Parts) { addOpen = false; scanner.scanSheet() }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (doc == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { PixelLoading() }
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 108.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            state = gridState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (processing) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PixelPanel(border = Px.Cyan) {
                        Text("Reading text on your pages…", style = MaterialTheme.typography.bodyMedium, color = Px.Cyan)
                        PixelProgress()
                    }
                }
            }
            insights?.let { found ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    InsightsCard(
                        insights = found.correctedBy(doc),
                        shop = doc?.shop ?: found.merchant,
                        // The type saved on the document, which the user may have changed.
                        category = doc?.categoryEnum ?: found.category,
                        reminders = reminders,
                        onRemind = { date ->
                            askForNotifications()
                            vm.addSuggestedReminder(date)
                        },
                        onChangeType = { dialog = DocDialog.CATEGORY },
                        onCorrect = { dialog = DocDialog.DETAILS },
                        onCorrectDate = { date = it; dialog = DocDialog.DATE },
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(
                        if (pages.size == 1) "1 page" else "${pages.size} pages",
                        Modifier.weight(1f),
                        subtitle = when (pages.size) {
                            0 -> "Press Add pages to fill it again"
                            1 -> "Tap to edit, hold to delete"
                            else -> "Hold a page to move or delete it"
                        },
                    )
                    pages.firstOrNull()?.let { PixelChip("Sign", selected = false, onClick = { onSign(it.id) }, icon = PixelIcons.Sign, button = true) }
                }
            }
            itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                PageThumbnail(
                    number = index + 1,
                    page = page,
                    canMoveLeft = index > 0,
                    canMoveRight = index < pages.lastIndex,
                    onClick = { onOpenPage(page.id) },
                    onMove = { delta -> vm.movePage(page.id, delta) },
                    onDelete = { pageToDelete = page.id },
                )
            }
            if (reminders.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Reminders")
                        reminders.forEach { reminder ->
                            PixelPanel {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PixelIcon(PixelIcons.Calendar, contentDescription = null, tint = Px.Yellow)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(formatDayTime(reminder.triggerAt), style = MaterialTheme.typography.bodyLarge)
                                        Text(reminder.message, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                                    }
                                    PixelIconButton(PixelIcons.Trash, "Delete reminder", { vm.deleteReminder(reminder.id) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- dialogs & sheets

    val current = doc
    when (dialog) {
        DocDialog.RENAME -> if (current != null) RenameDialog(
            initial = current.title,
            onConfirm = { vm.rename(it); dialog = null },
            onDismiss = { dialog = null },
        )
        DocDialog.CATEGORY -> if (current != null) CategoryDialog(
            selected = current.categoryEnum,
            onSelect = { vm.setCategory(it); dialog = null },
            onDismiss = { dialog = null },
        )
        DocDialog.DETAILS -> if (current != null) CorrectionWindow(
            current.asExpense(usual = Currencies.usual(emptyList())),
            pages,
            onSave = vm::correct,
            onDismiss = { dialog = null },
        )
        DocDialog.DATE -> DateWindow(date, pages, onSave = { day, kind -> vm.correctDate(date, day, kind) }, onDismiss = { dialog = null })
        DocDialog.FILTER_ALL -> FilterAllDialog(
            onSelect = { vm.applyFilterToAll(it); dialog = null },
            onDismiss = { dialog = null },
        )
        DocDialog.DELETE -> ConfirmDialog(
            title = "Delete document?",
            message = (if (pages.size == 1) "This removes the page" else "This removes all ${pages.size} pages") +
                " and any reminders from this phone. It can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { dialog = null; vm.delete() },
            onDismiss = { dialog = null },
        )
        DocDialog.REMINDER_DATE -> ReminderDateDialog(
            onPick = { vm.addReminderOn(it); dialog = null },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }

    pageToDelete?.let { id ->
        val number = pages.indexOfFirst { it.id == id } + 1
        if (number > 0) ConfirmDialog(
            title = "Delete page $number?",
            message = "It will be removed from the document. It can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { pageToDelete = null; vm.deletePage(id) },
            onDismiss = { pageToDelete = null },
        )
    }

    exportTarget?.let { target ->
        val hasDrive = remember { ShareUtil.hasDrive(context) }
        ExportSheet(
            target = target,
            preview = remember(doc?.title, pages) { vm.previewOf(doc?.title.orEmpty(), pages) },
            detectedTypes = insights?.sensitive?.map { it.type }?.toSet().orEmpty(),
            pairedComputer = paired,
            paper = paper,
            ownPaper = vm.ownPaper.collectAsStateWithLifecycle().value,
            onPaper = vm::setPaperSize,
            isId = doc?.categoryEnum == DocCategory.ID_CARD,
            idLayout = vm.idLayout.collectAsStateWithLifecycle().value,
            onIdLayout = vm::setIdLayout,
            idPlacement = vm.idPlacement.collectAsStateWithLifecycle().value,
            onIdPlacement = vm::setIdPlacement,
            card = vm.cardSize.collectAsStateWithLifecycle().value,
            onCard = vm::setCardSize,
            onDismiss = { exportTarget = null },
            onDownload = { options ->
                exportTarget = null
                download { vm.download(options) }
            },
            onShare = { options ->
                exportTarget = null
                vm.export(options)
            },
            onDrive = if (!hasDrive) null else { options ->
                exportTarget = null
                vm.export(options, toDrive = true)
            },
            onSendToPaired = { options, info ->
                exportTarget = null
                vm.sendToComputer(options, info)
            },
            onScanComputerQr = { options ->
                exportTarget = null
                scanPairingQr(
                    context = context,
                    onResult = { raw -> vm.onPairingScanned(raw, options) },
                    onError = showMessage,
                )
            },
            onForgetComputer = { vm.forgetComputer() },
        )
    }

    TransferDialog(state = transfer, onCancel = vm::cancelTransfer, onDismiss = vm::dismissTransfer)
}

@Composable
internal fun MenuItem(text: String, icon: Sprite, tint: Color = Color.White, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = tint, style = MaterialTheme.typography.bodyLarge) },
        leadingIcon = { PixelIcon(icon, contentDescription = null, tint = tint) },
        onClick = onClick,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageThumbnail(
    number: Int,
    page: PageEntity,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onClick: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .pixelPanel()
                .background(Px.Night)
                .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                .padding(2.dp),
        ) {
            AsyncImage(
                model = File(page.imagePath),
                contentDescription = "Page $number",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            PixelTag("$number", Modifier.align(Alignment.BottomStart).padding(6.dp), accent = Px.Yellow)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, border = BorderStroke(2.dp, Px.Line)) {
            if (canMoveLeft) DropdownMenuItem(text = { Text("Move earlier") }, onClick = { menu = false; onMove(-1) })
            if (canMoveRight) DropdownMenuItem(text = { Text("Move later") }, onClick = { menu = false; onMove(1) })
            DropdownMenuItem(text = { Text("Delete page", color = Px.Coral) }, onClick = { menu = false; onDelete() })
        }
    }
}
