package com.scancade.scanner.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.scancade.scanner.data.PageFilter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageProcessor {

    /** Asks for a picture at full size. Only enormous ones are opened smaller than that, see [longestSideOpened]. */
    const val MAX_DIM = 6000

    /** Width and height of a picture without loading it, or null if it isn't a readable picture. */
    fun sizeOf(path: String): Pair<Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        return if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth to bounds.outHeight else null
    }

    /** Loads a picture at full size, or scaled so its longer side is exactly [maxDim] if it is bigger. */
    fun decode(path: String, maxDim: Int = MAX_DIM): Bitmap = withMemory {
        val (w, h) = sizeOf(path) ?: throw IOException("The picture could not be read.")
        val most = if (maxDim >= MAX_DIM) longestSideOpened(w, h) else maxDim
        var sample = 1
        while (max(w, h) / (sample * 2) >= most) sample *= 2
        fun load(sampleSize: Int): Bitmap? = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
            },
        )
        // A giant photo can be too much for a small phone; half the size is better than no page.
        val loaded = try {
            load(sample)
        } catch (e: OutOfMemoryError) {
            load(sample * 2)
        }
        val bitmap = loaded ?: throw IOException("The picture could not be read.")
        // Some PNGs are see-through in places. Paper is white there, not black.
        if (bitmap.hasAlpha()) {
            Canvas(bitmap).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
            bitmap.setHasAlpha(false)
        }
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= most) return@withMemory bitmap
        val k = most.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * k).roundToInt().coerceAtLeast(1),
            (bitmap.height * k).roundToInt().coerceAtLeast(1),
            true,
        )
        bitmap.recycle()
        scaled
    }

    /** Saves completely or not at all: a half-written page (full storage) is removed and reported. */
    fun save(bitmap: Bitmap, file: File, quality: Int = 92, kind: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG) {
        try {
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(kind, quality, out)) {
                    throw IOException("The picture could not be saved. The phone's storage may be full.")
                }
                out.fd.sync()
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun rotate(src: Bitmap, degrees: Float): Bitmap = withMemory {
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(degrees) }, true)
    }

    fun editableCopy(src: Bitmap): Bitmap = withMemory { src.copy(Bitmap.Config.ARGB_8888, true) }

    /** The page with [filter], and without the background that shows at its [edges]. May return [src] itself. */
    fun applyFilter(src: Bitmap, filter: PageFilter, edges: PageEdges? = null): Bitmap = withMemory {
        val (w, h) = src.width to src.height
        val photographed = RowReader { y, row -> src.getPixels(row, 0, w, 0, y, w, 1) }
        // Before the filter, so that it sees only paper and treats the covered parts like the rest.
        val cover = edges?.let { TableCover.measure(w, h, it, photographed) }
        val page = if (cover == null) photographed else CleanedRows(photographed, cover.another())
        val steps = listOfNotNull(cover) + stepsOf(filter, w, h, page)
        if (steps.isEmpty()) src else inStrips(src, steps)
    }

    /** [src] this many times as large, or [src] itself. */
    fun enlarged(src: Bitmap, times: Float): Bitmap = withMemory {
        if (times <= 1f) src else Bitmap.createScaledBitmap(src, (src.width * times).roundToInt(), (src.height * times).roundToInt(), true)
    }

    /** Whether a page is so far out of focus that it shows. Filters reduce that, but a better photo helps more. */
    fun isBlurry(page: Bitmap): Boolean {
        val (w, h) = page.width to page.height
        return FocusFixer.isBlurry(FocusFixer.blurOf(w, h) { y, row -> page.getPixels(row, 0, w, 0, y, w, 1) }, w, h)
    }

    // ------------------------------------------------------------------ photos from the phone's camera

    internal fun orientationOf(path: String): Int = runCatching {
        ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    /** Width and height of a photo as it is meant to be looked at. */
    fun uprightSizeOf(path: String): Pair<Int, Int>? =
        sizeOf(path)?.let { (w, h) -> if (isSideways(orientationOf(path))) h to w else w to h }

    /**
     * The camera's focal length for a photo [w] x [h] pixels large. Phones note it as if for 35 mm film,
     * whose picture is 43.27 mm from corner to corner; without a note, that of a usual phone.
     */
    private fun focalOf(path: String, w: Int, h: Int): Float {
        val film = runCatching { ExifInterface(path).getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0) }.getOrDefault(0)
        return hypot(w.toFloat(), h.toFloat()) * if (film in 10..300) film / 43.27f else 0.58f
    }

    /** The picture [to] was made out of the photo [from]. How tall its pages are is found from the same camera's note. */
    fun sameCamera(from: String, to: String) {
        runCatching {
            val film = ExifInterface(from).getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
            if (film > 0) ExifInterface(to).apply { setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "$film") }.saveAttributes()
        }
    }

    /** The pixels of a photo the right way up, at most [maxDim] a side. */
    internal class Small(val pixels: IntArray, val w: Int, val h: Int)

    internal fun small(path: String, maxDim: Int = 960): Small {
        val small = decode(path, maxDim)
        val stored = IntArray(small.width * small.height)
        small.getPixels(stored, 0, small.width, 0, 0, small.width, small.height)
        val orientation = orientationOf(path)
        val w = if (isSideways(orientation)) small.height else small.width
        val h = if (isSideways(orientation)) small.width else small.height
        val upright = IntArray(w * h) { i ->
            val spot = storedSpot(Spot((i % w + 0.5f) / w, (i / w + 0.5f) / h), orientation)
            val x = (spot.x * small.width).toInt().coerceIn(0, small.width - 1)
            val y = (spot.y * small.height).toInt().coerceIn(0, small.height - 1)
            stored[y * small.width + x]
        }
        small.recycle()
        return Small(upright, w, h)
    }

    /** Where the page is in a photo, perhaps where it was [before]; null if it can't be seen. */
    fun seePage(path: String, before: Corners? = null): Corners? = withMemory {
        val photo = small(path)
        PageFinder.find(photo.pixels, photo.w, photo.h, before)
    }

    /**
     * A first guess at where the page is in a photo, perhaps where it was [before]. If it can't be seen, a frame that
     * leans as much as the text does, or the one [around] it.
     */
    fun findPage(path: String, before: Corners? = null, around: Corners? = null): Corners = seePage(path, before) ?: around ?: frameFor(path)

    /** A frame for a page that can't be seen: it leans as much as the text does. */
    fun frameFor(path: String): Corners = withMemory {
        val photo = small(path)
        run {
            val slopes = textLines(path, Corners.WHOLE).map { line ->
                Math.toDegrees(atan2((line.last().y - line.first().y) * photo.h, (line.last().x - line.first().x) * photo.w).toDouble()).toFloat()
            }.sorted()
            // Only if the lines agree: text that stands on its side, or a pattern, leans every way.
            val agree = slopes.size >= 4 && slopes[slopes.size * 3 / 4] - slopes[slopes.size / 4] < 3
            val lean = if (agree) slopes[slopes.size / 2] else 0f
            if (abs(lean) in 0.5f..20f) Corners.DEFAULT.leaning(lean, photo.w, photo.h) else Corners.DEFAULT
        }
    }

    /**
     * What to cut out of a photo for the page between [corners]: where the paper is bent, how to flatten it.
     * A page cut out [earlier] no longer shows how the camera saw it, so its proportions can't be found again:
     * flattened, it keeps those it would have without flattening.
     */
    fun shapeOf(path: String, corners: Corners, earlier: Boolean = false): PageShape = withMemory {
        val photo = small(path)
        val (sides, lines) = sidesAndLines(path, photo, corners)
        val focal = focalOf(path, photo.w, photo.h)
        val shape = PageBend.find(corners, sides, lines.filterNotNull()) { Perspective(it).heightForWidth(photo.w, photo.h, focal) }
        if (!earlier || shape.bend == null) return@withMemory shape
        val (w, h) = uprightSizeOf(path) ?: return@withMemory shape
        val (flatW, flatH) = corners.flatSize(w, h, focalOf(path, w, h))
        PageShape(shape.corners, shape.bend, flatH / flatW.toFloat())
    }

    /** The same for a page of an open book, whose [fold] is at its left (0) or right side (1). */
    internal fun shapeInBook(path: String, corners: Corners, fold: Float): PageShape = withMemory {
        val photo = small(path)
        val (sides, lines) = sidesAndLines(path, photo, corners)
        PageBend.findInBook(corners, fold, sides, lines.filterNotNull())
    }

    /** What shows how the paper is bent: its sides and the lines of text. They have nothing to do with each other. */
    private fun sidesAndLines(path: String, photo: Small, corners: Corners) = listOf<() -> List<List<Spot>?>>(
        { PageFinder.bentSides(photo.pixels, photo.w, photo.h, corners) },
        { textLines(path, corners) },
    ).mapAtOnce { it() }

    /** The corners of an open book, which was seen at [before]. If they don't show, all of the photo is the book. */
    fun findBook(path: String, before: Corners?): Corners = withMemory {
        val photo = small(path)
        PageFinder.find(photo.pixels, photo.w, photo.h, before) ?: before ?: Corners.WHOLE
    }

    /** The fold between the pages of a [book]. If that [isUpright], it is known to run from the upper to the lower side. */
    internal fun foldOf(path: String, book: Corners, isUpright: Boolean = false): BookFold = withMemory {
        val photo = small(path)
        if (isUpright) BookFold.across(photo.pixels, photo.w, photo.h, book) else BookFold.find(photo.pixels, photo.w, photo.h, book)
    }

    /** Places along each line of text on the page between [corners], in the photo. */
    private fun textLines(path: String, corners: Corners): List<List<Spot>> {
        val page = flatten(path, corners, TEXT_PHOTO_DIM)
        val k = min(1f, TEXT_DIM / max(page.width, page.height))
        val (w, h) = (page.width * k).roundToInt().coerceAtLeast(1) to (page.height * k).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(page, w, h, true)
        val light = IntArray(w * h)
        small.getPixels(light, 0, w, 0, 0, w, h)
        if (small !== page) small.recycle()
        page.recycle()
        for (i in light.indices) light[i] = luminance(light[i])
        val view = Perspective(corners)
        return TextLines.find(light, w, h).map { it.map(view::toPhoto) }
    }

    /** Cuts a page out of a photo and flattens it, at the photo's own resolution. */
    fun cutOut(path: String, shape: PageShape, out: File) {
        val page = flatten(path, shape)
        save(page, out, quality = 96)
        page.recycle()
    }

    fun cutOut(path: String, corners: Corners, out: File) = cutOut(path, PageShape(corners, null), out)

    /** A page of a photo seen straight on and flat. The photo is first scaled down to [maxDim] if it is larger. */
    fun flatten(path: String, shape: PageShape, maxDim: Int = MAX_DIM): Bitmap = withMemory {
        val photo = decode(path, maxDim)
        val orientation = orientationOf(path)
        val (w, h) = flatSize(path, photo, orientation, shape)
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        drawFlat(photo, orientation, shape, page, margin = 0)
        photo.recycle()
        page
    }

    fun flatten(path: String, corners: Corners, maxDim: Int = MAX_DIM): Bitmap = flatten(path, PageShape(corners, null), maxDim)

    /** How many times as tall as wide a page of this photo is, by its corners. The photo is only looked at once. */
    fun tallOf(path: String): (Corners) -> Float {
        val (w, h) = uprightSizeOf(path) ?: throw IOException("This photo can't be read.")
        val focal = focalOf(path, w, h)
        return { corners -> corners.flatSize(w, h, focal).let { (wide, tall) -> tall / wide.toFloat() } }
    }

    private fun flatSize(path: String, photo: Bitmap, orientation: Int, shape: PageShape): Pair<Int, Int> {
        val (w, h) = if (isSideways(orientation)) photo.height to photo.width else photo.width to photo.height
        return shape.corners.flatSize(w, h, focalOf(path, w, h), tolerance = if (shape.bend == null) 0.02f else 0.035f, known = shape.heightForWidth)
    }

    /** Draws a page so that it fills [onto], except for a [margin] on every side. */
    private fun drawFlat(photo: Bitmap, orientation: Int, shape: PageShape, onto: Bitmap, margin: Int) {
        if (shape.bend != null) return drawUnbent(photo, orientation, shape.corners, shape.bend, onto, margin)
        val from = shape.corners.list.map { storedSpot(it, orientation) }
            .flatMap { listOf(it.x * photo.width, it.y * photo.height) }.toFloatArray()
        val start = margin.toFloat()
        val right = onto.width - start
        val bottom = onto.height - start
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(from, 0, floatArrayOf(start, start, right, start, right, bottom, start, bottom), 0, 4)) {
            throw IOException("Those corners don't make a page. Move them and try again.")
        }
        Canvas(onto).drawBitmap(photo, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    /** The same for a bent page, in small pieces that are each as good as flat. */
    private fun drawUnbent(photo: Bitmap, orientation: Int, corners: Corners, bend: PageBend, onto: Bitmap, margin: Int) {
        val view = Perspective(corners)
        val (w, h) = onto.width - 2f * margin to onto.height - 2f * margin
        val places = FloatArray((ACROSS + 1) * (DOWN + 1) * 2)
        val sources = FloatArray(places.size)
        for (row in 0..DOWN) for (column in 0..ACROSS) {
            val x = onto.width * column / ACROSS.toFloat()
            val y = onto.height * row / DOWN.toFloat()
            val from = storedSpot(view.toPhoto(bend.source((x - margin) / w, (y - margin) / h)), orientation)
            val k = (row * (ACROSS + 1) + column) * 2
            places[k] = x
            places[k + 1] = y
            sources[k] = from.x * photo.width
            sources[k + 1] = from.y * photo.height
        }
        val triangles = ShortArray(ACROSS * DOWN * 6)
        var n = 0
        for (row in 0 until DOWN) for (column in 0 until ACROSS) {
            val a = row * (ACROSS + 1) + column
            for (corner in intArrayOf(a, a + 1, a + ACROSS + 1, a + 1, a + ACROSS + 2, a + ACROSS + 1)) triangles[n++] = corner.toShort()
        }
        // Outside the photo there is nothing to see; older phones repeat its edge there.
        val outside = if (Build.VERSION.SDK_INT >= 31) Shader.TileMode.DECAL else Shader.TileMode.CLAMP
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(photo, outside, outside) }
        Canvas(onto).drawVertices(Canvas.VertexMode.TRIANGLES, places.size, places, 0, sources, 0, null, 0, triangles, 0, triangles.size, paint)
    }

    fun findEdges(photoPath: String, corners: Corners): PageEdges? = findEdges(photoPath, PageShape(corners, null))

    /**
     * Where the background shows around a page of a photo, or null if it doesn't. If the photo is a page
     * that was cut out [earlier], there is nothing around it to go by, and only clear cases are found.
     */
    fun findEdges(photoPath: String, shape: PageShape, earlier: Boolean = false): PageEdges? = withMemory {
        val photo = decode(photoPath, maxDim = 1600)
        val orientation = orientationOf(photoPath)
        val (flatW, flatH) = flatSize(photoPath, photo, orientation, shape)
        val scale = EDGE_DIM.toFloat() / max(flatW, flatH)
        val margin = if (earlier) 0 else (EDGE_DIM * 0.09f).roundToInt()
        val view = Bitmap.createBitmap(
            (flatW * scale).roundToInt().coerceAtLeast(1) + 2 * margin,
            (flatH * scale).roundToInt().coerceAtLeast(1) + 2 * margin,
            Bitmap.Config.ARGB_8888,
        )
        drawFlat(photo, orientation, shape, view, margin)
        photo.recycle()
        findEdges(view, margin)
    }

    /** The same for a page that was cut out earlier. Without the photo around it, only clear cases are found. */
    fun findEdges(pagePath: String): PageEdges? = withMemory { findEdges(decode(pagePath, EDGE_DIM), margin = 0) }

    private fun findEdges(view: Bitmap, margin: Int): PageEdges? {
        val pixels = IntArray(view.width * view.height)
        view.getPixels(pixels, 0, view.width, 0, 0, view.width, view.height)
        return EdgeFinder.find(PageView(pixels, view.width, view.height, margin)).also { view.recycle() }
    }

    /** On all cores at once: each takes the next strip that nobody has yet, until there are none left. */
    private fun inStrips(src: Bitmap, steps: List<RowFilter>): Bitmap {
        val (w, h) = src.width to src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val strips = (h + STRIP_ROWS - 1) / STRIP_ROWS
        val next = AtomicInteger()
        IntStream.range(0, min(strips, Runtime.getRuntime().availableProcessors())).parallel().forEach {
            val own = steps.map { it.another() }
            val strip = IntArray(w * STRIP_ROWS)
            while (true) {
                val y = next.getAndIncrement() * STRIP_ROWS
                if (y >= h) break
                val rows = min(STRIP_ROWS, h - y)
                src.getPixels(strip, 0, w, 0, y, w, rows)
                own.forEach { it.cleanRows(strip, y, rows) }
                out.setPixels(strip, 0, w, 0, y, w, rows)
            }
        }
        return out
    }

    /** Running out of memory on a huge picture becomes an ordinary error the screen can show. */
    internal inline fun <T> withMemory(block: () -> T): T = try {
        block()
    } catch (e: OutOfMemoryError) {
        throw IOException("There isn't enough free memory for this picture. Close other apps and try again.", e)
    }

    private const val STRIP_ROWS = 128
    private const val EDGE_DIM = 520
    /** Large enough to tell the letters of small print apart. */
    private const val TEXT_PHOTO_DIM = 2000
    private const val TEXT_DIM = 1400f
    /** Pieces that a bent page is drawn in. */
    private const val ACROSS = 48
    private const val DOWN = 64
}
