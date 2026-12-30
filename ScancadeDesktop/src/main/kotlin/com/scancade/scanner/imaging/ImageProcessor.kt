package com.scancade.scanner.imaging

import com.scancade.scanner.data.PageFilter
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The desktop's version of the phone app's ImageProcessor.kt: the same steps in the same order, with
 * [Raster] instead of android.graphics.Bitmap. The work itself is done by the phone's own files beside
 * this one (PageFinder, PageBend, EdgeFinder, the filters), copied unchanged.
 *
 * Unlike on the phone, pictures are turned the right way up as soon as they are read, so every place
 * here is on the upright picture.
 */
object ImageProcessor {

    /** Asks for a picture at full size. Only enormous ones are opened smaller than that, see [longestSideOpened]. */
    const val MAX_DIM = 6000

    /** The sizes that finding, cutting out and showing a page work with, from the thumbnail up. */
    private val cache = PictureCache(sizes = listOf(300, PHOTO_DIM, 1400, EDGE_PHOTO_DIM, TEXT_PHOTO_DIM))
    private val focals = ConcurrentHashMap<Path, Int>()

    /** Width and height of a picture the right way up, without reading it, or null if it isn't a readable picture. */
    fun sizeOf(path: Path): Pair<Int, Int>? = PictureFiles.sizeOf(path)

    /** Loads a picture at full size, or scaled so its longer side is exactly [maxDim] if it is bigger. */
    fun decode(path: Path, maxDim: Int = MAX_DIM): Raster = withMemory {
        cache.get(path, maxDim.takeIf { it < MAX_DIM }) { atLeast -> PictureFiles.read(path, atLeast).let { it.fitting(longestSideOpened(it.width, it.height)) } }
    }

    fun jpeg(picture: Raster, quality: Int = 90): ByteArray = withMemory { PictureFiles.jpeg(picture, quality) }

    fun png(picture: Raster): ByteArray = withMemory { PictureFiles.png(picture) }

    fun save(picture: Raster, file: Path, quality: Int = 90) = withMemory { PictureFiles.save(picture, file, quality) }

    fun rotate(src: Raster, quarters: Int): Raster = withMemory { src.turned(quarters) }

    /** The page with [filter], and without the background that shows at its [edges]. May return [src] itself. */
    fun applyFilter(src: Raster, filter: PageFilter, edges: PageEdges? = null): Raster = withMemory {
        val (w, h) = src.width to src.height
        val photographed = src.rows
        // Before the filter, so that it sees only paper and treats the covered parts like the rest.
        val cover = edges?.let { TableCover.measure(w, h, it, photographed) }
        val page = if (cover == null) photographed else RowReader { y, row ->
            photographed.read(y, row)
            cover.cleanRows(row, y, 1)
        }
        val steps = listOfNotNull(cover) + stepsOf(filter, w, h, page)
        if (steps.isEmpty()) src else inStrips(src, steps)
    }

    /** Whether a page is so far out of focus that it shows. Filters reduce that, but a better photo helps more. */
    fun isBlurry(page: Raster): Boolean {
        val (w, h) = page.width to page.height
        return FocusFixer.isBlurry(FocusFixer.blurOf(w, h, page.rows), w, h)
    }

    // ------------------------------------------------------------------ photos

    /**
     * The camera's focal length for a photo [w] x [h] pixels large. Cameras note it as if for 35 mm film,
     * whose picture is 43.27 mm from corner to corner; without a note, that of a usual phone.
     */
    private fun focalOf(path: Path, w: Int, h: Int): Float {
        val film = focals.getOrPut(path.toAbsolutePath().normalize()) { Exif.read(path).film35 }
        return hypot(w.toFloat(), h.toFloat()) * if (film in 10..300) film / 43.27f else 0.58f
    }

    /** The picture [to] was made out of the photo [from]: the camera's note isn't in it, but still counts. */
    internal fun sameCamera(from: Path, to: Path) {
        focals[to.toAbsolutePath().normalize()] = focals.getOrPut(from.toAbsolutePath().normalize()) { Exif.read(from).film35 }
    }

    /** Where the page is in a photo; null if it can't be seen. */
    fun seePage(path: Path): Corners? = withMemory {
        val photo = decode(path, PHOTO_DIM)
        PageFinder.find(photo.pixels, photo.width, photo.height)
    }

