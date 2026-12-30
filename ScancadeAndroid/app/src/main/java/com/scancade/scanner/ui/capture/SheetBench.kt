package com.scancade.scanner.ui.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.imaging.LargeSheet
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.SheetPhoto
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.min

// This file is the same in both apps.

/** The sheet as far as it has been photographed, in small: how it looks, and where the corners of each photo are on it. */
internal class SheetMap(val image: ImageBitmap, val outlines: Map<String, List<Spot>>, val hasGap: Boolean)

/** Where a large sheet is put together: finds the place of each photo as soon as it is there. */
internal class SheetBench(private val open: (String) -> SheetPhoto) {

    var sheet by mutableStateOf(LargeSheet.EMPTY)
        private set
    var map by mutableStateOf<SheetMap?>(null)
        private set
    /** The photo that is being looked at. */
    var looking by mutableStateOf<String?>(null)
        private set
    val thumbs = mutableStateMapOf<String, ImageBitmap>()
    /** Two screens that show the sheet follow each other: the second one goes on when the first one has let go. */
    private val turn = Mutex()
    private val smalls = HashMap<String, Pixels>()

    /** Whether all these [photos] have been looked at. */
    fun knows(photos: List<String>): Boolean = looking == null && photos.all { it in sheet.names }

    /** A photo in small, once it has been looked at. */
    fun small(name: String): Pixels? = smalls[name]

    /** Brings the sheet up to date with [photos], and returns those that can't be read. It can be stopped at any time and called again. */
    suspend fun update(photos: List<String>): List<String> = turn.withLock { catchUp(photos) }

    private suspend fun catchUp(photos: List<String>): List<String> {
        val unreadable = ArrayList<String>()
        try {
            val gone = sheet.names - photos.toSet()
            if (gone.isNotEmpty()) {
                show(withContext(Dispatchers.Default) { gone.fold(sheet) { now, name -> now.without(name) } })
                for (name in gone) {
                    smalls -= name
                    thumbs -= name
                }
            }
            for (name in photos) if (name !in sheet.names) {
                looking = name
                val photo = try {
                    withContext(Dispatchers.Default) { open(name) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    unreadable += name
                    continue
                }
                smalls[name] = photo.small
                thumbs[name] = withContext(Dispatchers.Default) { pixelsToImage(photo.small.argb, photo.small.w, photo.small.h) }
                show(withContext(Dispatchers.Default) { sheet.plus(name, photo.piece) })
            }
        } finally {
            looking = null
        }
        return unreadable
    }

    private suspend fun show(now: LargeSheet) {
        val pictures = smalls.toMap()
        val painted = if (now.names.isEmpty()) null else withContext(Dispatchers.Default) {
            val painter = now.painter(mostPixels = 1_000_000, longestSide = 1600) { name -> pictures.getValue(name).let { it.w to it.h } }
            val canvas = Pixels(painter.w, painter.h)
            painter.paint(canvas) { index, use -> use(pictures.getValue(now.names[index]), 1) }
            val outlines = now.names.withIndex().mapNotNull { (i, name) -> painter.outline(i)?.let { name to it } }.toMap()
            SheetMap(pixelsToImage(canvas.argb, canvas.w, canvas.h), outlines, painter.hasGap)
        }
        sheet = now
        map = painted
    }

    /** What to do next, and whether something is wrong. */
    fun advice(photos: List<String>): Pair<String, Boolean> {
        fun number(name: String) = "Photo ${photos.indexOf(name) + 1}"
        val busy = looking ?: photos.firstOrNull { it !in sheet.names }
        val left = sheet.left.filter { it in photos }
        return when {
            photos.isEmpty() -> "Lay the sheet flat and take photos of it, part by part. Each one has to show about a third of the one before." to false
            busy != null -> "Finding the place of ${number(busy).lowercase()}…" to false
            photos.size == 1 -> "Now the part beside it. About a third of this photo has to show again." to false
            left.isNotEmpty() -> left.last().let { name ->
                if (sheet.saysMuch(name)) "${number(name)} doesn't fit. It has to show about a third of another photo: remove it and take it again." to true
                else "There's too little on ${number(name).lowercase()} to find its place. Remove it, and take one with more text or lines." to true
            }
            map?.hasGap == true -> "A part in the middle is missing. Take a photo of it." to true
            photos.size >= LargeSheet.MOST_PHOTOS -> "${photos.size} photos fit together. That's the most Scancade can join." to false
            else -> "${photos.size} photos fit together. Add the next part, or join them if that's all." to false
        }
    }
}

/** The joined sheet, with a frame around what [selected] shows of it. */
@Composable
internal fun SheetMapView(map: SheetMap, selected: String?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val scale = min(maxWidth.value / map.image.width, maxHeight.value / map.image.height)
        Box(Modifier.size((map.image.width * scale).dp, (map.image.height * scale).dp)) {
            Image(map.image, "The sheet so far", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            val outline = map.outlines[selected]
            if (outline != null) Canvas(Modifier.fillMaxSize()) {
                val points = outline.map { Offset(it.x * size.width, it.y * size.height) }
                for (i in points.indices) drawLine(Px.Night, points[i], points[(i + 1) % 4], strokeWidth = 6.dp.toPx())
                for (i in points.indices) drawLine(Px.Yellow, points[i], points[(i + 1) % 4], strokeWidth = 3.dp.toPx())
            }
        }
    }
}

/** All photos with their numbers. Those that don't fit are red. */
@Composable
internal fun SheetThumbs(photos: List<String>, bench: SheetBench, selected: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(photos.size) { if (photos.isNotEmpty()) state.scrollToItem(photos.lastIndex) }
    LazyRow(modifier, state, contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(photos, key = { _, name -> name }) { i, name ->
            val fits = name in bench.sheet.joined
            val misses = name in bench.sheet.left && photos.size > 1
            val tint = if (misses) Px.Coral else if (name == selected) Px.Yellow else Px.Line
            Box(
                Modifier.size(60.dp).border(if (name == selected) 3.dp else 2.dp, tint).background(Px.Night)
                    .clickable(role = Role.Button) { onSelect(name) }
                    .semantics {
                        this.selected = name == selected
                        contentDescription = "Photo ${i + 1}" + if (misses) ", doesn't fit" else if (fits) "" else ", being looked at"
                    },
            ) {
                bench.thumbs[name]?.let { Image(it, contentDescription = null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Crop) }
                Text(
                    "${i + 1}",
                    Modifier.align(Alignment.BottomEnd).background(tint).padding(horizontal = 6.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (tint == Px.Line) Color.White else Px.Night,
                )
            }
        }
    }
}
