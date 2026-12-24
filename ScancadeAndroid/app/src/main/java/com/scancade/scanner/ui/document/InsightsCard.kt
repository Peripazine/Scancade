package com.scancade.scanner.ui.document

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.reminders.ReminderScheduler
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.DocInsights
import com.scancade.scanner.ui.TIGHT
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PrizeTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.roomForWords

/** What the app understood from the page text, with one-tap actions. */
@Composable
fun InsightsCard(
    insights: DocInsights,
    /** As read, or as the user corrected it. */
    shop: String?,
    category: DocCategory,
    reminders: List<ReminderEntity>,
    onRemind: (DetectedDate) -> Unit,
    onChangeType: () -> Unit,
    /** For receipts and invoices, whose shop, date and total go into the expense report. */
    onCorrect: () -> Unit,
    /** Puts one of the dates right, or adds one if there is none to put right. */
    onCorrectDate: (DetectedDate?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tight = roomForWords() < TIGHT
    PixelPanel(modifier, spacing = 14.dp) {
        val type: @Composable (Modifier) -> Unit = {
            PixelButton(
                if (category == DocCategory.UNKNOWN) "Set type" else category.label,
                onChangeType,
                it,
                icon = PixelIcons.of(category),
                kind = ButtonKind.SECONDARY,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
            Text("Smart insights", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (!tight) type(Modifier)
        }
        if (tight) type(Modifier.fillMaxWidth())

        insights.total?.let { total ->
            val from: @Composable (Modifier) -> Unit = {
                Text(
                    listOfNotNull(shop, insights.mainDate?.format(DocAnalyzer.displayDate)).joinToString(" · "),
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Px.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (tight) {
                // The amount is what matters most here: it takes a second line rather than losing its end.
                PrizeTag("Total ${total.format()}", maxLines = 2)
                from(Modifier)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrizeTag("Total ${total.format()}")
                    from(Modifier.weight(1f))
                }
            }
        }

        if (category == DocCategory.RECEIPT || category == DocCategory.INVOICE) {
            PixelButton(if (roomForWords() < 310) "Correct it" else "Correct total or currency", onCorrect, Modifier.fillMaxWidth(), icon = PixelIcons.Pencil, kind = ButtonKind.SECONDARY)
        }

        Dates(insights.dates.filter { it.kind != DateKind.BIRTH }, reminders, onRemind, onCorrectDate)

        if (insights.sensitive.isNotEmpty()) {
            val kinds = insights.sensitive.map { it.type.label.lowercase() }.distinct().joinToString(", ")
            InsightRow(
                icon = PixelIcons.Shield,
                title = "Personal info found (${insights.sensitive.size})",
                subtitle = "$kinds. Turn on \"Hide personal info\" when you share to black it out.",
                tint = Px.Coral,
            )
        }

        if (insights.total == null && insights.dates.isEmpty() && insights.sensitive.isEmpty()) {
            Text(
                "Text recognised. Nothing time-sensitive or personal found.",
                style = MaterialTheme.typography.bodyMedium,
                color = Px.Muted,
            )
        }
    }
}

/** Those that matter come first, then the day it was issued. The others can be shown too, but don't stand in the way. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Dates(dates: List<DetectedDate>, reminders: List<ReminderEntity>, onRemind: (DetectedDate) -> Unit, onCorrect: (DetectedDate?) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    val sorted = dates.sortedWith(compareBy({ IMPORTANCE.indexOf(it.kind) }, { it.date }))
    val known = sorted.any { it.kind.matters || it.kind == DateKind.ISSUED }
    val first = sorted.filterIndexed { i, it -> if (known) it.kind.matters || it.kind == DateKind.ISSUED || it.unsure else i < 2 }
    val reminderTimes = reminders.map { it.triggerAt }.toSet()
    for (date in if (all) sorted else first) key(date.date, date.kind) {
        val suggested = ReminderScheduler.suggestTime(date).takeIf { date.kind.matters }
        val alreadySet = suggested != null && ReminderScheduler.toEpochMillis(suggested) in reminderTimes
        DateRow(date, alreadySet, onRemind = if (suggested != null && !alreadySet) ({ onRemind(date) }) else null, onCorrect = { onCorrect(date) })
    }
    val more = sorted.size - first.size
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (more > 0) {
            val dates = if (roomForWords() < TIGHT) "" else if (more == 1 && !all) " date" else " dates"
            PixelButton((if (all) "Show fewer" else "Show $more more") + dates, { all = !all }, kind = ButtonKind.SECONDARY)
        }
        PixelButton("Add a date", { onCorrect(null) }, icon = PixelIcons.Plus, kind = ButtonKind.SECONDARY)
    }
}

private val IMPORTANCE = listOf(DateKind.DUE, DateKind.CUT_OFF, DateKind.EXPIRY, DateKind.ISSUED, DateKind.OTHER, DateKind.FROM, DateKind.TO, DateKind.BIRTH)

@Composable
private fun DateRow(date: DetectedDate, reminderSet: Boolean, onRemind: (() -> Unit)?, onCorrect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Correct this date", role = Role.Button, onClick = onCorrect),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIcon(PixelIcons.Calendar, contentDescription = null, tint = if (date.unsure) Px.Yellow else Px.Cyan)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("${date.kind.label} ${date.date.format(DocAnalyzer.displayDate)}", style = MaterialTheme.typography.bodyLarge)
                if (date.unsure) Text("Hard to read. Is this date right?", style = MaterialTheme.typography.bodySmall, color = Px.Yellow)
                if (date.context.isNotEmpty()) {
                    Text(date.context, style = MaterialTheme.typography.bodySmall, color = Px.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (reminderSet) Text("Reminder set", style = MaterialTheme.typography.labelMedium, color = Px.Teal)
            }
            PixelIcon(PixelIcons.Pencil, contentDescription = null, tint = Px.Muted, size = 18.dp)
        }
        // Below the words, not below the picture.
        if (onRemind != null) PixelButton("Remind me", onRemind, Modifier.padding(start = 36.dp), icon = PixelIcons.Bell)
    }
}
@Composable
private fun InsightRow(
    icon: Sprite,
    title: String,
    subtitle: String,
    tint: Color,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIcon(icon, contentDescription = null, tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Px.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
