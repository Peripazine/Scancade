package com.scancade.scanner.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.scancade.scanner.data.DocumentRepository
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.update.News
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.UpdateState
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.launch

/** Looks for a newer version each time Scancade comes to the front, which asks GitHub once a day at most. */
@Composable
fun LookForUpdates(updates: Updates) {
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(updates, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { updates.lookIfDue() }
    }
}

/**
 * Opens Android's installer once an update has arrived. Only the screens where nothing can be lost have this: Android
 * closes Scancade to update it.
 */
@Composable
fun InstallWhenReady(download: UpdateDownload) {
    val context = LocalContext.current
    val repository = appContainer().repository
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(download, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            download.state.collect { if (it is DownloadState.Ready && download.takeUntouched()) install(context, download, repository) }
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

/** Tells what is new: in the version that can be had, otherwise in the one that is here. */
@Composable
private fun NewsButton(updates: Updates, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    PixelButton("What's new", { if (updates.news().isEmpty()) openWeb(context, Updates.NEWS) else open = true }, modifier, kind = ButtonKind.SECONDARY)
    if (open) NewsDialog(remember { updates.news() }) { open = false }
}

/** Says on the home screen that there is a newer version, until it is put away. */
@Composable
fun UpdateNotice(version: String, download: UpdateDownload, onLater: () -> Unit) {
    val context = LocalContext.current
    val state by download.state.collectAsStateWithLifecycle()
    PixelPanel(border = Px.Yellow) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
            Text("Scancade $version is here", style = MaterialTheme.typography.titleMedium)
        }
        if (state == DownloadState.Idle) {
            Text(howItGoes(context), style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
            NewsButton(appContainer().updates, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton("Later", onLater, Modifier.weight(1f), kind = ButtonKind.SECONDARY)
                PixelButton("Update", download::start, Modifier.weight(1f))
            }
        } else {
            UpdateSteps(state, download, onLater)
        }
    }
}

/** From the download to Android's installer, with a way on when something goes wrong. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateSteps(state: DownloadState, download: UpdateDownload, onLater: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = appContainer().repository
    var opening by remember { mutableStateOf(false) }
    when (state) {
        DownloadState.Idle -> Unit
        is DownloadState.Working -> {
            Text(
                if (state.total == 0L) "Getting the update ready…"
                else "Downloading… ${state.done / MEGABYTE} of ${UpdateDownload.megabytes(state.total)} MB",
                style = MaterialTheme.typography.bodyMedium,
            )
            PixelProgress(progress = state.progress)
            PixelButton("Cancel", download::cancel, kind = ButtonKind.SECONDARY)
        }
        is DownloadState.Ready -> {
            Text("Version ${state.version} is downloaded. ${howItGoes(context, downloaded = true)}", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton("Install", {
                    opening = true
                    scope.launch {
                        try {
                            install(context, download, repository)
                        } finally {
                            opening = false
                        }
                    }
                }, enabled = !opening)
                if (onLater != null) PixelButton("Later", onLater, kind = ButtonKind.SECONDARY)
            }
        }
        is DownloadState.Failed -> {
            Text(state.reason, style = MaterialTheme.typography.bodyMedium, color = Px.Coral)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton("Try again", download::start)
                if (state.byHand) PixelButton("Use the browser", { openWeb(context, Updates.download("Scancade-Android.apk")) }, kind = ButtonKind.SECONDARY)
                if (onLater != null) PixelButton("Later", onLater, kind = ButtonKind.SECONDARY)
            }
        }
    }
}

/** What the settings say about updates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateSettings(updates: Updates, download: UpdateDownload, current: String) {
    InstallWhenReady(download)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by updates.state.collectAsStateWithLifecycle()
    val automatic by updates.automatic.collectAsStateWithLifecycle()
    val getting by download.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val known = state
        Text(
            when (known) {
                UpdateState.Unknown -> "You have version $current."
                UpdateState.Looking -> "Looking for a newer version…"
                UpdateState.UpToDate -> "You have the newest version, $current."
                is UpdateState.Available -> "Version ${known.version} is here. You have $current."
                is UpdateState.Failed -> known.reason
            },
            style = MaterialTheme.typography.bodyLarge,
            color = if (known is UpdateState.Failed) Px.Coral else Color.White,
        )
        if (getting != DownloadState.Idle) {
            UpdateSteps(getting, download)
        } else if (known is UpdateState.Available) {
            Text(howItGoes(context), style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (known is UpdateState.Available && getting == DownloadState.Idle) PixelButton("Update", download::start)
            NewsButton(updates)
            PixelButton("Check now", { scope.launch { updates.look() } }, kind = ButtonKind.SECONDARY, enabled = known != UpdateState.Looking && getting !is DownloadState.Working)
        }
        PixelSwitchRow(
            title = "Check once a day",
            subtitle = "Asks GitHub which version is the newest and what is new in it. Nothing about you or your scans is sent.",
            checked = automatic,
            onChange = updates::setAutomatic,
        )
    }
}

private const val MEGABYTE = 1024 * 1024

private fun howItGoes(context: Context, downloaded: Boolean = false): String {
    val asks = if (downloaded) "Android asks you to confirm it." else "Scancade downloads it, then Android asks you to confirm."
    val first = if (context.packageManager.canRequestPackageInstalls()) "" else " The first time, allow Scancade to install apps, then go back."
    return "$asks$first Your scans stay."
}

/** Hands the update over to Android, which asks the user, and refuses it if it isn't signed like the Scancade that is here. */
private suspend fun install(context: Context, download: UpdateDownload, repository: DocumentRepository) {
    repository.allSaved()
    val file = download.checked() ?: return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    } catch (e: RuntimeException) {
        // There is none, or the owner of the phone has locked it.
        download.couldNotInstall("This phone doesn't let Scancade open Android's installer.")
    }
}

private fun openWeb(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    } catch (e: RuntimeException) {
        // There is none, or the owner of the phone has locked it.
        android.widget.Toast.makeText(context, "No browser was found on this phone.", android.widget.Toast.LENGTH_LONG).show()
    }
}
