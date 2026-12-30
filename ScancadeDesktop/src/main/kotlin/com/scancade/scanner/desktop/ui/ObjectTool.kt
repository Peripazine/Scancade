package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.imaging.CutWords
import com.scancade.scanner.imaging.ObjectWork
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.PageRepair
import com.scancade.scanner.imaging.PageThings
import com.scancade.scanner.ui.capture.CompletedWords
import com.scancade.scanner.ui.capture.MarkWidthPicker
import com.scancade.scanner.ui.capture.MaskEditor
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** The page as it will look without what was marked, the words that were completed, and what went wrong with the second photo, if anything did. */
private class Cleaned(val repair: PageRepair, val second: Path?, val words: List<CutWords.Completed>, val picture: ImageBitmap, val problem: String?) {
    /** Changes which words are completed, and does [work] with the page as it is then. One at a time. */
    @Synchronized
    fun <T> without(leftOut: Set<Int>, work: (PageRepair) -> T): T {
        repair.write(words.filterIndexed { n, _ -> n !in leftOut })
        return work(repair)
    }
}

/**
 * Takes pens, coins, fingers and the like off a page. They are marked first, most of them by themselves. Then paper goes
 * there, or what a second photo shows, for which they were moved.
 */
@Composable
internal fun RowScope.ObjectTool(
    editor: Editor,
    page: EditPage,
    markWidth: Int,
    setMarkWidth: (Int) -> Unit,
    choosePhoto: ((Path) -> Unit) -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var problem by remember(page.id) { mutableStateOf<String?>(null) }
    var busy by remember(page.id) { mutableStateOf(false) }
    /** What is marked, or null as long as nobody has looked at the page. */
    var mask by remember(page.id) { mutableStateOf<PageMask?>(null) }
    val before = remember(page.id) { mutableStateListOf<PageMask>() }
    var marks by remember(page.id) { mutableStateOf(true) }
    var showsResult by remember(page.id) { mutableStateOf(false) }
    var second by remember(page.id) { mutableStateOf<Path?>(null) }
    /** Which of the completed words aren't wanted. */
    var leftOut by remember(page.id) { mutableStateOf(emptySet<Int>()) }

    val opened by produceState<Pair<PageThings, ImageBitmap>?>(null, page.id) {
        value = null
        value = trying({ problem = it }) { ObjectWork.open(page.source, page.frame).let { it to pixelsToImage(it.page.argb, it.page.w, it.page.h) } }
    }
    val things = opened?.first
    LaunchedEffect(things) { if (things != null && mask == null) mask = things.likely() }

    fun change(to: PageMask) {
        val now = mask
        if (now != null) if (now.cells.contentEquals(to.cells)) return else before += now
        if (before.size > MOST_STEPS) before.removeAt(0)
        mask = to
    }

    val result by produceState<Cleaned?>(null, things, showsResult, second, if (showsResult) mask else null) {
        value = null
        val (seen, marked) = (things ?: return@produceState) to (mask ?: return@produceState)
        if (!showsResult) return@produceState
        val path = second
        value = trying({ problem = it }) {
            var unreadable: String? = null
            val other = path?.let {
                try {
                    ObjectWork.second(seen, it)
                } catch (e: Exception) {
                    unreadable = (e.message ?: "This picture can't be read.")
                    null
                }
            }
            val repair = PageRepair(seen, marked, other)
            // What is still covered in the second photo is of no use.
            val useful = other != null && !repair.isStillThere
            val used = if (useful || path == null) repair else PageRepair(seen, marked)
            // A second photo shows the words themselves.
            val completed = if (useful) emptyList() else editor.completeWords(used, seen.page)
            val done = used.preview(seen.page)
            Cleaned(
                used, path.takeIf { useful }, completed, pixelsToImage(done.argb, done.w, done.h),
                when {
                    path == null || useful -> null
                    unreadable != null -> unreadable
                    other == null -> "The page wasn't recognized in the second photo. It has to show the whole page, from about the same place."
                    else -> "In the second photo it is still in the same place. Choose one in which it lies somewhere else."
                },
            )
        }
    }

    /** The page with the words that are wanted now. */
    val drawn by produceState(result?.picture, result, leftOut) {
        val made = result
        val without = leftOut
        value = if (made == null || made.words.isEmpty()) made?.picture else trying({ problem = it }) {
            made.without(without) { it.preview(things!!.page) }.let { pixelsToImage(it.argb, it.w, it.h) }
        }
    }

    fun save(made: Cleaned) {
        if (busy) return
        val without = leftOut
        busy = true
        problem = null
        scope.launch {
            var out: Path? = null
            try {
                withContext(pageWork) { out = editor.newFile("Page", "jpg").also { made.without(without) { repair -> ObjectWork.save(page.source, page.frame, repair, made.second, it) } } }
                editor.removedObjects(page.id, out!!)
                onDone()
            } catch (e: Exception) {
                out?.let { runCatching { Files.deleteIfExists(it) } }
                if (e is CancellationException) throw e
                problem = e.message ?: "The page couldn't be changed."
            } finally {
                busy = false
            }
        }
    }

    val made = result
    Box(Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night), contentAlignment = Alignment.Center) {
        val shown = opened
        if (shown == null || mask == null || (showsResult && made == null)) {
            if (problem == null) PixelLoading()
        } else {
            MaskEditor(
                picture = if (showsResult) drawn ?: made!!.picture else shown.second,
                description = if (showsResult) "The page without what was marked" else "The page. What is marked is red.",
                mask = if (showsResult) null else mask,
                marks = marks,
                onPainted = ::change,
                onTouch = { x, y, radius ->
                    val now = mask ?: return@MaskEditor
                    change(shown.first.touched(now, x, y, marks, radius))
                },
                modifier = Modifier.fillMaxSize().padding(16.dp),
                area = if (showsResult) Modifier else Modifier.pointerHoverIcon(PointerIcon.Crosshair),
                reach = markWidth.dp,
            )
        }
    }
    SidePanel {
        PixelPanel(border = Px.Yellow) {
            Text("Remove objects", style = MaterialTheme.typography.titleMedium)
            val warning = problem ?: made?.problem.takeIf { showsResult }
            val hint = when {
                opened == null -> "Looking at the page…"
                showsResult && made?.second != null -> "What was hidden comes from the second photo."
                showsResult && !made?.words.isNullOrEmpty() -> "Scancade completed these words from what was left of them. Check them, and click one that is wrong."
                showsResult -> "Scancade worked out how the page goes on there. Words that were hidden completely are left out: a second photo brings them back, of the same page with the object moved away."
                mask?.isEmpty == false -> "What is red will be removed. Click it or paint over it to change that."
                else -> "Click what lies on the page, or paint over it. The mouse wheel zooms."
            }
            Text(warning ?: hint, style = MaterialTheme.typography.bodyMedium, color = if (warning != null) Px.Coral else Px.Muted)
            if (showsResult) {
                if (!made?.words.isNullOrEmpty()) CompletedWords(made!!.words.map { it.becomes }, leftOut, { leftOut = it }, wraps = true, enabled = !busy)
                PixelButton(
                    if (second == null) "Second photo" else "Other photo",
                    { choosePhoto { photo -> problem = null; second = photo } },
                    Modifier.fillMaxWidth(), icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY, enabled = !busy && made != null,
                )
                PixelButton("Change the marks", { showsResult = false; problem = null }, Modifier.fillMaxWidth(), icon = PixelIcons.Pencil, kind = ButtonKind.SECONDARY, enabled = !busy)
                PixelButton("Done", { made?.let(::save) }, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = !busy && made != null)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelChip("Mark", marks, { marks = true }, Modifier.weight(1f), icon = PixelIcons.Pencil)
                    PixelChip("Unmark", !marks, { marks = false }, Modifier.weight(1f), icon = PixelIcons.Eraser)
                    PixelIconButton(PixelIcons.Undo, "Undo", { mask = before.removeAt(before.lastIndex) }, enabled = before.isNotEmpty())
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MarkWidthPicker(markWidth, setMarkWidth, Modifier.weight(1f), enabled = opened != null)
                    PixelChip("Unmark all", false, { mask?.let { change(PageMask(it.w, it.h)) } }, enabled = opened != null && mask?.isEmpty == false, button = true)
                }
                PixelButton("Remove", { problem = null; leftOut = emptySet(); showsResult = true }, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = opened != null && mask?.isEmpty == false)
            }
            PixelButton("Cancel", onDone, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY, enabled = !busy)
        }
        Text("The file it came from is not changed.", style = MaterialTheme.typography.bodySmall, color = Px.Teal)
    }
}

/** Does [work] in the background; null if it fails, and then [onProblem] gets the reason. */
internal suspend fun <T> trying(onProblem: (String?) -> Unit, work: () -> T): T? = try {
    withContext(pageWork) { work() }.also { onProblem(null) }
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    onProblem(e.message ?: "That didn't work.")
    null
} catch (e: Exception) {
    onProblem("That didn't work (${e.message ?: e.javaClass.simpleName}).")
    null
}

private const val MOST_STEPS = 20
