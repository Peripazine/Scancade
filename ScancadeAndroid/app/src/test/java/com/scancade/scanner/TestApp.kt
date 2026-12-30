package com.scancade.scanner

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.LifecycleOwner
import com.scancade.scanner.data.PhotoChoice
import com.scancade.scanner.data.PhotoQuality
import com.scancade.scanner.data.PictureSize
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.data.pick
import com.scancade.scanner.export.PhoneDownloads
import com.scancade.scanner.idphoto.Eyes
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.reminders.ReminderAlarms
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.ui.capture.CameraOpener
import com.scancade.scanner.ui.capture.CameraPicture
import com.scancade.scanner.ui.capture.CameraUse
import com.scancade.scanner.ui.capture.LiveCamera
import com.scancade.scanner.update.TestRelease
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** The real app, except that tests decide what a page reads as, and no alarms are really set. */
class TestApp : ScancadeApp() {
    val reader = FakeReader()
    val alarms = FakeAlarms()
    val camera = FakeCamera()

    /** The face in every photo. Robolectric has no face search of its own. */
    @Volatile var eyes: Eyes? = null

    /** What GitHub would say the newest version is; null when it can't be reached. */
    @Volatile var newestVersion: String? = null

    /** What its download gives: the real file, unless a test wants something else. */
    @Volatile var updateFile: ByteArray = ByteArray(300_000) { it.toByte() }
    /** Holds the download back until a test lets it go on. */
    @Volatile var updateMayArrive = CountDownLatch(0)

    /** What is new in it, if anything is said about that. */
    @Volatile var newsOfNewest: String? = null

    private val release get() =
        TestRelease(newestVersion ?: throw UnknownHostException("github.com"), "Scancade-Android.apk", ByteArray(300_000) { it.toByte() }, news = newsOfNewest)

    /** What the clock shows. */
    @Volatile var hour = 20

    /** Android 8 or 9. */
    @Volatile var olderPhone = false

    /** As if Scancade had been closed and opened again. */
    fun startAgain() {
        container = createContainer()
    }

    override fun createContainer() = AppContainer(
        this, reader, alarms, faces = { eyes }, camera = camera,
        readNewest = { release.answer() },
        openUpdate = {
            updateMayArrive.await(20, TimeUnit.SECONDS)
            ByteArrayInputStream(updateFile)
        },
        updateKey = { TestRelease.keys.public },
        downloads = PhoneDownloads(this) { olderPhone },
        hourNow = { hour },
    )
}

class FakeReader : TextReader {
    /** Lines of text, from top to bottom, on every page. */
    @Volatile var lines: List<String> = emptyList()
    /** What it reads in a picture that is so wide, instead of those lines. */
    @Volatile var says: ((Int) -> List<OcrLine>)? = null
    @Volatile var fails = false
    /** How sure it is of every word. */
    @Volatile var sure = 1f
    /** Quarter turns that bring every page upright. */
    @Volatile var turns: Int? = 0

    /** How many photos the app has looked at. It asks for this last, after looking for the page. */
    @Volatile var photosSeen = 0

