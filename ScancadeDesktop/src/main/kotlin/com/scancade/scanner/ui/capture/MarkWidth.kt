package com.scancade.scanner.ui.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.roundToInt
import kotlin.math.sqrt

// This file is the same in both apps.

/** How far a stroke that marks something reaches to each side, in dp on the screen: from a pen to a hand. */
internal object MarkWidth {
    const val THIN = 3
    const val USUAL = 13
    const val WIDE = 48

    /** Finer steps where it is thin, for a place from 0 to 1. */
    fun at(place: Float): Int = (THIN + (WIDE - THIN) * place.coerceIn(0f, 1f).let { it * it }).roundToInt()

    fun placeOf(width: Int): Float = sqrt(((width - THIN) / (WIDE - THIN).toFloat()).coerceIn(0f, 1f))
}

/** Bars that get taller from left to right; the one that is touched is how [width] the mark will be. */
@Composable
internal fun MarkWidthPicker(width: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(width)
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val place = MarkWidth.placeOf(width)
    fun set(to: Float) = MarkWidth.at(to).let { if (it != current) change(it) }

    Canvas(
        modifier
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics {
                contentDescription = "Width of the mark"
                stateDescription = "${(place * 100).roundToInt()} percent"
                progressBarRangeInfo = ProgressBarRangeInfo(place, 0f..1f)
                if (enabled) setProgress { set(it); true }
            }
            .onKeyEvent { event ->
                val by = when (event.key) {
                    Key.DirectionRight, Key.DirectionUp -> 1
                    Key.DirectionLeft, Key.DirectionDown -> -1
                    else -> return@onKeyEvent false
                }
                if (enabled && event.type == KeyEventType.KeyDown) set(MarkWidth.placeOf(current) + by / (BARS - 1f))
                true
            }
            .focusable(enabled, source)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                /** From the middle of the first bar to the middle of the last one. */
                fun placeOf(x: Float) = (x / size.width * BARS - 0.5f) / (BARS - 1)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    set(placeOf(down.position.x))
                    while (true) {
                        val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        finger.consume()
                        if (!finger.pressed) break
                        set(placeOf(finger.position.x))
                    }
                }
            },
    ) {
        val step = size.width / BARS
        val gap = 3.dp.toPx().coerceAtMost(step / 3)
        val (low, high) = 4.dp.toPx() to size.height - 12.dp.toPx()
        val chosen = (place * (BARS - 1)).roundToInt()
        for (i in 0 until BARS) {
            val tall = low + (high - low) * i / (BARS - 1)
            val at = Offset(i * step + gap / 2, (size.height - tall) / 2)
            if (i == chosen) {
                val around = 2.dp.toPx()
                drawRect(if (focused) Px.Cyan else Color.White, Offset(at.x - around, at.y - around), Size(step - gap + 2 * around, tall + 2 * around))
            }
            drawRect(if (i <= chosen) Px.Yellow else Px.Line, at, Size(step - gap, tall))
        }
    }
}

private const val BARS = 13
