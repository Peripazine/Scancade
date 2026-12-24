package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.FileDetails
import com.scancade.scanner.desktop.propertiesOf
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px

private class Looked(val details: FileDetails?)

/** Everything there is to know about a file in the History. What the History knows shows at once, the rest as soon as the file is read. */
@Composable
fun PropertiesDialog(file: ReceivedFile, onShow: () -> Unit, onClose: () -> Unit, read: (ReceivedFile) -> FileDetails? = { FileDetails.of(it.path) }) {
    // A network drive that is gone can take Windows half a minute to notice. Closing the window doesn't wait for that.
    val looked by produceState<Looked?>(null, file) { value = Looked(quickly(LONGEST_LOOK_MS) { read(file) }) }
    val (icon, accent) = iconFor(file)
    PixelDialog(
        title = "Properties",
        onDismiss = onClose,
        icon = icon,
        iconTint = accent,
        modifier = Modifier.widthIn(max = 560.dp),
        buttons = {
            PixelButton("Show in folder", onShow, icon = PixelIcons.Folder, kind = ButtonKind.SECONDARY, enabled = looked?.details != null)
            PixelButton("Close", onClose)
        },
    ) {
        // So that a name or a folder can be copied.
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((about, says) in propertiesOf(file, looked?.details)) {
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(about, Modifier.width(92.dp).alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
                        Text(says, Modifier.weight(1f).alignByBaseline(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (looked != null && looked?.details == null) {
            Text("The file can't be found: is its drive plugged in?", style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
        }
    }
}

private const val LONGEST_LOOK_MS = 10_000L
