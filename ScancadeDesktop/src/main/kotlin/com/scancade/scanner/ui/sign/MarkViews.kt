package com.scancade.scanner.ui.sign

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scancade.scanner.expenses.ReportType
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkFormat
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.SavedMark
import com.scancade.scanner.sign.Stamp
import com.scancade.scanner.ui.layout.EvenRows
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelDialog
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel
import com.scancade.scanner.ui.pixel.pixelsToImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

// This file is the same in both apps.

/** Draws saved signatures and stamps. [read] opens a picture that can be see-through. */
internal class MarkPictures(val shelf: MarkShelf, val type: () -> ReportType, private val read: (String) -> Pixels?) {

    /** What was shown last, so that it is there at once the next time. */
    private val shown = object : LinkedHashMap<Any, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, ImageBitmap>?) = size > 24
    }

    fun shown(key: Any): ImageBitmap? = synchronized(shown) { shown[key] }

    /** For the screen, and kept for the next time it is asked for by this [key]. */
    fun show(key: Any, picture: Pixels): ImageBitmap {
        val small = picture.halved(700)
        return pixelsToImage(small.argb, small.w, small.h).also { synchronized(shown) { shown[key] = it } }
    }

    /** As it is put on a page today. */
    fun of(mark: SavedMark): Pixels? = mark.stamp?.picture(type(), LocalDate.now()) ?: read(shelf.fileOf(mark).path)

    fun of(file: String): Pixels? = read(file)

    /** Where a new one goes first, and how large it is there. */
    fun place(file: String, picture: Pixels, kind: MarkKind, pageTall: Float): PlacedMark {
        val ratio = picture.h / picture.w.toFloat()
        // Not taller than a few lines of text, whatever its shape.
        val wide = (if (kind == MarkKind.SIGNATURE) 0.32f else 0.3f).coerceAtMost(0.16f * pageTall / ratio).coerceAtLeast(0.05f)
        return if (kind == MarkKind.SIGNATURE) PlacedMark(file, 0.7f, 0.84f, wide, ratio) else PlacedMark(file, 0.3f, 0.84f, wide, ratio)
    }
}

/** A picture that is read in the background, or null as long as it isn't there. */
@Suppress("ProduceStateDoesNotAssignValue") // It does; the code check of Android can't see it.
@Composable
internal fun rememberMark(key: Any, pictures: MarkPictures, get: MarkPictures.() -> Pixels?): ImageBitmap? {
    val shown by produceState(remember(key, pictures) { pictures.shown(key) }, key, pictures) {
        value = pictures.shown(key) ?: withContext(Dispatchers.IO) { runCatching { pictures.get()?.let { pictures.show(key, it) } }.getOrNull() }
    }
    return shown
}

/** Smaller by whole steps until its longer side is less than twice [most]. */
private fun Pixels.halved(most: Int): Pixels {
    val times = maxOf(w, h) / most
    if (times < 2) return this
    val (toW, toH) = (w + times - 1) / times to (h + times - 1) / times
    return Pixels(toW, toH, IntArray(toW * toH) { i ->
        var much = 0
        val sums = IntArray(3)
        for (y in i / toW * times until minOf(h, (i / toW + 1) * times)) for (x in i % toW * times until minOf(w, (i % toW + 1) * times)) {
            val c = argb[y * w + x]
            val a = c ushr 24
            much += a
            for (k in 0..2) sums[k] += (c shr (16 - 8 * k) and 0xFF) * a / 16
        }
        if (much < 16) 0 else (much / (times * times) shl 24) or
            (sums[0] * 16L / much).toInt().coerceAtMost(255).shl(16) or (sums[1] * 16L / much).toInt().coerceAtMost(255).shl(8) or (sums[2] * 16L / much).toInt().coerceAtMost(255)
    })
}