    /**
     * Where the page is in a photo. If it can't be seen, a frame that leans as much as the text does,
     * and if the text doesn't lean either, null: on a computer most such pictures are pages already. If there is a
     * frame [around] what is worth keeping, it is that one.
     */
    fun findPage(path: Path, around: Corners? = null): Corners? = withMemory {
        val photo = decode(path, PHOTO_DIM)
        PageFinder.find(photo.pixels, photo.width, photo.height) ?: around ?: run {
            val slopes = textLines(path, Corners.WHOLE).map { line ->
                Math.toDegrees(atan2((line.last().y - line.first().y) * photo.height, (line.last().x - line.first().x) * photo.width).toDouble()).toFloat()
            }.sorted()
            // Only if the lines agree: text that stands on its side, or a pattern, leans every way.
            val agree = slopes.size >= 4 && slopes[slopes.size * 3 / 4] - slopes[slopes.size / 4] < 3
            val lean = if (agree) slopes[slopes.size / 2] else 0f
            if (abs(lean) in 0.5f..20f) Corners.DEFAULT.leaning(lean, photo.width, photo.height) else null
        }
    }

    /**
     * What to cut out of a photo for the page between [corners]: where the paper is bent, how to flatten it.
     * A page cut out [earlier] no longer shows how the camera saw it, so its proportions can't be found again:
     * flattened, it keeps those it would have without flattening.
     */
    fun shapeOf(path: Path, corners: Corners, earlier: Boolean = false): PageShape = withMemory {
        val photo = decode(path, PHOTO_DIM)
        val sides = PageFinder.bentSides(photo.pixels, photo.width, photo.height, corners)
        val focal = focalOf(path, photo.width, photo.height)
        val shape = PageBend.find(corners, sides, textLines(path, corners)) { Perspective(it).heightForWidth(photo.width, photo.height, focal) }
        if (!earlier || shape.bend == null) return@withMemory shape
        val (w, h) = sizeOf(path) ?: return@withMemory shape
        val (flatW, flatH) = corners.flatSize(w, h, focalOf(path, w, h))
        PageShape(shape.corners, shape.bend, flatH / flatW.toFloat())
    }

    /** The same for a page of an open book, whose [fold] is at its left (0) or right side (1). */
    internal fun shapeInBook(path: Path, corners: Corners, fold: Float): PageShape = withMemory {
        val photo = decode(path, PHOTO_DIM)
        PageBend.findInBook(corners, fold, PageFinder.bentSides(photo.pixels, photo.width, photo.height, corners), textLines(path, corners))
    }

    /** The corners of an open book. If they don't show, all of the photo is the book. */
    fun findBook(path: Path): Corners = withMemory {
        val photo = decode(path, PHOTO_DIM)
        PageFinder.find(photo.pixels, photo.width, photo.height) ?: Corners.WHOLE
    }

    /** The fold between the pages of a [book]. */
    internal fun foldOf(path: Path, book: Corners): BookFold = withMemory {
        val photo = decode(path, PHOTO_DIM)
        BookFold.find(photo.pixels, photo.width, photo.height, book)
    }

    /** Places along each line of text on the page between [corners], in the photo. */
    private fun textLines(path: Path, corners: Corners): List<List<Spot>> {
        val page = flatten(path, corners, TEXT_PHOTO_DIM)
        val k = min(1f, TEXT_DIM / max(page.width, page.height))
        val small = page.scaled((page.width * k).roundToInt().coerceAtLeast(1), (page.height * k).roundToInt().coerceAtLeast(1))
        val light = IntArray(small.pixels.size) { luminance(small.pixels[it]) }
        val view = Perspective(corners)
        return TextLines.find(light, small.width, small.height).map { it.map(view::toPhoto) }
    }

    /** A page of a photo seen straight on and flat. The photo is first scaled down to [maxDim] if it is larger. */
    fun flatten(path: Path, shape: PageShape, maxDim: Int = MAX_DIM): Raster = withMemory {
        val photo = decode(path, maxDim)
        val (w, h) = flatSize(path, photo, shape)
        val page = Raster.filled(w, h, WHITE)
        drawFlat(photo, shape, page, margin = 0)
        page
    }

    fun flatten(path: Path, corners: Corners, maxDim: Int = MAX_DIM): Raster = flatten(path, PageShape(corners, null), maxDim)

    /** The size [flatten] gives a page, and the size of the photo it is cut from. The photo itself isn't opened. */
    fun flatSize(path: Path, shape: PageShape): Pair<Pair<Int, Int>, Pair<Int, Int>> {
        val (w, h) = sizeOf(path) ?: decode(path).let { it.width to it.height }
        val k = longestSideOpened(w, h) / max(w, h).toFloat()
        val photo = (w * k).roundToInt().coerceAtLeast(1) to (h * k).roundToInt().coerceAtLeast(1)
        return flatSize(path, photo.first, photo.second, shape) to photo
    }

    private fun flatSize(path: Path, photo: Raster, shape: PageShape): Pair<Int, Int> = flatSize(path, photo.width, photo.height, shape)

