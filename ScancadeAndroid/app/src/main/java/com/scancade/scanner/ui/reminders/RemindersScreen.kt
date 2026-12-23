package com.scancade.scanner.ui.reminders

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.scancade.scanner.data.ReminderWithDoc
import com.scancade.scanner.data.reason
import com.scancade.scanner.reminders.Notifications
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.formatDayTime
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun RemindersScreen(onBack: () -> Unit, onOpenDocument: (Long) -> Unit) {
    val repository = appContainer().repository
    val flow = remember(repository) { repository.observeAllReminders() }
    val reminders by flow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var canNotify by remember { mutableStateOf(true) }
    // Looked up again on return from the phone's settings.
    LifecycleResumeEffect(Unit) {
        canNotify = Notifications.canNotify(context)
        onPauseOrDispose { }
    }

    fun delete(id: Long) {
        scope.launch {
            try {
                repository.deleteReminder(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                snackbar.showSnackbar("Could not delete the reminder. ${e.reason()}")
            }
        }
    }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = { PixelTopBar("Reminders", onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val list = reminders
        if (list != null && list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
                PixelPanel(padding = PaddingValues(20.dp)) {
                    PixelIcon(PixelIcons.Bell, contentDescription = null, tint = Px.Yellow, size = 48.dp)
                    Text("No reminders yet", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "When Scancade finds an expiry or due date on a scan (passport, licence, bill, " +
                            "warranty), tap \"Remind me\" and it will tell you in time.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!canNotify && list != null) {
                item {
                    PixelPanel(border = Px.Coral) {
                        Text("Notifications are off, so these reminders can't alert you.", style = MaterialTheme.typography.bodyMedium)
                        PixelButton("Turn on", { openNotificationSettings(context) }, icon = PixelIcons.Bell)
                    }
                }
            }
            items(list.orEmpty(), key = { it.reminder.id }) { item: ReminderWithDoc ->
                val past = item.reminder.triggerAt < now
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pixelPanel()
                        .clickable { onOpenDocument(item.reminder.documentId) }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelIcon(PixelIcons.Calendar, contentDescription = null, tint = if (past) Px.Muted else Px.Yellow, size = 32.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.documentTitle, style = MaterialTheme.typography.titleSmall)
                        Text(
                            formatDayTime(item.reminder.triggerAt) + if (past) " (done)" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (past) Px.Muted else Px.Yellow,
                        )
                        Text(item.reminder.message, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                    }
                    PixelIconButton(PixelIcons.Trash, "Delete reminder", { delete(item.reminder.id) })
                }
            }
        }
    }
}

private fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
}
