package com.scancade.scanner.ui.expenses

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.scancade.scanner.expenses.Amounts
import com.scancade.scanner.expenses.Currencies
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.expenses.ExpenseDraft
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.expenses.PixelPage
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.expenses.ReportPages
import com.scancade.scanner.expenses.ReportType
import com.scancade.scanner.expenses.shortDay
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelCorners
import com.scancade.scanner.ui.pixel.PixelDateDialog
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// This file is the same in both apps.

/** One receipt in the list: ticked if it belongs in the report, and a tap on the rest of it corrects what was read. */
@Composable
internal fun ExpenseRow(expense: Expense, included: Boolean, onInclude: (Boolean) -> Unit, onCorrect: () -> Unit, modifier: Modifier = Modifier) {
    val name = expense.shop.ifBlank { ReportPages.NO_NAME }
    Row(
        modifier.fillMaxWidth().pixelPanel(border = if (included && expense.amount == null) Px.Coral else Px.Line),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).toggleable(included, role = Role.Checkbox, onValueChange = onInclude).semantics { contentDescription = "$name is in the report" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(24.dp).pixelPanel(fill = if (included) Px.Yellow else Px.Night, border = if (included) Px.Yellow else Px.Line, shape = PixelCorners(4.dp)),
                contentAlignment = Alignment.Center,
            ) { if (included) PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Ink, size = 16.dp) }
        }
        BoxWithConstraints(
            Modifier.weight(1f).clickable(onClickLabel = "Correct it", role = Role.Button, onClick = onCorrect)
                .alpha(if (included) 1f else 0.55f).padding(top = 10.dp, bottom = 10.dp, end = 12.dp),
        ) {
            val sum: @Composable () -> Unit = {
                Text(
                    expense.amount?.let { "${expense.currency} ${Amounts.write(it, expense.currency)}" } ?: "No total",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (expense.amount == null) Px.Coral else Px.Yellow,
                )
            }
            // With large letters the amount goes below, so that the name keeps enough room.
            val beside = maxWidth / LocalDensity.current.fontScale >= 230.dp
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, color = if (expense.shop.isBlank()) Px.Coral else Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${expense.date.format(shortDay)} · ${expense.kind}", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                    if (!beside) sum()
                }
                if (beside) sum()
                PixelIcon(PixelIcons.Pencil, contentDescription = null, tint = Px.Muted, size = 18.dp)
            }
        }
    }
}

/** Stands above the receipts: what to do with them, and what still needs a look. */
@Composable
internal fun CheckHeader(all: List<Expense>, left: Set<Long>, reading: Int, tap: String, onLeft: (Set<Long>) -> Unit) {
    val missing = all.count { it.id !in left && it.amount == null }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Check what was read", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            val none = all.all { it.id in left }
            PixelButton(if (none) "Tick all" else "Untick all", { onLeft(if (none) emptySet() else all.map { it.id }.toSet()) }, kind = ButtonKind.SECONDARY)
        }
        Text("$tap one to correct it. Untick what doesn't belong.", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        if (reading > 0) Text(if (reading == 1) "1 is still being read." else "$reading are still being read.", style = MaterialTheme.typography.bodySmall, color = Px.Yellow)
        if (missing > 0 && reading == 0) Text(if (missing == 1) "1 has no total yet." else "$missing have no total yet.", style = MaterialTheme.typography.bodySmall, color = Px.Coral)
        val currencies = all.filter { it.id !in left && it.amount != null }.map { it.currency }.distinct().sorted()
        if (currencies.size > 1 && reading == 0) {
            Text(
                "${currencies.dropLast(1).joinToString(", ")} and ${currencies.last()} can't be added up, so each gets its own page. If a currency was misread, ${tap.lowercase()} that one to change it.",
                style = MaterialTheme.typography.bodySmall,
                color = Px.Yellow,
            )
        }
    }
}

