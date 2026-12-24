package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.expenses.Receipts
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.expenses.ExpenseDraft
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.expenses.PixelPage
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.ui.expenses.BoxedField
import com.scancade.scanner.ui.expenses.CheckHeader
import com.scancade.scanner.ui.expenses.ExpenseFields
import com.scancade.scanner.ui.expenses.ExpenseRow
import com.scancade.scanner.ui.expenses.ReportPicture
import com.scancade.scanner.ui.expenses.lettersMissing
import com.scancade.scanner.ui.expenses.rememberPages
import com.scancade.scanner.ui.expenses.summaryOf
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.theme.ReportLetters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.math.min
import kotlin.math.pow

class ExpensesActions(
    val back: () -> Unit = {},
    /** Asks for pictures and PDFs, and puts them on the list. */
    val add: () -> Unit = {},
    val save: () -> Unit = {},
)

/** Receipts and invoices become one report, as on the phone: what was read is checked beside the picture it was read from. */
@Composable
fun ExpensesScreen(
    receipts: Receipts,
    folder: Path,
    /** Files are being opened. */
    opening: Boolean,
    saving: Boolean,
    problem: String?,
    actions: ExpensesActions,
    startWith: Long? = null,
) {
    var correcting by remember { mutableStateOf(startWith) }
    var clearing by remember { mutableStateOf(false) }
    val all = receipts.all
    val reading = all.count { it.reading }
    val current = all.firstOrNull { it.id == correcting }
    Column(Modifier.fillMaxSize()) {
        PixelTopBar(
            if (current != null) "Correct it" else "Expenses",
            { if (saving) Unit else if (current != null) correcting = null else actions.back() },
            busy = opening || saving || reading > 0,
        )
        when {
            all.isEmpty() -> NoReceipts(opening, actions.add)
            // A receipt is corrected as it is on the list now, also if it was still being read when it was opened.
            current != null && !current.reading -> key(current.id) {
                CorrectionStep(
                    receipts.expenses.first { it.id == current.id }, current.pages, receipts::draw,
                    onDone = { changed -> if (changed != null) receipts.correct(changed); correcting = null },
                    onRemove = { receipts.remove(current.id); correcting = null },
                )
            }
            current != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
            else -> ReportStep(receipts, reading, folder, enabled = !saving, problem, actions, onCorrect = { correcting = it }, onClear = { clearing = true })
        }
    }
    if (clearing) PixelDialog(
        title = "Clear the list?",
        onDismiss = { clearing = false },
        icon = PixelIcons.Receipt,
        buttons = {
            PixelButton("Cancel", { clearing = false }, kind = ButtonKind.SECONDARY)
            PixelButton("Clear", { clearing = false; receipts.clear() }, kind = ButtonKind.DANGER)
        },
    ) {
        Text("All receipts leave this list, and what you corrected goes with them. The files themselves stay where they are.", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NoReceipts(opening: Boolean, onAdd: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if (opening) PixelLoading()
        else PixelPanel(Modifier.widthIn(max = 560.dp), border = Px.Yellow, spacing = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelIcon(PixelIcons.Receipt, contentDescription = null, tint = Px.Yellow, size = 40.dp)
                Text("Make one report of your receipts and invoices", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "Scancade reads the shop, the date and the total of each. You check them, and save the report as Excel or PDF.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text("One file is one receipt: scans from your phone, or pictures and PDFs on this computer. You can also drop them on this window.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
            PixelButton("Add receipts", onAdd, Modifier.fillMaxWidth(), icon = PixelIcons.Plus)
        }
    }
}

/** The report on the left as it will be; on the right what goes into it, its name and the kind of file. */
@Composable
private fun ReportStep(
    receipts: Receipts,
    reading: Int,
    folder: Path,
    enabled: Boolean,
    problem: String?,
    actions: ExpensesActions,
    onCorrect: (Long) -> Unit,
    onClear: () -> Unit,
) {
    val expenses = remember(receipts.all) { receipts.expenses }
    val report = remember(expenses, receipts.left, receipts.title) { receipts.report }
    val pages = rememberPages(report) { ReportLetters }
    val nothing = report.parts.isEmpty()
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val wide = if (this@BoxWithConstraints.maxWidth > 1_050.dp) 470.dp else 400.dp
        Column(
            Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    nothing -> Text("Nothing is ticked", color = Px.Muted)
                    pages.isNullOrEmpty() -> PixelLoading()
                    else -> LargePages(pages)
                }
            }
            Text(summaryOf(report), style = MaterialTheme.typography.bodyMedium, color = if (nothing) Px.Coral else Px.Yellow, textAlign = TextAlign.Center)
        }
        Column(Modifier.width(wide).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton("Add receipts", actions.add, Modifier.weight(1.5f), icon = PixelIcons.Plus, kind = ButtonKind.SECONDARY, enabled = enabled)
                PixelButton("Clear", onClear, Modifier.weight(1f), icon = PixelIcons.Cross, kind = ButtonKind.SECONDARY, enabled = enabled)
            }
            Box(Modifier.weight(1f)) {
                val list = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        CheckHeader(expenses, receipts.left, reading, "Click") { receipts.left = it }
                        if (receipts.blind) Text("This computer can't read text, so type what is on each receipt.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Px.Yellow)
                    }
                    items(expenses, key = { it.id }) { expense ->
                        ExpenseRow(
                            expense,
                            included = expense.id !in receipts.left,
                            onInclude = { receipts.left = if (it) receipts.left - expense.id else receipts.left + expense.id },
                            onCorrect = { onCorrect(expense.id) },
                            Modifier.pointerHoverIcon(PointerIcon.Hand),
                        )
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BoxedField("Title", receipts.title, { receipts.title = it }, Modifier.weight(1f), most = ExpenseReport.MOST_LETTERS, empty = ExpenseReport.USUAL_TITLE)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Save as", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (format in ReportFormat.entries) PixelChip(format.label, selected = receipts.format == format, onClick = { receipts.format = format }, enabled = enabled)
                    }
                }
            }
            val note = remember(report, receipts.format) { lettersMissing(report, receipts.format, ReportLetters) }
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Px.Yellow)
            if (problem != null) Text(problem, style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
            Text("Saves to $folder.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
            // What isn't read yet would be missing from the file.
            PixelButton("Save", actions.save, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = enabled && !nothing && reading == 0)
        }
    } }
}

