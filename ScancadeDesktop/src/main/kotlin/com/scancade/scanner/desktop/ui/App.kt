package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.Activity
import com.scancade.scanner.desktop.Platform
import com.scancade.scanner.desktop.ReceiverModel
import com.scancade.scanner.desktop.UpdateInstaller
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.waitInEndlessLoop
import com.scancade.scanner.ui.theme.ScancadeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Component
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Path
import java.nio.file.Paths
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.update.News
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.UpdateState
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDateTime
import javax.swing.SwingUtilities

enum class Screen { RECEIVE, SETTINGS, EDIT }

const val VERSION = "0.11.1"

/** How often an open window sees whether a day has passed since the last look for a newer version. */
private const val LOOK_AGAIN_MS = 60 * 60 * 1000L

/** A short message at the bottom of the window: coral when something went wrong. */
data class Notice(val text: String, val problem: Boolean = true)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ScancadeApp(
    model: ReceiverModel,
    window: Component?,
    /** Null where nothing is to be looked for: in most tests. */
    updates: Updates? = null,
    /** Null where Scancade can't update itself: then the browser gets the new version. */
    download: UpdateDownload? = null,
    /** Closes Scancade, so that the installer can put the new version in its place. */
    close: () -> Unit = {},
    startInstaller: (File) -> Unit = UpdateInstaller::start,
    /** Asks which pictures to edit: Windows' own picker, except in tests. */
    choosePictures: () -> List<Path> = { Platform.choosePictures(window) },
    /** Where an editor keeps the pages it takes out of PDFs. */
    newWorkFolder: () -> Path = { Opening.newWorkFolder() },
    openWeb: (String, (String) -> Unit) -> Unit = Platform::openWeb,
) {
    val status by model.status.collectAsState()
    val activity by model.activity.collectAsState()
    val received by model.received.collectAsState()
    val prefs by model.prefs.collectAsState()
    var screen by remember { mutableStateOf(Screen.RECEIVE) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var editor by remember { mutableStateOf<Editor?>(null) }
    var saving by remember { mutableStateOf<Saving?>(null) }
    var saveProblem by remember { mutableStateOf<String?>(null) }
    var dropping by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The window can stay open for days: "Today" and the greeting follow the clock.
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            waitInEndlessLoop(60_000)
            value = LocalDateTime.now()
        }
    }

    // Closing the window while editing still removes the copies of PDF pages.
    val open by rememberUpdatedState(editor)
    DisposableEffect(Unit) { onDispose { open?.close() } }

    val complain: (String) -> Unit = { notice = Notice(it) }

    val updateState by (updates?.state ?: remember { MutableStateFlow(UpdateState.Unknown) }).collectAsState()
    val updateNotice by (updates?.notice ?: remember { MutableStateFlow(null) }).collectAsState()
    val unreadNews by (updates?.sinceLastTime ?: remember { MutableStateFlow(emptyList()) }).collectAsState()
    var news by remember { mutableStateOf<List<News>>(emptyList()) }
    val updateAutomatic by (updates?.automatic ?: remember { MutableStateFlow(false) }).collectAsState()
    LaunchedEffect(updates) {
        while (updates != null) {
            updates.lookIfDue()
            waitInEndlessLoop(LOOK_AGAIN_MS)
        }
    }
    val browse: (String) -> Unit = { address -> openWeb(address) { complain("Windows couldn't open your browser: $it") } }
    val getting by (download?.state ?: remember { MutableStateFlow(DownloadState.Idle) }).collectAsState()

    /** Why Scancade can't be closed for an update just now; null if it can. */
    fun busy(): String? = when {
        editor != null || opening -> "Save or leave the pages you are editing first, then update."
        model.activity.value.let { it is Activity.Receiving || it is Activity.Connected } -> "Your phone is sending something. Update when it is finished."
        else -> null
    }

    fun install() {
        if (download == null || updating) return
        busy()?.let { return complain(it) }
        updating = true
        scope.launch {
            try {
                val setup = download.checked() ?: return@launch
                withContext(Dispatchers.IO) { startInstaller(setup) }
                // A phone may have begun meanwhile. The installer waits as well, and asks if it takes long.
                while (busy() != null) delay(200)
                close()
            } catch (e: IOException) {
                download.couldNotInstall("Windows didn't start the update (${e.message ?: e.javaClass.simpleName}). Your Scancade is unchanged.")
            } finally {
                updating = false
            }
        }
    }
    // Straight on after the download, unless something else was begun meanwhile: then the button waits.
    LaunchedEffect(getting) { if (getting is DownloadState.Ready && download?.takeUntouched() == true && busy() == null) install() }

    val updateActions = UpdateActions(
        get = {
            if (download != null) {
                download.start()
            } else {
                browse(Updates.download("Scancade-Windows-Portable.zip"))
                notice = Notice("Your browser downloads the new version. Close Scancade, then replace its folder with the one in the zip.", problem = false)
            }
        },
        cancel = { download?.cancel() },
        install = ::install,
        useBrowser = {
            browse(Updates.download("Scancade-Windows-Setup.exe"))
            notice = Notice("Your browser downloads the installer. Open it and choose Update.", problem = false)
        },
        showNews = { updates?.news().orEmpty().let { if (it.isEmpty()) browse(Updates.NEWS) else news = it } },
        later = { updates?.later() },
        lookNow = { scope.launch { updates?.look() } },
        setAutomatic = { updates?.setAutomatic(it) },
    )
    // Windows' pickers wait until they are closed. Opened straight from a click, they would hold the
    // button down, sunk and outlined, until then: so they open just after the click has finished.
    // A double click asks twice, and the window still hears that while the first picker is open.
    var picking by remember { mutableStateOf(false) }
    val afterClick: (() -> Unit) -> Unit = { action ->
        SwingUtilities.invokeLater {
            if (!picking) {
                picking = true
                try {
                    action()
                } finally {
                    picking = false
                }
            }
        }
    }
    val chooseFolder = { afterClick { Platform.chooseFolder(prefs.folder, window)?.let(model::setFolder) } }
    val showPlace: (Path) -> Unit = { folder -> Platform.openFolder(folder) { complain("Windows couldn't open the folder: $it") } }
    val openFolder = { showPlace(prefs.folder) }
    val askToClear = { if (model.received.value.isNotEmpty()) confirm = Confirm.ClearHistory }

    /** Opens files in the editor: added to the one that is open, or in a new one. One lot at a time. */
    fun edit(paths: List<Path>, finished: Boolean) {
        if (paths.isEmpty() || opening || updating) return
        val adding = editor.takeIf { screen == Screen.EDIT }
        // The second click of a double click on Edit can come when the editor is open already.
        if (finished && adding != null) return
        opening = true
        scope.launch {
            try {
                val work = adding?.work ?: newWorkFolder()
                val opened = withContext(Dispatchers.IO) {
                    if (finished) Opening.finished(paths.single(), work) else Opening.pictures(paths, work)
                }
                opened.problem?.let(complain)
                when {
                    // Nothing to show, or the editor they were for was closed meanwhile: no copies stay behind.
                    opened.pages.isEmpty() && adding != null -> Unit
                    opened.pages.isEmpty() || (adding != null && adding !== editor) -> withContext(Dispatchers.IO) { work.toFile().deleteRecursively() }
                    adding != null -> adding.add(opened.pages)
                    else -> {
                        editor = Editor(
                            title = if (finished) "Edit ${paths.single().fileName}" else "Imported pictures",
                            suggestedName = Opening.suggestedName(paths, edited = finished),
                            pages = opened.pages,
                            work = work,
                        )
                        saveProblem = null
                        screen = Screen.EDIT
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                complain("Scancade couldn't open that (${e.message ?: e.javaClass.simpleName}).")
            } finally {
                opening = false
            }
        }
    }

    fun leaveEditor() {
        editor?.close()
        editor = null
        saveProblem = null
        screen = Screen.RECEIVE
    }

    fun save(shown: Editor, name: String, format: SaveFormat, paper: PaperSize) {
        if (saving != null) return
        if (format == SaveFormat.PDF) model.setPaper(paper)
        saveProblem = null
        saving = Saving(0, shown.pages.size)
        val folder = model.prefs.value.folder
        scope.launch {
            try {
                val files = withContext(Dispatchers.Default) { shown.save(folder, name, format, paper) { done, total -> saving = Saving(done, total) } }
                model.addSaved(files)
                leaveEditor()
                notice = Notice(
                    if (files.size == 1) "Saved \"${files.single().fileName}\"." else "Saved ${files.size} pictures in the folder \"${files.first().parent.fileName}\".",
                    problem = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveProblem = e.message ?: "The pages couldn't be saved."
            } finally {
                saving = null
            }
        }
    }

    val drop = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                dropping = true
            }

            override fun onExited(event: DragAndDropEvent) {
                dropping = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                dropping = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                dropping = false
                val files = (event.dragData() as? DragData.FilesList)?.readFiles().orEmpty()
                    .mapNotNull { runCatching { Paths.get(URI(it)) }.getOrNull() }
                    .filter(Opening::isEditable)
                if (files.isEmpty()) {
                    complain("Only pictures (JPG, PNG, WEBP, BMP, GIF) and PDFs can be dropped here.")
                    return false
                }
                if (opening) complain("Still opening the last files. Drop these again in a moment.")
                if (saving == null) edit(files, finished = false)
                return true
            }
        }
    }

    ScancadeTheme {
        Box(
            Modifier.fillMaxSize().dragAndDropTarget(
                shouldStartDragAndDrop = { event -> event.dragData() is DragData.FilesList },
                target = drop,
            ),
        ) {
            val shown = editor
            when {
                screen == Screen.EDIT && shown != null -> EditorScreen(
                    shown, prefs.folder, saving, saveProblem,
                    EditorActions(
                        leave = ::leaveEditor,
                        addPictures = { afterClick { edit(choosePictures(), finished = false) } },
                        save = { name, format, paper -> save(shown, name, format, paper) },
                    ),
                    paper = prefs.paper,
                )
                screen == Screen.SETTINGS -> SettingsScreen(
                    prefs, VERSION, received.size,
                    SettingsActions(
                        back = { screen = Screen.RECEIVE },
                        rename = model::setName,
                        changeFolder = { chooseFolder() },
                        openFolder = openFolder,
                        setRemember = model::setRemember,
                        forget = model::newCode,
                        clearHistory = askToClear,
                    ),
                    updates = if (updates == null) null else ({ UpdateSettings(VERSION, updateState, updateAutomatic, updateActions, getting) }),
                )
                else -> ReceiveScreen(
                    status, activity, received, prefs,
                    ReceiveActions(
                        openSettings = { screen = Screen.SETTINGS },
                        newCode = model::newCode,
                        retry = model::retry,
                        dismiss = model::dismiss,
                        openFile = { file -> Platform.open(file.path) { complain("Windows couldn't open \"${file.name}\": $it") } },
                        showFile = { file -> Platform.showInFolder(file.path) { complain("Windows couldn't show \"${file.name}\": $it") } },
                        deleteFile = { file -> confirm = Confirm.Delete(file) },
                        forgetFile = model::forget,
                        clearHistory = askToClear,
                        openFolder = openFolder,
                        openFolderOf = { files -> showPlace(files.map { it.path.parent }.distinct().singleOrNull() ?: prefs.folder) },
                        changeFolder = { chooseFolder() },
                        importPictures = { afterClick { edit(choosePictures(), finished = false) } },
                        editFile = { file -> edit(listOf(file.path), finished = true) },
                        canEdit = { file -> Opening.isEditable(file.path) },
                    ),
                    now = now,
                    notice = updateNotice?.let { version -> { UpdateNotice(version, updateActions, getting) } },
                )
            }
            if (dropping) DropHint(adding = screen == Screen.EDIT)
            if (updating) UpdatingScreen()
        }
        if (news.isNotEmpty()) NewsDialog(news) { news = emptyList() }
        else if (unreadNews.isNotEmpty() && !updating) NewsDialog(unreadNews) { updates?.newsSeen() }
        confirm?.let { asked ->
            ConfirmDialog(
                asked,
                historySize = received.size,
                recycle = Platform.canRecycle,
                onConfirm = {
                    confirm = null
                    when (asked) {
                        is Confirm.Delete -> model.delete(
                            asked.file,
                            onDeleted = {
                                notice = Notice(
                                    if (Platform.canRecycle) "\"${asked.file.name}\" is in the Recycle Bin." else "\"${asked.file.name}\" was deleted.",
                                    problem = false,
                                )
                            },
                            onError = complain,
                        )
                        Confirm.ClearHistory -> model.clearHistory()
                    }
                },
                onCancel = { confirm = null },
            )
        }
        notice?.let { shown ->
            LaunchedEffect(shown) {
                delay(if (shown.problem) 6_000 else 4_000)
                notice = null
            }
            NoticeBar(shown)
        }
    }
}

/** While files are dragged over the window: where they will go. */
@Composable
internal fun DropHint(adding: Boolean) {
    Box(
        Modifier.fillMaxSize().background(Px.Night.copy(alpha = 0.75f)).padding(24.dp).border(4.dp, Px.Yellow),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.pixelPanel(fill = Px.Night, border = Px.Yellow).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PixelIcon(PixelIcons.Photos, contentDescription = null, tint = Px.Yellow, size = 48.dp)
            Text(if (adding) "Drop to add these pages" else "Drop to edit these pictures", style = MaterialTheme.typography.headlineSmall)
            Text("Pictures, or PDFs from your phone. The files themselves are not changed.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
        }
    }
}

@Composable
fun NoticeBar(notice: Notice) {
    Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
        val accent = if (notice.problem) Px.Coral else Px.Teal
        Row(
            Modifier.widthIn(max = 640.dp).pixelPanel(fill = Px.Night, border = accent).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIcon(
                if (notice.problem) PixelIcons.Warning else PixelIcons.Check,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.padding(end = 10.dp),
            )
            Text(notice.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
