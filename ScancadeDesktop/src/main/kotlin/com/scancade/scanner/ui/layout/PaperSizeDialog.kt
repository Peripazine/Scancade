package com.scancade.scanner.ui.layout

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.PaperUnit
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel

// This file is the same in both apps.

/** Asks for a paper size of one's own, in cm or inches. */
@Composable
internal fun PaperSizeDialog(
    /** The last one that was typed. */
    start: PaperSize?,
    /** What becomes of pages that are wider than tall. */
    note: String,
    onDismiss: () -> Unit,
    /** With whether it was typed wider than tall. */
    onChoose: (size: PaperSize, wide: Boolean) -> Unit,
) {
    var unit by rememberSaveable { mutableStateOf(start?.typedIn ?: PaperUnit.CM) }
    // Kept as it was typed: turned into another unit and back, it is still the same.
    var typedIn by rememberSaveable { mutableStateOf(unit) }
    var typedWidth by rememberSaveable { mutableStateOf(start?.sides?.let { PaperUnit.text(it.first) }.orEmpty()) }
    var typedHeight by rememberSaveable { mutableStateOf(start?.sides?.let { PaperUnit.text(it.second) }.orEmpty()) }
    fun shown(typed: String) = if (unit == typedIn) typed else PaperUnit.read(typed)?.let { PaperUnit.text(unit.from(it, typedIn)) } ?: typed
    val width = shown(typedWidth)
    val height = shown(typedHeight)
    fun type(newWidth: String = width, newHeight: String = height) {
        typedWidth = newWidth
        typedHeight = newHeight
        typedIn = unit
    }
    val numbers = PaperUnit.read(width) to PaperUnit.read(height)
    val size = numbers.let { (w, h) -> if (w == null || h == null) null else PaperSize.own(w, h, unit) }
    val choose = { if (size != null) onChoose(size, numbers.first!! > numbers.second!!) }
    val (first, second) = remember { FocusRequester() to FocusRequester() }
    LaunchedEffect(Unit) {
        // Not before the window is there.
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }

    PixelDialog(
        title = "Custom paper size",
        onDismiss = onDismiss,
        icon = PixelIcons.Document,
        buttons = {
            PixelButton("Cancel", onDismiss, kind = ButtonKind.SECONDARY)
            PixelButton("Use it", choose, icon = PixelIcons.Check, enabled = size != null)
        },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in PaperUnit.entries) PixelChip(option.label, selected = option == unit, onClick = { unit = option })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField("Width", unit, width, { type(newWidth = it) }, ImeAction.Next, { runCatching { second.requestFocus() } }, first, Modifier.weight(1f))
            NumberField("Height", unit, height, { type(newHeight = it) }, ImeAction.Done, choose, second, Modifier.weight(1f))
        }
        val wrong = size == null && width.isNotBlank() && height.isNotBlank()
        Text(
            if (wrong) "Each side can be ${unit.range}." else size?.about ?: "Type both sides, ${unit.range}.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (wrong) Px.Coral else Color.White,
        )
        Text(note, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
    }
}

/** For one number. All of it is selected when it is entered, so that typing replaces it. */
@Composable
private fun NumberField(
    label: String,
    unit: PaperUnit,
    value: String,
    onChange: (String) -> Unit,
    action: ImeAction,
    onAction: () -> Unit,
    focus: FocusRequester,
    modifier: Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    // Turned into another unit from outside.
    val now = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        BasicTextField(
            value = now,
            onValueChange = { new ->
                // Some keyboards have digits of their own.
                val digits = new.text.map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }.filter { it in '0'..'9' || it == '.' || it == ',' }
                val text = digits.take(MOST_LETTERS).joinToString("")
                field = if (text == new.text) new else new.copy(text = text, selection = TextRange(new.selection.end.coerceIn(0, text.length)))
                if (text != value) onChange(text)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
            cursorBrush = SolidColor(Px.Yellow),
            interactionSource = source,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = action),
            keyboardActions = KeyboardActions(onNext = { onAction() }, onDone = { onAction() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .onFocusChanged { if (it.isFocused) field = now.copy(selection = TextRange(0, now.text.length)) }
                .semantics { contentDescription = "$label in ${unit.label}" },
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .pixelPanel(fill = Px.Night, border = if (focused) Px.Yellow else Px.Line)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { inner() }
                    Text(unit.short, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                }
            },
        )
    }
}

private const val MOST_LETTERS = 7
