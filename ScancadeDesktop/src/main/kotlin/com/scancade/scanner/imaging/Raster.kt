package com.scancade.scanner.imaging

import java.util.stream.IntStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A picture as plain pixels, 0xAARRGGBB row by row: the desktop's stand-in for the phone's
 * android.graphics.Bitmap, so that the phone's own picture code (PageFinder, the filters...) runs unchanged.
 */
class Raster(val width: Int, val height: Int, val pixels: IntArray = IntArray(width * height)) {

    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "A picture needs a size and one value per pixel" }
    }

    /** Reads it one row at a time, as the phone's filters expect. */
    internal val rows: RowReader get() = RowReader { y, row -> System.arraycopy(pixels, y * width, row, 0, width) }

    fun copy(): Raster = Raster(width, height, pixels.copyOf())

    companion object {
        fun filled(width: Int, height: Int, color: Int) = Raster(width, height, IntArray(width * height) { color })
    }
}

internal const val WHITE = 0xFFFFFFFF.toInt()

// ------------------------------------------------------------------ size and turns

/** The same picture with its longer side at most [maxDim]; the picture itself when it is small enough. */
fun Raster.fitting(maxDim: Int): Raster {
    val longest = max(width, height)
    if (longest <= maxDim) return this
    val k = maxDim.toFloat() / longest
    return scaled((width * k).roundToInt().coerceAtLeast(1), (height * k).roundToInt().coerceAtLeast(1))
}

/**
 * The picture at [w] x [h]. Made smaller, every new pixel is the average of the ones it covers, which
 * keeps fine print readable; made larger, it is smoothly in between.
 */
fun Raster.scaled(w: Int, h: Int): Raster {
    if (w == width && h == height) return copy()
    if (w > width || h > height) return stretched(w, h)
    val across = Footprints(width, w)
    val down = Footprints(height, h)
    val out = IntArray(w * h)
    IntStream.range(0, h).parallel().forEach { y ->
        val r = FloatArray(w)
        val g = FloatArray(w)
        val b = FloatArray(w)
        for (k in down.start[y] until down.start[y + 1]) {
            val sy = down.index[k]
            val wy = down.weight[k]
            val base = sy * width
            for (x in 0 until w) {
                var rr = 0f
                var gg = 0f
                var bb = 0f
                for (j in across.start[x] until across.start[x + 1]) {
                    val c = pixels[base + across.index[j]]
                    val wx = across.weight[j]
                    rr += (c shr 16 and 0xFF) * wx
                    gg += (c shr 8 and 0xFF) * wx
                    bb += (c and 0xFF) * wx
                }
                r[x] += rr * wy
                g[x] += gg * wy
                b[x] += bb * wy
            }
        }
        val row = y * w
        for (x in 0 until w) out[row + x] = opaque(r[x], g[x], b[x])
    }
    return Raster(w, h, out)
}

/** Which source pixels each new pixel covers along one side, and how much of each. */
private class Footprints(from: Int, to: Int) {
    val start = IntArray(to + 1)
    val index: IntArray
    val weight: FloatArray

    init {
        val k = from.toDouble() / to
        val indices = ArrayList<Int>(from + to)
        val weights = ArrayList<Float>(from + to)
        for (i in 0 until to) {
            start[i] = indices.size
            val a = i * k
            val b = min(from.toDouble(), (i + 1) * k)
            var s = floor(a).toInt()
            while (s < b) {
                val covered = min(b, s + 1.0) - max(a, s.toDouble())
                if (covered > 1e-9) {
                    indices += s.coerceAtMost(from - 1)
                    weights += (covered / (b - a)).toFloat()
                }
                s++
            }
        }
        start[to] = indices.size
        index = indices.toIntArray()
        weight = weights.toFloatArray()
    }
}

private fun Raster.stretched(w: Int, h: Int): Raster {
    val out = Raster(w, h)
    val kx = width.toFloat() / w
    val ky = height.toFloat() / h
    IntStream.range(0, h).parallel().forEach { y ->
        val sample = FloatArray(4)
        for (x in 0 until w) {
            sampleAt(this, (x + 0.5f) * kx, (y + 0.5f) * ky, sample, clamp = true)
            out.pixels[y * w + x] = opaque(sample[0], sample[1], sample[2])
        }
    }
    return out
}

/**
 * Where the pixels of a picture go when it is turned or mirrored: the first one to place [first] of the new
 * picture, each one to the right of it [right] places further on, and each one below it [down].
 */
