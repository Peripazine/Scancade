package com.scancade.scanner.desktop.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.KnownWords
import com.scancade.scanner.desktop.Memory
import com.scancade.scanner.desktop.receive.FileNames
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.JpegPdfWriter
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PageLayouts
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.imaging.BookFold
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.CutWords
import com.scancade.scanner.imaging.Exif
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageRepair
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.sign.MarkPainter
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.SensitiveDataDetector
import com.scancade.scanner.smart.SensitiveType
import com.scancade.scanner.smart.SensitiveWords
import com.scancade.scanner.smart.PageText
import com.scancade.scanner.smart.TextLayout
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.max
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
    val flatten: Boolean = false,
    val hideBackground: Boolean,
    /** False until the page has been looked for in the photo; until then the corners are a guess. */
    val looked: Boolean,
    /** Where the fold is beside a page of a book, in the picture; null for any other page. */
    val foldAt: Spot? = null,
    /** Both pages of the book, as they were before this one was split off. */
    val both: EditPage? = null,
    /** Where this page of the book is, and the fold beside it, as it was split off: Auto crop goes back to that. */
    val half: Pair<Corners, Spot>? = null,
    /** The picture as it was before objects were removed from it. */
    val before: Path? = null,
    /** Signatures and stamps, placed on the page as it was cut out along [signedOn]. */
    val marks: List<PlacedMark> = emptyList(),
    val signedOn: Corners? = null,
) {
    /** The corners as cut out: turned, so that the cut-out page is upright. */
    val frame: Corners get() = corners.turned(turns)

    internal val lookKey: LookKey get() = LookKey(source, frame, flatten, earlier, foldAt)

    /** Nothing has been done to a finished page: it can be saved exactly as it came. */
    val untouched: Boolean get() = earlier && frame == Corners.WHOLE && filter == PageFilter.ORIGINAL && marks.isEmpty()

    companion object {
        private val ids = AtomicLong()
        fun newId(): Long = ids.incrementAndGet()
    }
}

internal data class LookKey(val source: Path, val frame: Corners, val flatten: Boolean, val earlier: Boolean, val foldAt: Spot? = null)

/**
 * What was found out about a page, as on the phone: its [shape] to cut out (flattened if the paper is
 * bent and that was asked for), whether it [isBent], and the background that still shows past its [edges].
 */
class Look(val shape: PageShape, val isBent: Boolean, val edges: PageEdges?)

enum class SaveFormat(val label: String, val mime: String, val extension: String) {
    PDF("PDF", "application/pdf", "pdf"),
    JPG("JPG", "image/jpeg", "jpg"),
    PNG("PNG", "image/png", "png"),
    TEXT("Text", "text/plain", "txt"),
}

/** How the pages are saved, besides the kind of file. */
data class SaveOptions(
    /** For PDFs only, as are all the others but [redact]. */
    val paper: PaperSize = PaperSize.A4,
    val layout: PageLayout = PageLayout.FULL,
    /** How large the ID is, if the layout is for one. */
    val card: CardSize = CardSize.CARD,
    /** Where everything goes if [layout] is [PageLayout.CUSTOM]. */
    val custom: Placement? = null,
    /** Saved as an ID: the next one starts with the same layout. */
    val isId: Boolean = false,
    /** Kinds of personal data to black out in what is saved. */
    val redact: Set<SensitiveType> = emptySet(),
)

/**
 * The pages being edited, in order, and the work on them. Changes are made on the window's thread;
 * [look], [render] and [save] do the slow work and are called from the background.
 */