/** A saved one on white paper. */
@Composable
internal fun MarkCard(mark: SavedMark, pictures: MarkPictures, modifier: Modifier = Modifier) {
    val picture = rememberMark(if (mark.stamp?.dated == true) mark.id to LocalDate.now() else mark.id, pictures) { of(mark) }
    Box(modifier.pixelPanel(fill = Color.White).padding(7.dp), contentAlignment = Alignment.Center) {
        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
    }
}

/** The saved signatures and stamps side by side: a tap puts one on the page. */
@Composable
internal fun MarkRow(
    marks: List<SavedMark>,
    pictures: MarkPictures,
    onUse: (SavedMark) -> Unit,
    onNewSignature: () -> Unit,
    onNewStamp: () -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    /** In as many rows as it takes, where there is room for them, instead of one that scrolls. */
    wraps: Boolean = false,
) {
    val cards: @Composable () -> Unit = {
        val signatures = marks.filter { it.kind == MarkKind.SIGNATURE }
        NewCard("Signature", PixelIcons.Sign, "New signature", onNewSignature)
        for (mark in signatures.asReversed()) SavedCard(mark, pictures, onUse)
        NewCard("Stamp", PixelIcons.Stamp, "New stamp", onNewStamp)
        for (mark in marks.filter { it.kind == MarkKind.STAMP }.asReversed()) SavedCard(mark, pictures, onUse)
        if (marks.isNotEmpty()) NewCard("Manage", PixelIcons.Gear, "Manage signatures", onManage, plus = false)
    }
    if (wraps) EvenRows(modifier.fillMaxWidth()) { cards() }
    else Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { cards() }
}

@Composable
private fun SavedCard(mark: SavedMark, pictures: MarkPictures, onUse: (SavedMark) -> Unit) {
    MarkCard(mark, pictures, Modifier.size(96.dp, 58.dp).pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button) { onUse(mark) }.semantics { contentDescription = "Use ${mark.name}" })
}

