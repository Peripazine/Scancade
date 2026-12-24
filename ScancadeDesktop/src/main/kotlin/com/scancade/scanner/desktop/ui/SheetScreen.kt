package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.LargeSheet
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.SheetWork
import com.scancade.scanner.ui.capture.SheetBench
import com.scancade.scanner.ui.capture.SheetMapView
import com.scancade.scanner.ui.capture.SheetThumbs
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import java.nio.file.Path
import java.nio.file.Paths

/** Photos of parts of one large sheet, on their way to become one picture. They are the user's own files, and stay as they are. */
class SheetTask {

    var photos by mutableStateOf(emptyList<Path>())
        private set
    internal val bench = SheetBench { SheetWork.look(Paths.get(it)) }
    internal val names get() = photos.map { it.toString() }

    /** Takes in those that are pictures, as long as there is room. Returns what to tell the user, or null. */
    fun add(files: List<Path>): String? {
        val pictures = files.filter(PictureFiles::isPicture)
        val more = pictures.distinct() - photos.toSet()
        val room = LargeSheet.MOST_PHOTOS - photos.size
        photos = photos + more.take(room)
        return when {
            more.size > room -> "A large sheet can have ${LargeSheet.MOST_PHOTOS} photos. The others were left out."
            pictures.size < files.size -> "Only pictures can be joined. PDFs were left out."
            else -> null
        }
    }

    fun remove(photo: Path) {
        // A path is also a list of its parts, so "-" would take those out instead.
        photos = photos.minusElement(photo)
    }
}

class SheetActions(
    val back: () -> Unit = {},
    /** Asks for pictures, and adds them. */
    val add: () -> Unit = {},
    val join: () -> Unit = {},
    val complain: (String) -> Unit = {},
)

/** A sheet that is too large for one photo: its photos so far, how they fit together, and the ways to go on. */
@Composable
fun SheetScreen(task: SheetTask, joining: Boolean, problem: String?, actions: SheetActions) {
    val bench = task.bench
    val names = task.names
    LaunchedEffect(names) {
        val unreadable = bench.update(names).map { Paths.get(it) }
        unreadable.forEach(task::remove)
        if (unreadable.isNotEmpty()) actions.complain(
            unreadable.singleOrNull()?.let { "\"${it.fileName}\" can't be opened as a picture. It may be damaged." } ?: "${unreadable.size} photos can't be opened. They may be damaged.",
        )
    }
    var chosen by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val selected = chosen?.takeIf { it in names } ?: names.lastOrNull()
    Column(Modifier.fillMaxSize()) {
        PixelTopBar("Large sheet", { if (joining) Unit else if (names.size < 2) actions.back() else leaving = true }, busy = joining)
        if (names.isEmpty()) NoPhotos(actions.add)
        else BoxWithConstraints(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            val wide = if (maxWidth > 1_050.dp) 400.dp else 340.dp
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().pixelPanel(fill = Px.Night).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        val map = bench.map
                        if (map != null) SheetMapView(map, selected, Modifier.fillMaxSize()) else PixelLoading()
                    }
                    SheetThumbs(names, bench, selected, { chosen = it }, Modifier.fillMaxWidth())
                }
                Side(task, selected, joining, problem, actions, Modifier.width(wide).fillMaxHeight())
            }
        }
    }
    if (leaving) PixelDialog(
        title = "Leave the large sheet?",
        onDismiss = { leaving = false },
        icon = PixelIcons.Warning,
        buttons = {
            PixelButton("Stay", { leaving = false }, kind = ButtonKind.SECONDARY)
            PixelButton("Leave", { leaving = false; actions.back() }, kind = ButtonKind.DANGER)
        },
    ) {
        Text("The photos stay where they are, but you'd have to choose them again.", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Side(task: SheetTask, selected: String?, joining: Boolean, problem: String?, actions: SheetActions, modifier: Modifier) {
    val bench = task.bench
    val names = task.names
    val settled = bench.looking == null && names.all { it in bench.sheet.names } && bench.sheet.names.all { it in names }
    val fitting = bench.sheet.joined.size
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val (advice, isProblem) = bench.advice(names)
        val wrong = problem != null || (isProblem && !joining)
        PixelPanel(border = if (wrong) Px.Coral else Px.Line, spacing = 12.dp) {
            Text(
                problem ?: if (joining) "Joining $fitting photos…" else advice,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
                color = if (wrong) Px.Coral else MaterialTheme.colorScheme.onSurface,
            )
            if (joining || bench.looking != null) PixelProgress()
        }
        PixelButton("Add photos", actions.add, Modifier.fillMaxWidth(), icon = PixelIcons.Plus, kind = ButtonKind.SECONDARY, enabled = !joining && names.size < LargeSheet.MOST_PHOTOS)
        PixelButton(
            "Remove photo ${names.indexOf(selected) + 1}", { selected?.let { task.remove(Paths.get(it)) } }, Modifier.fillMaxWidth(),
            icon = PixelIcons.Trash, kind = ButtonKind.SECONDARY, enabled = !joining && selected != null,
        )
        val canJoin = settled && fitting >= 2
        PixelButton(if (canJoin) "Join $fitting photos" else "Join", actions.join, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = canJoin && !joining, large = true)
        Text("Click a small picture to see where it is on the sheet. Your own files are never changed.", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
    }
}

/** Before the first photo: what this is for, and how to get good results. */
@Composable
private fun NoPhotos(onAdd: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        PixelPanel(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()), border = Px.Yellow, spacing = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelIcon(PixelIcons.Parts, contentDescription = null, tint = Px.Yellow, size = 40.dp)
                Text("Join photos of a poster, plan or drawing", style = MaterialTheme.typography.titleMedium)
            }
            Text("Some sheets are too large for one sharp photo. Take several of its parts, and Scancade joins them into one picture.", style = MaterialTheme.typography.bodyLarge)
            for (tip in listOf(
                "Go over the sheet row by row, always from about the same height.",
                "Let every photo show a third of the one before.",
                "Even light is best, without your shadow on the sheet.",
            )) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Teal, size = 20.dp)
                Text(tip, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            PixelButton("Add photos", onAdd, Modifier.fillMaxWidth(), icon = PixelIcons.Plus)
            Text("You can also drop them on this window.", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
    }
}
