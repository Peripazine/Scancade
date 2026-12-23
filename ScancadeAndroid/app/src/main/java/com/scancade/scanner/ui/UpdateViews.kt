package com.scancade.scanner.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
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

/** Says on the home screen that there is a newer version, until it is put away. */
@Composable
fun UpdateNotice(version: String, onLater: () -> Unit) {
    val context = LocalContext.current
    PixelPanel(border = Px.Yellow) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Yellow)
            Text("Scancade $version is here", style = MaterialTheme.typography.titleMedium)
        }
        Text(HOW, style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelButton("Later", onLater, Modifier.weight(1f), kind = ButtonKind.SECONDARY)
            PixelButton("Update", { getUpdate(context) }, Modifier.weight(1f))
        }
    }
}

/** What the settings say about updates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateSettings(updates: Updates, current: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by updates.state.collectAsStateWithLifecycle()
    val automatic by updates.automatic.collectAsStateWithLifecycle()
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
        if (known is UpdateState.Available) Text(HOW, style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (known is UpdateState.Available) {
                PixelButton("Update", { getUpdate(context) })
                PixelButton("What's new", { openWeb(context, Updates.NEWS) }, kind = ButtonKind.SECONDARY)
            }
            PixelButton("Check now", { scope.launch { updates.look() } }, kind = ButtonKind.SECONDARY, enabled = known != UpdateState.Looking)
        }
        PixelSwitchRow(
            title = "Check once a day",
            subtitle = "Asks GitHub for the number of the newest version. Nothing about you or your scans is sent.",
            checked = automatic,
            onChange = updates::setAutomatic,
        )
    }
}

private const val HOW = "Update downloads it with your browser. Open the file afterwards to install it. Your scans stay."

private fun getUpdate(context: Context) = openWeb(context, Updates.download("Scancade-Android.apk"))

private fun openWeb(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    } catch (e: ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No browser was found on this phone.", android.widget.Toast.LENGTH_LONG).show()
    }
}
