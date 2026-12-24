package com.scancade.scanner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.scancade.scanner.export.PhoneDownloads
import com.scancade.scanner.ui.capture.rememberPermission

private const val NO_STORAGE = "To save files, allow Scancade to use the storage in your phone's settings. Or tap Share."

/** Does what saves a file in the phone's Downloads, once people have allowed that: Android 8 and 9 ask them the first time. */
@Composable
internal fun rememberDownload(showMessage: (String) -> Unit): (() -> Unit) -> Unit {
    val downloads = appContainer().downloads
    /** Forgotten if the phone is turned while Android asks. */
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberPermission(
        PhoneDownloads.PERMISSION,
        onAllowed = {
            val save = waiting
            waiting = null
            if (save != null) save() else showMessage("Allowed. Tap Download again.")
        },
        onRefused = {
            waiting = null
            showMessage(NO_STORAGE)
        },
    )
    return { save ->
        if (downloads.needsPermission) {
            waiting = save
            ask()
        } else {
            save()
        }
    }
}
