package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.formatSize
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px

/** Something that needs a yes first. */
sealed interface Confirm {
    data class Delete(val file: ReceivedFile) : Confirm
    data object ClearHistory : Confirm
}

/**
 * Asks before deleting a file or clearing the history. Esc or Cancel leaves everything as it was.
 * [recycle] says whether a deleted file goes to the Recycle Bin (it does on Windows 10 and 11).
 */
@Composable
fun ConfirmDialog(confirm: Confirm, historySize: Int, recycle: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    when (confirm) {
        is Confirm.Delete -> PixelDialog(
            title = "Delete this file?",
            onDismiss = onCancel,
            icon = PixelIcons.Trash,
            iconTint = Px.Coral,
            border = Px.Coral,
            modifier = Modifier.widthIn(max = 460.dp),
            buttons = {
                PixelButton("Cancel", onCancel, kind = ButtonKind.SECONDARY)
                PixelButton("Delete", onConfirm, icon = PixelIcons.Trash, kind = ButtonKind.DANGER)
            },
        ) {
            Text(confirm.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatSize(confirm.file.size), style = MaterialTheme.typography.labelSmall, color = Px.Muted)
            Text(
                if (recycle) {
                    "It goes to the Recycle Bin, so you can still put it back from there."
                } else {
                    "It is deleted for good: this computer has no Recycle Bin for it."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Confirm.ClearHistory -> PixelDialog(
            title = "Clear the history?",
            onDismiss = onCancel,
            icon = PixelIcons.Trash,
            iconTint = Px.Coral,
            border = Px.Coral,
            modifier = Modifier.widthIn(max = 460.dp),
            buttons = {
                PixelButton("Cancel", onCancel, kind = ButtonKind.SECONDARY)
                PixelButton("Clear history", onConfirm, icon = PixelIcons.Trash, kind = ButtonKind.DANGER)
            },
        ) {
            Text(
                "The list of ${plural(historySize, "file")} is emptied.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "The files themselves are not deleted: they stay in their folder.",
                style = MaterialTheme.typography.bodyMedium,
                color = Px.Teal,
            )
        }
    }
}