internal class Places private constructor(val first: Int, val right: Int, val down: Int) {
    companion object {
        /**
         * For a [w] x [h] picture stored with this EXIF [orientation] (1 to 8), the right way up. Cameras store
         * a photo as the sensor saw it, plus that note on how to turn it; storedSpot in Corners.kt, shared
         * with the phone, says the same for a single spot.
         */
        fun upright(orientation: Int, w: Int, h: Int): Places = when (orientation) {
            2 -> Places(w - 1, -1, w)
            3 -> Places(w * h - 1, -1, -w)
            4 -> Places(w * (h - 1), 1, -w)
            5 -> Places(0, h, 1)
            6 -> Places(h - 1, h, -1)
            7 -> Places(w * h - 1, -h, -1)
            8 -> Places(h * (w - 1), -h, 1)
            else -> Places(0, 1, w)
        }
    }
}

/** The picture turned to the right, [quarters] times. */
fun Raster.turned(quarters: Int): Raster {
    val orientation = when (quarters.mod(4)) {
        0 -> return copy()
        1 -> 6
        2 -> 3
        else -> 8
    }
    val places = Places.upright(orientation, width, height)
    val out = IntArray(pixels.size)
    for (y in 0 until height) {
        var to = places.first + y * places.down
        for (x in 0 until width) {
            out[to] = pixels[y * width + x]
            to += places.right
        }
    }
    return if (isSideways(orientation)) Raster(height, width, out) else Raster(width, height, out)
}

/** A see-through colour as it looks on white paper. */
internal fun onWhite(c: Int): Int {
    val a = (c ushr 24) / 255f
    val paper = 255 * (1 - a)
    return opaque((c shr 16 and 0xFF) * a + paper, (c shr 8 and 0xFF) * a + paper, (c and 0xFF) * a + paper)
}

// ------------------------------------------------------------------ cutting a page out of a photo

/**
 * Draws [photo] onto [onto] the way the phone's Canvas does: each pixel of [onto] shows what [source] says is
 * there in the photo (in its pixels, or false for nothing), smoothly sampled. Where it shows nothing, or
 * falls outside the photo, [onto] keeps what it had; along the photo's edge the two are blended.
 */
internal fun drawMapped(photo: Raster, onto: Raster, source: (x: Float, y: Float, out: FloatArray) -> Boolean) {
    IntStream.range(0, onto.height).parallel().forEach { y ->
        val at = FloatArray(2)
        val sample = FloatArray(4)
        for (x in 0 until onto.width) {
            if (!source(x + 0.5f, y + 0.5f, at)) continue
            sampleAt(photo, at[0], at[1], sample, clamp = false)
            val cover = sample[3]
            if (cover <= 0.002f) continue
            val i = y * onto.width + x
            val under = onto.pixels[i]
            val underAlpha = (under ushr 24) / 255f
            if (cover >= 0.998f || underAlpha <= 0f) {
                // Nothing to blend with: the colour as it is, as much as it covers.
                val k = 1 / cover
                onto.pixels[i] = argb(if (underAlpha <= 0f) cover else 1f, sample[0] * k, sample[1] * k, sample[2] * k)
            } else {
                val rest = (1 - cover) * underAlpha
                val alpha = cover + rest
                onto.pixels[i] = argb(
                    alpha,
                    (sample[0] + (under shr 16 and 0xFF) * rest) / alpha,
                    (sample[1] + (under shr 8 and 0xFF) * rest) / alpha,
                    (sample[2] + (under and 0xFF) * rest) / alpha,
                )
            }
        }
    }
}

/**
 * The photo's colour at [fx], [fy] (in pixels, centres at half pixels), mixed from the four nearest
 * pixels: red, green and blue already weighed by how much of the photo is there, then that share.
 * Outside the photo there is nothing, unless [clamp] repeats its edge.
 */
