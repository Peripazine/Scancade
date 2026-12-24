package com.scancade.scanner.ui.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.expenses.PixelPage
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.ui.ComputerSheet
import com.scancade.scanner.ui.DownloadDeck
import com.scancade.scanner.ui.FullScreenDialog
import com.scancade.scanner.ui.HandleEvents
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.document.TransferDialog
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.rememberDownload
import com.scancade.scanner.ui.scanPairingQr
import kotlinx.coroutines.launch
import kotlin.math.min

private val idSaver = listSaver<Set<Long>, Long>(save = { it.toList() }, restore = { it.toSet() })

/** All receipts and invoices: checked and corrected here, then saved as one report. */
@Composable
fun ExpensesScreen(onBack: () -> Unit) {
    val container = appContainer()
    val vm: ExpensesViewModel = viewModel { ExpensesViewModel(container) }
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val paired by vm.pairedComputer.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val transfer by vm.computer.state.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val showMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    HandleEvents(vm.messages, showMessage)
    HandleEvents(vm.share) { result -> ShareUtil.shareFiles(context, result.files, result.mime, "Share expense report") }
    val download = rememberDownload(showMessage)

    var title by rememberSaveable { mutableStateOf(ExpenseReport.USUAL_TITLE) }
    var format by rememberSaveable { mutableStateOf(ReportFormat.EXCEL) }
    /** What the user has unticked. */
    var left by rememberSaveable(stateSaver = idSaver) { mutableStateOf(emptySet<Long>()) }
    var correcting by rememberSaveable { mutableStateOf<Long?>(null) }
    var large by rememberSaveable { mutableStateOf<Int?>(null) }
    var sending by rememberSaveable { mutableStateOf(false) }

    val report = remember(expenses, left, title) { expenses?.let { all -> ExpenseReport(title, all.filter { it.id !in left }) } }
    val pages = rememberPages(report, vm::type)
    val ready = !busy && !report?.parts.isNullOrEmpty()

    Scaffold(
        containerColor = Color.Transparent,
        // The bars at the top and bottom already keep clear of the phone's own.
        contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal),
        topBar = { PixelTopBar("Expenses", onBack, busy = busy || reading > 0) },
        bottomBar = {
            if (report != null && !expenses.isNullOrEmpty()) DownloadDeck(
                download = { PixelButton("Download", { download { vm.download(report, format) } }, it, icon = PixelIcons.Download, enabled = ready) },
                first = 1.3f to { PixelButton("Computer", { sending = true }, it, icon = PixelIcons.Computer, kind = ButtonKind.SECONDARY, enabled = ready) },
                second = 1f to { PixelButton("Share", { vm.share(report, format) }, it, icon = PixelIcons.Share, kind = ButtonKind.SECONDARY, enabled = ready) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val all = expenses
        if (all == null || report == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { PixelLoading() }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (all.isEmpty()) {
                item { PixelPanel { Text("No receipts or invoices yet. Scan one and Scancade reads the shop, the date and the total for you.") } }
                return@LazyColumn
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().height(PREVIEW_HIGH), contentAlignment = Alignment.Center) {
                        when {
                            report.parts.isEmpty() -> Text("Nothing is ticked", color = Px.Muted)
                            pages == null -> PixelLoading()
                            else -> ReportPreview(pages, PREVIEW_HIGH) { large = it }
                        }
                    }
                    Text(
                        summaryOf(report),
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (report.parts.isEmpty()) Px.Coral else Px.Yellow,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item {
                val note = remember(report, format) { lettersMissing(report, format, vm.type()) }
                PixelPanel(spacing = 14.dp) { ReportChoices(title, { title = it }, format, { format = it }, note) }
            }
            item { CheckHeader(all, left, reading, "Tap") { left = it } }
            items(all, key = { it.id }) { expense ->
                ExpenseRow(
                    expense,
                    included = expense.id !in left,
                    onInclude = { left = if (it) left - expense.id else left + expense.id },
                    onCorrect = { correcting = expense.id },
                )
            }
        }
    }

    expenses?.firstOrNull { it.id == correcting }?.let { expense ->
        val scan by remember(expense.id) { vm.pagesOf(expense) }.collectAsStateWithLifecycle(emptyList())
        CorrectionWindow(expense, scan, onSave = vm::correct, onDismiss = { correcting = null })
    }
    large?.let { first -> LargeReport(pages.orEmpty(), first) { large = null } }
    if (sending && report != null) ComputerSheet(
        paired,
        about = "Open or print it there",
        onDismiss = { sending = false },
        onSend = { sending = false; vm.send(report, format, it) },
        onScanQr = { sending = false; scanPairingQr(context, onResult = { vm.onPairingScanned(it, report, format) }, onError = showMessage) },
        onForget = vm.computer::forgetComputer,
    )
    TransferDialog(state = transfer, onCancel = vm.computer::cancel, onDismiss = vm.computer::dismiss)
}

/** The whole screen for one page of the report at a time; swiping goes to the next. */
@Composable
private fun LargeReport(pages: List<PixelPage>, first: Int, onClose: () -> Unit) {
    if (pages.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    FullScreenDialog(onClose) {
        val pager = rememberPagerState(first.coerceIn(pages.indices)) { pages.size }
        Column(Modifier.fillMaxSize()) {
            PixelTopBar(if (pages.size == 1) "Preview" else "Page ${pager.currentPage + 1} of ${pages.size}", onBack = onClose)
            HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
                val page = pages[i]
                BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                    val scale = min(maxWidth.value / page.width, maxHeight.value / page.height)
                    ReportPicture(page, Modifier.size((page.width * scale).dp, (page.height * scale).dp).semantics { contentDescription = "Page ${i + 1}, large" })
                }
            }
        }
    }
}

private val PREVIEW_HIGH = 230.dp
