package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.update.News
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.UpdateState

class UpdateActions(
    /** Gets the new version and goes on to install it; for a portable copy, the browser gets it. */
    val get: () -> Unit = {},
    val cancel: () -> Unit = {},
    /** Installs what is downloaded already. */
    val install: () -> Unit = {},
    /** The way around, when Scancade can't get or install it by itself. */
    val useBrowser: () -> Unit = {},
    /** Tells what is new: in the version that can be had, otherwise in the one that is here. */
    val showNews: () -> Unit = {},
    val later: () -> Unit = {},
    val lookNow: () -> Unit = {},
    val setAutomatic: (Boolean) -> Unit = {},
)

/** One line above everything else, until it is put away. */
@Composable
fun UpdateNotice(version: String, actions: UpdateActions, getting: DownloadState = DownloadState.Idle, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().pixelPanel(fill = Px.Night, border = Px.Yellow).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
        when (getting) {
            DownloadState.Idle -> {
                Text("Scancade Desktop $version is here", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                PixelButton("What's new", actions.showNews, kind = ButtonKind.SECONDARY)
                PixelButton("Later", actions.later, kind = ButtonKind.SECONDARY)
                PixelButton("Update", actions.get)
            }
            is DownloadState.Working -> {
                Text(howFar(getting), style = MaterialTheme.typography.titleSmall)
                PixelProgress(Modifier.weight(1f), getting.progress)
                PixelButton("Cancel", actions.cancel, kind = ButtonKind.SECONDARY)
            }
            is DownloadState.Ready -> {
                Text(ready(getting), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                PixelButton("Later", actions.later, kind = ButtonKind.SECONDARY)
                PixelButton("Update now", actions.install)
            }
            is DownloadState.Failed -> {
                Text(getting.reason, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Px.Coral)
                PixelButton("Later", actions.later, kind = ButtonKind.SECONDARY)
                if (getting.byHand) PixelButton("Use the browser", actions.useBrowser, kind = ButtonKind.SECONDARY)
                PixelButton("Try again", actions.get)
            }
        }
    }
}

/** What has changed: in one version, or in several, the newest first. */
@Composable
fun NewsDialog(news: List<News>, onDismiss: () -> Unit) {
    PixelDialog(
        title = if (news.size == 1) "What's new in ${news[0].version}" else "What's new",
        onDismiss = onDismiss,
        icon = PixelIcons.Sparkle,
        modifier = Modifier.widthIn(max = 560.dp),
        buttons = { PixelButton("OK", onDismiss) },
    ) {
        val style = MaterialTheme.typography.bodyMedium
        val halfALine = with(LocalDensity.current) { (style.lineHeight / 2).toDp() }
        for (one in news) {
            if (news.size > 1) Text("Version ${one.version}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Px.Yellow)
            for (line in one.lines) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.padding(top = halfALine - 3.dp).size(6.dp).background(Px.Cyan))
                    Text(line, Modifier.weight(1f), style = style)
                }
            }
        }
    }
}

private fun howFar(getting: DownloadState.Working) =
    if (getting.total == 0L) "Getting the update ready…"
    else "Downloading… ${getting.done / (1024 * 1024)} of ${UpdateDownload.megabytes(getting.total)} MB"

private fun ready(getting: DownloadState.Ready) = "Version ${getting.version} is downloaded. Scancade closes, updates and opens again."

/** Over everything else while Scancade hands over to the installer, so that nothing new is begun. */
@Composable
fun UpdatingScreen() {
    Column(
        Modifier.fillMaxSize().background(Px.Night).pointerInput(Unit) { detectTapGestures { } },
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
        Text("Updating Scancade", style = MaterialTheme.typography.titleLarge)
        Text("It closes for a moment and opens again by itself.", style = MaterialTheme.typography.bodyLarge, color = Px.Muted)
        PixelProgress(Modifier.width(320.dp))
    }
}

/** What the settings say about updates. */
@Composable
fun UpdateSettings(current: String, state: UpdateState, automatic: Boolean, actions: UpdateActions, getting: DownloadState = DownloadState.Idle) {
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
        when (getting) {
            DownloadState.Idle -> Unit
            is DownloadState.Working -> {
                Text(howFar(getting), style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
                PixelProgress(progress = getting.progress)
            }
            is DownloadState.Ready -> Text(ready(getting), style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
            is DownloadState.Failed -> Text(getting.reason, style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when (getting) {
                DownloadState.Idle -> if (state is UpdateState.Available) PixelButton("Update", actions.get)
                is DownloadState.Working -> PixelButton("Cancel", actions.cancel, kind = ButtonKind.SECONDARY)
                is DownloadState.Ready -> PixelButton("Update now", actions.install)
                is DownloadState.Failed -> {
                    PixelButton("Try again", actions.get)
                    if (getting.byHand) PixelButton("Use the browser", actions.useBrowser, kind = ButtonKind.SECONDARY)
                }
            }
            PixelButton("What's new", actions.showNews, kind = ButtonKind.SECONDARY)
            PixelButton("Check now", actions.lookNow, kind = ButtonKind.SECONDARY, enabled = state != UpdateState.Looking && getting !is DownloadState.Working)
        }
        PixelSwitchRow(
            title = "Check once a day",
            subtitle = "Asks GitHub which version is the newest and what is new in it. Nothing about you or your files is sent.",
            checked = automatic,
            onChange = actions.setAutomatic,
        )
    }
}
