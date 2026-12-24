package com.scancade.scanner.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.scancade.scanner.desktop.ui.AppIcon
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.ui.VERSION
import com.scancade.scanner.desktop.windows.WindowsCameras
import com.scancade.scanner.desktop.windows.WindowsRecognition
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.awt.Taskbar
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Scancade for Windows: shows a QR code, receives scans from the Scancade phone app over the
 * local Wi-Fi (docs/TRANSFER_PROTOCOL.md in the phone project) and saves them to a folder.
 *
 * -Dscancade.loopbackOnly=true listens on 127.0.0.1 only (no firewall prompt; the phone can't connect).
 * -Dscancade.home=<folder> keeps settings somewhere other than %USERPROFILE%\.scancade. Only one copy of
 *   Scancade runs per such folder; starting a second one shows the window of the first.
 * -Dscancade.deleteForGood=true deletes without the Recycle Bin (for liveCheck's made-up files).
 */
fun main() {
    // Beside the settings instead of in the shared temporary folder, so that uninstalling leaves nothing behind.
    System.setProperty("jna.tmpdir", SettingsStore.homeFolder().resolve("native").toString())
    val only = OneCopy(SettingsStore.homeFolder())
    if (!only.claim()) return
    Platform.useSystemLook()
    com.scancade.scanner.ui.pixel.KeyboardFocus.watch()
    val loopbackOnly = System.getProperty("scancade.loopbackOnly") == "true"
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // liveCheck deletes its made-up files outright, so they don't pile up in the Recycle Bin.
    val recycle: (java.nio.file.Path) -> Unit =
        if (System.getProperty("scancade.deleteForGood") == "true") { path -> java.nio.file.Files.deleteIfExists(path) } else Platform::moveToRecycleBin
    val model = ReceiverModel(
        SettingsStore(SettingsStore.defaultFile()), HistoryStore(HistoryStore.defaultFile()), scope, loopbackOnly, recycle = recycle,
        typeOf = TypeReader({ WindowsRecognition.text })::typeOf,
    )
    model.start()
    val updates = Updates("desktop", VERSION, UpdateFile(UpdateFile.defaultFile()), ownNews = UpdateFile::ownNews)
    // A portable copy is only a folder: its owner replaces it, and the browser gets the new one.
    val download = if (!Platform.isInstalled) null else {
        UpdateDownload("desktop", "Scancade-Windows-Setup.exe", VERSION, SettingsStore.homeFolder().resolve("updates").toFile(), scope)
    }
    // The installer that has just updated Scancade may still be closing.
    thread(isDaemon = true, name = "scancade-tidy") { for (attempt in 1..10) if (download == null || download.tidy()) break else Thread.sleep(3_000) }
    // Copies of PDF pages left behind if Scancade was closed while editing.
    com.scancade.scanner.desktop.edit.Opening.cleanUp()

    application {
        val state = rememberWindowState(size = remember { OpeningSize.here() }, position = WindowPosition(Alignment.Center))
        val icon = remember { BitmapPainter(AppIcon.image(), filterQuality = FilterQuality.None) }
        val activity by model.activity.collectAsState()
        val close = {
            model.stop()
            exitApplication()
        }
        Window(
            onCloseRequest = close,
            state = state,
            title = titleFor(activity),
            icon = icon,
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = OpeningSize.smallest
                TitleBar.paint(window)
                only.onRequest {
                    SwingUtilities.invokeLater {
                        state.isMinimized = false
                        window.toFront()
                        window.requestFocus()
                    }
                }
            }
            // Once the window has opened, and each time it is put away.
            LaunchedEffect(state.isMinimized) { Memory.freeSoon(deep = true) }
            // When files arrive behind other windows, make the taskbar button blink.
            LaunchedEffect(activity) {
                if (activity is Activity.Done && !window.isFocused) {
                    runCatching {
                        if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar().requestWindowUserAttention(window)
                    }
                }
            }
            ScancadeApp(
                model, window, updates, download, close,
                cameras = WindowsCameras,
                reader = { WindowsRecognition.text },
                faces = WindowsRecognition.faces,
            )
        }
    }
}

private fun titleFor(activity: Activity) = when (activity) {
    is Activity.Receiving -> "Scancade - receiving ${(activity.progress * 100).toInt()}%"
    is Activity.Done -> "Scancade - ${plural(activity.files.size, "file")} received"
    is Activity.Failed -> "Scancade - not received"
    else -> "Scancade"
}
