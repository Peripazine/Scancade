package com.scancade.scanner.ui.sign

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.capture.UnsavedDialog
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@Composable
internal fun rememberPictures(container: AppContainer) = remember(container) { MarkPictures(container.shelf, { container.reportMaker.type }, SignWork::read) }

/**
 * A page that is being signed: what is on it, the saved signatures and stamps that one tap puts there, and the ways to
 * make new ones. The Sign screen and the step after Crop share it.
 */
@Composable
internal fun SignDesk(
    /** The page without what is signed on it; null while it is on its way. */
    page: ImageBitmap?,
    /** How many times as tall as wide the page is. Asked in the background, when the picture may not be there yet. */
    tall: () -> Float,
    state: Signing,
    pictures: MarkPictures,
    busy: Boolean,
    problem: String?,
    onProblem: (String?) -> Unit,
    doneLabel: String,
    isChanged: Boolean,
    onDone: () -> Unit,
    onBack: () -> Unit,
    /** A file with the picture of a signature is made for this page. It goes when nobody needs it any more. */
    onMade: (String) -> Unit,
    /** Which of [count] pages this is. */
    index: Int = 0,
    count: Int = 1,
    onTurnTo: (Int) -> Unit = {},
) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val shelf by container.shelf.marks.collectAsState()
    var making by rememberSaveable { mutableStateOf<MarkKind?>(null) }
    var stamping by rememberSaveable { mutableStateOf(false) }
    var managing by rememberSaveable { mutableStateOf(false) }

    fun use(mark: SavedMark) {
        val file = File(container.files.newCameraFile().path.removeSuffix("jpg") + "png")
        onMade(file.path)
        scope.launch {
            val placed = attempt(onProblem) {
                val picture = pictures.of(mark) ?: throw IOException("This signature can't be read any more. Delete it, and make it again.")
                file.writeBytes(MarkShelf.png(picture))
                pictures.show(file.path, picture)
                pictures.place(file.path, picture, mark.kind, tall())
            }
            if (placed != null) state.add(placed)
        }
    }

    making?.let { kind ->
        NewSignatureScreen(kind, onDone = { making = null; use(it) }, onCancel = { making = null })
        return
    }
    if (managing) {
        ManageSignaturesScreen(onBack = { managing = false })
        return
    }

    BackHandler(onBack = onBack)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val beside = maxWidth > maxHeight && maxWidth >= 480.dp
        val sideways = minOf(360.dp, maxWidth * 0.5f)
        // Then the page needs all the room that can be spared.
        val isLow = !beside && maxHeight < 620.dp
        Column(Modifier.fillMaxSize()) {
            PixelTopBar("Sign", onBack, busy = busy) {
                PixelIconButton(PixelIcons.Undo, "Undo", state::undo, enabled = state.canUndo && !busy)
                PixelButton(doneLabel, onDone, icon = PixelIcons.Check, enabled = !busy && isChanged)
            }
            val stage: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier, contentAlignment = Alignment.Center) {
                    if (page == null) { if (problem == null) PixelLoading() } else MarkPlacer(
                        page, state, { file -> rememberMark(file, pictures) { of(file) } },
                        Modifier.fillMaxSize().systemGestureExclusion(),
                    )
                }
            }
            val tools: @Composable (Modifier) -> Unit = { modifier ->
                PixelDeck(modifier) {
                    val merged = isLow && count > 1 && state.mark != null
                    if (merged) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        PixelIconButton(PixelIcons.Back, "Page before", { onTurnTo(index - 1) }, enabled = index > 0 && !busy)
                        MarkTools(state)
                        PixelIconButton(PixelIcons.Next, "Next page", { onTurnTo(index + 1) }, enabled = index < count - 1 && !busy)
                    } else if (count > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PixelIconButton(PixelIcons.Back, "Page before", { onTurnTo(index - 1) }, enabled = index > 0 && !busy)
                        Text("Page ${index + 1} of $count", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                        PixelIconButton(PixelIcons.Next, "Next page", { onTurnTo(index + 1) }, enabled = index < count - 1 && !busy)
                    }
                    val hint = when {
                        state.mark != null -> "Drag it into place. The yellow corner resizes and turns it."
                        state.marks.isNotEmpty() -> "Tap one to move it, or add another."
                        shelf.none { it.kind == MarkKind.SIGNATURE } -> "Add your signature once. From then on, one tap puts it on a page."
                        else -> "Tap a signature or stamp to put it on the page."
                    }
                    // Whoever has placed one knows how.
                    if (problem != null || !isLow || state.mark == null || !state.canUndo) Text(problem ?: hint, style = MaterialTheme.typography.bodySmall, color = if (problem != null) Px.Coral else Px.Muted)
                    if (state.mark != null && !merged) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) { MarkTools(state) }
                    MarkRow(shelf, pictures, onUse = ::use, onNewSignature = { making = MarkKind.SIGNATURE }, onNewStamp = { stamping = true }, onManage = { managing = true })
                }
            }
            if (beside) Row(Modifier.weight(1f).fillMaxWidth()) {
                stage(Modifier.weight(1f).fillMaxHeight())
                tools(Modifier.width(sideways).fillMaxHeight().verticalScroll(rememberScrollState()))
            } else {
                stage(Modifier.weight(1f).fillMaxWidth())
                tools(Modifier)
            }
        }
    }

    if (stamping) StampDialog(
        { container.reportMaker.type },
        onDone = {
            stamping = false
            scope.launch { attempt(onProblem) { container.shelf.add(it) }?.let(::use) }
        },
        onPhoto = { stamping = false; making = MarkKind.STAMP },
        onDismiss = { stamping = false },
    )
}

/**
 * Signs a page right after Crop, before it is cut out of its [photo] and saved. [onDone] gets what is on the page then;
 * the files with those pictures are the caller's.
 */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; the check doesn't see it.
@Composable
internal fun SignStep(photo: File, shape: PageShape, filter: PageFilter, edges: PageEdges?, marks: List<PlacedMark>, onDone: (List<PlacedMark>) -> Unit, onCancel: () -> Unit) {
    val container = appContainer()
    val pictures = rememberPictures(container)
    val state = rememberSaveable(saver = Signing.Saver) { Signing(marks) }
    var made by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val page by produceState<ImageBitmap?>(null, photo, shape, filter, edges) {
        value = attempt({ problem = it }) { SignWork.preview(photo.path, shape, filter, edges).asImageBitmap() }
    }

    /** Only the files that are still [used] stay. */
    fun tidy(used: List<PlacedMark>) = (made - used.map { it.file }.toSet()).forEach { File(it).delete() }

    fun done() {
        tidy(state.marks)
        onDone(state.marks)
    }

    fun leave() {
        tidy(marks)
        onCancel()
    }
    SignDesk(
        page, { SignWork.tallOf(photo.path, shape) }, state, pictures,
        busy = false,
        problem = problem,
        onProblem = { problem = it },
        doneLabel = "Done",
        isChanged = state.marks != marks,
        onDone = ::done,
        onBack = { if (state.marks != marks) leaving = true else leave() },
        onMade = { made = made + it },
    )
    if (leaving) UnsavedDialog(
        crossed = false,
        onSave = { leaving = false; done() },
        onDiscard = { leaving = false; leave() },
        onDismiss = { leaving = false },
    )
}

internal suspend fun <T> attempt(onProblem: (String?) -> Unit, work: () -> T): T? = try {
    withContext(Dispatchers.IO) { work() }.also { onProblem(null) }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    onProblem(e.reason())
    null
}