private fun sampleAt(photo: Raster, fx: Float, fy: Float, out: FloatArray, clamp: Boolean) {
    val x = fx - 0.5f
    val y = fy - 0.5f
    val x0 = floor(x).toInt()
    val y0 = floor(y).toInt()
    val tx = x - x0
    val ty = y - y0
    var r = 0f
    var g = 0f
    var b = 0f
    var cover = 0f
    for (dy in 0..1) {
        var sy = y0 + dy
        val wy = if (dy == 0) 1 - ty else ty
        if (wy == 0f) continue
        if (sy < 0 || sy >= photo.height) {
            if (!clamp) continue
            sy = sy.coerceIn(0, photo.height - 1)
        }
        for (dx in 0..1) {
            var sx = x0 + dx
            val w = wy * (if (dx == 0) 1 - tx else tx)
            if (w == 0f) continue
            if (sx < 0 || sx >= photo.width) {
                if (!clamp) continue
                sx = sx.coerceIn(0, photo.width - 1)
            }
            val c = photo.pixels[sy * photo.width + sx]
            r += (c shr 16 and 0xFF) * w
            g += (c shr 8 and 0xFF) * w
            b += (c and 0xFF) * w
            cover += w
        }
    }
    out[0] = r
    out[1] = g
    out[2] = b
    out[3] = cover
}

/**
 * A perspective that takes the unit square onto the four [corners] (clockwise from the top left): the same
 * sums as Perspective in PageBend.kt, kept here as numbers so that millions of pixels need no objects.
 */
internal class SquareTo(corners: List<Spot>) {
    private val m: DoubleArray

    init {
        val (a, b, c, d) = corners
        val dx1 = (b.x - c.x).toDouble()
        val dy1 = (b.y - c.y).toDouble()
        val dx2 = (d.x - c.x).toDouble()
        val dy2 = (d.y - c.y).toDouble()
        val sx = (a.x - b.x + c.x - d.x).toDouble()
        val sy = (a.y - b.y + c.y - d.y).toDouble()
        val whole = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / whole
        val h = (dx1 * sy - sx * dy1) / whole
        m = doubleArrayOf(
            b.x - a.x + g * b.x, d.x - a.x + h * d.x, a.x.toDouble(),
            b.y - a.y + g * b.y, d.y - a.y + h * d.y, a.y.toDouble(),
            g, h, 1.0,
        )
    }

    val isUsable: Boolean get() = m.all { it.isFinite() }

    /** Where [u], [v] of the square goes; false when it falls behind the camera, where nothing can be seen. */
    fun map(u: Float, v: Float, out: FloatArray): Boolean {
        val z = m[6] * u + m[7] * v + m[8]
        if (z <= 1e-9) return false
        out[0] = ((m[0] * u + m[1] * v + m[2]) / z).toFloat()
        out[1] = ((m[3] * u + m[4] * v + m[5]) / z).toFloat()
        return true
    }
}

/**
 * The bent-page way: a grid of where each crossing of [onto] comes from in the photo, in photo pixels, and
 * within each cell two triangles, each drawn as flat, like the phone's Canvas.drawVertices.
 */
internal class TriangleGrid(private val across: Int, private val down: Int, private val width: Int, private val height: Int, private val sources: FloatArray) {

    fun map(x: Float, y: Float, out: FloatArray): Boolean {
        val cellW = width / across.toFloat()
        val cellH = height / down.toFloat()
        val column = (x / cellW).toInt().coerceIn(0, across - 1)
        val row = (y / cellH).toInt().coerceIn(0, down - 1)
        val fx = x / cellW - column
        val fy = y / cellH - row
        val tl = (row * (across + 1) + column) * 2
        val tr = tl + 2
        val bl = tl + (across + 1) * 2
        val br = bl + 2
        if (fx + fy <= 1f) {
            out[0] = sources[tl] + fx * (sources[tr] - sources[tl]) + fy * (sources[bl] - sources[tl])
            out[1] = sources[tl + 1] + fx * (sources[tr + 1] - sources[tl + 1]) + fy * (sources[bl + 1] - sources[tl + 1])
        } else {
            out[0] = sources[br] + (1 - fx) * (sources[bl] - sources[br]) + (1 - fy) * (sources[tr] - sources[br])
            out[1] = sources[br + 1] + (1 - fx) * (sources[bl + 1] - sources[br + 1]) + (1 - fy) * (sources[tr + 1] - sources[br + 1])
        }
        return out[0].isFinite() && out[1].isFinite()
    }
}

// ------------------------------------------------------------------ colours

private fun channel(v: Float): Int = v.roundToInt().coerceIn(0, 255)

internal fun opaque(r: Float, g: Float, b: Float): Int = (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)

private fun argb(a: Float, r: Float, g: Float, b: Float): Int =
    ((a * 255).roundToInt().coerceIn(0, 255) shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
