package com.scancade.scanner.imaging

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.BufferUtil
import java.io.IOException
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.stream.IntStream
import kotlin.math.max

/** Reading and writing picture files with Skia, which comes with the desktop app's windows. */
object PictureFiles {

    /** What the file chooser offers; Skia reads all of them. */
    val EXTENSIONS = listOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

    fun isPicture(path: Path): Boolean = path.fileName.toString().substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** The pixels of a picture file the right way up, at full size, on white where it is see-through. */
    fun read(path: Path): Raster = read(readBytes(path), path.fileName.toString())

    /**
     * The same for the screen, where not every pixel is needed: a JPG is read at a part of its size, with its longer
     * side still at least [atLeast]. A photo from a phone then takes a quarter of the memory, or even less.
     */
    fun read(path: Path, atLeast: Int): Raster = read(readBytes(path), path.fileName.toString(), atLeast)

    fun read(bytes: ByteArray, name: String, atLeast: Int = Int.MAX_VALUE): Raster {
        val codec = open(bytes, name)
        try {
            if (codec.width.toLong() * codec.height > MOST_PIXELS) throw IOException("\"$name\" is too large to open.")
            val decoded = eighthsOf(codec, atLeast) ?: decode(codec, name)
            try {
                return decoded.toRaster(codec.encodedOrigin.ordinal)
            } finally {
                decoded.close()
            }
        } finally {
            codec.close()
        }
    }

    /**
     * A picture for a list of many, the right way up, with its longer side at most [maxDim]; null if it would take too
     * much memory. A JPG is read at an eighth of its size or a few of them, which is many times faster than all of it.
     */
    fun small(bytes: ByteArray, name: String, maxDim: Int): Raster? {
        val codec = open(bytes, name)
        try {
            val decoded = eighthsOf(codec, maxDim) ?: if (codec.width.toLong() * codec.height > MOST_FOR_SMALL) return null else decode(codec, name)
            try {
                return decoded.toRaster(codec.encodedOrigin.ordinal).fitting(maxDim)
            } finally {
                decoded.close()
            }
        } finally {
            codec.close()
        }
    }

    /** A JPG at as few eighths of its size as still make it [atLeast] long; null if that takes all of it. */
    private fun eighthsOf(codec: Codec, atLeast: Int): Bitmap? {
        if (codec.encodedImageFormat != EncodedImageFormat.JPEG) return null
        val eighths = (1..7).firstOrNull { max(codec.width, codec.height).toLong() * it / 8 >= atLeast } ?: return null
        fun part(length: Int) = ((length.toLong() * eighths + 7) / 8).toInt()
        val bitmap = Bitmap()
        val wanted = ImageInfo(part(codec.width), part(codec.height), ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB)
        if (bitmap.allocPixels(wanted) && runCatching { codec.readPixels(bitmap) }.isSuccess) return bitmap
        bitmap.close()
        return null
    }

    /** A picture that may be see-through, exactly as it is stored; null if there is none. */
    internal fun seeThrough(path: Path): Pixels? {
        if (!Files.isRegularFile(path)) return null
        val codec = runCatching { open(readBytes(path), path.fileName.toString()) }.getOrNull() ?: return null
        try {
            val bitmap = decode(codec, path.fileName.toString())
            try {
                val picture = Pixels(bitmap.width, bitmap.height)
                val from = pixelsOf(bitmap)
                for (y in 0 until picture.h) from.position(y * (bitmap.rowBytes / 4)).get(picture.argb, y * picture.w, picture.w)
                return picture
            } finally {
                bitmap.close()
            }
        } catch (e: IOException) {
            return null
        } finally {
            codec.close()
        }
    }

    /** The picture as stored, in sRGB, which is what the filters and screens expect. */
    private fun decode(codec: Codec, name: String): Bitmap {
        val wanted = ImageInfo(codec.width, codec.height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB)
        val straight = Bitmap()
        if (straight.allocPixels(wanted) && runCatching { codec.readPixels(straight) }.isSuccess) return straight
        straight.close()
        // A kind of colour that can't be read as sRGB in one go: its own colours first, then sRGB.
        val own = Bitmap()
        try {
            if (!own.allocPixels(codec.imageInfo)) throw IOException("\"$name\" is too large to open.")
            try {
                codec.readPixels(own)
            } catch (e: RuntimeException) {
                throw IOException("\"$name\" can't be read to the end. It may be damaged.", e)
            }
            val rowBytes = codec.width * 4
            return Bitmap().apply { installPixels(wanted, own.readPixels(wanted, rowBytes, 0, 0) ?: throw unreadable(name), rowBytes) }
        } finally {
            own.close()
        }
    }

