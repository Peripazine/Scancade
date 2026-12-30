package com.scancade.scanner.ui.capture

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.scancade.scanner.ui.pixel.DeckItem
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite

// This file is the same in both apps.

/** What can be done to the frame of a page besides dragging it: turn the photo, find the page by itself, or take all of it. */
@Composable
internal fun RowScope.CropTools(
    /** By so many quarters to the right. */
    onTurn: (Int) -> Unit,
    onAuto: () -> Unit,
    /** The frame is where the page was found. */
    isAuto: Boolean,
    onAll: () -> Unit,
    /** The frame is around the whole photo. */
    isAll: Boolean,
    enabled: Boolean,
    each: Modifier = Modifier,
) {
    val item = each.weight(1f)
    DeckItem(PixelIcons.RotateLeft, "Left", { onTurn(-1) }, item.semantics { contentDescription = "Turn left" }, enabled = enabled)
    DeckItem(PixelIcons.Rotate, "Right", { onTurn(1) }, item.semantics { contentDescription = "Turn right" }, enabled = enabled)
    CropTool(PixelIcons.AutoCrop, "Auto crop", isAuto, onAuto, item, enabled)
    CropTool(PixelIcons.WholePicture, "All", isAll, onAll, item.semantics { contentDescription = "Whole photo" }, enabled)
}

/** One that shows in yellow whether it is how things are. */
@Composable
internal fun CropTool(icon: Sprite, label: String, isOn: Boolean, onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true) {
    DeckItem(icon, label, onClick, modifier.semantics { selected = isOn }, enabled = enabled, tint = if (isOn) Px.Yellow else Color.White)
}