@Composable
private fun NewCard(text: String, icon: Sprite, description: String, onClick: () -> Unit, plus: Boolean = true) {
    Column(
        Modifier.widthIn(min = 96.dp).heightIn(min = 58.dp).pixelPanel().pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (plus) PixelIcon(PixelIcons.Plus, contentDescription = null, tint = Px.Yellow, size = 12.dp)
            PixelIcon(icon, contentDescription = null, tint = Px.Yellow, size = 22.dp)
        }
        Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** For the chosen one, without having to hit its corners. */
@Composable
internal fun RowScope.MarkTools(state: Signing) {
    PixelIconButton(PixelIcons.Minus, "Smaller", { state.resize(null, 1 / 1.12f) })
    PixelIconButton(PixelIcons.Plus, "Larger", { state.resize(null, 1.12f) })
    PixelIconButton(PixelIcons.Rotate, "Turn a little", { state.turn(null, 15f) })
    PixelIconButton(PixelIcons.Trash, "Take off the page", { state.remove() })
}

/** Everything that is saved, to name it, to delete it, to use it in other apps, and to add more. */
@Composable
internal fun ManageMarks(
    marks: List<SavedMark>,
    pictures: MarkPictures,
    onNewSignature: () -> Unit,
    onNewStamp: () -> Unit,
    onRename: (SavedMark, String) -> Unit,
    onDelete: (SavedMark) -> Unit,
    /** Saves one as a file of its own. */
    onDownload: (SavedMark, MarkFormat) -> Unit,
    /** Where they are kept, in the words of this app. */
    note: String,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
) {
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var downloading by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier.verticalScroll(scroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (kind in MarkKind.entries) {
            val isSignature = kind == MarkKind.SIGNATURE
            PixelPanel {
                Text(if (isSignature) "Signatures" else "Stamps", style = MaterialTheme.typography.titleMedium)
                val its = marks.filter { it.kind == kind }
                if (its.isEmpty()) {
                    Text(
                        if (isSignature) "Draw your signature once, or take it from a photo. Then a tap puts it on any page." else "Make a stamp such as PAID or APPROVED, with the date if you like.",
                        style = MaterialTheme.typography.bodyMedium, color = Px.Muted,
                    )
                }
                for (mark in its.asReversed()) SavedRow(mark, pictures) {
                    PixelIconButton(PixelIcons.Download, "Download ${mark.name}", { downloading = mark.id })
                    // What a stamp says is its name.
                    if (mark.stamp == null) PixelIconButton(PixelIcons.Pencil, "Rename ${mark.name}", { renaming = mark.id })
                    PixelIconButton(PixelIcons.Trash, "Delete ${mark.name}", { deleting = mark.id })
                }
                PixelButton(
                    if (isSignature) "New signature" else "New stamp", if (isSignature) onNewSignature else onNewStamp, Modifier.fillMaxWidth(),
                    icon = if (isSignature) PixelIcons.Sign else PixelIcons.Stamp, kind = if (its.isEmpty() && isSignature) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                )
            }
        }
        Text(note, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Px.Muted)
    }

    marks.firstOrNull { it.id == renaming }?.let { mark ->
        var name by rememberSaveable(mark.id) { mutableStateOf(mark.name) }
        val save = { if (name.isNotBlank()) { onRename(mark, name); renaming = null } }
        PixelDialog("Rename", { renaming = null }, icon = PixelIcons.Pencil, buttons = {
            PixelButton("Cancel", { renaming = null }, kind = ButtonKind.SECONDARY)
            PixelButton("Save", save, enabled = name.isNotBlank())
        }) { WordsField(name, { name = it.take(60) }, "Name", onDone = save) }
    }
    marks.firstOrNull { it.id == downloading }?.let { mark ->
        val save = { format: MarkFormat -> downloading = null; onDownload(mark, format) }
        PixelDialog("Download", { downloading = null }, icon = PixelIcons.Download, buttons = {
            PixelButton("Cancel", { downloading = null }, kind = ButtonKind.SECONDARY)
        }) {
            MarkCard(mark, pictures, Modifier.fillMaxWidth().height(84.dp))
            PixelButton("PNG, see-through", { save(MarkFormat.PNG) }, Modifier.fillMaxWidth(), icon = PixelIcons.Download)
            Text("Only the ink, without a background. Best for putting it on other documents.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
            PixelButton("JPG, on white", { save(MarkFormat.JPG) }, Modifier.fillMaxWidth(), icon = PixelIcons.Download, kind = ButtonKind.SECONDARY)
            Text("For apps that don't take a PNG.", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
            Text("Whoever gets this file can use it too, so share it with care.", style = MaterialTheme.typography.bodySmall, color = Px.Yellow)
        }
    }
    marks.firstOrNull { it.id == deleting }?.let { mark ->
        PixelDialog("Delete it?", { deleting = null }, icon = PixelIcons.Warning, iconTint = Px.Coral, buttons = {
            PixelButton("Cancel", { deleting = null }, kind = ButtonKind.SECONDARY)
            PixelButton("Delete", { onDelete(mark); deleting = null }, kind = ButtonKind.DANGER)
        }) { Text("\"${mark.name}\" is deleted for good. Pages that already have it keep it.", style = MaterialTheme.typography.bodyLarge) }
    }
}

/** A saved one with its name and what can be done with it: below the name where there is no room beside it. */
@Composable
private fun SavedRow(mark: SavedMark, pictures: MarkPictures, buttons: @Composable RowScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val beside = maxWidth >= 440.dp
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MarkCard(mark, pictures, if (beside) Modifier.size(104.dp, 62.dp) else Modifier.weight(1f).height(82.dp))
        val name: @Composable (Modifier) -> Unit = { Text(mark.name, it, style = MaterialTheme.typography.bodyMedium, maxLines = if (beside) 2 else 1, overflow = TextOverflow.Ellipsis) }
        if (beside) {
            name(Modifier.weight(1f))
            buttons()
        } else Column(Modifier.width(144.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            name(Modifier.padding(horizontal = 3.dp))
            Row(content = buttons)
        }
    }
}

/** What a new stamp says and looks like. It is kept, so that the next time one tap is enough. */
@OptIn(ExperimentalLayoutApi::class)
@Suppress("ProduceStateDoesNotAssignValue") // It does; the code check of Android can't see it.
@Composable
internal fun StampDialog(
    type: () -> ReportType, onDone: (Stamp) -> Unit, onPhoto: () -> Unit, onDismiss: () -> Unit,
    /** Shows all words at once, where there is room for them. */
    wraps: Boolean = false,
) {
    var words by rememberSaveable { mutableStateOf(Stamp.WORDS.first()) }
    var rgb by rememberSaveable { mutableStateOf(Stamp.RED) }
    var framed by rememberSaveable { mutableStateOf(true) }
    var dated by rememberSaveable { mutableStateOf(false) }
    val stamp = Stamp(words.trim(), rgb, framed, dated)
    val picture by produceState<ImageBitmap?>(null, stamp) {
        value = withContext(Dispatchers.Default) { stamp.picture(type(), LocalDate.now())?.let { pixelsToImage(it.argb, it.w, it.h) } }
    }
    val useful = stamp.words.isNotEmpty() || dated
    PixelDialog("New stamp", onDismiss, icon = PixelIcons.Stamp, buttons = {
        PixelButton("Cancel", onDismiss, kind = ButtonKind.SECONDARY)
        PixelButton("Use it", { onDone(stamp) }, icon = PixelIcons.Check, enabled = useful)
    }) {
        Box(Modifier.fillMaxWidth().height(92.dp).pixelPanel(fill = Color.White).padding(10.dp), contentAlignment = Alignment.Center) {
            picture?.let { Image(it, "How the stamp looks", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium) }
        }
        WordsField(words, { words = it.take(Stamp.MOST) }, "Words on the stamp", onDone = { if (useful) onDone(stamp) })
        val usual: @Composable () -> Unit = { for (word in Stamp.WORDS) PixelChip(word, selected = words == word, onClick = { words = word }) }
        val colours: @Composable () -> Unit = { for ((name, colour) in Stamp.COLOURS) PixelChip(name, selected = rgb == colour, onClick = { rgb = colour }) }
        if (wraps) {
            EvenRows(Modifier.fillMaxWidth(), between = 0.dp) { usual() }
            EvenRows(Modifier.fillMaxWidth(), between = 0.dp) { colours() }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { usual() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { colours() }
        }
        PixelSwitchRow("Date", "The day you use it", dated, { dated = it })
        PixelSwitchRow("Frame", "Lines around the words", framed, { framed = it })
        PixelButton("Take a stamp from a photo", onPhoto, Modifier.fillMaxWidth(), icon = PixelIcons.Photos, kind = ButtonKind.SECONDARY)
    }
}

@Composable
internal fun WordsField(value: String, onChange: (String) -> Unit, label: String, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.replace('\n', ' ')) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
        cursorBrush = SolidColor(Px.Yellow),
        interactionSource = source,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).pixelPanel(fill = Px.Night, border = if (focused) Px.Yellow else Px.Line).padding(12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(label, color = Px.Muted, style = MaterialTheme.typography.bodyLarge)
                inner()
            }
        },
    )
}

/** Black and blue for a signature; what is lifted off a photo can also stay as it is there. */
@Composable
internal fun InkChips(rgb: Int?, onChange: (Int?) -> Unit, withOwn: Boolean) {
    if (withOwn) PixelChip("As it is", selected = rgb == null, onClick = { onChange(null) })
    PixelChip("Black", selected = rgb == Stamp.BLACK, onClick = { onChange(Stamp.BLACK) })
    PixelChip("Blue", selected = rgb == Stamp.BLUE, onClick = { onChange(Stamp.BLUE) })
}

/** The picture to keep: in this colour, or with [rgb] null in its own. */
internal fun Pixels.inInk(rgb: Int?): Pixels = if (rgb == null) this else InkPicker.inked(this, rgb)
