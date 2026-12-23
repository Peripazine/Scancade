package com.scancade.scanner.ui.document

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.ui.TransferState
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
private fun CancelButton(onClick: () -> Unit) = PixelButton("Cancel", onClick, kind = ButtonKind.SECONDARY)

@Composable
fun RenameDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    PixelDialog(
        title = "Rename",
        onDismiss = onDismiss,
        buttons = {
            CancelButton(onDismiss)
            PixelButton("Save", { onConfirm(text) }, enabled = text.isNotBlank())
        },
    ) {
        OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun CategoryDialog(selected: DocCategory, onSelect: (DocCategory) -> Unit, onDismiss: () -> Unit) {
    ChoiceDialog(
        title = "Document type",
        options = DocCategory.toChoose,
        label = { it.label },
        icon = PixelIcons::of,
        selected = selected,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

@Composable
fun FilterAllDialog(onSelect: (PageFilter) -> Unit, onDismiss: () -> Unit) {
    ChoiceDialog(
        title = "Filter all pages",
        options = PageFilter.entries,
        label = { it.label },
        icon = { PixelIcons.Sparkle },
        selected = null,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    label: (T) -> String,
    icon: (T) -> Sprite,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    PixelDialog(title = title, onDismiss = onDismiss, buttons = { CancelButton(onDismiss) }) {
        options.forEach { option ->
            PixelChip(
                label(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier = Modifier.fillMaxWidth(),
                icon = icon(option),
            )
        }
    }
}

@Composable
fun ConfirmDialog(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    PixelDialog(
        title = title,
        onDismiss = onDismiss,
        icon = PixelIcons.Warning,
        iconTint = Px.Coral,
        buttons = {
            CancelButton(onDismiss)
            PixelButton(confirmLabel, onConfirm, kind = ButtonKind.DANGER)
        },
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDateDialog(onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis() + 7L * 24 * 3600 * 1000)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            PixelButton(
                "Set reminder",
                onClick = {
                    // DatePicker reports midnight UTC of the chosen day.
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                },
                modifier = Modifier.padding(end = 8.dp, bottom = 8.dp),
                enabled = state.selectedDateMillis != null,
            )
        },
        dismissButton = { PixelButton("Cancel", onDismiss, Modifier.padding(bottom = 8.dp), kind = ButtonKind.SECONDARY) },
    ) {
        DatePicker(state = state)
    }
}

@Composable
fun TransferDialog(state: TransferState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    if (state == TransferState.Idle) return
    val finished = state is TransferState.Done || state is TransferState.Failed
    PixelDialog(
        title = when (state) {
            TransferState.Idle -> ""
            TransferState.Preparing -> "Preparing files"
            is TransferState.Connecting -> "Connecting"
            is TransferState.Sending -> "Sending"
            is TransferState.Done -> "Sent!"
            is TransferState.Failed -> "Couldn't send"
        },
        onDismiss = { if (finished) onDismiss() },
        icon = when (state) {
            is TransferState.Done -> PixelIcons.Check
            is TransferState.Failed -> PixelIcons.Warning
            else -> PixelIcons.Computer
        },
        iconTint = when (state) {
            is TransferState.Done -> Px.Teal
            is TransferState.Failed -> Px.Coral
            else -> Px.Yellow
        },
        buttons = { if (finished) PixelButton("OK", onDismiss) else CancelButton(onCancel) },
    ) {
        when (state) {
            TransferState.Idle -> Unit
            TransferState.Preparing -> PixelProgress()
            is TransferState.Connecting -> {
                Text("Looking for ${state.computer}", style = MaterialTheme.typography.bodyLarge)
                PixelProgress()
            }
            is TransferState.Sending -> {
                Text("File ${state.index} of ${state.count} to ${state.computer}", style = MaterialTheme.typography.bodyLarge)
                PixelProgress(progress = state.progress)
            }
            is TransferState.Done -> {
                Text(
                    if (state.count == 1) "1 file is on ${state.computer}." else "${state.count} files are on ${state.computer}.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (state.redacted > 0) {
                    Text(
                        "${state.redacted} item(s) of personal info were blacked out.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Px.Muted,
                    )
                }
            }
            is TransferState.Failed -> Text(state.message, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
