package com.scancade.scanner.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.SectionTitle
import kotlinx.coroutines.launch

/**
 * A window that comes up from the bottom of the screen, with a title that stays in view above its [content].
 *
 * Swiping down in it only scrolls. Usually such a window closes then, as soon as its content is at the top, and people
 * who only wanted to go back up lost what they had chosen. It closes with its button, with Back, or by a tap beside it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PixelSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClose,
        // Below the status bar and the camera, also when it is as tall as the screen. By itself it only minds the bottom.
        // Composed: it has to ask this window about them, not the screen that opens it.
        modifier = Modifier.composed { windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) },
        sheetState = state,
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                // What is left of a swipe when the content can't scroll any further.
                .nestedScroll(StaysInside)
                // Swipes that start where nothing scrolls, such as on the title.
                .draggable(rememberDraggableState {}, Orientation.Vertical),
        ) {
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(title, Modifier.weight(1f))
                PixelIconButton(PixelIcons.Cross, "Close", { scope.launch { state.hide() }.invokeOnCompletion { onClose() } })
            }
            content()
        }
    }
}

/** Takes what is left of every swipe, so that the window around it doesn't move. */
private object StaysInside : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}