    /** Copies the pixels out of Skia's memory row by row, turned the right way up and laid on white on the way. */
    private fun Bitmap.toRaster(orientation: Int): Raster {
        val (w, h) = width to height
        val stored = pixelsOf(this)
        val rowLength = rowBytes / 4
        val out = IntArray(w * h)
        val places = Places.upright(orientation, w, h)
        IntStream.range(0, h).parallel().forEach { y ->
            val row = IntArray(w)
            stored.duplicate().position(y * rowLength).get(row)
            var to = places.first + y * places.down
            for (c in row) {
                out[to] = if (c ushr 24 == 0xFF) c else onWhite(c)
                to += places.right
            }
        }
        return if (isSideways(orientation)) Raster(h, w, out) else Raster(w, h, out)
    }

    /** Width and height the right way up, without reading the pixels; null if it isn't a picture Scancade can read. */
    fun sizeOf(path: Path): Pair<Int, Int>? {
        fun size(bytes: ByteArray): Pair<Int, Int>? = runCatching {
            val codec = open(bytes, path.fileName.toString())
            try {
                if (codec.encodedOrigin.swapsWidthHeight()) codec.height to codec.width else codec.width to codec.height
            } finally {
                codec.close()
            }
        }.getOrNull()
        // The size stands at the start of the file. Only if it isn't found there is all of it read.
        return runCatching { size(Files.newInputStream(path).use { it.readNBytes(HEADER_BYTES) }) ?: size(readBytes(path)) }.getOrNull()
    }

    fun jpeg(picture: Raster, quality: Int = 90): ByteArray = encoded(picture, EncodedImageFormat.JPEG, quality)

    /** Keeps every pixel as it is, in a much larger file. */
    fun png(picture: Raster): ByteArray = encoded(picture, EncodedImageFormat.PNG, 100)

    private fun encoded(picture: Raster, format: EncodedImageFormat, quality: Int): ByteArray {
        val bitmap = bitmapOf(picture)
        try {
            // Shares the bitmap's pixels.
            val image = Image.makeFromBitmap(bitmap)
            try {
                val data = image.encodeToData(format, quality) ?: throw IOException("The page could not be made into a picture.")
                try {
                    return data.bytes
                } finally {
                    data.close()
                }
            } finally {
                image.close()
            }
        } finally {
            bitmap.close()
        }
    }

