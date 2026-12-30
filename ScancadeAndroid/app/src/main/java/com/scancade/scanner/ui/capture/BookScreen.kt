package com.scancade.scanner.ui.capture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.scancade.scanner.ui.layout.EvenRows
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import java.io.File

/** A book so far: its [photos] with the pages they were cut into, and the ways to go on. */
@Composable
internal fun BookScreen(
    bench: BookBench,
    photos: List<String>,
    order: BookOrder,
    onOrder: (BookOrder) -> Unit,
    onCamera: () -> Unit,
    onChoose: () -> Unit,
    /** Opens one of the pages of a photo, to change its corners or its filter. */
    onEdit: (photo: String, page: Int) -> Unit,
    onAgain: (String) -> Unit,
    onRemove: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val back = { if (photos.isEmpty()) onCancel() else leaving = true }
    BackHandler(onBack = back)
    val pages = photos.sumOf { bench.shot(it)?.pages?.size ?: 0 }
    val done = photos.count { bench.shot(it) != null }
    val broken = photos.filter { bench.problem(it) != null }

    val stage: @Composable (Modifier) -> Unit = { modifier ->
        if (photos.isEmpty()) Box(modifier, contentAlignment = Alignment.Center) { HowTo() } else {
            val state = rememberLazyGridState()
            // The newest ones are what somebody who comes from the camera wants to see.
            LaunchedEffect(photos.size) { state.scrollToItem(photos.lastIndex) }
            LazyVerticalGrid(
                GridCells.Adaptive(280.dp), modifier, state,
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(photos, key = { _, photo -> photo }) { i, photo ->
                    Spread(
                        i + 1, bench, photo, isRightFirst = order == BookOrder.RIGHT_FIRST,
                        before = photos.take(i).sumOf { bench.shot(it)?.pages?.size ?: 0 }.takeIf { photos.take(i).all { bench.shot(it) != null } },
                        onEdit = { onEdit(photo, it) }, onAgain = { onAgain(photo) }, onRemove = { removing = photo },
                    )
                }
            }
        }
    }
    val controls: @Composable () -> Unit = {
        val (says, color) = when {
            broken.isNotEmpty() -> "Photo ${photos.indexOf(broken[0]) + 1} can't be used. Take it again or delete it." to Px.Coral
            photos.isEmpty() -> "Lay the book open on a table and start the camera." to Px.Muted
            done < photos.size -> "Getting the pages ready: photo ${done + 1} of ${photos.size}..." to Px.Muted
            else -> "Tap a page to crop it or change its filter." to Px.Muted
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(says, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = color)
            if (photos.any { bench.shot(it)?.isSplit == true }) {
                val isRightFirst = order == BookOrder.RIGHT_FIRST
                PixelChip(
                    if (isRightFirst) "2 | 1" else "1 | 2", isRightFirst, { onOrder(if (isRightFirst) BookOrder.LEFT_FIRST else BookOrder.RIGHT_FIRST) },
                    Modifier.semantics { contentDescription = "The right page comes first" }, several = true,
                )
            }
        }
        if (done + broken.size < photos.size) PixelProgress(progress = done / photos.size.toFloat())
        val isFull = photos.size >= BookBench.MOST_PHOTOS
        EvenRows(Modifier.fillMaxWidth(), gap = 10.dp) {
            PixelButton("Gallery", onChoose, icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY, enabled = !isFull)
            PixelButton(
                if (photos.isEmpty()) "Start camera" else "Go on", onCamera, icon = PixelIcons.Camera,
                kind = if (photos.isEmpty()) ButtonKind.PRIMARY else ButtonKind.SECONDARY, enabled = !isFull,
            )
        }
        if (photos.isNotEmpty()) {
            val ready = bench.isDone(photos)
            PixelButton(if (ready) "Save ${if (pages == 1) "1 page" else "$pages pages"}" else "Save", onSave, Modifier.fillMaxWidth(), icon = PixelIcons.Check, enabled = ready)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PixelTopBar("Book", back)
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1.4f).fillMaxHeight())
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { controls() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1f).fillMaxWidth())
                    PixelDeck(Modifier.heightIn(max = this@BoxWithConstraints.maxHeight * 0.6f)) {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
                    }
                }
            }
        }
    }

    if (leaving) Asked(
        title = "Leave the book?",
        about = if (photos.size == 1) "Its photo isn't kept." else "Its ${photos.size} photos aren't kept.",
        no = "Stay", yes = "Leave",
        onNo = { leaving = false },
        onYes = { leaving = false; onCancel() },
    )
    removing?.takeIf { it in photos }?.let { photo ->
        Asked(
            title = "Delete photo ${photos.indexOf(photo) + 1}?",
            about = "The pages on it won't be in the scan.",
            no = "Keep", yes = "Delete",
            onNo = { removing = null },
            onYes = { removing = null; onRemove(photo) },
        )
    }
}

