package com.scancade.scanner.ui.sign

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.sign.InkDot
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.ui.pixel.pixelPanel

// This file is the same in both apps.

/** A signature while it is drawn, stroke by stroke. */
@Stable
internal class Drawing(start: List<List<InkDot>> = emptyList()) {
    val strokes = mutableStateListOf<List<InkDot>>().apply { addAll(start) }
    var stroke by mutableStateOf<List<InkDot>>(emptyList())
    val isEmpty: Boolean get() = strokes.isEmpty()

    fun undo() {
        strokes.removeLastOrNull()
    }

    fun clear() = strokes.clear()

    companion object {
        val Saver: Saver<Drawing, String> = Saver(save = { Pen.write(it.strokes) }, restore = { Drawing(Pen.read(it)) })
    }
}

/** White paper with a line to sign on. */
@OptIn(ExperimentalComposeUiApi::class) // For the places between two reports.
@Composable
internal fun SignaturePad(drawing: Drawing, rgb: Int, hint: String, modifier: Modifier = Modifier) {
    val ink by rememberUpdatedState(Color(0xFF000000 or rgb.toLong()))
    Box(modifier.pixelPanel(fill = Color.White), contentAlignment = Alignment.BottomCenter) {
        if (drawing.isEmpty && drawing.stroke.isEmpty()) {
            Text(hint, Modifier.align(Alignment.Center), color = Color(0xFF6A7B90), style = MaterialTheme.typography.bodyMedium)
        }
        // Every finished stroke once, however long the next one takes.
        val smooth = drawing.strokes.map { remember(it) { Pen.smooth(it) } }
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "Place to sign" }.pointerInput(drawing) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // Shares of the longer side: the same pen upright and sideways.
                    val k = 1f / maxOf(size.width, size.height)
                    var millis = down.uptimeMillis
                    val dots = arrayListOf(InkDot(down.position.x * k, down.position.y * k, (Pen.THICK + Pen.THIN) / 2))
                    drawing.stroke = dots.toList()
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            // Phones report several places at once; all of them make the line rounder.
                            for (past in change.historical) {
                                Pen.next(dots.last(), past.position.x * k, past.position.y * k, past.uptimeMillis - millis)?.let {
                                    dots += it
                                    millis = past.uptimeMillis
                                }
                            }
                            Pen.next(dots.last(), change.position.x * k, change.position.y * k, change.uptimeMillis - millis)?.let {
                                dots += it
                                millis = change.uptimeMillis
                            }
                            change.consume()
                            drawing.stroke = dots.toList()
                        }
                    } finally {
                        drawing.strokes += dots.toList()
                        drawing.stroke = emptyList()
                    }
                }
            },
        ) {
            val line = 2.dp.toPx()
            drawRect(Color(0xFFB4C8DD), Offset(size.width * 0.08f, size.height * 0.74f), Size(size.width * 0.84f, line))
            smooth.forEach { drawInk(it, ink) }
            drawInk(Pen.smooth(drawing.stroke), ink)
        }
    }
}

private fun DrawScope.drawInk(dots: List<InkDot>, ink: Color) {
    val k = maxOf(size.width, size.height)
    if (dots.size == 1) drawCircle(ink, dots[0].r * k, Offset(dots[0].x, dots[0].y) * k)
    for (i in 1 until dots.size) {
        val (a, b) = dots[i - 1] to dots[i]
        drawLine(ink, Offset(a.x, a.y) * k, Offset(b.x, b.y) * k, (a.r + b.r) * k, StrokeCap.Round)
    }
}
