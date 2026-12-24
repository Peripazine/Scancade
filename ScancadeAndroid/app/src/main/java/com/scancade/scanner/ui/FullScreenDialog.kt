package com.scancade.scanner.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scancade.scanner.ui.pixel.Px

/**
 * A window over everything else, as large as the screen, with its content clear of the bars at the top and the bottom.
 *
 * A dialog is made as tall as the screen the app is told about. Since Android 15 that includes the bars, and if Android
 * still moved it down to below the status bar, its last lines would be under the edge of the screen. So there the window
 * takes all of the screen, and the content keeps clear of the bars itself. Before that, the bars were never part of it.
 */
@Composable
fun FullScreenDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val barsCount = Build.VERSION.SDK_INT >= 35
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !barsCount)) {
        Box(Modifier.fillMaxSize().background(Px.Night).safeDrawingPadding()) { content() }
    }
}
