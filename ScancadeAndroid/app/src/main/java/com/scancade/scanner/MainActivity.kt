package com.scancade.scanner

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.scancade.scanner.reminders.Notifications
import com.scancade.scanner.ui.ScancadeNavHost
import com.scancade.scanner.ui.theme.ScancadeTheme

class MainActivity : ComponentActivity() {

    /** Set when a reminder notification asks to open a document. */
    private val openDocumentRequest = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system bar icons must stay light.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        // Reopening from the recent apps list repeats the old request; only a fresh tap counts.
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) openDocumentRequest.value = intent.documentId()
        setContent {
            ScancadeTheme {
                ScancadeNavHost(
                    openDocumentRequest = openDocumentRequest.value,
                    onOpenDocumentHandled = { openDocumentRequest.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.documentId()?.let { openDocumentRequest.value = it }
    }

    private fun Intent?.documentId(): Long? =
        this?.getLongExtra(Notifications.EXTRA_DOCUMENT_ID, -1L)?.takeIf { it > 0 }
}
