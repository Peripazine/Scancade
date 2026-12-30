package com.scancade.scanner.ui.capture

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.CutWords
import com.scancade.scanner.imaging.ObjectWork
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.PageRepair
import com.scancade.scanner.imaging.PageThings
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.smart.WordList
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val maskSaver = Saver<PageMask?, String>(save = { it?.asText().orEmpty() }, restore = { PageMask.parse(it) })

/** The page as it will look without what was marked, the words that were completed, and what went wrong with the second photo, if anything did. */
private class Result(val repair: PageRepair, val second: String?, val words: List<CutWords.Completed>, val picture: ImageBitmap, val problem: String?) {
    /** One at a time changes the words, or draws the page with them. */
    val turn = Mutex()

    fun leaveOut(those: Collection<Int>) = repair.write(words.filterIndexed { n, _ -> n !in those })
}

/**
 * Takes pens, coins, fingers and the like off the page between these [corners] of a [photo]. They are marked first, most
 * of them by themselves. Then the page goes on there as it does around it, or what a second photo shows, for which they were moved.
 */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@Composable
internal fun ObjectScreen(photo: File, corners: Corners, onDone: (File) -> Unit, onCancel: () -> Unit) {
    val files = appContainer().files
    val settings = appContainer().settings
    val reader = appContainer().reader
    val words = appContainer().words
    val width by settings.markWidth.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    /** What is marked, or null as long as nobody has looked at the page. */
    var mask by rememberSaveable(stateSaver = maskSaver) { mutableStateOf<PageMask?>(null) }
    val before = remember { mutableStateListOf<PageMask>() }
    var marks by rememberSaveable { mutableStateOf(true) }
    var showsResult by rememberSaveable { mutableStateOf(false) }
    var second by rememberSaveable { mutableStateOf<String?>(null) }
    /** Which of the completed words aren't wanted. */
    var leftOut by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var live by rememberSaveable { mutableStateOf(false) }

    val opened by produceState<Pair<PageThings, ImageBitmap>?>(null, photo, corners) {
        value = attempt({ problem = it }) {
            ObjectWork.open(photo.path, corners).let { it to pixelsToImage(it.page.argb, it.page.w, it.page.h) }
        }
    }
    val things = opened?.first
    LaunchedEffect(things) {
        if (things != null && mask.let { it == null || it.w != things.small.w || it.h != things.small.h }) mask = things.likely()
    }
    fun change(to: PageMask) {
        val now = mask
        if (now != null) if (now.cells.contentEquals(to.cells)) return else before += now
        if (before.size > MOST_STEPS) before.removeAt(0)
        mask = to
    }

    val result by produceState<Result?>(null, things, showsResult, second, if (showsResult) mask else null) {
        value = null
        val (page, marked) = (things ?: return@produceState) to (mask ?: return@produceState)
        if (!showsResult) return@produceState
        val path = second
        value = attempt({ problem = it }) {
            var unreadable: String? = null
            val other = path?.let {
                try {
                    ObjectWork.second(page, it)
                } catch (e: Exception) {
                    unreadable = e.reason()
                    null
                }
            }
            val repair = PageRepair(page, marked, other)
            // What is still covered in the second photo is of no use.
            val useful = other != null && !repair.isStillThere
            val used = if (useful || path == null) repair else PageRepair(page, marked)
            // A second photo shows the words themselves.
            val completed = if (useful) emptyList() else complete(used, page.page, reader, words)
            used.write(completed.filterIndexed { n, _ -> n !in leftOut })
            val done = used.preview(page.page)
            Result(
                used, path.takeIf { useful }, completed, pixelsToImage(done.argb, done.w, done.h),
                when {
                    path == null || useful -> null
                    unreadable != null -> unreadable
                    other == null -> "The page wasn't recognized in the second photo. Take it from about the same place, with the whole page in view."
                    else -> "In the second photo it is still in the same place. Move it off the page, and take another one."
                },
            )
        }
    }

    /** The page with the words that are wanted now. */
    val shown by produceState(result?.picture, result, leftOut) {
        val made = result
        if (made == null || made.words.isEmpty()) { value = made?.picture; return@produceState }
        val without = leftOut
        value = attempt({ problem = it }) {
            made.turn.withLock {
                made.leaveOut(without)
                things!!.page.let(made.repair::preview).let { pixelsToImage(it.argb, it.w, it.h) }
            }
        }
    }

    fun useSecond(path: String) {
        live = false
        second?.let { File(it).delete() }
        second = path
        showsResult = true
    }
    val openCameraApp = rememberCamera(onPhoto = { if (it != null) useSecond(it) }, onError = { problem = it })
    val openLiveView = rememberCameraPermission(onAllowed = { live = true }, onRefused = { problem = NO_CAMERA })
    val usesLiveView = settings.liveCamera
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val file = files.newCameraFile()
            try {
                withContext(Dispatchers.IO) { files.copyIn(uri, file) }
                useSecond(file.path)
            } catch (e: CancellationException) {
                file.delete()
                throw e
            } catch (e: Exception) {
                file.delete()
                problem = e.reason()
            }
        }
    }

    fun leave() {
        second?.let { File(it).delete() }
        onCancel()
    }

    fun save(made: Result) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            val out = files.newCameraFile()
            try {
                val without = leftOut
                withContext(Dispatchers.Default) {
                    made.turn.withLock {
                        made.leaveOut(without)
                        ObjectWork.save(photo.path, corners, made.repair, made.second, out)
                    }
                }
                second?.let { File(it).delete() }
                onDone(out)
            } catch (e: CancellationException) {
                out.delete()
                throw e
            } catch (e: Exception) {
                out.delete()
                problem = e.reason()
            } finally {
                busy = false
            }
        }
    }

    if (live) {
        LiveCameraScreen(
            title = "Second photo",
            onPhoto = { path, _ -> useSecond(path) },
            onClose = { live = false },
            onProblem = {
                live = false
                openCameraApp()
            },
            advice = "Move what lies on the page, and show the whole page again",
        )
        return
    }

    val back = { if (showsResult) { showsResult = false; problem = null } else leave() }
    BackHandler { if (!busy) back() }
    // On small screens, or with large letters, the words need all the room there is.
    val isTight = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale < 340 }
    val isWide = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale >= 600 }
    Column(Modifier.fillMaxSize()) {
        PixelTopBar("Remove objects", { if (!busy) back() }, busy = busy) {
            if (!showsResult) PixelIconButton(PixelIcons.Undo, "Undo", { mask = before.removeAt(before.lastIndex) }, enabled = before.isNotEmpty())
        }
        val stage = Modifier.weight(1f).fillMaxWidth()
        val made = result
        val page = opened
        if (page == null || mask == null || (showsResult && made == null)) {
            Box(stage, contentAlignment = Alignment.Center) { if (problem == null) PixelLoading() }
        } else {
            MaskEditor(
                picture = if (showsResult) shown ?: made!!.picture else page.second,
                description = if (showsResult) "The page without what was marked" else "The page. What is marked is red.",
                mask = if (showsResult) null else mask,
                marks = marks,
                onPainted = ::change,
                onTouch = { x, y, radius ->
                    val now = mask ?: return@MaskEditor
                    change(page.first.touched(now, x, y, marks, radius))
                },
                modifier = stage.padding(12.dp),
                // Things often lie at the edge, where a stroke would otherwise mean "go back".
                area = Modifier.systemGestureExclusion(),
                reach = width.dp,
            )
        }
        PixelDeck {
            val warning = problem ?: made?.problem.takeIf { showsResult }
            val hint = when {
                page == null -> "Looking at the page…"
                showsResult && made?.second != null -> "What was hidden comes from the second photo."
                showsResult && !made?.words.isNullOrEmpty() -> "Scancade completed these words from what was left of them. Check them, and tap one that is wrong."
                showsResult -> "Scancade worked out how the page goes on there. Words that were hidden completely are left out: a second photo brings them back."
                mask?.isEmpty == false -> "What is red will be removed. Tap it or paint over it to change that."
                else -> "Paint over what lies on the page, or tap it. Two fingers zoom."
            }
            Text(warning ?: hint, style = MaterialTheme.typography.bodySmall, color = if (warning != null) Px.Coral else Px.Muted)
            if (!showsResult) {
                val anyMarked = page != null && mask?.isEmpty == false
                val widthAndAll: @Composable RowScope.() -> Unit = {
                    MarkWidthPicker(width, settings::setMarkWidth, Modifier.weight(1f).systemGestureExclusion(), enabled = page != null)
                    PixelChip("Unmark all", false, { mask?.let { change(PageMask(it.w, it.h)) } }, enabled = anyMarked, button = true)
                }
                // Lying on its side, a phone has no height to spare for another row.
                if (!isWide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = widthAndAll)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelChip("Mark", marks, { marks = true }, icon = PixelIcons.Pencil.takeIf { !isTight })
                    PixelChip("Unmark", !marks, { marks = false }, icon = PixelIcons.Eraser.takeIf { !isTight })
                    if (isWide) widthAndAll()
                    PixelButton("Remove", { problem = null; leftOut = emptyList(); showsResult = true }, Modifier.weight(1f), enabled = anyMarked)
                }
            } else {
                if (!made?.words.isNullOrEmpty()) CompletedWords(made!!.words.map { it.becomes }, leftOut.toSet(), { leftOut = it.sorted() }, wraps = false, enabled = !busy)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PixelButton("Second photo", { asking = true }, Modifier.weight(if (isTight) 2.2f else 1.4f), icon = PixelIcons.Camera.takeIf { !isTight }, kind = ButtonKind.SECONDARY, enabled = !busy && made != null)
                    PixelButton("Done", { made?.let(::save) }, Modifier.weight(1f), icon = PixelIcons.Check.takeIf { !isTight }, enabled = !busy && made != null)
                }
            }
        }
    }

    if (asking) PixelDialog(
        title = "Second photo",
        onDismiss = { asking = false },
        icon = PixelIcons.Camera,
        buttons = {
            PixelButton("Gallery", {
                asking = false
                try {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (e: ActivityNotFoundException) {
                    problem = "No gallery app was found on this phone."
                }
            }, Modifier.weight(1f), icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY)
            PixelButton("Camera", {
                asking = false
                problem = null
                if (usesLiveView.value) openLiveView() else openCameraApp()
            }, Modifier.weight(1f), icon = PixelIcons.Camera)
        },
    ) {
        Text(
            "Leave the page where it is, move the object off it or to another place, and take the same photo again. Scancade takes only the hidden part from it.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Completes words that were hidden in part. If the page can't be read, it stays as it is. */
private suspend fun complete(repair: PageRepair, page: Pixels, reader: TextReader, words: () -> WordList): List<CutWords.Completed> = try {
    val text = repair.toRead(page)
    val bitmap = Bitmap.createBitmap(text.argb, text.w, text.h, Bitmap.Config.ARGB_8888)
    val lines = try {
        reader.recognize(bitmap)
    } finally {
        bitmap.recycle()
    }
    repair.complete(text, lines, words())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("ObjectScreen", "The page couldn't be read", e)
    emptyList()
}

private suspend fun <T> attempt(onProblem: (String?) -> Unit, work: suspend () -> T): T? = try {
    withContext(Dispatchers.Default) { work() }.also { onProblem(null) }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    onProblem(e.reason())
    null
}

private const val MOST_STEPS = 20
