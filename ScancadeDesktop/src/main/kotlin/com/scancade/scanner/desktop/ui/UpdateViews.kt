package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.update.UpdateState

class UpdateActions(
    /** Opens the download in the browser. */
    val get: () -> Unit = {},
    /** Opens the page that says what changed. */
    val showNews: () -> Unit = {},
    val later: () -> Unit = {},
    val lookNow: () -> Unit = {},
    val setAutomatic: (Boolean) -> Unit = {},
)

/** One line above everything else, until it is put away. */
@Composable
fun UpdateNotice(version: String, actions: UpdateActions, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().pixelPanel(fill = Px.Night, border = Px.Yellow).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
        Text("Scancade Desktop $version is here", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        PixelButton("What's new", actions.showNews, kind = ButtonKind.SECONDARY)
        PixelButton("Later", actions.later, kind = ButtonKind.SECONDARY)
        PixelButton("Update", actions.get)
    }
}

/** What the settings say about updates. */
@Composable
fun UpdateSettings(current: String, state: UpdateState, automatic: Boolean, actions: UpdateActions) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            when (state) {
                UpdateState.Unknown -> "You have version $current."
                UpdateState.Looking -> "Looking for a newer version…"
                UpdateState.UpToDate -> "You have the newest version, $current."
                is UpdateState.Available -> "Version ${state.version} is here. You have $current."
                is UpdateState.Failed -> state.reason
            },
            style = MaterialTheme.typography.bodyLarge,
            color = if (state is UpdateState.Failed) Px.Coral else Color.White,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state is UpdateState.Available) {
                PixelButton("Update", actions.get)
                PixelButton("What's new", actions.showNews, kind = ButtonKind.SECONDARY)
            }
            PixelButton("Check now", actions.lookNow, kind = ButtonKind.SECONDARY, enabled = state != UpdateState.Looking)
        }
        PixelSwitchRow(
            title = "Check once a day",
            subtitle = "Asks GitHub for the number of the newest version. Nothing about you or your files is sent.",
            checked = automatic,
            onChange = actions.setAutomatic,
        )
    }
}
