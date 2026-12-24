package com.scancade.scanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.PixelDeck

/** How wide the screen is for what is written on it: with letters twice as large, half as wide. */
@Composable
internal fun roomForWords(): Float = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale }

/** Below this [roomForWords], two things with names don't fit beside each other: a small phone with very large letters. */
internal const val TIGHT = 230

/**
 * The buttons below something that can be saved: Download above the two others. All stand beside each other on a wide
 * screen, which is often a low one, and below each other where the letters are too large for two names in a row.
 */
@Composable
internal fun DownloadDeck(download: @Composable (Modifier) -> Unit, first: Pair<Float, @Composable (Modifier) -> Unit>, second: Pair<Float, @Composable (Modifier) -> Unit>) {
    val room = roomForWords()
    // On its side a phone has little height to spare, so there they stand beside each other as soon as their names fit.
    val beside = room >= 520 || LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenWidthDp >= 200 + 240 * it.fontScale }
    PixelDeck {
        if (!beside) download(Modifier.fillMaxWidth())
        if (room < TIGHT) {
            first.second(Modifier.fillMaxWidth())
            second.second(Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((share, button) in listOf(first, second)) button(Modifier.weight(share))
                if (beside) download(Modifier.weight(1.3f))
            }
        }
    }
}
