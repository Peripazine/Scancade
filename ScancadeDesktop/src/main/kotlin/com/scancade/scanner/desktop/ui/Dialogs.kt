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
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px

/** How many of the files to be deleted are named; for the others, a number has to do. */
private const val NAMES_SHOWN = 4

/** Something that needs a yes first. */
sealed interface Confirm {
    data class Delete(val files: List<ReceivedFile>) : Confirm
    /** All of it, or only the documents of one type. */
    data class ClearHistory(val type: DocCategory? = null) : Confirm
}

/**
 * Asks before deleting a file or clearing the history. Esc or Cancel leaves everything as it was.
 * [historySize] is how many files would leave the list. [recycle] says whether a deleted file goes to the Recycle Bin (it does on Windows 10 and 11).
 */
@Composable
fun ConfirmDialog(confirm: Confirm, historySize: Int, recycle: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    when (confirm) {
        is Confirm.Delete -> PixelDialog(
            title = if (confirm.files.size == 1) "Delete this file?" else "Delete these ${confirm.files.size} files?",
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
            val one = confirm.files.size == 1
            for (file in confirm.files.take(NAMES_SHOWN)) {
                Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = if (one) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
            if (confirm.files.size > NAMES_SHOWN) Text("and ${confirm.files.size - NAMES_SHOWN} more", style = MaterialTheme.typography.titleSmall)
            Text(formatSize(confirm.files.sumOf { it.size }), style = MaterialTheme.typography.labelSmall, color = Px.Muted)
            Text(
                when {
                    recycle && one -> "It goes to the Recycle Bin, so you can still put it back from there."
                    recycle -> "They go to the Recycle Bin, so you can still put them back from there."
                    one -> "It is deleted for good: this computer has no Recycle Bin for it."
                    else -> "They are deleted for good: this computer has no Recycle Bin for them."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        is Confirm.ClearHistory -> PixelDialog(
            title = if (confirm.type == null) "Clear the history?" else "Clear these from the history?",
            onDismiss = onCancel,
            icon = PixelIcons.Trash,
            iconTint = Px.Coral,
            border = Px.Coral,
            modifier = Modifier.widthIn(max = 460.dp),
            buttons = {
                PixelButton("Cancel", onCancel, kind = ButtonKind.SECONDARY)
                PixelButton(if (confirm.type == null) "Clear history" else "Clear these", onConfirm, icon = PixelIcons.Trash, kind = ButtonKind.DANGER)
            },
        ) {
            Text(
                if (confirm.type == null) "The list of ${plural(historySize, "file")} is emptied."
                else "${plural(historySize, "file")} under ${confirm.type.label} ${if (historySize == 1) "leaves" else "leave"} the list. The other types stay on it.",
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
