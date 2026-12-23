package com.scancade.scanner.desktop.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.Memory
import com.scancade.scanner.desktop.receive.FileNames
import com.scancade.scanner.export.JpegPdfWriter
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Exif
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.Raster
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * One page being edited: the picture it comes from and what is done to it, as the phone's crop screen
 * keeps them. Plain values, so the screen can hold them and the background work can read them.
 */
data class EditPage(
    val id: Long,
    /** The picture the page is cut from: a photo, or a page taken out of a PDF. It is never changed. */
    val source: Path,
    /** Where it came from, for the list of pages: a file name, and for a PDF which page. */
    val from: String,
    /** A finished page (from the phone, or a PDF): it starts whole, and has no photo around it. */
    val earlier: Boolean,
    /** Where the page is in the upright picture. */
    val corners: Corners,
    /** Quarter turns to the right. */
    val turns: Int = 0,
    val filter: PageFilter,
    val flatten: Boolean = true,
    val hideBackground: Boolean,
    /** False until the page has been looked for in the photo; until then the corners are a guess. */
    val looked: Boolean,
) {
    /** The corners as cut out: turned, so that the cut-out page is upright. */
    val frame: Corners get() = corners.turned(turns)

    internal val lookKey: LookKey get() = LookKey(source, frame, flatten, earlier)

    /** Nothing has been done to a finished page: it can be saved exactly as it came. */
    val untouched: Boolean get() = earlier && frame == Corners.WHOLE && filter == PageFilter.ORIGINAL

    companion object {
        private val ids = AtomicLong()
        fun newId(): Long = ids.incrementAndGet()
    }
}

internal data class LookKey(val source: Path, val frame: Corners, val flatten: Boolean, val earlier: Boolean)

/**
 * What was found out about a page, as on the phone: its [shape] to cut out (flattened if the paper is
 * bent and that was asked for), whether it [isBent], and the background that still shows past its [edges].
 */
class Look(val shape: PageShape, val isBent: Boolean, val edges: PageEdges?)

enum class SaveFormat(val label: String, val mime: String, val extension: String) {
    PDF("PDF", "application/pdf", "pdf"),
    JPG("JPG", "image/jpeg", "jpg"),
    PNG("PNG", "image/png", "png"),
}

/**
 * The pages being edited, in order, and the work on them. Changes are made on the window's thread;
 * [look], [render] and [save] do the slow work and are called from the background.
 */
