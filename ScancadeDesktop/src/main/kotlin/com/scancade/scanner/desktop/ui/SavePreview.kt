package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.desktop.edit.SaveOptions
import com.scancade.scanner.export.PageLayouts
import com.scancade.scanner.export.PaperPage
import com.scancade.scanner.export.PlacedScan
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.ui.layout.PaperView
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px

/** What a file will hold, laid out by the same rules as the file itself: the sheets of a PDF, or one page for each picture or text. */
internal fun sheetsOf(shapes: List<Pair<Int, Int>>, format: SaveFormat, options: SaveOptions): List<PaperPage> =
    if (format == SaveFormat.PDF) PageLayouts.of(shapes, options.layout, options.paper, options.card, options.custom)
    else shapes.mapIndexed { i, (w, h) -> PaperPage(w.toFloat(), h.toFloat(), listOf(PlacedScan(i, 0f, 0f, w.toFloat(), h.toFloat()))) }

/** How the file will look, one page at a time, starting with the one that is open. A click shows it large. */
@Composable
internal fun SavePreview(
    editor: Editor,
    /** Null while the shapes of the pages are looked up. */
    sheets: List<PaperPage>?,
    asText: Boolean,
    hide: Set<SensitiveType>,
    modifier: Modifier,
) {
    // Which scan is shown, not which sheet: another layout then still shows the same one.
    var scan by remember { mutableStateOf(editor.pages.indexOfFirst { it.id == editor.selected?.id }.coerceAtLeast(0)) }
    var large by remember { mutableStateOf(false) }
    val count = sheets?.size ?: 0
    val at = sheets?.indexOfFirst { sheet -> sheet.scans.any { it.scan == scan } }?.coerceAtLeast(0) ?: 0
    fun turn(by: Int) {
        sheets?.getOrNull(at + by)?.let { scan = it.scans.first().scan }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Preview", Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelLarge, color = Px.Muted)
        // As high for every page, so that nothing below it jumps when another one is shown.
        Box(Modifier.weight(1f, fill = false).heightIn(max = 400.dp).fillMaxSize(), contentAlignment = Alignment.Center) {
            val sheet = sheets?.getOrNull(at)
            when {
                sheet != null -> Sheet(
                    editor, sheet, asText, hide,
                    "Preview of page ${at + 1} of $count",
                    Modifier.clickable(onClickLabel = "Show it large") { large = true },
                )
                sheets == null -> PixelLoading()
                else -> NotShown("The preview can't be shown.")
            }
        }
        if (count > 1) Turner(at, count, ::turn)
        if (count > 0) Text("Click the page to see it large.", style = MaterialTheme.typography.bodySmall, color = Px.Muted, textAlign = TextAlign.Center)
    }
    if (large && sheets != null && count > 0) Dialog({ large = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Column(
                Modifier.fillMaxSize().background(Px.Night).onPreviewKeyEvent {
                    val by = when (it.key) {
                        Key.DirectionLeft, Key.PageUp -> -1
                        Key.DirectionRight, Key.PageDown -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    if (it.type == KeyEventType.KeyDown) turn(by)
                    true
                }.focusRequester(focus).focusable(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PixelTopBar("Preview", onBack = { large = false }) { if (count > 1) Turner(at, count, ::turn) }
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Sheet(editor, sheets[at], asText, hide, "Page ${at + 1}, large", Modifier, large = true)
                }
            }
        }
    }
}

@Composable
private fun Turner(at: Int, count: Int, turn: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIconButton(PixelIcons.Back, "Previous page", { turn(-1) }, enabled = at > 0)
        Text("Page ${at + 1} of $count", style = MaterialTheme.typography.labelLarge)
        PixelIconButton(PixelIcons.Back, "Next page", { turn(1) }, Modifier.graphicsLayer { scaleX = -1f }, enabled = at < count - 1)
    }
}

/** One page of the file, as large as fits. */
@Composable
private fun Sheet(editor: Editor, sheet: PaperPage, asText: Boolean, hide: Set<SensitiveType>, description: String, modifier: Modifier, large: Boolean = false) {
    if (asText) return TextSheet(editor, sheet.scans.first().scan, hide, description, modifier, large)
    // Sharp, unless there are so many on a page that each of them is small.
    val dim = if (sheet.scans.size > 4) Editor.THUMB_DIM else Editor.PREVIEW_DIM
    val previews = sheet.scans.associate { it.scan to key(it.scan) { rememberPreview(editor, it.scan, dim, hide) } }
    Box(contentAlignment = Alignment.Center) {
        PaperView(
            sheet, { previews[it]?.picture },
            Modifier.aspectRatio(sheet.width / sheet.height).then(modifier).semantics { contentDescription = description },
        )
        when {
            previews.values.any { it.failed } -> NotShown(if (hide.isEmpty()) "This page can't be shown." else "The text on this page couldn't be read, so nothing in it can be hidden.")
            previews.values.any { it.picture == null } -> PixelLoading()
        }
    }
}

@Composable
private fun TextSheet(editor: Editor, scan: Int, hide: Set<SensitiveType>, description: String, modifier: Modifier, large: Boolean) {
    val page = editor.pages.getOrNull(scan) ?: return
    var text by remember(page, hide) { mutableStateOf<String?>(null) }
    LaunchedEffect(page, hide) {
        text = attempt(readingWork) { editor.writtenOn(page, hide).first.ifBlank { "No text was found on this page." } } ?: "The text on this page can't be shown."
    }
    Box(Modifier.fillMaxSize().background(Color.White).then(modifier).semantics { contentDescription = description }, contentAlignment = if (text == null) Alignment.Center else Alignment.TopStart) {
        val shown = text
        if (shown == null) PixelLoading()
        // More than anyone reads here, and still quick to lay out.
        else Text(
            if (shown.length > MOST_LETTERS) shown.take(MOST_LETTERS) + "…" else shown,
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (large) 20.dp else 12.dp),
            style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall,
            color = Color.Black,
        )
    }
}

private const val MOST_LETTERS = 20_000

@Composable
private fun NotShown(why: String) {
    Text(why, Modifier.background(Px.Night).padding(12.dp), style = MaterialTheme.typography.bodyMedium, color = Px.Coral, textAlign = TextAlign.Center)
}

/** A page as it will be saved: null while it is made, and also if that [failed]. */
internal class Shown(val picture: ImageBitmap?, val failed: Boolean = false)

@Composable
internal fun rememberPreview(editor: Editor, index: Int, maxDim: Int, hide: Set<SensitiveType>): Shown {
    val page = editor.pages.getOrNull(index) ?: return Shown(null, failed = true)
    var shown by remember(page, maxDim, hide) {
        // Often it was made for the editor already.
        val ready = if (page.looked && hide.isEmpty()) editor.cachedRender(page, maxDim) else null
        mutableStateOf(Shown(ready?.toImageBitmap()))
    }
    LaunchedEffect(page, maxDim, hide) {
        if (shown.picture != null) return@LaunchedEffect
        val made = attempt(if (maxDim <= Editor.THUMB_DIM) thumbnailWork else pageWork) { editor.preview(page, maxDim, hide).toImageBitmap() }
        shown = Shown(made, failed = made == null)
    }
    return shown
}
