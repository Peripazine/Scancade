package com.scancade.scanner.ui.document

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scancade.scanner.export.CardPages
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.ExportOptions
import com.scancade.scanner.export.PreviewPage
import com.scancade.scanner.export.PreviewPages
import com.scancade.scanner.ui.pixel.PixelLoading
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the preview gets its pictures and texts from; each may take a moment. */
interface PreviewSource {
    /** Other pages have another key, so that nothing old is shown. */
    val key: Any
    /** What the file will be called. */
    fun name(options: ExportOptions): String
    /** The pixels of every page of the scan. */
    suspend fun sizes(): List<Pair<Int, Int>>
    /** A page of the scan with what is to be hidden blacked out, up to [maxDim] pixels long. */
    suspend fun picture(scan: Int, options: ExportOptions, maxDim: Int): ImageBitmap
    suspend fun text(options: ExportOptions): String
}

/** What the file will look like: its name and pages, or its text. A tap shows them large. */
@Composable
fun ExportPreview(source: PreviewSource, options: ExportOptions, modifier: Modifier = Modifier) {
    var large by rememberSaveable { mutableStateOf<Int?>(null) }
    val pages = rememberPages(source, options)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (options.format == ExportFormat.TEXT) {
            val text = rememberText(source, options)
            Box(
                Modifier.fillMaxWidth().height(HEIGHT.dp).background(Color.White).border(1.dp, Px.Line)
                    .clickable(onClickLabel = "Show it large") { large = 0 }.padding(10.dp),
                contentAlignment = if (text == null) Alignment.Center else Alignment.TopStart,
            ) {
                if (text == null) PixelLoading() else TextOnPaper(text, Modifier.semantics { contentDescription = "Preview of the text" }, short = true)
            }
        } else if (pages == null) {
            Box(Modifier.fillMaxWidth().height(HEIGHT.dp), contentAlignment = Alignment.Center) { PixelLoading() }
        } else {
            LazyRow(Modifier.fillMaxWidth().height(HEIGHT.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                items(pages.size) { i ->
                    val page = pages[i]
                    // Very wide pages would push everything else away.
                    val scale = min(HEIGHT / page.height, WIDEST / page.width)
                    Box(Modifier.height(HEIGHT.dp), contentAlignment = Alignment.Center) {
                        PageOnPaper(
                            source, page, options, SMALL_DIM,
                            Modifier.size((page.width * scale).dp, (page.height * scale).dp)
                                .clickable(onClickLabel = "Show it large") { large = i }
                                .semantics { contentDescription = "Preview of page ${i + 1} of ${pages.size}" },
                        )
                    }
                }
            }
        }
        val count = pages?.size ?: 0
        val many = if (count > 1) (if (options.format == ExportFormat.PDF) " · $count pages" else " · $count pictures") else ""
        Text(source.name(options) + many, style = MaterialTheme.typography.bodySmall, color = Px.Teal, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }

    large?.let { first -> LargePreview(source, options, pages, first) { large = null } }
}

/** The whole screen for one page at a time; swiping goes to the next. */
@Composable
private fun LargePreview(source: PreviewSource, options: ExportOptions, pages: List<PreviewPage>?, first: Int, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Px.Night).systemBarsPadding()) {
            if (options.format == ExportFormat.TEXT) {
                PixelTopBar("Preview", onBack = onClose)
                val text = rememberText(source, options)
                Box(Modifier.fillMaxSize().padding(12.dp).background(Color.White), contentAlignment = if (text == null) Alignment.Center else Alignment.TopStart) {
                    if (text == null) PixelLoading() else TextOnPaper(text, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), short = false)
                }
            } else if (pages.isNullOrEmpty()) {
                PixelTopBar("Preview", onBack = onClose)
            } else {
                val pager = rememberPagerState(first.coerceIn(pages.indices)) { pages.size }
                PixelTopBar(if (pages.size == 1) "Preview" else "Page ${pager.currentPage + 1} of ${pages.size}", onBack = onClose)
                HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
                    val page = pages[i]
                    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                        val scale = min(maxWidth.value / page.width, maxHeight.value / page.height)
                        PageOnPaper(
                            source, page, options, LARGE_DIM,
                            Modifier.size((page.width * scale).dp, (page.height * scale).dp).semantics { contentDescription = "Page ${i + 1}, large" },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberPages(source: PreviewSource, options: ExportOptions): List<PreviewPage>? {
    var sizes by remember(source.key) { mutableStateOf<List<Pair<Int, Int>>?>(null) }
    LaunchedEffect(source.key) { sizes = quietly { source.sizes() }.orEmpty() }
    return remember(sizes, options.format, options.layout, options.card, options.paper) { sizes?.let { PreviewPages.of(it, options) } }
}

@Composable
private fun rememberText(source: PreviewSource, options: ExportOptions): String? {
    var text by remember(source.key, options.redact) { mutableStateOf<String?>(null) }
    LaunchedEffect(source.key, options.redact) {
        text = quietly { source.text(options).ifBlank { "No text was found." } } ?: "The text can't be shown."
    }
    return text
}

/** A preview is only an extra: whatever goes wrong with it, the file itself can still be made. */
private suspend fun <T> quietly(work: suspend () -> T): T? = try {
    work()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
} catch (e: OutOfMemoryError) {
    null
}

@Composable
private fun TextOnPaper(text: String, modifier: Modifier, short: Boolean) {
    // More than anyone reads here, and still quick to lay out.
    val most = if (short) 600 else 20_000
    Text(
        if (text.length > most) text.take(most) + "…" else text,
        modifier,
        color = Color.Black,
        style = if (short) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        // In the small box the last line is a whole one; the large one scrolls.
        overflow = if (short) TextOverflow.Ellipsis else TextOverflow.Clip,
    )
}

/** Most pages are there at once; the robot would only flicker. */
@Composable
private fun LoadingIfSlow() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        slow = true
    }
    if (slow) PixelLoading()
}

