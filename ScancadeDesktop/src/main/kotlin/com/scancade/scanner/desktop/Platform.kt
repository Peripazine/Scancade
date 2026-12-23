package com.scancade.scanner.desktop

import java.awt.Component
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import javax.swing.SwingUtilities
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.TimeUnit
import javax.swing.JFileChooser
import javax.swing.UIManager
import kotlin.concurrent.thread

/** The few things that talk to Windows itself: folders, Explorer, the computer's name. */
object Platform {

    private val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

    fun computerName(): String {
        val raw = System.getenv("COMPUTERNAME")
            ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
            ?: "My computer"
        return raw.take(40)
    }

    /** The Downloads folder, even when it has been moved (Windows keeps its place in the registry). */
    fun downloadsFolder(): Path {
        val home = Paths.get(System.getProperty("user.home"))
        if (windows) {
            runCatching {
                val process = ProcessBuilder(
                    "reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders",
                    "/v", "{374DE290-123F-4565-9164-39C4925E467B}",
                ).redirectErrorStream(true).start()
                val text = process.inputStream.bufferedReader().readText()
                process.waitFor(5, TimeUnit.SECONDS)
                val value = Regex("""REG_(?:EXPAND_)?SZ\s+(.+)""").find(text)?.groupValues?.get(1)?.trim()
                if (!value.isNullOrEmpty()) {
                    val expanded = Regex("%([^%]+)%").replace(value) { m -> System.getenv(m.groupValues[1]) ?: m.value }
                    val path = Paths.get(expanded)
                    if (Files.isDirectory(path)) return path
                }
            }
        }
        return home.resolve("Downloads")
    }

    /** Opens a file in the program Windows uses for it. Runs in the background: it can be slow. */
    fun open(path: Path, onError: (String) -> Unit = {}) = background(onError) {
        Desktop.getDesktop().open(path.toFile())
    }

    /** Opens Explorer with the file selected. */
    fun showInFolder(path: Path, onError: (String) -> Unit = {}) = background(onError) {
        if (windows && Files.exists(path)) {
            ProcessBuilder("explorer.exe", "/select,", path.toString()).start()
        } else {
            Desktop.getDesktop().open((path.parent ?: path).toFile())
        }
    }

    /** Whether Windows can take files into the Recycle Bin (it can on Windows 10 and 11). */
    val canRecycle: Boolean by lazy {
        runCatching { Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH) }
            .getOrDefault(false)
    }

    /**
     * Moves a file to the Recycle Bin, so it can still be put back; deletes it outright only where
     * there is no Recycle Bin. A file that is already gone counts as done. Blocks: call it off the UI thread.
     */
    fun moveToRecycleBin(path: Path) {
        if (!Files.exists(path)) return
        if (!Files.isRegularFile(path)) throw IOException("it isn't a file")
        if (canRecycle) {
            if (!Desktop.getDesktop().moveToTrash(path.toFile()) && Files.exists(path)) {
                throw IOException("it may be open in another program")
            }
        } else {
            Files.delete(path)
        }
    }

    /** Opens a web page or download in the user's browser. */
    fun openWeb(address: String, onError: (String) -> Unit = {}) = background(onError) {
        Desktop.getDesktop().browse(URI(address))
    }

    /** False for the portable copy, which has no uninstaller beside it, and when started from the source code. */
    val isInstalled: Boolean by lazy {
        val program = System.getProperty("jpackage.app-path")?.let { Paths.get(it) }
        program != null && Files.exists(program.resolveSibling("unins000.exe"))
    }

    fun openFolder(folder: Path, onError: (String) -> Unit = {}) = background(onError) {
        Files.createDirectories(folder)
        Desktop.getDesktop().open(folder.toFile())
    }

    /** Windows' own look for the folder picker; set before any Swing window is made. */
    fun useSystemLook() {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    }

    fun chooseFolder(current: Path, parent: Component?): Path? {
        val start = generateSequence(current) { it.parent }.firstOrNull { Files.isDirectory(it) }
        val chooser = JFileChooser(start?.toFile()).apply {
            dialogTitle = "Save received scans in…"
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
            approveButtonText = "Use this folder"
        }
        return if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile?.toPath() else null
    }

    private var pictureFolder: String? = null

    /** Windows' own file picker, for one or more pictures or PDFs to edit. Empty when cancelled. */
    fun choosePictures(parent: Component?): List<Path> {
        val frame = parent as? Frame ?: parent?.let { SwingUtilities.getWindowAncestor(it) as? Frame }
        val dialog = FileDialog(frame, "Choose pictures to edit", FileDialog.LOAD).apply {
            isMultipleMode = true
            directory = pictureFolder ?: Paths.get(System.getProperty("user.home"), "Pictures").takeIf { Files.isDirectory(it) }?.toString()
            // On Windows this is the picker's file type filter.
            file = "*.jpg;*.jpeg;*.png;*.webp;*.bmp;*.gif;*.pdf"
        }
        dialog.isVisible = true
        val chosen = dialog.files.map { it.toPath() }
        chosen.firstOrNull()?.parent?.let { pictureFolder = it.toString() }
        return chosen
    }

    private fun background(onError: (String) -> Unit, block: () -> Unit) {
        thread(isDaemon = true, name = "scancade-open") {
            try {
                block()
            } catch (e: Exception) {
                onError(e.message ?: "Windows could not open it.")
            }
        }
    }
}