    /** A copy of [picture] in Skia's own memory, to draw or to save. */
    fun bitmapOf(picture: Raster): Bitmap {
        val (width, height) = picture.width to picture.height
        val bitmap = Bitmap()
        if (!bitmap.allocPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB))) {
            bitmap.close()
            throw IOException("There isn't enough free memory for this picture. Close other programs and try again.")
        }
        return bitmap.apply { show(picture.pixels) }.setImmutable()
    }

    /** Puts other pixels, as many as it has, into a bitmap that isn't finished yet. */
    fun Bitmap.show(pixels: IntArray) {
        val into = pixelsOf(this)
        val rowLength = rowBytes / 4
        for (y in 0 until height) into.position(y * rowLength).put(pixels, y * width, width)
        notifyPixelsChanged()
    }

    /** Skia's memory itself, not a copy: only while [bitmap] is open. */
    private fun pixelsOf(bitmap: Bitmap): IntBuffer {
        val pixmap = bitmap.peekPixels() ?: throw IOException("The picture has no pixels.")
        return BufferUtil.getByteBufferFromPointer(pixmap.addr, bitmap.height * bitmap.rowBytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
    }

    fun isPng(bytes: ByteArray): Boolean = bytes.size > PNG_START.size && PNG_START.indices.all { bytes[it] == PNG_START[it] }

    /** How many colours a JPG is stored in: 1 for shades of grey, 3 as usual, 4 for a printer's inks; 0 if it isn't a JPG. */
    fun jpegChannels(bytes: ByteArray): Int {
        fun at(i: Int) = bytes[i].toInt() and 0xFF
        if (bytes.size < 4 || at(0) != 0xFF || at(1) != 0xD8) return 0
        var i = 2
        while (i + 9 < bytes.size && at(i) == 0xFF) {
            val marker = at(i + 1)
            when (marker) {
                0xFF -> { i++; continue } // Filling between two parts.
                0x01, in 0xD0..0xD8 -> { i += 2; continue }
                0xD9, 0xDA -> return 0
            }
            // The part that says how large the picture is (C4, C8 and CC are something else).
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) return at(i + 9)
            i += 2 + ((at(i + 2) shl 8) or at(i + 3))
        }
        return 0
    }

    /** Saves completely or not at all: a half-written file (a full disk) is removed and reported. */
    fun save(picture: Raster, file: Path, quality: Int = 90) = writeWhole(file, jpeg(picture, quality))

    fun writeWhole(file: Path, bytes: ByteArray) {
        val part = file.resolveSibling(".${file.fileName}.part")
        try {
            Files.write(part, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE, StandardOpenOption.SYNC)
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            Files.deleteIfExists(part)
            throw e
        }
    }

    private fun open(bytes: ByteArray, name: String): Codec = try {
        // The codec keeps the bytes for as long as it needs them.
        val data = Data.makeFromBytes(bytes)
        try {
            Codec.makeFromData(data)
        } finally {
            data.close()
        }
    } catch (e: Exception) {
        throw unreadable(name)
    }

    private fun unreadable(name: String) =
        IOException("\"$name\" can't be opened as a picture. Scancade opens JPG, PNG, WEBP, BMP and GIF pictures.")

    private fun readBytes(path: Path): ByteArray = try {
        Files.readAllBytes(path)
    } catch (e: java.nio.file.NoSuchFileException) {
        throw IOException("\"${path.fileName}\" isn't there any more. It may have been moved or deleted.")
    }

    /** As many as fit in one block of memory, 4 bytes each. */
    private const val MOST_PIXELS = Int.MAX_VALUE / 4L
    private const val HEADER_BYTES = 256 * 1024
    private const val MOST_FOR_SMALL = 24_000_000L
    private val PNG_START = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
}

/**
 * The two notes in a photo's EXIF block that the page code uses. Only the few bytes needed are read:
 * the orientation (1 to 8) and the focal length as if for 35 mm film (0 when unknown).
 */
object Exif {

    /** [orientationAt] is where in the file the orientation stands, or -1. */
    class Notes(val orientation: Int, val film35: Int, internal val orientationAt: Int = -1, internal val little: Boolean = false)

    fun read(path: Path): Notes = runCatching { Files.newInputStream(path).use { read(it.readNBytes(256 * 1024)) } }.getOrDefault(NONE)

    fun read(bytes: ByteArray): Notes = runCatching { parse(bytes) }.getOrNull() ?: NONE

    /** The same photo without its note on how to turn it, for where that note doesn't count. */
    fun withoutTurn(bytes: ByteArray): ByteArray {
        val notes = read(bytes)
        if (notes.orientation == 1 || notes.orientationAt < 0) return bytes
        return bytes.copyOf().also {
            it[notes.orientationAt] = if (notes.little) 1 else 0
            it[notes.orientationAt + 1] = if (notes.little) 0 else 1
        }
    }

    private val NONE = Notes(1, 0)

    private fun parse(b: ByteArray): Notes? {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return null
        var at = 2
        while (at + 4 <= b.size) {
            if (b[at] != 0xFF.toByte()) return null
            val marker = b[at + 1].toInt() and 0xFF
            if (marker == 0xD8 || marker in 0xD0..0xD7 || marker == 0x01) { at += 2; continue }
            if (marker == 0xDA || marker == 0xD9) return null
            val length = ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
            val start = at + 4
            if (marker == 0xE1 && start + 6 <= b.size && String(b, start, 4, Charsets.ISO_8859_1) == "Exif") {
                return tiff(b, start + 6, minOf(b.size, at + 2 + length))
            }
            at += 2 + length
        }
        return null
    }

