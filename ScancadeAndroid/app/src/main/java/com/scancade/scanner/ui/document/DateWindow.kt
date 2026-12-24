package com.scancade.scanner.ui.document

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.ui.expenses.BesideScan
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDateDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import java.time.LocalDate

/** What a date can be. Birth dates are personal and aren't listed. */
private val KINDS = listOf(
    DateKind.DUE to "Due date",
    DateKind.EXPIRY to "Expires",
    DateKind.CUT_OFF to "Disconnection",
    DateKind.ISSUED to "Issued",
    DateKind.FROM to "Period from",
    DateKind.TO to "Period to",
    DateKind.OTHER to "Other date",
)

/** Puts right the date that is [shown], beside the scan it was read from, or adds one. [onSave] gets no day if it is to go. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DateWindow(shown: DetectedDate?, pages: List<PageEntity>, onSave: (LocalDate?, DateKind) -> Unit, onDismiss: () -> Unit) {
    var day by rememberSaveable { mutableStateOf(shown?.date ?: LocalDate.now()) }
    var kind by rememberSaveable { mutableStateOf(shown?.kind ?: DateKind.DUE) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val save = {
        // One that was hard to read is right once the user has looked at it.
        if (shown == null || shown.unsure || day != shown.date || kind != shown.kind) onSave(day, kind)
        onDismiss()
    }
    BesideScan(if (shown == null) "Add a date" else "Correct it", pages, save, canSave = true, onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Date", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                PixelButton(day.format(DocAnalyzer.displayDate), { choosing = true }, Modifier.fillMaxWidth(), icon = PixelIcons.Calendar, kind = ButtonKind.SECONDARY)
                if (shown?.unsure == true) Text("This one was hard to read. Compare it with the scan.", style = MaterialTheme.typography.bodySmall, color = Px.Yellow)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("What it is", style = MaterialTheme.typography.labelLarge, color = Px.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((one, name) in KINDS) PixelChip(name, selected = kind == one, onClick = { kind = one })
                }
            }
            if (shown != null) {
                PixelButton("Remove this date", { onSave(null, shown.kind); onDismiss() }, Modifier.fillMaxWidth(), icon = PixelIcons.Trash, kind = ButtonKind.SECONDARY)
            }
        }
    }
    if (choosing) PixelDateDialog(day, "Use it", onPick = { choosing = false; day = it }, onDismiss = { choosing = false })
}
