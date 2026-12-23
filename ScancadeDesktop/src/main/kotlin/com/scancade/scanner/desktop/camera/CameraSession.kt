package com.scancade.scanner.desktop.camera

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.scancade.scanner.desktop.Memory
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PictureFiles.show
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.ui.capture.PageWatcher
import com.scancade.scanner.ui.capture.SeenPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.io.Closeable
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/** What the camera sees right now, small enough for the screen. */
class LivePicture(val image: ImageBitmap, val number: Long)

sealed interface CameraState {
    data object Starting : CameraState
    /** On, with pictures of this shape. */
    data class On(val width: Int, val height: Int) : CameraState
    /** This computer has none, or it isn't plugged in yet. */
    data object None : CameraState
    data class Failed(val reason: String, val notAllowed: Boolean) : CameraState
}

/**
 * The camera behind an open camera screen. It uses the [preferred] one, or the first there is, and goes on with
 * another when that one is unplugged; a problem such as another program using it is over as soon as it is solved.
 * The camera itself is only ever touched by a thread of its own. All the rest can be called from any thread.
 */
internal class CameraSession(
    private val cameras: Cameras,
    @Volatile private var preferred: String? = null,
    /** Whether to look for the page in what the camera sees. */
    watching: Boolean = false,
    /** How often to look for cameras that were plugged in, and to try again one that doesn't work. */
    private val lookAgainMs: Long = 2_000,
) : Closeable {

    private val _list = MutableStateFlow<List<CameraInfo>?>(null)
    /** Null until they have been looked for. */
    val list: StateFlow<List<CameraInfo>?> = _list.asStateFlow()

    private val _used = MutableStateFlow<CameraInfo?>(null)
    val used: StateFlow<CameraInfo?> = _used.asStateFlow()

    private val _state = MutableStateFlow<CameraState>(CameraState.Starting)
    val state: StateFlow<CameraState> = _state.asStateFlow()

    private val _picture = MutableStateFlow<LivePicture?>(null)
    val picture: StateFlow<LivePicture?> = _picture.asStateFlow()

    private val _page = MutableStateFlow<SeenPage?>(null)
    /** Where the page is, if it is looked for and seen. */
    val page: StateFlow<SeenPage?> = _page.asStateFlow()

    private val lock = Object()
    @Volatile private var closed = false
    @Volatile private var listProblem: CameraState.Failed? = null
    @Volatile private var taking: Taking? = null
    @Volatile private var drawn = 0L
    @Volatile private var watcher: PageWatcher? = if (watching) PageWatcher() else null

    /** One photo being taken: the sharpest of a few pictures, because a hand or the focus moves. */
    private class Taking {
        val result = CompletableDeferred<Raster>()
        var best: IntArray? = null
        var sharpness = -1L
        var seen = 0
    }

    /** Work that is shared out from one of its threads stays on them, so that the window always has processor cores left. */
    private val looking = ForkJoinPool(2)
    private val isLooking = AtomicBoolean()
    @Volatile private var restUntil = 0L

    // Last, because the threads use all of the above.
    init {
        thread("scancade-cameras", ::keepLooking)
        thread("scancade-camera", ::work)
    }

    private fun thread(name: String, work: () -> Unit) = Thread(work, name).apply { isDaemon = true }.start()

    private fun pause(ms: Long) = synchronized(lock) { if (!closed) lock.wait(ms) }
    private fun wake() = synchronized(lock) { lock.notifyAll() }

    fun choose(camera: CameraInfo) {
        preferred = camera.id
        wake()
    }

    fun watch(on: Boolean) {
        if (on == (watcher != null)) return
        watcher = if (on) PageWatcher() else null
        if (!on) _page.value = null
    }

    /** The window has drawn this picture. Without that no newer ones are made: a busy or hidden window gets fewer. */
    fun drawn(picture: LivePicture) {
        drawn = picture.number
    }

    /** Takes a photo into [file], a JPG as large as the camera's pictures are. */
    suspend fun take(file: Path) {
        val mine = Taking()
        synchronized(lock) {
            if (taking != null || _state.value !is CameraState.On) throw IOException("The camera isn't ready yet. Try again in a moment.")
            taking = mine
        }
        try {
            val photo = withTimeout(PATIENCE_MS) { mine.result.await() }
            withContext(Dispatchers.IO) { ImageProcessor.save(photo, file, JPEG_QUALITY) }
        } catch (e: TimeoutCancellationException) {
            throw CameraProblem.NoPicture()
        } finally {
            if (taking === mine) taking = null
        }
    }

    override fun close() {
        closed = true
        wake()
        looking.shutdown()
    }

    // ------------------------------------------------------------------ which camera

    private fun keepLooking() {
        while (!closed) {
            val found = try {
                cameras.list().also { listProblem = null }
            } catch (e: Exception) {
                listProblem = failed(e)
                emptyList()
            }
            val changed = _list.value != found
            _list.value = found
            if (changed) wake()
            pause(lookAgainMs)
        }
    }

    private fun wanted(): CameraInfo? = _list.value.orEmpty().let { list -> list.firstOrNull { it.id == preferred } ?: list.firstOrNull() }

    private fun work() {
        /** One that didn't work isn't shown as starting each time it is tried again. */
        var broken: String? = null
        while (!closed) {
            val camera = wanted()
            if (camera == null) {
                _used.value = null
                if (_list.value != null) _state.value = listProblem ?: CameraState.None
                broken = null
                pause(lookAgainMs)
                continue
            }
            _used.value = camera
            if (broken != camera.id) _state.value = CameraState.Starting
            try {
                cameras.open(camera).use { show(it, camera) }
                broken = null
            } catch (e: Throwable) {
                if (closed) break
                broken = camera.id
                _state.value = failed(e)
                pause(lookAgainMs)
            } finally {
                _picture.value = null
                _page.value = null
                val cause = CameraProblem.Unplugged()
                synchronized(lock) { taking.also { taking = null } }?.result?.completeExceptionally(cause)
            }
        }
        Memory.freeSoon(deep = true)
    }

    private fun failed(e: Throwable) = CameraState.Failed(
        when (e) {
            is CameraProblem -> e.message!!
            is OutOfMemoryError -> "There isn't enough free memory for the camera. Close other programs."
            else -> "The camera couldn't be started (${e.message ?: e.javaClass.simpleName}). Unplug it and plug it in again, or restart the computer."
        },
        notAllowed = e is CameraProblem.NotAllowed,
    )

    // ------------------------------------------------------------------ its pictures

    private fun show(frames: Frames, camera: CameraInfo) {
        val (w, h) = frames.width to frames.height
        var pixels = IntArray(w * h)
        val k = (max(w, h) + SCREEN_DIM - 1) / SCREEN_DIM
        val (sw, sh) = max(1, w / k) to max(1, h / k)
        val small = IntArray(sw * sh)
        // One is on the screen, one is being drawn there, and one is filled.
        val bitmaps = List(3) { Bitmap().apply { allocPixels(ImageInfo(sw, sh, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB)) } }
        val images = bitmaps.map { it.asComposeImageBitmap() }
        var number = drawn
        var shownAt = 0L
        watcher = watcher?.let { PageWatcher() }
        while (!closed && wanted()?.id == camera.id) {
            if (!frames.next(pixels)) throw CameraProblem.Unplugged()
            _state.value = CameraState.On(w, h)
            val now = System.nanoTime() / 1_000_000
            val watching = watcher
            val look = watching != null && now >= restUntil && isLooking.compareAndSet(false, true)
            val show = drawn == number || now - shownAt > SLOWEST_MS
            if (look || show) shrink(pixels, w, k, small, sw, sh)
            if (look) lookForPage(watching!!, small, sw, sh)
            if (show) {
                number++
                val next = (number % bitmaps.size).toInt()
                bitmaps[next].show(small)
                _picture.value = LivePicture(images[next], number)
                shownAt = now
            }
            taking?.let { photo ->
                val sharpness = sharpness(pixels, w, h)
                if (sharpness > photo.sharpness) {
                    photo.sharpness = sharpness
                    // The buffers change places, so that nothing has to be copied.
                    pixels = (photo.best ?: IntArray(w * h)).also { photo.best = pixels }
                }
                if (++photo.seen >= CHOICE) {
                    taking = null
                    photo.result.complete(Raster(w, h, photo.best!!))
                }
            }
        }
    }

    /** Every pixel is the average of [k] x [k] others. */
    private fun shrink(from: IntArray, w: Int, k: Int, to: IntArray, tw: Int, th: Int) {
        if (k == 1) {
            from.copyInto(to)
            return
        }
        val n = k * k
        for (y in 0 until th) for (x in 0 until tw) {
            var r = 0
            var g = 0
            var b = 0
            for (dy in 0 until k) {
                var i = (y * k + dy) * w + x * k
                repeat(k) {
                    val c = from[i++]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                }
            }
            to[y * tw + x] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
    }

    /** Higher the more small detail there is; only good for comparing pictures of the same thing. */
    private fun sharpness(pixels: IntArray, w: Int, h: Int): Long {
        var sum = 0L
        for (y in 0 until h step 3) {
            val row = y * w
            for (x in 0 until w - 2 step 2) {
                val step = ((pixels[row + x + 2] shr 8) and 0xFF) - ((pixels[row + x] shr 8) and 0xFF)
                sum += step * step
            }
        }
        return sum
    }

    // ------------------------------------------------------------------ the page in them

    private fun lookForPage(watcher: PageWatcher, small: IntArray, sw: Int, sh: Int) {
        // As large as the phone looks at.
        val k = if (max(sw, sh) > 900) 2 else 1
        val (w, h) = sw / k to sh / k
        val pixels = IntArray(w * h).also { shrink(small, sw, k, it, w, h) }
        try {
            looking.execute {
                val start = System.nanoTime() / 1_000_000
                try {
                    val found: Corners? = watcher.look(pixels, w, h)
                    if (this.watcher === watcher && _state.value is CameraState.On) _page.value = found?.let { SeenPage(it, w, h) }
                } catch (e: Exception) {
                    // Only a hint for the user: the page is looked for again in the photo itself.
                } finally {
                    val end = System.nanoTime() / 1_000_000
                    restUntil = end + max(LEAST_REST_MS, end - start)
                    isLooking.set(false)
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            isLooking.set(false)
        }
    }

    private companion object {
        /** The longer side of the picture on the screen, at most. */
        const val SCREEN_DIM = 1280
        /** So many pictures in a row, about an eighth of a second, one of which becomes the photo. */
        const val CHOICE = 4
        const val JPEG_QUALITY = 95
        const val PATIENCE_MS = 10_000L
        /** Even if a picture is never drawn, there is a new one after this. */
        const val SLOWEST_MS = 500L
        const val LEAST_REST_MS = 60L
    }
}