/** One page of the report at a time, as large as there is room. */
@Composable
private fun LargePages(pages: List<PixelPage>) {
    var chosen by remember { mutableIntStateOf(0) }
    val at = chosen.coerceIn(pages.indices)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val page = pages[at]
            val scale = min(maxWidth.value / page.width, maxHeight.value / page.height)
            ReportPicture(page, Modifier.size((page.width * scale).dp, (page.height * scale).dp).semantics { contentDescription = "Preview of page ${at + 1} of ${pages.size}" })
        }
        if (pages.size > 1) Turning(at, pages.size) { chosen = it }
    }
}

/** The arrows below something with several pages. */
@Composable
private fun Turning(at: Int, count: Int, onTurn: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIconButton(PixelIcons.Back, "Previous page", { onTurn(at - 1) }, enabled = at > 0)
        Text("Page ${at + 1} of $count", style = MaterialTheme.typography.bodyMedium)
        PixelIconButton(PixelIcons.Back, "Next page", { onTurn(at + 1) }, Modifier.graphicsLayer { scaleX = -1f }, enabled = at < count - 1)
    }
}

/** The receipt itself on the left, what was read from it on the right. */
@Composable
private fun CorrectionStep(expense: Expense, pages: List<EditPage>, draw: (EditPage, Int) -> Raster, onDone: (Expense?) -> Unit, onRemove: () -> Unit) {
    var draft by remember { mutableStateOf(ExpenseDraft(expense)) }
    val done = { if (!draft.wrong) onDone(draft.of(expense).takeIf { it != expense }) }
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ScanView(pages, draw, Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.width(340.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PixelPanel(spacing = 14.dp) { ExpenseFields(draft, { draft = it }, onDone = done) }
                Text(expense.scan, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                PixelButton("Take it off the list", onRemove, Modifier.fillMaxWidth(), icon = PixelIcons.Cross, kind = ButtonKind.SECONDARY)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton("Cancel", { onDone(null) }, Modifier.weight(1f), kind = ButtonKind.SECONDARY)
                PixelButton("Done", done, Modifier.weight(1.4f), icon = PixelIcons.Check, enabled = !draft.wrong)
            }
        }
    }
}

/** A receipt's small print can be brought closer with the mouse wheel, and moved by dragging. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ScanView(pages: List<EditPage>, draw: (EditPage, Int) -> Raster, modifier: Modifier) {
    var at by remember { mutableIntStateOf(0) }
    val page = pages[at.coerceIn(pages.indices)]
    var picture by remember(page.id) { mutableStateOf<ImageBitmap?>(null) }
    var problem by remember(page.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(page.id) {
        try {
            picture = withContext(Dispatchers.Default) { draw(page, SCAN_DIM).toImageBitmap() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.message ?: "This page can't be shown."
        }
    }
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }
    /** Zooms around [spot], measured from the middle, and never loses the picture out of sight. */
    fun move(by: Float, spot: Offset, pan: Offset, size: IntSize) {
        val next = (scale * by).coerceIn(1f, 8f)
        val moved = spot - (spot - offset) * (next / scale) + pan
        val (x, y) = size.width * (next - 1) / 2 to size.height * (next - 1) / 2
        offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
        scale = next
    }
    Column(
        modifier.pixelPanel(fill = Px.Night).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds()
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(page.id) { detectDragGestures { change, moved -> change.consume(); move(1f, Offset.Zero, moved, size) } }
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val wheel = event.changes.first()
                    move(1.15f.pow(-wheel.scrollDelta.y), wheel.position - Offset(size.width / 2f, size.height / 2f), Offset.Zero, size)
                    wheel.consume()
                }
                .semantics { contentDescription = "The receipt, page ${at + 1} of ${pages.size}" },
            contentAlignment = Alignment.Center,
        ) {
            when {
                problem != null -> Text(problem!!, color = Px.Coral, textAlign = TextAlign.Center)
                else -> picture?.let {
                    Image(it, contentDescription = null, Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y })
                } ?: PixelLoading()
            }
        }
        if (pages.size > 1) Turning(at, pages.size) { at = it }
        Text("Turn the mouse wheel to zoom, and drag to move it", style = MaterialTheme.typography.bodySmall, color = Px.Muted, textAlign = TextAlign.Center)
    }
}

private const val SCAN_DIM = 2400
