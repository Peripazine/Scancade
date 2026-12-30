package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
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
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.Activity
import com.scancade.scanner.desktop.id
import com.scancade.scanner.desktop.kind
import com.scancade.scanner.desktop.Memory
import com.scancade.scanner.desktop.HistoryOrder
import com.scancade.scanner.desktop.Platform
import com.scancade.scanner.desktop.ReceiverModel
import com.scancade.scanner.desktop.SettingsStore
import com.scancade.scanner.desktop.receive.FileNames
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.UpdateInstaller
import com.scancade.scanner.desktop.camera.Cameras
import com.scancade.scanner.desktop.edit.NewFiles
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.edit.SaveOptions
import com.scancade.scanner.desktop.idphoto.SheetMaker
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.desktop.windows.FaceFinder
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.waitInEndlessLoop
import com.scancade.scanner.ui.sign.MarkPictures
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
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import com.scancade.scanner.desktop.expenses.Receipts
import com.scancade.scanner.ui.theme.ReportLetters
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.update.News
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.UpdateState
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.LocalDateTime
import javax.swing.SwingUtilities

enum class Screen { RECEIVE, SETTINGS, LICENSES, SIGNATURES, EDIT, CAMERA, ID_PHOTO, EXPENSES, SHEET }

const val VERSION = "0.71.0"

/** How often an open window sees whether a day has passed since the last look for a newer version. */
private const val LOOK_AGAIN_MS = 60 * 60 * 1000L

/** Two clicks within this time were meant as one. */
private const val DOUBLE_CLICK_NS = 500_000_000L

/** The camera is open to take photos into the folder [work]: for the editor [into], or else for something new. */
private class CameraTask(val use: CameraUse, val work: Path, val into: Editor?) {
    fun newPhoto(): Path = generateSequence(1) { it + 1 }.map { work.resolve("Photo $it.jpg") }.first { !Files.exists(it) }
}