    private fun tiff(b: ByteArray, base: Int, end: Int): Notes? {
        val little = when (String(b, base, 2, Charsets.ISO_8859_1)) {
            "II" -> true
            "MM" -> false
            else -> return null
        }
        fun u16(p: Int): Int {
            if (p < base || p + 2 > end) throw IndexOutOfBoundsException()
            val x = b[p].toInt() and 0xFF
            val y = b[p + 1].toInt() and 0xFF
            return if (little) x or (y shl 8) else (x shl 8) or y
        }
        fun u32(p: Int): Long = if (little) (u16(p).toLong() or (u16(p + 2).toLong() shl 16)) else ((u16(p).toLong() shl 16) or u16(p + 2).toLong())
        var orientation = 1
        var orientationAt = -1
        var film = 0
        fun entries(ifd: Int, each: (tag: Int, entry: Int) -> Unit) {
            val count = u16(base + ifd)
            for (i in 0 until count) {
                val entry = base + ifd + 2 + i * 12
                each(u16(entry), entry)
            }
        }
        var exifIfd = -1L
        entries(u32(base + 4).toInt()) { tag, entry ->
            when (tag) {
                0x0112 -> {
                    orientation = u16(entry + 8)
                    orientationAt = entry + 8
                }
                0x8769 -> exifIfd = u32(entry + 8)
            }
        }
        if (exifIfd > 0) entries(exifIfd.toInt()) { tag, entry -> if (tag == 0xA405) film = u16(entry + 8) }
        return Notes(orientation.takeIf { it in 1..8 } ?: 1, film, orientationAt, little)
    }
}

/**
 * The pictures being edited, at the sizes the screen and the page finder work with, so that moving a corner
 * doesn't read and decode the photo again. A photo at its full size is by far the largest thing in memory, so
 * it is never kept: all the smaller sizes are made from it at once, and only one photo is read at a time.
 * Newest first; the oldest go when they would take more than [budget] pixels.
 */
internal class PictureCache(private val sizes: List<Int>, private val budget: Long = 16_000_000L) {

    private data class Key(val path: Path, val modified: Long, val length: Long, val maxDim: Int)

    private val pictures = LinkedHashMap<Key, Raster>(16, 0.75f, true)
    private val reading = Any()
    /** Goes up when everything is forgotten: what was still being read then must not come back. */
    private var cleared = 0

    /**
     * The picture with its longer side at most [maxDim], or at its full size when that is null. [read] is told how long
     * the longer side has to be at least; more isn't looked at.
     */
    fun get(path: Path, maxDim: Int?, read: (atLeast: Int) -> Raster): Raster {
        val absolute = path.toAbsolutePath().normalize()
        val modified = runCatching { Files.getLastModifiedTime(absolute).toMillis() }.getOrDefault(0L)
        val length = runCatching { Files.size(absolute) }.getOrDefault(0L)
        fun key(dim: Int) = Key(absolute, modified, length, dim)
        fun kept(): Raster? = synchronized(this) {
            if (maxDim != null) return@synchronized pictures[key(maxDim)]
            // A picture smaller than the largest size it is kept at is there in full.
            pictures[key(sizes.max())]?.takeIf { max(it.width, it.height) < sizes.max() }
        }
        kept()?.let { return it }
        synchronized(reading) {
            // Another page of the same photo may have read it meanwhile.
            kept()?.let { return it }
            val before = synchronized(this) { cleared }
            val full = read(if (maxDim == null) Int.MAX_VALUE else max(maxDim, sizes.max()))
            if (maxDim == null) return full
            val made = (sizes + maxDim).distinct().associateWith(full::fitting)
            synchronized(this) {
                if (cleared == before) {
                    made.forEach { (dim, picture) -> pictures[key(dim)] = picture }
                    trim()
                }
            }
            return made.getValue(maxDim)
        }
    }

    /** The same picture can stand here at several sizes, when it is smaller than all of them; it counts once. */
    private fun trim() {
        fun total(): Long = pictures.values.toCollection(java.util.Collections.newSetFromMap(java.util.IdentityHashMap())).sumOf { it.pixels.size.toLong() }
        val oldest = pictures.keys.toList().iterator()
        while (pictures.size > 1 && total() > budget && oldest.hasNext()) pictures.remove(oldest.next())
    }

    fun clear() = synchronized(this) {
        cleared++
        pictures.clear()
    }
}
