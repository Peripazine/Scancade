package com.scancade.scanner.ui.sign

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.filterEnum
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.export.Exporter
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.UnsavedDialog
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.rememberDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What is on each page that was looked at, by the page's id. */
private val signingsSaver = Saver<SnapshotStateMap<Long, Signing>, Any>(
    save = { all -> ArrayList(all.flatMap { (id, state) -> listOf(id.toString(), PlacedMark.write(state.marks).orEmpty(), state.chosen?.toString().orEmpty()) }) },
    restore = { saved ->
        mutableStateMapOf<Long, Signing>().apply {
            for ((id, marks, chosen) in (saved as List<*>).map { it as String }.chunked(3)) put(id.toLong(), Signing(PlacedMark.read(marks), chosen.toIntOrNull()))
        }
    },
)

/** Puts signatures and stamps on the pages of a scan. They can be moved or taken off again later. */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@Composable
fun SignScreen(documentId: Long, initialPageId: Long, onBack: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val pictures = rememberPictures(container)
    val pages by produceState<List<PageEntity>?>(null, documentId) { value = container.repository.getPages(documentId) }
    var index by rememberSaveable { mutableIntStateOf(-1) }
    val signings = rememberSaveable(saver = signingsSaver) { mutableStateMapOf() }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    /** Files made for this screen only: every page that is saved has its own. */
    var made by rememberSaveable { mutableStateOf(emptyList<String>()) }

    val all = pages
    if (all == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PixelLoading() }
        return
    }
    if (all.isEmpty() || saved) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    if (index !in all.indices) index = all.indexOfFirst { it.id == initialPageId }.coerceAtLeast(0)
    val page = all[index]
    val state = signings.getOrPut(page.id) { Signing(container.repository.marksOf(page)) }
    val shown by produceState<ImageBitmap?>(null, page.id) {
        value = null
        value = attempt({ problem = it }) { SignWork.preview(page.originalPath, page.filterEnum, PageEdges.parse(page.edges)).asImageBitmap() }
    }

    fun isChanged(it: PageEntity) = signings[it.id]?.let { now -> now.marks != container.repository.marksOf(it) } == true

    fun save() {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                for (it in all.filter(::isChanged)) container.repository.sign(it.id, signings.getValue(it.id).marks)
                withContext(Dispatchers.IO) { made.forEach { File(it).delete() } }
                saved = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.reason()
            } finally {
                busy = false
            }
        }
    }

    fun leave() {
        made.forEach { File(it).delete() }
        onBack()
    }

    SignDesk(
        shown,
        tall = { ImageProcessor.sizeOf(page.originalPath)?.let { (w, h) -> h / w.toFloat() } ?: 1f },
        state, pictures, busy, problem,
        onProblem = { problem = it },
        doneLabel = "Save",
        isChanged = all.any(::isChanged),
        onDone = ::save,
        onBack = { if (!busy) if (all.any(::isChanged)) leaving = true else leave() },
        onMade = { made = made + it },
        index = index, count = all.size,
        onTurnTo = { index = it },
    )
    if (leaving) UnsavedDialog(
        crossed = false,
        onSave = { leaving = false; save() },
        onDiscard = { leaving = false; leave() },
        onDismiss = { leaving = false },
    )
}

/** A saved signature or stamp as a file, on its way to the phone's Downloads. */
private fun AppContainer.markFile(mark: SavedMark, format: MarkFormat, pictures: MarkPictures): ExportResult {
    val picture = pictures.of(mark) ?: throw IOException("It can't be read any more. Delete it, and make it again.")
    val folder = files.newExportFolder()
    try {
        return ExportResult(listOf(SignWork.file(folder, Exporter.safeFileName(mark.name), picture, format)), format.mime, 0)
    } catch (e: Throwable) {
        folder.deleteRecursively()
        throw e
    }
}

/** All saved signatures and stamps. */
@Composable
fun ManageSignaturesScreen(onBack: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val pictures = rememberPictures(container)
    val saved by container.shelf.marks.collectAsState()
    var making by rememberSaveable { mutableStateOf<MarkKind?>(null) }
    var stamping by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    making?.let { kind ->
        NewSignatureScreen(kind, onDone = { making = null }, onCancel = { making = null })
        return
    }
    fun change(work: MarkShelf.() -> Unit) {
        scope.launch { attempt({ problem = it }) { container.shelf.work() } }
    }
    val snackbar = remember { SnackbarHostState() }
    val showMessage: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    val download = rememberDownload(showMessage)
    fun save(mark: SavedMark, format: MarkFormat) = download {
        scope.launch {
            val said = try {
                container.downloads.finish { container.markFile(mark, format, pictures) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "\"${mark.name}\" could not be saved. ${e.reason()}"
            }
            showMessage(said)
        }
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PixelTopBar("Signatures", onBack)
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Px.Coral) }
        ManageMarks(
            saved, pictures,
            onNewSignature = { making = MarkKind.SIGNATURE },
            onNewStamp = { stamping = true },
            onRename = { mark, name -> change { rename(mark.id, name) } },
            onDelete = { mark -> change { delete(mark.id) } },
            onDownload = ::save,
            note = "They are kept only on this phone, where other apps can't read them, and Scancade never sends them anywhere. Only pages you signed and " +
                "files you download contain them. Uninstalling Scancade deletes them, but not what you downloaded.",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        SnackbarHost(snackbar)
    }
    if (stamping) StampDialog(
        { container.reportMaker.type },
        onDone = { stamping = false; change { add(it) } },
        onPhoto = { stamping = false; making = MarkKind.STAMP },
        onDismiss = { stamping = false },
    )
}
