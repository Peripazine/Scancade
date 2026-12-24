package com.scancade.scanner.desktop.windows

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.idphoto.Eyes
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.imaging.fitting
import com.scancade.scanner.imaging.scaled
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.smart.Readings
import com.sun.jna.Memory
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Reads the text in a picture. */
fun interface PageReader {
    fun read(picture: Raster): List<OcrLine>
}

/**
 * Reads a picture twice: as it is, and with even light and letters large enough to be read well. Windows doesn't say
 * how sure it is of a word, so what the clean picture shows counts, and the first reading only adds what is missing there.
 */
class CarefulReader(private val reader: PageReader) : PageReader {
    override fun read(picture: Raster): List<OcrLine> {
        val plain = reader.read(picture)
        // Whatever goes wrong with the second look, there is the first.
        return try {
            Readings.joined(readCleaner(picture, Readings.enlargement(plain, picture.width, picture.height)), plain)
        } catch (e: Exception) {
            plain
        } catch (e: OutOfMemoryError) {
            plain
        }
    }

    private fun readCleaner(picture: Raster, larger: Float): List<OcrLine> {
        val shown = if (larger <= 1f) picture else ImageProcessor.withMemory { picture.scaled((picture.width * larger).roundToInt(), (picture.height * larger).roundToInt()) }
        val (sx, sy) = picture.width.toFloat() / shown.width to picture.height.toFloat() / shown.height
        return reader.read(ImageProcessor.applyFilter(shown, PageFilter.MAGIC)).map { line -> OcrLine(line.words.map { it.scaled(sx, sy) }) }
    }
}

/** The eyes of the person in an upright photo, or null if no face is seen. */
fun interface FaceFinder {
    fun find(photo: Raster): Eyes?
}

/**
 * The text and face recognition that is part of Windows 10 and 11 itself: it works offline and adds nothing to
 * Scancade. All of it runs on one thread, which Windows wants to know about once.
 */
object WindowsRecognition {

    private val thread = Executors.newSingleThreadExecutor { job -> Thread({ WinRt.start(); job.run() }, "scancade-recognition").apply { isDaemon = true } }

    private fun <T> there(work: () -> T): T = try {
        thread.submit(Callable(work)).get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    // ------------------------------------------------------------------ text

    /** Null where Windows can't read text: before Windows 10, or without a language that it can read. */
    val text: PageReader? by lazy { if (isWindows && runCatching { there(::reader).close() }.isSuccess) CarefulReader(::readText) else null }

    /** The languages of the user first; without one of those, any that is installed. */
    private fun reader(): Com = WinRt.factory("Windows.Media.Ocr.OcrEngine", "5bffa85a-3384-3540-9940-699120d428a8").use { engines ->
        engines.getOrNull(10) ?: engines.get(7).use { languages ->
            if (languages.int(7) == 0) throw WindowsError(Com.NOTHING_THERE)
            languages.get(6, 0).use { engines.get(9, it) }
        }
    }

    private fun readText(picture: Raster): List<OcrLine> = there {
        val shown = picture.fitting(MOST_PIXELS)
        val k = picture.width / shown.width.toFloat()
        Memory(shown.pixels.size * 4L).use { data ->
            data.write(0, shown.pixels, 0, shown.pixels.size)
            val place = Memory(16)
            WinRt.bitmap(data, BGRA, shown.width, shown.height).use { bitmap ->
                reader().use { reader -> WinRt.await(reader.get(6, bitmap)) }.use { result ->
                    result.get(6).use { lines ->
                        WinRt.each(lines) { line ->
                            line.get(6).use { words ->
                                WinRt.each(words) { word ->
                                    word.run(6, place)
                                    val (x, y, w, h) = place.getFloatArray(0, 4)
                                    OcrWord(WinRt.text(word, 7), Box(x * k, y * k, (x + w) * k, (y + h) * k))
                                }
                            }
                        }
                    }
                }
            }
        }.filter { it.isNotEmpty() }.map { OcrLine(joined(it)) }
    }

    /**
     * There is so much room after a "1" that Windows often sees a space there, and then takes it for an "I":
     * "1 2/18/2026" and "I ,245.50" are one number each. A real space is wider than that.
     */
    internal fun joined(words: List<OcrWord>): List<OcrWord> {
        val made = mutableListOf<OcrWord>()
        for (word in words) {
            val before = made.lastOrNull()
            val gap = if (before == null) Float.MAX_VALUE else (word.box.left - before.box.right) / minOf(word.box.height, before.box.height).coerceAtLeast(1f)
            val most = if (word.text[0] in ".,") 0.75f else 0.4f
            if (before != null && gap < most && numberStart.matches(before.text) && numberRest.matches(word.text)) {
                val (a, b) = before.box to word.box
                made[made.lastIndex] = OcrWord(before.text + word.text, Box(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)), minOf(before.sure, word.sure))
            } else made += word
        }
        return made.map { if (oneAsLetter.matches(it.text)) OcrWord("1" + it.text.drop(1), it.box, it.sure) else it }
    }

    private val numberStart = Regex("""[\dIl|]|\d[\d.,/-]*""")
    private val numberRest = Regex("""[\d.,/-]*\d[\d.,/-]*""")
    private val oneAsLetter = Regex("""[Il|]\d*[.,/]\d[\d.,/-]*""")

    // ------------------------------------------------------------------ faces

    val faces = FaceFinder { photo -> if (isWindows) runCatching { there { findFace(photo) } }.getOrNull() else null }

    private fun findFace(photo: Raster): Eyes? {
        val small = photo.fitting(FACE_DIM)
        val grey = ByteArray(small.pixels.size) { i ->
            val c = small.pixels[i]
            ((((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 151 + (c and 0xFF) * 28) shr 8).toByte()
        }
        return Memory(grey.size.toLong()).use { data ->
            data.write(0, grey, 0, grey.size)
            val place = Memory(16)
            WinRt.bitmap(data, GREY, small.width, small.height).use { bitmap ->
                WinRt.await(WinRt.factory("Windows.Media.FaceAnalysis.FaceDetector", "bc042d67-9047-33f6-881b-6746c1b218b8").use { it.get(6) }).use { detector ->
                    WinRt.await(detector.get(6, bitmap)).use { faces ->
                        // Someone in the background is smaller.
                        val (x, y, w, h) = WinRt.each(faces) { face -> face.run(6, place); place.getIntArray(0, 4) }.maxByOrNull { it[2] } ?: return@use null
                        eyesIn(x.toFloat() / small.width, y.toFloat() / small.height, w.toFloat() / small.width, h.toFloat() / small.height)
                    }
                }
            }
        }
    }

    /** Windows marks a square around the face, from the forehead to the chin; the eyes are always at the same place in it. */
    internal fun eyesIn(x: Float, y: Float, w: Float, h: Float) = Eyes(Spot(x + w / 2, y + h * EYES_DOWN), w * EYES_APART)

    private const val EYES_DOWN = 0.38f
    private const val EYES_APART = 0.42f

    private const val BGRA = 87
    private const val GREY = 62
    /** Windows reads pictures of up to 10000 pixels; more than this only takes longer. */
    private const val MOST_PIXELS = 4000
    private const val FACE_DIM = 800
}