@Composable
private fun Asked(title: String, about: String, no: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) {
    PixelDialog(
        title = title,
        onDismiss = onNo,
        icon = PixelIcons.Warning,
        buttons = {
            PixelButton(no, onNo, Modifier.weight(1f), kind = ButtonKind.SECONDARY)
            PixelButton(yes, onYes, Modifier.weight(1f), kind = ButtonKind.DANGER)
        },
    ) { Text(about, style = MaterialTheme.typography.bodyLarge) }
}

/** The pages on one photo of the book, beside each other as they are in it. */
@Composable
private fun Spread(
    number: Int,
    bench: BookBench,
    photo: String,
    isRightFirst: Boolean,
    /** How many pages there are before these, if that is known already. */
    before: Int?,
    onEdit: (Int) -> Unit,
    onAgain: () -> Unit,
    onRemove: () -> Unit,
) {
    val shot = bench.shot(photo)
    val problem = bench.problem(photo)
    PixelPanel(border = if (problem != null) Px.Coral else Px.Line) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Photo $number", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                val (about, color) = when {
                    problem != null -> problem to Px.Coral
                    shot == null -> (if (bench.looking == photo) "Getting ready..." else "Waiting...") to Px.Muted
                    shot.pages.any { it.isBlurry } -> "A bit blurry" to Px.Yellow
                    before == null -> null to Px.Muted
                    shot.isSplit -> (if (isRightFirst) "Pages ${before + 2} and ${before + 1}" else "Pages ${before + 1} and ${before + 2}") to Px.Muted
                    else -> "Page ${before + 1}" to Px.Muted
                }
                val signed = "Signed".takeIf { shot?.pages.orEmpty().any { it.marks.isNotEmpty() } }
                if (about != null || signed != null) Text(listOfNotNull(about, signed).joinToString(". "), style = MaterialTheme.typography.bodySmall, color = color)
            }
            PixelIconButton(PixelIcons.Camera, "Take photo $number again", onAgain)
            PixelIconButton(PixelIcons.Trash, "Delete photo $number", onRemove)
        }
        if (shot != null) {
            Row(Modifier.fillMaxWidth().height(190.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                shot.pages.forEachIndexed { i, page ->
                    AsyncImage(
                        File(page.path),
                        contentDescription = null,
                        Modifier.weight(1f, fill = false).fillMaxHeight().border(2.dp, Px.Line).background(Px.Night)
                            .clickable(role = Role.Button) { onEdit(i) }
                            .semantics { contentDescription = if (!shot.isSplit) "Page of photo $number" else if (i == 0) "Left page of photo $number" else "Right page of photo $number" }
                            .padding(3.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            PixelChip("Two pages", shot.isSplit, { bench.split(photo, !shot.isSplit) }, several = true)
        } else if (problem == null) {
            Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) { if (bench.looking == photo) PixelLoading() }
        }
    }
}

/** Before the first photo: how to get good results. */
@Composable
private fun HowTo() {
    Column(
        Modifier.verticalScroll(rememberScrollState()).widthIn(max = 520.dp).padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PixelIcon(PixelIcons.Book, contentDescription = null, tint = Px.Yellow, size = 60.dp)
        Text("Scan a whole book", style = MaterialTheme.typography.titleMedium)
        for (tip in listOf(
            "Hold the phone above the open book, sideways, and fit the book into the frame.",
            "Tap the button for each pair of pages. The left and the right page are saved as two pages, flat and straight.",
            "No hand free? Put the phone on a stand or a pile of books and switch Auto on. Then you only turn the pages, and Scancade takes the photos.",
        )) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Teal, size = 20.dp)
                Text(tip, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Color.White)
            }
        }
    }
}