    override suspend fun quarterTurns(bitmap: Bitmap): Int? {
        photosSeen++
        return if (fails) throw IllegalStateException("no text model") else turns
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> {
        if (fails) throw IllegalStateException("no text model")
        says?.let { return it(bitmap.width) }
        val row = bitmap.height / 20f
        return lines.mapIndexed { i, line ->
            var x = row
            OcrLine(line.split(" ").map { word ->
                val box = Box(x, row * (i + 1), x + word.length * row / 2, row * (i + 1.7f))
                x = box.right + row / 2
                OcrWord(word, box, sure)
            })
        }
    }
}

/** A camera that sees one photo, and shows it when a test says so. */
class FakeCamera : CameraOpener {
    var sees: File? = null
    /** Whether it can't be opened, whether its photos fail, and whether they wait for [finishPhoto]. */
    var fails = false
    var frontFails = false
    var photoFails = false
    var photoTakesLong = false
    val lit = mutableStateOf(false)
    val taken = mutableStateOf(false)
    /** The sizes of photos it has, whether it finds things to make sharp, and whether that waits for [finishFocus]. */
    var sizes = listOf(PictureSize(640, 480), PictureSize(1440, 1080), PictureSize(1920, 1440), PictureSize(1920, 1080), PictureSize(4000, 3000), PictureSize(4080, 3060))
    var getsSharp = true
    var focusTakesLong = false
    /** Whether the last one was the front camera, the size it took photos in, and the places it was told to focus on. */
    var front = false
    var chosen: PhotoChoice? = null
    val focused = mutableListOf<Triple<Float, Float, Float>>()
    var leftFree = 0
    /** Which way it was told that the phone is held. */
    var held = 0
    var opened = 0
    var closed = 0
    /** How many times as wide as tall its picture is. */
    var shape = 3 / 4f
    private var onPicture: ((CameraPicture) -> Unit)? = null
    private var finish: (() -> Unit)? = null
    private var focus: (() -> Unit)? = null

    /** The app looks at what the camera sees, this many times. */
    fun look(times: Int = 1) {
        val small = ImageProcessor.decode(sees!!.path, maxDim = 640)
        val pixels = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
        repeat(times) { onPicture!!(CameraPicture(pixels, small.width, small.height)) }
    }

    fun finishPhoto() = finish!!()
    fun finishFocus() = focus!!()

    override fun open(context: Context, owner: LifecycleOwner, use: CameraUse, onProblem: (Throwable) -> Unit): LiveCamera {
        opened++
        onPicture = use.onPicture
        front = use.front
        val fails = fails || front && frontFails
        if (fails) Handler(Looper.getMainLooper()).post { onProblem(IOException("no camera")) }
        return object : LiveCamera {
            override val view = ImageView(context).apply { sees?.let { setImageBitmap(ImageProcessor.decode(it.path, maxDim = 640)) } }
            override val isReady = mutableStateOf(!fails && !taken.value)
            override val isTaken = taken
            override val hasLight = mutableStateOf(true)
            override val isLit = lit
            override fun setLight(on: Boolean) { lit.value = on }
            override fun hold(rotation: Int) { held = rotation }
            override val proportion = mutableFloatStateOf(shape)
            override val hasOther = mutableStateOf(true)
            override val choices = mutableStateOf(PhotoChoice.from(sizes))
            override val chosen = mutableStateOf<PhotoChoice?>(null)
            init { choose(use.quality) }
            override fun choose(quality: PhotoQuality) {
                chosen.value = choices.value.pick(quality)
                this@FakeCamera.chosen = chosen.value
            }
            override suspend fun focus(x: Float, y: Float, size: Float): Boolean? {
                focused += Triple(x / view.width, y / view.height, size)
                if (focusTakesLong) suspendCancellableCoroutine { waiting ->
                    focus = { if (waiting.isActive) waiting.resume(Unit) }
                }
                return getsSharp
            }
            override fun focusFreely() { leftFree++ }
            override suspend fun takePhoto(file: File) {
                if (photoFails) throw IOException("The photo could not be taken. Try again.")
                if (photoTakesLong) suspendCancellableCoroutine { waiting ->
                    finish = { if (waiting.isActive) waiting.resume(Unit) }
                }
                sees!!.copyTo(file, overwrite = true)
            }
            override fun close() { closed++ }
        }
    }
}

class FakeAlarms : ReminderAlarms {
    val set = mutableMapOf<Long, ReminderEntity>()
    override fun schedule(reminder: ReminderEntity) { set[reminder.id] = reminder }
    override fun ensureScheduled(reminder: ReminderEntity) { set.putIfAbsent(reminder.id, reminder) }
    override fun cancel(reminderId: Long) { set.remove(reminderId) }
}