/** A picture that is still being made keeps the one before it, which is not what will be sent. */
private class Shown(val image: ImageBitmap?, val loading: Boolean)

@Composable
private fun PageOnPaper(source: PreviewSource, page: PreviewPage, options: ExportOptions, maxDim: Int, modifier: Modifier) {
    val current by rememberUpdatedState(options)
    // Pictures of the same page stay while only the paper or the layout changes.
    val pictures = page.pictures.map { picture ->
        key(picture.scan) {
            produceState(Shown(null, loading = true), source.key, picture.scan, options.redact, maxDim) {
                value = Shown(value.image, loading = true)
                value = Shown(quietly { source.picture(picture.scan, current, maxDim) }, loading = false)
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.White)
            val scale = size.width / page.width
            page.pictures.forEachIndexed { i, picture ->
                val image = pictures[i].value.image
                val place = Rect(Offset(picture.x * scale, picture.y * scale), Size(picture.width * scale, picture.height * scale))
                if (picture.card) drawCard(image, picture, place, scale) else if (image != null) drawIn(image, place)
            }
        }
        when {
            pictures.any { it.value.loading } -> LoadingIfSlow()
            pictures.any { it.value.image == null } -> Text("No preview", color = Color.Black, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

/** With round corners and a thin line around it, as in the PDF. */
private fun DrawScope.drawCard(image: ImageBitmap?, picture: PreviewPage.Picture, place: Rect, scale: Float) {
    val outline = Path().apply { addRoundRect(RoundRect(place, CornerRadius(CardPages.ROUND * scale))) }
    if (image != null) clipPath(outline) {
        val (w, h) = if (picture.turned) picture.height to picture.width else picture.width to picture.height
        val (wide, high) = CardPages.onCard(image.width, image.height, w, h)
        val shown = Rect(place.center - Offset(wide * scale / 2, high * scale / 2), Size(wide * scale, high * scale))
        rotate(if (picture.turned) 90f else 0f, place.center) { drawIn(image, shown) }
    }
    drawPath(outline, Color(0xFF999999), style = Stroke(1f))
}

private fun DrawScope.drawIn(image: ImageBitmap, place: Rect) = drawImage(
    image,
    dstOffset = IntOffset(place.left.roundToInt(), place.top.roundToInt()),
    dstSize = IntSize(place.width.roundToInt().coerceAtLeast(1), place.height.roundToInt().coerceAtLeast(1)),
    filterQuality = FilterQuality.Medium,
)

/** In dp: enough to recognize a page, with room for the choices below it. */
private const val HEIGHT = 170f
private const val WIDEST = 260f
private const val SMALL_DIM = 700
private const val LARGE_DIM = 1600