class Editor(
    val title: String,
    /** The name offered when saving, without an extension. */
    val suggestedName: String,
    pages: List<EditPage>,
    /** A folder of pages taken out of PDFs, removed when the editor closes. */
    val work: Path? = null,
) {
    val pages: SnapshotStateList<EditPage> = mutableStateListOf<EditPage>().apply { addAll(pages) }

    var selectedId by mutableLongStateOf(pages.firstOrNull()?.id ?: -1L)
        private set

    /** Whether anything was changed since the editor opened: leaving then asks first. */
    var changed by mutableStateOf(false)
        private set

    val selected: EditPage? get() = pages.firstOrNull { it.id == selectedId } ?: pages.firstOrNull()

    fun select(id: Long) {
        if (pages.any { it.id == id }) selectedId = id
    }

    fun change(id: Long, change: (EditPage) -> EditPage) {
        val i = pages.indexOfFirst { it.id == id }
        if (i < 0) return
        val after = change(pages[i])
        if (after == pages[i]) return
        pages[i] = after
        changed = true
    }

    /** Where the page was found in its photo: not a change by the user. */
    fun found(id: Long, corners: Corners) {
        val i = pages.indexOfFirst { it.id == id }
        if (i < 0 || pages[i].looked) return
        pages[i] = pages[i].copy(corners = corners, looked = true)
    }

    /** Moves a page [delta] places, -1 for earlier. */
    fun move(id: Long, delta: Int) {
        val i = pages.indexOfFirst { it.id == id }
        val to = i + delta
        if (i < 0 || to !in pages.indices) return
        val page = pages.removeAt(i)
        pages.add(to, page)
        changed = true
    }

    fun delete(id: Long) {
        val i = pages.indexOfFirst { it.id == id }
        if (i < 0) return
        pages.removeAt(i)
        changed = true
        if (selectedId == id) selectedId = pages.getOrNull(min(i, pages.lastIndex))?.id ?: -1L
    }

    fun add(more: List<EditPage>) {
        if (more.isEmpty()) return
        pages.addAll(more)
        selectedId = more.first().id
        changed = true
    }

    /** The phone's "Filter all pages". */
    fun filterAll(filter: PageFilter) {
        for (i in pages.indices) if (pages[i].filter != filter) pages[i] = pages[i].copy(filter = filter)
        changed = true
    }

    // ------------------------------------------------------------------ the slow work

    private val looks = ConcurrentHashMap<LookKey, Lazy<Look>>()
    /** About 6 MB each: the page on screen, and the ones just before it for going back and forth. */
    private val previews = Kept<RenderKey, Lazy<Raster>>(3)
    /** About a quarter of a megabyte each. */
    private val thumbnails = Kept<RenderKey, Lazy<Raster>>(100)

    private data class RenderKey(val look: LookKey, val filter: PageFilter, val hide: Boolean, val maxDim: Int)

    /** The newest [most] of something, by when it was last used. */
    private class Kept<K, V>(private val most: Int) : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > most
    }

    /** Where the page is in its photo, found as on the phone; the whole picture if it can't be found. */
    fun findCorners(page: EditPage): Corners = runCatching { ImageProcessor.findPage(page.source) }.getOrNull() ?: Corners.WHOLE

    fun cachedLook(page: EditPage): Look? = looks[page.lookKey]?.takeIf { it.isInitialized() }?.value

    /** The same steps as the phone's crop screen; if one fails, the page is simply left as it is. */
    fun look(page: EditPage): Look {
        val key = page.lookKey
        if (looks.size > 500) looks.clear()
        return looks.computeIfAbsent(key) {
            lazy {
                val flat = PageShape(key.frame, null)
                val found = runCatching { ImageProcessor.shapeOf(key.source, key.frame, key.earlier) }.getOrDefault(flat)
                // A finished page was cut along its edges already: unless it is to be flattened, it stays as it is.
                val shape = if (key.flatten && (found.bend != null || !key.earlier)) found else flat
                Look(shape, found.bend != null, runCatching { ImageProcessor.findEdges(key.source, shape, key.earlier) }.getOrNull())
            }
        }.value
    }

    /** The page as it will look, its longer side at most [maxDim]. Pages for the screen are kept for a while. */
    fun render(page: EditPage, maxDim: Int): Raster {
        val look = look(page)
        if (maxDim > PREVIEW_DIM) return draw(page, look, maxDim)
        val kept = if (maxDim <= THUMB_DIM) thumbnails else previews
        val key = RenderKey(page.lookKey, page.filter, page.hideBackground && look.edges != null, maxDim)
        val made = synchronized(kept) { kept.getOrPut(key) { lazy { draw(page, look, maxDim) } } }
        if (!made.isInitialized()) Memory.freeSoon()
        return try {
            made.value
        } catch (e: Exception) {
            synchronized(kept) { kept.remove(key) }
            throw e
        }
    }

    /** The page as already made for the screen, or null if it hasn't been made yet. */
    fun cachedRender(page: EditPage, maxDim: Int): Raster? {
        val look = cachedLook(page) ?: return null
        val kept = if (maxDim <= THUMB_DIM) thumbnails else previews
        val key = RenderKey(page.lookKey, page.filter, page.hideBackground && look.edges != null, maxDim)
        return synchronized(kept) { kept[key] }?.takeIf { it.isInitialized() }?.value
    }

    private val blurs = ConcurrentHashMap<LookKey, Boolean>()

    /** Whether the page is so far out of focus that it shows, as the phone warns. */
    fun isBlurry(page: EditPage): Boolean = blurs.getOrPut(page.lookKey) {
        ImageProcessor.isBlurry(ImageProcessor.flatten(page.source, look(page).shape, PREVIEW_DIM))
    }

    private fun draw(page: EditPage, look: Look, maxDim: Int): Raster {
        val cut = ImageProcessor.flatten(page.source, look.shape, maxDim)
        return ImageProcessor.applyFilter(cut, page.filter, look.edges.takeIf { page.hideBackground })
    }

    /**
     * Saves every page into [folder] as one PDF or one picture per page, never over an existing file,
     * and returns the files made. Several pictures get a folder of their own there, as when the phone sends
     * them. If anything goes wrong, nothing is left half done.
     */
    fun save(folder: Path, name: String, format: SaveFormat, progress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<Path> {
        val pages = pages.toList()
        if (pages.isEmpty()) throw IOException("There are no pages to save.")
        val made = mutableListOf<Path>()
        var ownFolder: Path? = null
        val part = folder.resolve(".scancade-${UUID.randomUUID()}.part")
        // Problems with a page say so themselves; problems with the folder or the disk are explained here.
        fun <T> writing(block: () -> T): T = try {
            block()
        } catch (e: IOException) {
            throw IOException(
                "Scancade couldn't save in $folder (${e.message ?: e.javaClass.simpleName}). " +
                    "Check there is free space, or choose another folder in Settings.",
                e,
            )
        }
        try {
            writing { Files.createDirectories(folder) }
            val stem = FileNames.sanitize("${name.trim().ifEmpty { suggestedName }}.${format.extension}", format.mime)
                .substringBeforeLast('.')
            when (format) {
                SaveFormat.PDF -> {
                    // Written page by page, so that a long document needs no more memory than a short one.
                    val stream = writing { Files.newOutputStream(part).buffered() }
                    try {
                        FileNames.setHidden(part, true)
                        val pdf = writing { JpegPdfWriter(stream) }
                        pages.forEachIndexed { i, page ->
                            progress(i, pages.size)
                            val jpeg = pageJpeg(page)
                            writing { addA4Page(pdf, jpeg) }
                        }
                        writing {
                            pdf.close()
                            stream.close()
                        }
                    } finally {
                        runCatching { stream.close() }
                    }
                    FileNames.setHidden(part, false)
                    made.add(writing { FileNames.moveToFreeName(part, folder, "$stem.pdf") })
                }
                SaveFormat.JPG, SaveFormat.PNG -> {
                    if (pages.size > 1) ownFolder = writing { FileNames.newFolder(folder, stem) }
                    val short = stem.take(FileNames.MAX_FOLDER_LENGTH).trimEnd().trimEnd { it.isHighSurrogate() }
                    pages.forEachIndexed { i, page ->
                        progress(i, pages.size)
                        val bytes = if (format == SaveFormat.PNG) pagePng(page) else pageJpeg(page).bytes
                        writing {
                            Files.write(part, bytes)
                            // Named like the phone's: "Receipt.jpg", or "Receipt_1.jpg", "Receipt_2.jpg"...
                            made.add(FileNames.moveToFreeName(part, ownFolder ?: folder, if (pages.size == 1) "$stem.${format.extension}" else "${short}_${i + 1}.${format.extension}"))
                        }
                    }
                }
            }
            progress(pages.size, pages.size)
            return made
        } catch (e: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            made.forEach { runCatching { Files.deleteIfExists(it) } }
            ownFolder?.let { runCatching { Files.deleteIfExists(it) } }
            ImageProcessor.withMemory { throw e }
        } finally {
            Memory.freeSoon()
        }
    }

    private class Jpeg(val bytes: ByteArray, val width: Int, val height: Int)

    private fun pageJpeg(page: EditPage): Jpeg {
        val ready = looked(page)
        val own = unchangedFile(ready)?.takeIf(::isPlainJpeg)
        val size = own?.let { PictureFiles.sizeOf(ready.source) }
        if (own != null && size != null) return Jpeg(own, size.first, size.second)
        val raster = render(ready, ImageProcessor.MAX_DIM)
        return Jpeg(ImageProcessor.jpeg(raster, JPEG_QUALITY), raster.width, raster.height)
    }

    private fun pagePng(page: EditPage): ByteArray {
        val ready = looked(page)
        return unchangedFile(ready)?.takeIf(PictureFiles::isPng) ?: ImageProcessor.png(render(ready, ImageProcessor.MAX_DIM))
    }

    private fun looked(page: EditPage) = if (page.looked) page else page.copy(corners = findCorners(page), looked = true)

    /** A finished page nobody changed, as it is in its own file: saving it again would only lose detail. */
    private fun unchangedFile(page: EditPage): ByteArray? {
        val look = look(page)
        val unchanged = page.untouched && look.shape.bend == null && (look.edges == null || !page.hideBackground)
        return if (unchanged) Files.readAllBytes(page.source) else null
    }

    /**
     * A JPG that any PDF reader shows as it should be: without a turn noted inside, and in ordinary colours
     * (the PDF says so of every page; one in shades of grey, or in a printer's four inks, would come out wrong).
     */
    private fun isPlainJpeg(bytes: ByteArray) = Exif.read(bytes).orientation == 1 && PictureFiles.jpegChannels(bytes) == 3

    /** As the phone's Exporter lays out its PDFs: each page on A4, turned to match the picture, in the middle. */
    private fun addA4Page(pdf: JpegPdfWriter, jpeg: Jpeg) {
        val landscape = jpeg.width > jpeg.height
        val pageW = if (landscape) A4_LONG else A4_SHORT
        val pageH = if (landscape) A4_SHORT else A4_LONG
        val scale = min(pageW / jpeg.width, pageH / jpeg.height)
        val drawW = jpeg.width * scale
        val drawH = jpeg.height * scale
        pdf.addPage(
            jpeg = jpeg.bytes,
            imageWidthPx = jpeg.width,
            imageHeightPx = jpeg.height,
            pageWidth = pageW,
            pageHeight = pageH,
            imageX = (pageW - drawW) / 2f,
            imageY = (pageH - drawH) / 2f,
            imageWidth = drawW,
            imageHeight = drawH,
        )
    }

    /** Removes the pages taken out of PDFs and forgets the pictures kept in memory. */
    fun close() {
        synchronized(previews) { previews.clear() }
        synchronized(thumbnails) { thumbnails.clear() }
        looks.clear()
        blurs.clear()
        ImageProcessor.forget()
        Memory.freeSoon(deep = true)
        work?.let { folder -> runCatching { folder.toFile().deleteRecursively() } }
    }

    companion object {
        const val PREVIEW_DIM = 1400
        const val THUMB_DIM = 300
        /** The phone's "Full quality". */
        const val JPEG_QUALITY = 90
        private const val A4_SHORT = 595f
        private const val A4_LONG = 842f
    }
}