    private fun flatSize(path: Path, w: Int, h: Int, shape: PageShape): Pair<Int, Int> =
        shape.corners.flatSize(w, h, focalOf(path, w, h), tolerance = if (shape.bend == null) 0.02f else 0.035f, known = shape.heightForWidth)

    /** Draws a page so that it fills [onto], except for a [margin] on every side. */
    private fun drawFlat(photo: Raster, shape: PageShape, onto: Raster, margin: Int) {
        if (shape.bend != null) return drawUnbent(photo, shape.corners, shape.bend, onto, margin)
        val toPhoto = SquareTo(shape.corners.list.map { Spot(it.x * photo.width, it.y * photo.height) })
        if (!toPhoto.isUsable || !shape.corners.isUsable()) throw IOException("Those corners don't make a page. Move them and try again.")
        val start = margin.toFloat()
        val wide = onto.width - 2 * start
        val tall = onto.height - 2 * start
        drawMapped(photo, onto) { x, y, out -> toPhoto.map((x - start) / wide, (y - start) / tall, out) }
    }

    /** The same for a bent page, in small pieces that are each as good as flat. */
    private fun drawUnbent(photo: Raster, corners: Corners, bend: PageBend, onto: Raster, margin: Int) {
        val view = Perspective(corners)
        val (w, h) = onto.width - 2f * margin to onto.height - 2f * margin
        val sources = FloatArray((ACROSS + 1) * (DOWN + 1) * 2)
        for (row in 0..DOWN) for (column in 0..ACROSS) {
            val x = onto.width * column / ACROSS.toFloat()
            val y = onto.height * row / DOWN.toFloat()
            val from = view.toPhoto(bend.source((x - margin) / w, (y - margin) / h))
            val k = (row * (ACROSS + 1) + column) * 2
            sources[k] = from.x * photo.width
            sources[k + 1] = from.y * photo.height
        }
        val grid = TriangleGrid(ACROSS, DOWN, onto.width, onto.height, sources)
        drawMapped(photo, onto, grid::map)
    }

    fun findEdges(photoPath: Path, corners: Corners): PageEdges? = findEdges(photoPath, PageShape(corners, null))

    /**
     * Where the background shows around a page of a photo, or null if it doesn't. If the photo is a page
     * that was cut out [earlier], there is nothing around it to go by, and only clear cases are found.
     */
    fun findEdges(photoPath: Path, shape: PageShape, earlier: Boolean = false): PageEdges? = withMemory {
        val photo = decode(photoPath, EDGE_PHOTO_DIM)
        val (flatW, flatH) = flatSize(photoPath, photo, shape)
        val scale = EDGE_DIM.toFloat() / max(flatW, flatH)
        val margin = if (earlier) 0 else (EDGE_DIM * 0.09f).roundToInt()
        val view = Raster(
            (flatW * scale).roundToInt().coerceAtLeast(1) + 2 * margin,
            (flatH * scale).roundToInt().coerceAtLeast(1) + 2 * margin,
        )
        drawFlat(photo, shape, view, margin)
        EdgeFinder.find(PageView(view.pixels, view.width, view.height, margin))
    }

    private fun inStrips(src: Raster, steps: List<RowFilter>): Raster {
        val w = src.width
        val out = Raster(w, src.height)
        val strip = IntArray(w * STRIP_ROWS)
        for (y in 0 until src.height step STRIP_ROWS) {
            val rows = min(STRIP_ROWS, src.height - y)
            System.arraycopy(src.pixels, y * w, strip, 0, w * rows)
            steps.forEach { it.cleanRows(strip, y, rows) }
            System.arraycopy(strip, 0, out.pixels, y * w, w * rows)
        }
        return out
    }

    /** Forgets the pictures kept in memory, for when the editor closes. */
    fun forget() {
        cache.clear()
        focals.clear()
    }

    /** Running out of memory on a huge picture becomes an ordinary error the screen can show. */
    internal inline fun <T> withMemory(block: () -> T): T = try {
        block()
    } catch (e: OutOfMemoryError) {
        throw IOException("There isn't enough free memory for this picture. Close other programs and try again.", e)
    }

    private const val STRIP_ROWS = 128
    /** What the page is looked for in. */
    private const val PHOTO_DIM = 960
    private const val EDGE_PHOTO_DIM = 1600
    private const val EDGE_DIM = 520
    /** Large enough to tell the letters of small print apart. */
    private const val TEXT_PHOTO_DIM = 2000
    private const val TEXT_DIM = 1400f
    /** Pieces that a bent page is drawn in. */
    private const val ACROSS = 48
    private const val DOWN = 64
}
