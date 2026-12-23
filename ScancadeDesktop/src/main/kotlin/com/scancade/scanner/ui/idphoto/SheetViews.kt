package com.scancade.scanner.ui.idphoto

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.Sheet
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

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

/** The sheet as it will be printed, only smaller. */
@Composable
internal fun SheetPreview(sheet: Sheet, head: ImageBitmap?, description: String, modifier: Modifier = Modifier.fillMaxWidth().height(270.dp)) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val scale = min(maxWidth.value / sheet.width, maxHeight.value / sheet.height)
        Canvas(Modifier.size((sheet.width * scale).dp, (sheet.height * scale).dp).semantics { contentDescription = "Sheet: $description" }) {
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
}