/** Everything about one receipt that can have been misread. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExpenseFields(
    draft: ExpenseDraft,
    onChange: (ExpenseDraft) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dating by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BoxedField("Shop", draft.shop, { onChange(draft.copy(shop = it)) }, action = ImeAction.Next)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                BoxedField(
                    "Total", draft.amount, { onChange(draft.copy(amount = it)) }, Modifier.weight(1f),
                    keyboard = KeyboardType.Decimal, most = MOST_DIGITS, wrong = draft.wrong, onDone = onDone,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Currency", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                    PixelButton(draft.currency, { choosing = true }, Modifier.semantics { contentDescription = "Currency: ${draft.currency}" }, kind = ButtonKind.SECONDARY)
                }
            }
            Text(
                when {
                    draft.wrong -> "Type an amount, such as 1,245.50."
                    else -> draft.read?.let { "Counted as ${draft.currency} ${Amounts.write(it, draft.currency)}" } ?: "Without a total it is listed, but not counted."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (draft.wrong) Px.Coral else Px.Muted,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Date", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
            PixelButton(draft.date.format(shortDay), { dating = true }, Modifier.fillMaxWidth(), icon = PixelIcons.Calendar, kind = ButtonKind.SECONDARY)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Type", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (invoice in listOf(false, true)) {
                    PixelChip(if (invoice) "Invoice" else "Receipt", selected = draft.isInvoice == invoice, onClick = { onChange(draft.copy(isInvoice = invoice)) })
                }
            }
        }
    }
    if (dating) PixelDateDialog(draft.date, "Use it", onPick = { dating = false; onChange(draft.copy(date = it)) }, onDismiss = { dating = false })
    if (choosing) PixelDialog(
        title = "Currency",
        onDismiss = { choosing = false },
        buttons = { PixelButton("Cancel", { choosing = false }, kind = ButtonKind.SECONDARY) },
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (currency in (listOf(draft.currency) + Currencies.all).distinct()) {
                PixelChip(currency, selected = currency == draft.currency, onClick = { choosing = false; onChange(draft.copy(currency = currency)) })
            }
        }
    }
}

/** A box to type in, with its name above it. */
@Composable
internal fun BoxedField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    action: ImeAction = ImeAction.Done,
    most: Int = MOST_LETTERS,
    wrong: Boolean = false,
    /** Stands there in grey while nothing is typed. */
    empty: String = "",
    onDone: () -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(most)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
            cursorBrush = SolidColor(Px.Yellow),
            interactionSource = source,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, keyboardType = keyboard, imeAction = action),
            keyboardActions = KeyboardActions(onDone = {
                defaultKeyboardAction(ImeAction.Done)
                onDone()
            }),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .pixelPanel(fill = Px.Night, border = if (wrong) Px.Coral else if (focused) Px.Yellow else Px.Line)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && empty.isNotEmpty()) Text(empty, style = MaterialTheme.typography.bodyLarge, color = Px.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
    }
}

/** What the report is called and what kind of file it becomes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportChoices(title: String, onTitle: (String) -> Unit, format: ReportFormat, onFormat: (ReportFormat) -> Unit, note: String?) {
    BoxedField("Title", title, onTitle, most = ExpenseReport.MOST_LETTERS, empty = ExpenseReport.USUAL_TITLE)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("File", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in ReportFormat.entries) PixelChip(kind.label, selected = format == kind, onClick = { onFormat(kind) })
        }
        Text(format.about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Px.Yellow)
    }
}

/** What isn't written in the PDF as it was typed, if there is anything. */
internal fun lettersMissing(report: ExpenseReport, format: ReportFormat, type: ReportType): String? {
    if (format != ReportFormat.PDF || type.text.canWrite(report.title) && report.parts.all { part -> part.expenses.all { type.text.canWrite(it.shop) } }) return null
    return "The PDF shows a \"?\" for letters it doesn't have. Excel shows them all."
}

/** "9 documents, PHP 12,956.67 in total". */
internal fun summaryOf(report: ExpenseReport): String {
    if (report.parts.isEmpty()) return "Tick what belongs in the report"
    val sums = report.parts.joinToString(" + ") { "${it.currency} ${Amounts.write(it.total, it.currency)}" }
    return ReportPages.plural(report.parts.sumOf { it.expenses.size }, "document") + " · " + sums
}

/** The report and its pages. Null for a moment, and the one before stays until a new one is ready. */
@Composable
internal fun rememberPages(report: ExpenseReport?, type: () -> ReportType): List<PixelPage>? {
    var pages by remember { mutableStateOf<List<PixelPage>?>(null) }
    LaunchedEffect(report) {
        if (report != null) pages = withContext(Dispatchers.Default) { ReportPages(type()).of(report) }
    }
    return pages
}

/** All pages side by side, small. A tap shows one large. */
@Composable
internal fun ReportPreview(pages: List<PixelPage>, high: Dp, onOpen: (Int) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().height(high), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        items(pages.size) { i ->
            ReportPicture(
                pages[i],
                Modifier.height(high).aspectRatio(pages[i].width / pages[i].height).clickable(onClickLabel = "Show it large") { onOpen(i) }
                    .semantics { contentDescription = "Preview of page ${i + 1} of ${pages.size}" },
            )
        }
    }
}

/** A page as large as [modifier] says, drawn anew for that size so that it is always sharp. */
@Composable
internal fun ReportPicture(page: PixelPage, modifier: Modifier) {
    BoxWithConstraints(modifier.background(Color.White)) {
        val wide = constraints.maxWidth.coerceIn(1, MOST_PIXELS)
        var picture by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(page, wide) {
            picture = withContext(Dispatchers.Default) { page.draw(wide).let { pixelsToImage(it.argb, it.width, it.height) } }
        }
        picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

private const val MOST_LETTERS = 120
private const val MOST_DIGITS = 20
private const val MOST_PIXELS = 1800
