package com.scancade.scanner.ui.capture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.LargeSheet
import com.scancade.scanner.ui.layout.EvenRows
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelDeck
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelProgress
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px

/** A sheet that is too large for one photo: its [photos] so far, how they fit together, and the ways to go on. */
@Composable
internal fun LargeSheetScreen(
    bench: SheetBench,
    photos: List<String>,
    /** The photos are being joined at full size. */
    joining: Boolean,
    problem: String?,
    onTake: () -> Unit,
    /** Goes over the sheet with the camera, which takes the photos by itself. */
    onSweep: () -> Unit,
    onChoose: () -> Unit,
    onRemove: (String) -> Unit,
    onUnreadable: (List<String>) -> Unit,
    onJoin: () -> Unit,
    onCancel: () -> Unit,
) {
    LaunchedEffect(photos) { bench.update(photos).let { if (it.isNotEmpty()) onUnreadable(it) } }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val selected = chosen?.takeIf { it in photos } ?: photos.lastOrNull()
    val settled = bench.looking == null && photos.all { it in bench.sheet.names } && bench.sheet.names.all { it in photos }
    val fitting = bench.sheet.joined.size
    val back = { if (photos.isEmpty()) onCancel() else leaving = true }
    BackHandler { if (!joining) back() }

    val stage: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            val map = bench.map
            when {
                map != null && photos.isNotEmpty() -> SheetMapView(map, selected, Modifier.fillMaxSize().padding(16.dp))
                photos.isNotEmpty() -> PixelLoading()
                else -> HowTo()
            }
        }
    }
    val controls: @Composable () -> Unit = {
        val (advice, isProblem) = bench.advice(photos)
        val says = problem ?: if (joining) "Joining $fitting photos…" else advice
        Text(
            says,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = if (problem != null || (isProblem && !joining)) Px.Coral else Px.Muted,
        )
        if (joining || bench.looking != null) PixelProgress()
        val full = photos.size >= LargeSheet.MOST_PHOTOS
        val canJoin = settled && fitting >= 2
        // Below each other where large letters leave no room for them side by side.
        EvenRows(Modifier.fillMaxWidth(), gap = 10.dp) {
            PixelButton("Gallery", onChoose, icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY, enabled = !joining && !full)
            PixelButton("Take photo", onTake, icon = PixelIcons.Camera, kind = if (canJoin) ButtonKind.SECONDARY else ButtonKind.PRIMARY, enabled = !joining && !full)
        }
        PixelButton("Guided sweep", onSweep, Modifier.fillMaxWidth(), icon = PixelIcons.Sparkle, kind = ButtonKind.SECONDARY, enabled = !joining && !full)
        if (photos.isNotEmpty()) EvenRows(Modifier.fillMaxWidth(), gap = 10.dp) {
            PixelButton("Remove", { selected?.let(onRemove) }, icon = PixelIcons.Trash, kind = ButtonKind.SECONDARY, enabled = !joining && selected != null)
            PixelButton(if (canJoin) "Join $fitting" else "Join", onJoin, icon = PixelIcons.Check, enabled = canJoin && !joining)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PixelTopBar("Large sheet", { if (!joining) back() }, busy = joining)
        BoxWithConstraints(Modifier.weight(1f)) {
            val thumbs: @Composable () -> Unit = {
                if (photos.isNotEmpty()) SheetThumbs(photos, bench, selected, { chosen = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp))
            }
            // A phone held sideways has no room for all of it below each other.
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) {
                        stage(Modifier.weight(1f).fillMaxWidth())
                        thumbs()
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { controls() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1f).fillMaxWidth())
                    thumbs()
                    // On a small phone with large letters it would leave no room for the sheet.
                    PixelDeck(Modifier.heightIn(max = this@BoxWithConstraints.maxHeight * 0.6f)) {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
                    }
                }
            }
        }
    }

    if (leaving) {
        PixelDialog(
            title = "Leave the large sheet?",
            onDismiss = { leaving = false },
            icon = PixelIcons.Warning,
            buttons = {
                PixelButton("Stay", { leaving = false }, Modifier.weight(1f), kind = ButtonKind.SECONDARY)
                PixelButton("Leave", { leaving = false; onCancel() }, Modifier.weight(1f), kind = ButtonKind.DANGER)
            },
        ) {
            Text(if (photos.size == 1) "Its photo isn't kept." else "Its ${photos.size} photos aren't kept.", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Before the first photo: what this is for, and how to get good results. */
@Composable
private fun HowTo() {
    Column(
        Modifier.verticalScroll(rememberScrollState()).widthIn(max = 520.dp).padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PixelIcon(PixelIcons.Parts, contentDescription = null, tint = Px.Yellow, size = 60.dp)
        Text("For posters, plans and drawings", style = MaterialTheme.typography.titleMedium)
        for (tip in listOf(
            "Go over the sheet row by row, always from about the same height.",
            "Let every photo show a third of the one before.",
            "Even light is best, without your shadow on the sheet.",
        )) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Teal, size = 20.dp)
                Text(tip, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PixelIcon(PixelIcons.Sparkle, contentDescription = null, tint = Px.Cyan, size = 20.dp)
            Text("Or use Guided sweep: you only move the phone over the sheet, and it takes the photos by itself.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