/** A photo becomes a print sheet. If it was just taken, it is in the folder [work], which goes with it. */
private class IdPhotoTask(val photo: Path, val work: Path?, val outlined: Boolean)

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
    /** Takes the place of the window in which pictures are chosen, in tests that are about something else. */
    choosePictures: (() -> List<Path>)? = null,
    /** In thousand-millionths of a second, to tell a double click from two clicks. */
    clock: () -> Long = System::nanoTime,
    /** Windows' own window for the same, opened at a folder. */
    windowsChooser: (Path) -> List<Path> = { Platform.choosePictures(window, it) },
    /** Where an editor keeps the pages it takes out of PDFs. */
    newWorkFolder: () -> Path = { Opening.newWorkFolder() },
    openWeb: (String, (String) -> Unit) -> Unit = Platform::openWeb,
    cameras: Cameras = Cameras.None,
    /** Reads text, if this computer can. Only asked for once it is needed. */
    reader: () -> PageReader? = { null },
    /** Where the user's signatures and stamps are kept. */
    signatures: Path = SettingsStore.homeFolder().resolve("signatures"),
    faces: FaceFinder = FaceFinder { null },
) {
    val status by model.status.collectAsState()
    val activity by model.activity.collectAsState()
    val received by model.received.collectAsState()
    val prefs by model.prefs.collectAsState()
    val ownOrder by model.ownOrder.collectAsState()
    var screen by remember { mutableStateOf(Screen.RECEIVE) }
    // Settings open at the top, but coming back from the licenses they are where they were left.
    var settingsScroll by remember { mutableStateOf(ScrollState(0)) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var properties by remember { mutableStateOf<ReceivedFile?>(null) }
    // Which files that came together are shown one by one: still so when coming back from the editor.
    val unfolded = remember { mutableStateOf(emptySet<String>()) }
    // Which type of document the History shows; null for all.
    val typeShown = remember { mutableStateOf<DocCategory?>(null) }
    val toRead by model.toRead.collectAsState()
    var newest by remember { mutableStateOf(received.firstOrNull()?.receivedAt) }
    LaunchedEffect(received) {
        val first = received.firstOrNull() ?: return@LaunchedEffect
        // What has just come is never hidden.
        if (newest.let { it == null || first.receivedAt > it } && first.kind != typeShown.value) typeShown.value = null
        newest = first.receivedAt
    }
    var editor by remember { mutableStateOf<Editor?>(null) }
    var saving by remember { mutableStateOf<Saving?>(null) }
    var saveProblem by remember { mutableStateOf<String?>(null) }
    var dropping by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    val marks = remember { MarkPictures(MarkShelf(signatures.toFile()), { ReportLetters }, SignWork::read) }
    /** They can be opened from the main screen and from the settings, and lead back there. */
    var signaturesFrom by remember { mutableStateOf(Screen.RECEIVE) }
    fun openSignatures() {
        signaturesFrom = screen
        screen = Screen.SIGNATURES
    }
    var camera by remember { mutableStateOf<CameraTask?>(null) }
    var idPhoto by remember { mutableStateOf<IdPhotoTask?>(null) }
    // The receipts for a report stay on their list when going back to the main screen.
    var receipts by remember { mutableStateOf<Receipts?>(null) }
    // Photos of a large sheet stay on their list while the joined picture is being edited.
    var sheet by remember { mutableStateOf<SheetTask?>(null) }
    var joining by remember { mutableStateOf(false) }
    var choosingId by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<Choosing?>(null) }
    val scope = rememberCoroutineScope()
    // The window can stay open for days: "Today" and the greeting follow the clock.
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            waitInEndlessLoop(60_000)
            value = LocalDateTime.now()
        }
    }

    val isWorking = screen == Screen.EDIT || screen == Screen.CAMERA || screen == Screen.ID_PHOTO || screen == Screen.EXPENSES || screen == Screen.SHEET
    LaunchedEffect(isWorking) { model.setBusy(isWorking) }

    // Closing the window while editing still removes the copies of PDF pages, and photos just taken.
    val open by rememberUpdatedState(listOfNotNull(camera?.work, idPhoto?.work, receipts?.work) to editor)
    DisposableEffect(Unit) {
        onDispose {
            open.second?.close()
            open.first.forEach { it.toFile().deleteRecursively() }
        }
    }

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
        camera != null || idPhoto != null -> "Finish your photo first, then update."
        choosing != null -> "Choose your pictures first, then update."
        sheet?.photos?.isNotEmpty() == true -> "Finish or leave your large sheet first, then update."
        receipts?.unsaved == true -> "Save your expense report first, then update."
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
                browse(Updates.NEWS)
                notice = Notice("Your browser opens the download page. Take the Portable zip under Assets, close Scancade, then replace its folder with the one in the zip.", problem = false)
            }
        },
        cancel = { download?.cancel() },
        install = ::install,
        useBrowser = {
            browse(Updates.NEWS)
            notice = Notice("Your browser opens the download page. Take the Setup file under Assets, open it and choose Update.", problem = false)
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

    /** Asks for pictures and PDFs on this computer, or for a [single] photo; [then] gets them, unless it is cancelled. */
    fun choose(single: Boolean = false, then: (List<Path>) -> Unit) {
        if (choosePictures != null) afterClick { choosePictures().let { if (it.isNotEmpty()) then(it) } }
        else if (!opening && !updating) choosing = Choosing(single, then)
    }

    /** One picture, for something that is already open. */
    fun choosePhoto(then: (Path) -> Unit) = choose(single = true) { files ->
        val photo = files.firstOrNull(PictureFiles::isPicture)
        if (photo == null) complain("Choose a picture (JPG, PNG, WEBP, BMP or GIF).") else then(photo)
    }

    fun chosen(files: List<Path>) {
        val asked = choosing
        if (asked == null || files.isEmpty()) return
        choosing = null
        model.remember { it.copy(pictures = files.last().parent) }
        asked.then(files)
    }

    val showPlace: (Path) -> Unit = { folder -> Platform.openFolder(folder) { complain("Windows couldn't open the folder: $it") } }
    val showFile: (ReceivedFile) -> Unit = { file -> Platform.showInFolder(file.path) { complain("Windows couldn't show \"${file.name}\": $it") } }
    val openFolder = { showPlace(prefs.folder) }
    // The entries below move up at once, so the second click of a double click would clear the next one as well.
    var clearedAt by remember { mutableStateOf<Long?>(null) }
    fun clearFromHistory(files: List<ReceivedFile>) {
        val time = clock()
        if (clearedAt?.let { time - it < DOUBLE_CLICK_NS } == true) return
        clearedAt = time
        model.forget(files)
        val what = files.singleOrNull()?.let { "\"${it.name}\" is" } ?: "${files.size} files are"
        notice = Notice("$what off the list. ${if (files.size == 1) "The file stays" else "The files stay"} in the folder.", problem = false)
    }
    /** Their own order begins as the one that is there. */
    fun sortHistory(order: HistoryOrder, ids: List<String>) {
        if (order == HistoryOrder.OWN && ownOrder.isEmpty()) model.arrange(ids)
        model.remember { it.copy(historyOrder = order) }
    }
    fun movedInHistory(ids: List<String>) {
        model.arrange(ids)
        model.remember { it.copy(historyOrder = HistoryOrder.OWN) }
    }
    val askToClear = { if (model.received.value.isNotEmpty()) confirm = Confirm.ClearHistory(typeShown.value) }

    /** Photos that aren't needed any more. */
    fun throwAway(work: Path?) {
        if (work != null) scope.launch(Dispatchers.IO) { work.toFile().deleteRecursively() }
    }

    /**
     * Opens files in the editor: added to the one that is open, or in a new one. One lot at a time. Those that were
     * just [taken] with the camera are in its folder already.
     */
    fun edit(paths: List<Path>, finished: Boolean, isId: Boolean = false, taken: CameraTask? = null) {
        if (paths.isEmpty() || opening || updating) return
        val adding = if (taken != null) taken.into else editor.takeIf { screen == Screen.EDIT }
        // The second click of a double click on Edit can come when the editor is open already.
        if (finished && adding != null) return
        opening = true
        scope.launch {
            try {
                val work = taken?.work ?: adding?.work ?: newWorkFolder()
                val (opened, canRead) = withContext(Dispatchers.IO) {
                    when {
                        finished -> Opening.finished(paths.single(), work)
                        taken != null -> Opening.taken(paths, work)
                        else -> Opening.pictures(paths, work)
                    } to reader()
                }
                opened.problem?.let(complain)
                when {
                    // Nothing to show, or the editor they were for was closed meanwhile: no copies stay behind.
                    opened.pages.isEmpty() && adding != null -> Unit
                    opened.pages.isEmpty() || (adding != null && adding !== editor) -> withContext(Dispatchers.IO) { work.toFile().deleteRecursively() }
                    adding != null -> adding.add(opened.pages)
                    else -> {
                        editor = Editor(
                            title = when {
                                finished -> "Edit ${paths.single().fileName}"
                                isId -> CameraUse.CARD.title
                                taken != null -> "Your photos"
                                else -> "Imported pictures"
                            },
                            suggestedName = when {
                                isId -> "ID card"
                                taken != null -> "Scan ${LocalDate.now()}"
                                else -> Opening.suggestedName(paths, edited = finished)
                            },
                            pages = opened.pages,
                            work = work,
                            isId = isId,
                            isUnnamed = isId || taken != null || (!finished && Opening.saysNothing(paths.first())),
                            reader = canRead,
                            // After an edit, Scancade may be able to tell.
                            type = if (finished) received.firstOrNull { it.path == paths.single() }?.type?.takeIf { it != DocCategory.UNKNOWN } else null,
                        )
                        saveProblem = null
                        screen = Screen.EDIT
                    }
                }
                if (camera != null && camera === taken) {
                    camera = null
                    screen = if (editor != null) Screen.EDIT else Screen.RECEIVE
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
        // Without a saved picture, back to the photos it was joined from.
        screen = if (sheet != null) Screen.SHEET else Screen.RECEIVE
    }

    // ------------------------------------------------------------------ large sheets

    fun openSheet() {
        if (opening || updating) return
        sheet = SheetTask()
        saveProblem = null
        screen = Screen.SHEET
    }

    fun leaveSheet() {
        sheet = null
        saveProblem = null
        screen = Screen.RECEIVE
        ImageProcessor.forget()
        Memory.freeSoon(deep = true)
    }

    fun joinSheet(task: SheetTask) {
        if (joining || opening || updating) return
        joining = true
        saveProblem = null
        scope.launch {
            val work = newWorkFolder()
            var ready = false
            try {
                val (page, canRead) = withContext(Dispatchers.Default) { Opening.joined(task.bench.sheet, work) to reader() }
                if (sheet !== task) return@launch
                editor = Editor("Large sheet", "Large sheet ${LocalDate.now()}", listOf(page), work, isUnnamed = true, reader = canRead)
                ready = true
                screen = Screen.EDIT
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveProblem = e.message ?: "The photos couldn't be joined."
            } finally {
                joining = false
                if (!ready) throwAway(work)
            }
        }
    }

    // ------------------------------------------------------------------ expenses

    fun openExpenses() {
        if (opening || updating) return
        if (receipts == null) receipts = Receipts(newWorkFolder(), reader)
        saveProblem = null
        screen = Screen.EXPENSES
    }

    fun leaveExpenses() {
        // An empty list has nothing to come back to.
        if (receipts?.all?.isEmpty() == true) {
            throwAway(receipts?.work)
            receipts = null
        }
        saveProblem = null
        screen = Screen.RECEIVE
        ImageProcessor.forget()
        Memory.freeSoon(deep = true)
    }

    fun addReceipts(files: List<Path>) {
        val list = receipts ?: return
        if (files.isEmpty() || opening || updating) return
        opening = true
        scope.launch {
            try {
                list.add(files)?.let(complain)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                complain("Scancade couldn't open that (${e.message ?: e.javaClass.simpleName}).")
            } finally {
                opening = false
            }
            list.readNew()
        }
    }

    fun saveReport(list: Receipts) {
        if (saving != null) return
        saveProblem = null
        saving = Saving(0, 1)
        scope.launch {
            try {
                val files = list.save(model.prefs.value.folder) { ReportLetters }
                model.addSaved(files, type = DocCategory.OTHER)
                leaveExpenses()
                notice = Notice(savedAs(files), problem = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveProblem = e.message ?: "The report couldn't be saved."
            } finally {
                saving = null
            }
        }
    }

    // ------------------------------------------------------------------ the camera and IDs

    fun openCamera(use: CameraUse) {
        if (opening || updating || camera != null) return
        val into = editor.takeIf { screen == Screen.EDIT }
        camera = CameraTask(use, into?.work ?: newWorkFolder(), into)
        screen = Screen.CAMERA
    }

    fun leaveCamera(task: CameraTask) {
        camera = null
        screen = if (task.into != null) Screen.EDIT else Screen.RECEIVE
        // Photos for an open editor are in its folder, which goes when it closes.
        if (task.into == null) throwAway(task.work)
    }

    fun makeIdPhotos(task: IdPhotoTask) {
        camera = null
        idPhoto = task
        saveProblem = null
        screen = Screen.ID_PHOTO
    }

    fun leaveIdPhoto() {
        throwAway(idPhoto?.work)
        idPhoto = null
        saveProblem = null
        screen = Screen.RECEIVE
        ImageProcessor.forget()
        Memory.freeSoon(deep = true)
    }

    /** Pictures on this computer, for what the camera would be used for. */
    fun usePictures(use: CameraUse) = choose(single = use == CameraUse.PORTRAIT) { paths ->
        val task = camera
        when (use) {
            CameraUse.PORTRAIT -> {
                val photo = paths.firstOrNull(PictureFiles::isPicture)
                if (photo == null) complain("Choose a photo (JPG, PNG, WEBP, BMP or GIF).") else {
                    if (task != null) leaveCamera(task)
                    makeIdPhotos(IdPhotoTask(photo, null, outlined = false))
                }
            }
            else -> {
                if (task != null) leaveCamera(task)
                edit(paths, finished = false, isId = use == CameraUse.CARD)
            }
        }
    }

    /** A signature or stamp as a file of its own, where everything else is saved too. */
    fun downloadMark(mark: SavedMark, format: MarkFormat) {
        val folder = model.prefs.value.folder
        scope.launch {
            notice = try {
                val files = withContext(Dispatchers.IO) {
                    val picture = marks.of(mark) ?: throw IOException("\"${mark.name}\" can't be read any more. Delete it, and make it again.")
                    val bytes = SignWork.bytesOf(picture, format)
                    NewFiles.all(folder) { write(FileNames.ofTitle(mark.name, format.extension, format.mime)) { it.write(bytes) } }
                }
                model.addSaved(files, type = DocCategory.OTHER)
                Notice("${savedAs(files)} It's in your Scancade folder and in the History.", problem = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Notice(e.message ?: "\"${mark.name}\" couldn't be saved.")
            }
        }
    }

    fun saveIdPhotos(task: IdPhotoTask, frame: PhotoFrame, format: SaveFormat) {
        if (saving != null) return
        saveProblem = null
        saving = Saving(0, 1)
        val (folder, plan) = model.prefs.value.let { it.folder to it.sheet }
        scope.launch {
            try {
                val files = withContext(Dispatchers.Default) { SheetMaker.make(task.photo, frame, plan, format, folder) }
                model.addSaved(files, type = DocCategory.ID_CARD)
                leaveIdPhoto()
                notice = Notice(savedAs(files), problem = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveProblem = e.message ?: "The sheet couldn't be saved."
            } finally {
                saving = null
            }
        }
    }

    fun save(shown: Editor, name: String, format: SaveFormat, options: SaveOptions) {
        if (saving != null) return
        if (format == SaveFormat.PDF) model.remember {
            it.copy(
                paper = options.paper,
                ownPaper = options.paper.takeIf { paper -> paper.isOwn } ?: it.ownPaper,
                idLayout = if (options.isId) options.layout else it.idLayout,
                idPlacement = options.custom?.takeIf { options.isId } ?: it.idPlacement,
                card = if (options.isId) options.card else it.card,
            )
        }
        saveProblem = null
        saving = Saving(0, shown.pages.size)
        val folder = model.prefs.value.folder
        scope.launch {
            try {
                val files = withContext(Dispatchers.Default) { shown.save(folder, name, format, options) { done, total -> saving = Saving(done, total) } }
                model.addSaved(files, type = if (options.isId) DocCategory.ID_CARD else shown.type)
                sheet = null
                leaveEditor()
                val hidden = when {
                    options.redact.isEmpty() -> ""
                    files.hidden == 0 -> " No personal info was found, so nothing is hidden."
                    else -> " ${plural(files.hidden, "piece")} of personal info ${if (files.hidden == 1) "is" else "are"} blacked out."
                }
                notice = Notice(savedAs(files) + hidden, problem = options.redact.isNotEmpty() && files.hidden == 0)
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
                if (joining) return false
                if (camera != null || idPhoto != null) {
                    complain("Finish your photo first, then drop these again.")
                    return false
                }
                if (opening) complain("Still opening the last files. Drop these again in a moment.")
                choosing = null
                if (saving == null) when (screen) {
                    Screen.EXPENSES -> addReceipts(files)
                    Screen.SHEET -> sheet?.add(files)?.let(complain)
                    else -> edit(files, finished = false)
                }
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
            val task = camera
            val portrait = idPhoto
            val expenses = receipts
            val parts = sheet
            when {
                screen == Screen.EDIT && shown != null -> EditorScreen(
                    shown, prefs.folder, saving, saveProblem,
                    EditorActions(
                        leave = ::leaveEditor,
                        addPictures = { choose { edit(it, finished = false) } },
                        useCamera = { openCamera(CameraUse.PAGES) },
                        save = { name, format, options -> save(shown, name, format, options) },
                        setZoom = { on -> model.remember { it.copy(zoomCorners = on) } },
                        setMarkWidth = { width -> model.remember { it.copy(markWidth = width) } },
                        choosePhoto = ::choosePhoto,
                        downloadMark = ::downloadMark,
                    ),
                    usual = SaveOptions(prefs.paper, prefs.idLayout, prefs.card, prefs.idPlacement),
                    ownPaper = prefs.ownPaper,
                    zoomCorners = prefs.zoomCorners,
                    markWidth = prefs.markWidth,
                    signatures = marks,
                )
                screen == Screen.SIGNATURES -> SignaturesScreen(marks, ::choosePhoto, ::downloadMark, onBack = { screen = signaturesFrom })
                screen == Screen.CAMERA && task != null -> CameraScreen(
                    task.use, cameras, prefs, task::newPhoto,
                    CameraActions(
                        leave = { leaveCamera(task) },
                        done = { photos ->
                            if (task.use == CameraUse.PORTRAIT) makeIdPhotos(IdPhotoTask(photos.single(), task.work, prefs.showGuide))
                            else edit(photos, finished = false, isId = task.use == CameraUse.CARD, taken = task)
                        },
                        choosePictures = { usePictures(task.use) },
                        openCameraSettings = { openWeb("ms-settings:privacy-webcam") { complain("Windows couldn't open its settings: $it") } },
                        remember = model::remember,
                    ),
                )
                screen == Screen.ID_PHOTO && portrait != null -> IdPhotoScreen(
                    portrait.photo, portrait.outlined, prefs.sheet, faces, prefs.folder, saving != null, saveProblem,
                    IdPhotoActions(
                        back = ::leaveIdPhoto,
                        setPlan = { plan -> model.remember { it.copy(sheet = plan) } },
                        save = { frame, format -> saveIdPhotos(portrait, frame, format) },
                    ),
                )
                screen == Screen.EXPENSES && expenses != null -> ExpensesScreen(
                    expenses, prefs.folder, opening, saving != null, saveProblem,
                    ExpensesActions(back = ::leaveExpenses, add = { choose { addReceipts(it) } }, save = { saveReport(expenses) }),
                )
                screen == Screen.SHEET && parts != null -> SheetScreen(
                    parts, joining, saveProblem,
                    SheetActions(
                        back = ::leaveSheet,
                        add = { choose { files -> parts.add(files)?.let(complain) } },
                        join = { joinSheet(parts) },
                        complain = complain,
                    ),
                )
                screen == Screen.LICENSES -> LicensesScreen(onBack = { screen = Screen.SETTINGS }, onWeb = browse)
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
                        openLicenses = { screen = Screen.LICENSES },
                        openSignatures = ::openSignatures,
                        openWeb = browse,
                    ),
                    updates = if (updates == null) null else ({ UpdateSettings(VERSION, updateState, updateAutomatic, updateActions, getting) }),
                    scroll = settingsScroll,
                )
                else -> ReceiveScreen(
                    status, activity, received, prefs,
                    ReceiveActions(
                        openSettings = { settingsScroll = ScrollState(0); screen = Screen.SETTINGS },
                        newCode = model::newCode,
                        retry = model::retry,
                        dismiss = model::dismiss,
                        openFile = { file -> Platform.open(file.path) { complain("Windows couldn't open \"${file.name}\": $it") } },
                        showFile = showFile,
                        showProperties = { properties = it },
                        delete = { files -> confirm = Confirm.Delete(files) },
                        forget = ::clearFromHistory,
                        sort = ::sortHistory,
                        moved = ::movedInHistory,
                        clearHistory = askToClear,
                        openFolder = openFolder,
                        setType = model::setType,
                        openFolderOf = { files -> showPlace(files.map { it.path.parent }.distinct().singleOrNull() ?: prefs.folder) },
                        changeFolder = { chooseFolder() },
                        importPictures = { choose { edit(it, finished = false) } },
                        openCamera = { openCamera(CameraUse.PAGES) },
                        openIds = { choosingId = true },
                        openExpenses = ::openExpenses,
                        openSheet = ::openSheet,
                        openSignatures = ::openSignatures,
                        editFile = { file -> edit(listOf(file.path), finished = true) },
                        canEdit = { file -> Opening.isEditable(file.path) },
                    ),
                    now = now,
                    own = ownOrder,
                    unfolded = unfolded,
                    typeShown = typeShown,
                    toRead = toRead,
                    notice = updateNotice?.let { version -> { UpdateNotice(version, updateActions, getting) } },
                )
            }
            if (dropping && camera == null && idPhoto == null) DropHint(
                when (screen) {
                    Screen.EDIT -> "Drop to add these pages"
                    Screen.EXPENSES -> "Drop to add these receipts"
                    else -> "Drop to edit these pictures"
                },
            )
            if (updating) UpdatingScreen()
        }
        if (news.isNotEmpty()) NewsDialog(news) { news = emptyList() }
        else if (unreadNews.isNotEmpty() && !updating) NewsDialog(unreadNews) { updates?.newsSeen() }
        choosing?.let { asked ->
            PictureChooser(
                ChooserStart(prefs.pictures, prefs.folder, prefs.picturesByName, asked.single),
                ChooserActions(
                    chosen = ::chosen,
                    cancel = { choosing = null },
                    useWindows = { folder -> afterClick { chosen(windowsChooser(folder)) } },
                    sortByName = { byName -> model.remember { it.copy(picturesByName = byName) } },
                ),
            )
        }
        if (choosingId) IdDialog(
            onCamera = { choosingId = false; openCamera(it) },
            onPictures = { choosingId = false; usePictures(it) },
            onCancel = { choosingId = false },
        )
        // Gone from the History, for example deleted in Explorer: then there is nothing left to show.
        properties?.let { shown -> received.firstOrNull { it.id == shown.id } }?.let { file ->
            PropertiesDialog(file, onShow = { showFile(file) }, onClose = { properties = null })
        }
        confirm?.let { asked ->
            ConfirmDialog(
                asked,
                historySize = (asked as? Confirm.ClearHistory)?.type.let { type -> if (type == null) received.size else received.count { it.kind == type } },
                recycle = Platform.canRecycle,
                onConfirm = {
                    confirm = null
                    when (asked) {
                        is Confirm.Delete -> model.delete(
                            asked.files,
                            onDeleted = {
                                val one = asked.files.singleOrNull()?.let { "\"${it.name}\"" }
                                notice = Notice(
                                    when {
                                        Platform.canRecycle -> if (one != null) "$one is in the Recycle Bin." else "${asked.files.size} files are in the Recycle Bin."
                                        else -> if (one != null) "$one was deleted." else "${asked.files.size} files were deleted."
                                    },
                                    problem = false,
                                )
                            },
                            onError = complain,
                        )
                        is Confirm.ClearHistory -> if (asked.type == null) model.clearHistory() else model.forget(received.filter { it.kind == asked.type })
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

/** Pictures are being chosen, for [then]. */
private class Choosing(val single: Boolean, val then: (List<Path>) -> Unit)

private fun savedAs(files: List<Path>): String =
    if (files.size == 1) "Saved \"${files.single().fileName}\"." else "Saved ${files.size} pictures in the folder \"${files.first().parent.fileName}\"."

/** While files are dragged over the window: where they will go. */
@Composable
internal fun DropHint(text: String) {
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
            Text(text, style = MaterialTheme.typography.headlineSmall)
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
            Text(notice.text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
