package com.scancade.scanner.ui.capture

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.PixelChip

// This file is the same in both apps.

/**
 * The [words] that were completed where something was taken off the page. Whoever sees that one is wrong taps it, and it
 * stays as it was: those are [leftOut]. If it [wraps], there may be several rows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompletedWords(words: List<String>, leftOut: Set<Int>, onChange: (Set<Int>) -> Unit, wraps: Boolean, enabled: Boolean = true) {
    val chips: @Composable () -> Unit = {
        words.forEachIndexed { n, word ->
            PixelChip(word, n !in leftOut, { onChange(if (n in leftOut) leftOut - n else leftOut + n) }, enabled = enabled, several = true)
        }
    }
    val apart = Arrangement.spacedBy(8.dp)
    if (wraps) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = apart) { chips() }
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = apart) { chips() }
}