class Editor(
    val title: String,
    /** The name offered when saving, without an extension. */
    val suggestedName: String,
    pages: List<EditPage>,
    /** A folder of pages taken out of PDFs, or photos just taken; removed when the editor closes. */
    val work: Path? = null,
    /** The pages are the front and the back of an ID: they are laid out as one unless something else is chosen. */
    val isId: Boolean = false,
    /** The name offered says nothing about the pages, so that one from their text is better. */
    val isUnnamed: Boolean = false,
    /** What the document is, if somebody has said so already. */
    val type: DocCategory? = null,
    /** Null where the text on pages can't be read. */
    private val reader: PageReader? = null,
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

    // ------------------------------------------------------------------ books, objects and signatures

    /**
     * The two pages of an open book, in the order they are read. The book is looked for in a photo that is still shown as
     * a whole; otherwise it is what was cut out. (Slow.)
     */
    fun halvesOf(page: EditPage): List<EditPage> {
        val isWhole = !page.earlier && page.corners == Corners.WHOLE
        val book = if (isWhole) ImageProcessor.findBook(page.source).turned(page.turns) else page.frame
        val fold = ImageProcessor.foldOf(page.source, book)
        return fold.pages(book).map { half ->
            page.copy(
                id = EditPage.newId(), half = half.turned(-page.turns) to fold.middle, corners = half.turned(-page.turns), flatten = true, hideBackground = page.hideBackground || isWhole, looked = true,
                foldAt = fold.middle, both = page, marks = marksOn(page.copy(corners = half.turned(-page.turns))), signedOn = half,
            )
        }
    }

    /** Puts [others] in the place of a page. */
    fun replace(id: Long, others: List<EditPage>) {
        val i = pages.indexOfFirst { it.id == id }
        if (i < 0 || others.isEmpty()) return
        pages.removeAt(i)
        pages.addAll(i, others)
        if (selectedId == id) selectedId = others.first().id
        changed = true
    }

    /** Makes the two pages of a book one again, as they were before. */
    fun rejoin(page: EditPage) {
        val both = page.both ?: return
        val first = pages.indexOfFirst { it.both?.id == both.id }
        if (first < 0) return
        pages.removeAll { it.both?.id == both.id }
        pages.add(first, both)
        selectedId = both.id
        changed = true
    }

    /** From now on the page is cut out of [cleaned], the same picture without some of what lay on it. */
    fun removedObjects(id: Long, cleaned: Path) = change(id) { it.copy(source = cleaned, before = it.before ?: it.source) }

    fun putObjectsBack(id: Long) = change(id) { page -> page.before?.let { page.copy(source = it, before = null) } ?: page }

    /** What is signed and stamped on a page, as it is cut out now. */
    fun marksOn(page: EditPage): List<PlacedMark> {
        val on = page.signedOn
        if (page.marks.isEmpty() || on == null) return page.marks
        // Whatever is off the page now comes back when the corners do.
        return PlacedMark.moved(page.marks, on, page.frame) { tallOf(page.source, it) }
    }

    fun sign(id: Long, marks: List<PlacedMark>) {
        val page = pages.firstOrNull { it.id == id } ?: return
        if (marks != marksOn(page)) change(id) { it.copy(marks = marks, signedOn = it.frame) }
    }

    /** How many times as tall as wide a page is. */
    fun tallOf(page: EditPage): Float = tallOf(page.source, page.frame)

    private fun tallOf(source: Path, frame: Corners) = ImageProcessor.flatSize(source, PageShape(frame, null)).first.let { (w, h) -> h / w.toFloat() }

    /** A place for a new picture that belongs to these pages. It goes when the editor closes. */
    fun newFile(name: String, extension: String): Path {
        val folder = work ?: throw IOException("There is no place for this picture.")
        Files.createDirectories(folder)
        return folder.resolve("$name ${UUID.randomUUID()}.$extension")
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

    private data class RenderKey(val look: LookKey, val filter: PageFilter, val hide: Boolean, val marks: List<PlacedMark>, val signedOn: Corners?, val maxDim: Int)

    private fun keyOf(page: EditPage, look: Look, maxDim: Int) =
        RenderKey(page.lookKey, page.filter, page.hideBackground && look.edges != null, page.marks, page.signedOn.takeIf { page.marks.isNotEmpty() }, maxDim)

    /** The newest [most] of something, by when it was last used. */
    private class Kept<K, V>(private val most: Int) : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > most
    }

    /** Where the page is in its photo, found as on the phone; the whole picture if it can't be found. */
    fun findCorners(page: EditPage): Corners = runCatching { ImageProcessor.findPage(page.source) }.getOrNull() ?: Corners.WHOLE

    /** The same for Auto crop: null if no page is seen in the picture, or if there is nothing around it to crop. */
    fun seeCorners(page: EditPage): Corners? = runCatching { ImageProcessor.seePage(page.source) }.getOrNull()?.takeIf { it.area() < 0.97f }

    fun cachedLook(page: EditPage): Look? = looks[page.lookKey]?.takeIf { it.isInitialized() }?.value

    /** The same steps as the phone's crop screen; if one fails, the page is simply left as it is. */
    fun look(page: EditPage): Look {
        val key = page.lookKey
        if (looks.size > 500) looks.clear()
        return looks.computeIfAbsent(key) {
            lazy {
                val flat = PageShape(key.frame, null)
                val fold = BookFold.sideOf(key.frame, key.foldAt)
                val found = runCatching {
                    if (fold != null) ImageProcessor.shapeInBook(key.source, key.frame, fold) else ImageProcessor.shapeOf(key.source, key.frame, key.earlier)
                }.getOrDefault(flat)
                val shape = if (key.flatten && found.bend != null) found else flat
                Look(shape, found.bend != null, runCatching { ImageProcessor.findEdges(key.source, shape, key.earlier) }.getOrNull())
            }
        }.value
    }

    /** The page as it will look, its longer side at most [maxDim]. Pages for the screen are kept for a while. */
    fun render(page: EditPage, maxDim: Int): Raster {
        val look = look(page)
        if (maxDim > PREVIEW_DIM) return draw(page, look, maxDim)
        val kept = if (maxDim <= THUMB_DIM) thumbnails else previews
        val key = keyOf(page, look, maxDim)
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
        val key = keyOf(page, look, maxDim)
        return synchronized(kept) { kept[key] }?.takeIf { it.isInitialized() }?.value
    }

    private val blurs = ConcurrentHashMap<LookKey, Boolean>()

    /** Whether the page is so far out of focus that it shows, as the phone warns. */
    fun isBlurry(page: EditPage): Boolean = blurs.getOrPut(page.lookKey) {
        ImageProcessor.isBlurry(ImageProcessor.flatten(page.source, look(page).shape, PREVIEW_DIM))
    }

    private fun draw(page: EditPage, look: Look, maxDim: Int): Raster {
        val cut = ImageProcessor.flatten(page.source, look.shape, maxDim)
        val done = ImageProcessor.applyFilter(cut, page.filter, look.edges.takeIf { page.hideBackground })
        val board = Pixels(done.width, done.height, done.pixels)
        for (mark in marksOn(page)) {
            // Leaving out a signature without a word would be worse than not saving the page.
            val picture = SignWork.read(mark.file) ?: throw IOException("A signature on this page could not be read. Take it off the page and add it again.")
            MarkPainter.paint(board, picture, mark)
        }
        return done
    }

    // ------------------------------------------------------------------ the text on the pages

    /** The text of a page and where it is in a picture of it that is [width] x [height] pixels large. */
    private class ReadPage(val width: Int, val height: Int, val lines: List<OcrLine>)

    private val texts = ConcurrentHashMap<LookKey, Lazy<ReadPage>>()

    /** Whether this computer can read the text on pages. */
    val canRead: Boolean get() = reader != null

    /** The page without its filter is easier to read, and has the same shape. */
    private fun textOf(page: EditPage): ReadPage = texts.computeIfAbsent(page.lookKey) {
        lazy {
            val reader = reader ?: throw IOException("This computer can't read the text on pages.")
            val cut = ImageProcessor.flatten(page.source, look(page).shape, READ_DIM)
            ReadPage(cut.width, cut.height, reader.read(cut))
        }
    }.value

    /** Completes words that were hidden in part when something was taken off a [page]. If it can't be read, it stays as it is. (Slow.) */
    internal fun completeWords(repair: PageRepair, page: Pixels): List<CutWords.Completed> {
        val reader = reader ?: return emptyList()
        return runCatching {
            val text = repair.toRead(page)
            repair.complete(text, reader.read(Raster(text.w, text.h, text.argb)), KnownWords.get())
        }.getOrDefault(emptyList())
    }

    /** What is written on these pages, without those that can't be read. */
    fun read(pages: List<EditPage>): List<PageText> =
        pages.mapNotNull { page -> runCatching { TextLayout.read(textOf(page).lines) }.getOrNull() }.filter { it.text.isNotBlank() }

    /** What the text on the first pages says about them. */
    class FromText(val name: String?, val isId: Boolean)

    /** A name from what is written on the first pages, as the phone gives its scans, and whether they are an ID; null if there is nothing to go by. */
    fun readFirstPages(): FromText? {
        if (reader == null) return null
        val texts = read(pages.toList().take(3).filter { it.looked })
        if (texts.isEmpty()) return null
        val found = DocAnalyzer.analyze(texts, knownType = DocCategory.ID_CARD.takeIf { isId })
        val name = found.suggestedTitle?.replace(" · ", " - ")?.replace(" / ", " ")?.trim()?.takeIf { it.isNotEmpty() }
        return FromText(name, found.category == DocCategory.ID_CARD)
    }

    // ------------------------------------------------------------------ saving

    /**
     * Saves every page into [folder] as one PDF that can be searched, one text file or one picture per page, never over an existing
     * file. Several pictures get a folder of their own there, as when the phone sends them. If anything goes wrong,
     * nothing is left half done.
     */
    fun save(folder: Path, name: String, format: SaveFormat, options: SaveOptions = SaveOptions(), progress: (done: Int, total: Int) -> Unit = { _, _ -> }): Saved {
        val pages = pages.toList()
        if (pages.isEmpty()) throw IOException("There are no pages to save.")
        val wanted = SensitiveDataDetector.withoutPersonalInfo(name.trim().ifEmpty { suggestedName }, options.redact)
        val stem = FileNames.ofTitle(wanted, format.extension, format.mime).substringBeforeLast('.')
        var hidden = 0
        var done = 0
        fun ready(i: Int, maxDim: Int = ImageProcessor.MAX_DIM, withWords: Boolean = false): Ready {
            progress(done++, pages.size)
            return ready(pages[i], maxDim, format, options, withWords).also { hidden += it.hidden }
        }
        ImageProcessor.withMemory {
            try {
                val files = NewFiles.all(folder) {
                    when (format) {
                        // Written page by page, so that a long document needs no more memory than a short one.
                        SaveFormat.PDF -> write("$stem.pdf") { out ->
                            JpegPdfWriter(out).use { pdf ->
                                val sizes = pages.map(::sizes)
                                for (sheet in PageLayouts.of(sizes.map { it.first }, options.layout, options.paper, options.card, options.custom)) {
                                    pdf.addPage(sheet.width, sheet.height, sheet.scans.map { at ->
                                        // Full pages keep every pixel they have; printers show no more of the others. A page that is
                                        // only a part of its picture needs a larger one to be as sharp.
                                        val (size, photo) = sizes[at.scan]
                                        val part = max(size.first, size.second) / max(photo.first, photo.second).toFloat()
                                        val sharp = if (options.layout == PageLayout.FULL) ImageProcessor.MAX_DIM else (at.sharpEnough / part).toInt().coerceIn(1, ImageProcessor.MAX_DIM)
                                        val page = ready(at.scan, sharp, withWords = true)
                                        JpegPdfWriter.Scan(at, pdf.addPicture(page.bytes, page.width, page.height), page.width, page.height, page.words)
                                    })
                                }
                            }
                        }
                        SaveFormat.JPG, SaveFormat.PNG -> {
                            if (pages.size > 1) inOwnFolder(stem)
                            val short = stem.take(FileNames.MAX_FOLDER_LENGTH).trimEnd().trimEnd { it.isHighSurrogate() }
                            for (i in pages.indices) {
                                val picture = ready(i).bytes
                                // Named like the phone's: "Receipt.jpg", or "Receipt_1.jpg", "Receipt_2.jpg"...
                                write(if (pages.size == 1) "$stem.${format.extension}" else "${short}_${i + 1}.${format.extension}") { it.write(picture) }
                            }
                        }
                        SaveFormat.TEXT -> {
                            val texts = pages.mapIndexed { i, page ->
                                progress(i, pages.size)
                                val (text, found) = writtenOn(page, options.redact)
                                hidden += found
                                text
                            }
                            if (texts.all { it.isBlank() }) throw IOException("No text was found on ${if (pages.size == 1) "this page" else "these pages"}.")
                            val whole = if (texts.size == 1) texts.single() else texts.mapIndexed { i, text -> "--- Page ${i + 1} ---\n$text" }.joinToString("\n\n")
                            write("$stem.txt") { it.write(whole.toByteArray()) }
                        }
                    }
                    progress(pages.size, pages.size)
                }
                return Saved(files, hidden)
            } finally {
                Memory.freeSoon()
            }
        }
    }

    /** The files made, and how many pieces of personal info were blacked out in them. */
    class Saved(files: List<Path>, val hidden: Int) : List<Path> by files

    /** A page as a file of its own, with its words in the picture's pixels. */
    private class Ready(val bytes: ByteArray, val width: Int, val height: Int, val words: List<OcrWord>, val hidden: Int)

    private fun ready(page: EditPage, maxDim: Int, format: SaveFormat, options: SaveOptions, withWords: Boolean): Ready {
        val ready = looked(page)
        val text = when {
            options.redact.isNotEmpty() -> textToHideIn(ready)
            // The words are only an extra: a page is saved without them, too.
            withWords && reader != null -> runCatching { textOf(ready) }.getOrNull()
            else -> null
        }
        val secret = if (text == null) SensitiveWords.Result(emptySet(), 0) else SensitiveWords.find(text.lines, options.redact)
        // Hidden words are left out of the text as well, so they can't be copied.
        fun words(w: Int, h: Int) = if (text == null || !withWords) emptyList() else
            text.lines.flatMap { it.words }.filter { it !in secret.hidden }.map { it.scaled(w / text.width.toFloat(), h / text.height.toFloat()) }

        val png = format == SaveFormat.PNG
        if (secret.hidden.isEmpty()) {
            val own = unchangedFile(ready)?.takeIf { if (png) PictureFiles.isPng(it) else isPlainJpeg(it) }
            val size = own?.let { PictureFiles.sizeOf(ready.source) }
            if (own != null && size != null && max(size.first, size.second) <= maxDim) return Ready(own, size.first, size.second, words(size.first, size.second), 0)
        }
        val picture = render(ready, maxDim).without(secret.hidden, text)
        val bytes = if (png) ImageProcessor.png(picture) else ImageProcessor.jpeg(picture, JPEG_QUALITY)
        return Ready(bytes, picture.width, picture.height, words(picture.width, picture.height), secret.count)
    }

    /** A page as it will be in the file, with the personal info of these kinds blacked out. */
    fun preview(page: EditPage, maxDim: Int, hide: Set<SensitiveType> = emptySet()): Raster {
        val ready = looked(page)
        if (hide.isEmpty()) return render(ready, maxDim)
        val text = textToHideIn(ready)
        return render(ready, maxDim).without(SensitiveWords.find(text.lines, hide).hidden, text)
    }

    /** The text of a page as it will be in the file, and how many pieces of personal info of these kinds were taken out of it. */
    fun writtenOn(page: EditPage, hide: Set<SensitiveType>): Pair<String, Int> {
        val text = TextLayout.readingOrder(textOf(looked(page)).lines)
        val found = SensitiveDataDetector.find(text, hide)
        return SensitiveDataDetector.masked(text, found.map { it.range }) to found.size
    }

    private fun textToHideIn(page: EditPage): ReadPage = try {
        textOf(page)
    } catch (e: IOException) {
        // Better no copy than one that shows what was to be hidden.
        throw IOException("The text on a page couldn't be read, so nothing in it can be hidden. ${e.message.orEmpty()}".trim(), e)
    }

    /** A copy with these words blacked out, because the picture itself may be kept for the screen. */
    private fun Raster.without(words: Set<OcrWord>, text: ReadPage?): Raster {
        if (words.isEmpty() || text == null) return this
        return copy().also { copy -> for (word in words) copy.blackOut(word.scaled(width / text.width.toFloat(), height / text.height.toFloat()).box) }
    }

    private fun Raster.blackOut(box: Box) {
        val more = box.height * 0.15f
        val left = (box.left - more).toInt().coerceIn(0, width)
        val right = ceil(box.right + more).toInt().coerceIn(left, width)
        for (y in (box.top - more).toInt().coerceIn(0, height) until ceil(box.bottom + more).toInt().coerceIn(0, height)) {
            pixels.fill(0xFF000000.toInt(), y * width + left, y * width + right)
        }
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

    /** The size of every page in pixels, as it is cut out of its picture. */
    fun shapes(): List<Pair<Int, Int>> = pages.toList().map { page -> sizes(page).first }

    /** The size of a page, and of the picture it is cut from. */
    private fun sizes(page: EditPage) = looked(page).let { ImageProcessor.flatSize(it.source, look(it).shape) }

    /** Removes the pages taken out of PDFs and forgets the pictures kept in memory. */
    fun close() {
        synchronized(previews) { previews.clear() }
        synchronized(thumbnails) { thumbnails.clear() }
        looks.clear()
        blurs.clear()
        texts.clear()
        ImageProcessor.forget()
        Memory.freeSoon(deep = true)
        work?.let { folder -> runCatching { folder.toFile().deleteRecursively() } }
    }

    companion object {
        const val PREVIEW_DIM = 1400
        const val THUMB_DIM = 300
        /** The phone's "Full quality". */
        const val JPEG_QUALITY = 90
        /** Enough detail for small print; larger pictures are only slower to read. */
        private const val READ_DIM = 3000
    }
}
