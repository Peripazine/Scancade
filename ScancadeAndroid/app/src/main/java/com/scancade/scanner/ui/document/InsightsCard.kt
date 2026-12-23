package com.scancade.scanner.ui.document

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PrizeTag
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite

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
    modifier: Modifier = Modifier,
) {
    PixelPanel(modifier, spacing = 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
            Text("Smart insights", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            PixelButton(
                if (category == DocCategory.UNKNOWN) "Set type" else category.label,
                onChangeType,
                icon = PixelIcons.of(category),
                kind = ButtonKind.SECONDARY,
            )
        }

        insights.total?.let { total ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PrizeTag("Total ${total.format()}")
                Text(
                    listOfNotNull(shop, insights.mainDate?.format(DocAnalyzer.displayDate)).joinToString(" · "),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = Px.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val reminderTimes = reminders.map { it.triggerAt }.toSet()
        insights.dates
            .filter { it.kind != DateKind.BIRTH }
            .distinctBy { it.date to it.kind }
            .take(4)
            .forEach { date ->
                val suggested = ReminderScheduler.suggestTime(date)
                val alreadySet = suggested != null && ReminderScheduler.toEpochMillis(suggested) in reminderTimes
                val worthReminding = date.kind == DateKind.EXPIRY || date.kind == DateKind.DUE
                InsightRow(
                    icon = PixelIcons.Calendar,
                    title = "${date.kind.label} ${date.date.format(DocAnalyzer.displayDate)}",
                    subtitle = date.context,
                    status = if (alreadySet) "Reminder set" else null,
                    actionLabel = if (!alreadySet && suggested != null && worthReminding) "Remind me" else null,
                    onAction = { onRemind(date) },
                )
            }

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

@Composable
private fun InsightRow(
    icon: Sprite,
    title: String,
    subtitle: String?,
    status: String? = null,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    tint: Color = Px.Cyan,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIcon(icon, contentDescription = null, tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Px.Muted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (status != null) {
            Text(status, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium, color = Px.Teal)
        }
        if (actionLabel != null) PixelButton(actionLabel, onAction)
    }
}
