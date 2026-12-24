package com.scancade.scanner.ui.idphoto

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.Sheet
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// This file is the same in both apps.

/** Stands above the counts of all sizes: one tap sets them back to zero. */
@Composable
internal fun CountHeader(plan: SheetPlan, enabled: Boolean, onPlan: (SheetPlan) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("How many", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        PixelButton("Clear", { onPlan(plan.cleared()) }, icon = PixelIcons.Cross, kind = ButtonKind.SECONDARY, enabled = enabled && plan.total > 0)
    }
}

/** How many photos of a size, with buttons for one fewer and one more. */
@Composable
internal fun CountRow(size: PhotoSize, count: Int, enabled: Boolean, onCount: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(size.label, style = MaterialTheme.typography.bodyLarge, color = if (count > 0) Px.Yellow else Color.White)
            Text(size.about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
        PixelIconButton(PixelIcons.Minus, "Fewer ${size.label}", { onCount(count - 1) }, enabled = enabled && count > 0)
        Text(
            "$count",
            Modifier.widthIn(min = 36.dp).semantics { contentDescription = "$count of ${size.label}" },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        PixelIconButton(PixelIcons.Plus, "More ${size.label}", { onCount(count + 1) }, enabled = enabled && count < SheetPlan.MOST)
    }
}

/**
 * All sheets as they will be printed, only smaller. Two stand side by side; with more, the next one looks in from the
 * side, and swiping or the arrows go on. The height stays the same, so that nothing below moves while photos are added.
 */
@Composable
internal fun SheetsPreview(plan: SheetPlan, sheets: List<Sheet>, head: ImageBitmap?, description: String, modifier: Modifier = Modifier.fillMaxWidth().height(270.dp)) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val first = sheets.firstOrNull() ?: Sheet(plan.paper.short, plan.paper.long, emptyList())
        val whole = min(maxWidth.value / first.width, maxHeight.value / first.height)
        if (sheets.size < 2) {
            SheetPreview(first, head, "Sheet: $description", whole)
            return@BoxWithConstraints
        }
        val style = MaterialTheme.typography.bodySmall
        val line = with(LocalDensity.current) { style.lineHeight.toDp() } + 4.dp
        val high = (maxHeight - line).value / first.height
        // A little less than there is, or rounding would leave a hair of the second sheet outside.
        val beside = (maxWidth - GAP - 2.dp).value / (if (sheets.size == 2) 2f else 2.3f) / first.width
        // Sideways paper would get very small beside another one: there the next sheet only looks in.
        val scale = if (beside >= high * 0.6f) min(high, beside) else min(high, maxWidth.value * 0.8f / first.width)
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        LazyRow(state = list, modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP, Alignment.CenterHorizontally)) {
            items(sheets.size) { i ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SheetPreview(sheets[i], head, "Sheet ${i + 1} of ${sheets.size}: $description", scale)
                    Text("${i + 1} of ${sheets.size}", Modifier.height(line).padding(top = 4.dp), style = style, color = Px.Muted, maxLines = 1)
                }
            }
        }
        // In boxes of their own: a button on the desktop doesn't pass on where it should stand.
        if (list.canScrollBackward) Box(Modifier.align(Alignment.CenterStart)) {
            PixelIconButton(PixelIcons.Back, "Previous sheets", {
                val seen = list.layoutInfo.visibleItemsInfo.size
                scope.launch { list.animateScrollToItem((list.firstVisibleItemIndex - (seen - 2).coerceAtLeast(1)).coerceAtLeast(0)) }
            })
        }
        if (list.canScrollForward) Box(Modifier.align(Alignment.CenterEnd)) {
            PixelIconButton(PixelIcons.Back, "Next sheets", {
                // The one that looks in comes to the front.
                val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                scope.launch { list.animateScrollToItem(maxOf(last, list.firstVisibleItemIndex + 1).coerceAtMost(sheets.size - 1)) }
            }, Modifier.graphicsLayer { scaleX = -1f })
        }
    }
}

private val GAP = 10.dp

/** One sheet; [scale] is how many dp a millimetre gets. */
@Composable
private fun SheetPreview(sheet: Sheet, head: ImageBitmap?, description: String, scale: Float) {
    Canvas(Modifier.size((sheet.width * scale).dp, (sheet.height * scale).dp).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val k = size.width / sheet.width
        for ((photo, x, y) in sheet.pieces) {
            val at = Offset(x * k, y * k)
            val area = Size(photo.width * k, photo.height * k)
            if (head != null) {
                val wide = (head.height * photo.width / photo.height).roundToInt().coerceIn(1, head.width)
                drawImage(
                    head,
                    srcOffset = IntOffset((head.width - wide) / 2, 0),
                    srcSize = IntSize(wide, head.height),
                    dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
                    dstSize = IntSize(area.width.roundToInt(), area.height.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
            drawRect(Color(0xFF999999), at, area, style = Stroke(1.dp.toPx()))
        }
    }
}
