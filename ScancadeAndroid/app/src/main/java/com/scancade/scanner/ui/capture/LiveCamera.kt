package com.scancade.scanner.ui.capture

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.View
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionFilter
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.scancade.scanner.data.PhotoChoice
import com.scancade.scanner.data.PhotoQuality
import com.scancade.scanner.data.PictureSize
import com.scancade.scanner.data.pick
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/** What the camera sees at one moment, the right way up and row by row. The next moment reuses [pixels]. */
class CameraPicture(val pixels: IntArray, val w: Int, val h: Int)

/** The phone's camera while it is shown inside Scancade. */
interface LiveCamera {
    /** Shows what it sees, as large as fits, in the middle. */
    val view: View
    /** Whether a photo can be taken yet. */
    val isReady: State<Boolean>
    /** Whether another app has the camera just now. It opens by itself once that one is done. */
    val isTaken: State<Boolean>
    /** Whether the phone has a light beside its camera, and whether it is on. */
    val hasLight: State<Boolean>
    val isLit: State<Boolean>
    /** Width of what the [view] shows for each pixel of its height. */
    val proportion: State<Float>
    /** Whether there is a camera on the other side of the phone as well. */
    val hasOther: State<Boolean>
    /** The sizes of photos that this phone really offers, from small to large, and the one that is used. */
    val choices: State<List<PhotoChoice>>
    val chosen: State<PhotoChoice?>

    fun setLight(on: Boolean)

    /** Which way the phone is held, as one of Android's rotations: what is looked at and the photos are turned upright. */
    fun hold(rotation: Int)

    /** Takes photos in this size from now on, or in the one that comes closest. */
    fun choose(quality: PhotoQuality)

    /**
     * Makes a place in the [view] sharp, about [size] of the picture's width across. Whether that worked, or null if
     * there is no picture at that place. After a few seconds the camera chooses for itself again.
     */
    suspend fun focus(x: Float, y: Float, size: Float): Boolean?

    /** Lets the camera choose for itself what to make sharp. */
    fun focusFreely()

    /** Saves a photo in the chosen size as [file], or throws. */
    suspend fun takePhoto(file: File)

    fun close()
}

/**
 * Copies a picture of [w] x [h] to [into], turned to the right [turns] times, with red and blue where Android's
 * colours have them. Its rows begin [stride] pixels apart.
 */
internal fun copyUpright(stored: IntBuffer, stride: Int, w: Int, h: Int, turns: Int, into: IntArray) {
    val row = IntArray(w)
    for (y in 0 until h) {
        stored.position(y * stride)
        stored.get(row)
        var to = when (turns) { 0 -> y * w; 1 -> h - 1 - y; 2 -> (h - 1 - y) * w + w - 1; else -> (w - 1) * h + y }
        val step = when (turns) { 0 -> 1; 1 -> h; 2 -> -1; else -> -h }
        for (colour in row) {
            into[to] = (colour and 0xFF00FF00.toInt()) or ((colour and 0xFF) shl 16) or ((colour shr 16) and 0xFF)
            to += step
        }
    }
}

/** Which camera to open and what for. */
class CameraUse(
    /** The one beside the screen, for selfies, rather than the one on the back. */
    val front: Boolean = false,
    val quality: PhotoQuality = PhotoQuality.USUAL,
    /** Is told several times a second what the camera sees, on a thread of its own. */
    val onPicture: ((CameraPicture) -> Unit)? = null,
)

/** Opens the camera. An interface, so that tests can bring one of their own. */
fun interface CameraOpener {
    /** [onProblem] is told once, on the main thread, if the camera can't be used. */
    fun open(context: Context, owner: LifecycleOwner, use: CameraUse, onProblem: (Throwable) -> Unit): LiveCamera
}

/** The real camera, by way of Google's CameraX, which knows the quirks of many phones. */
object PhoneCamera : CameraOpener {
    override fun open(context: Context, owner: LifecycleOwner, use: CameraUse, onProblem: (Throwable) -> Unit): LiveCamera =
        CameraXCamera(context, owner, use, onProblem)
}

private class CameraXCamera(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val use: CameraUse,
    private val onProblem: (Throwable) -> Unit,
) : LiveCamera {

    override val view = PreviewView(context).apply {
        // Drawn by the phone's display hardware rather than by the app, so it stays smooth whatever the app is doing.
        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        scaleType = PreviewView.ScaleType.FIT_CENTER
        keepScreenOn = true
    }
    override val isReady = mutableStateOf(false)
    override val isTaken = mutableStateOf(false)
    override val hasLight = mutableStateOf(false)
    override val isLit = mutableStateOf(false)
    override val proportion = mutableFloatStateOf(3 / 4f)
    override val hasOther = mutableStateOf(false)
    override val choices = mutableStateOf(emptyList<PhotoChoice>())
    override val chosen = mutableStateOf<PhotoChoice?>(null)

    // All three show the same part of the scene only if they have the same proportions; every camera has 4:3.
    private val fourToThree = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
    private val preview = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(fourToThree).build()).build()
    private var wanted = use.quality
    private var held = Surface.ROTATION_0
    private var photo = photoIn(wanted)
    private val pictures = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .setResolutionSelector(
            ResolutionSelector.Builder().setAspectRatioStrategy(fourToThree)
                .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build(),
        ).build()

    /**
     * Where pages are looked for. Work that is shared out from one of its threads stays on them, so two cores at most
     * are busy, and the others are free for the screen.
     */
    private val workers = ForkJoinPool(2, { pool -> ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool).apply { priority = Thread.NORM_PRIORITY - 1 } }, null, false)
    private var pixels = IntArray(0)
    private var restUntil = 0L

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var closed = false

    /** Photos with more pixels than this are too much for this camera beside the live view, as was found out. */
    private var most = Long.MAX_VALUE

    // Android switches the light off by itself when the app is left.
    private val light = Observer<Int> { isLit.value = it == TorchState.ON }
    private val state = Observer<CameraState> {
        isReady.value = it.type == CameraState.Type.OPEN
        isTaken.value = it.error?.code.let { code -> code == CameraState.ERROR_CAMERA_IN_USE || code == CameraState.ERROR_MAX_CAMERAS_IN_USE }
        if (it.error?.type == CameraState.ErrorType.CRITICAL) {
            val size = chosen.value?.size
            // Too much was asked of it, or it is off for good: switched off by a company's rules, or broken.
            if (size?.isHuge == true) startWithLess(size) else fail(IOException("The camera can't be used: ${it.error?.code}"))
        }
    }

    /** The view turns what it shows by itself, but it has another shape then. */
    private val turning = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = measure()

        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }
    private val displays = context.getSystemService(DisplayManager::class.java)

    init {
        displays.registerDisplayListener(turning, null)
        preview.surfaceProvider = view.surfaceProvider
        val opening = ProcessCameraProvider.getInstance(context)
        opening.addListener({
            if (!closed) try {
                val cameras = opening.get()
                provider = cameras
                val opened = start(preview, photo, pictures.takeIf { use.onPicture != null })
                camera = opened
                hasLight.value = opened.cameraInfo.hasFlashUnit()
                hasOther.value = cameras.hasCamera(side(!use.front))
                opened.cameraInfo.torchState.observe(owner, light)
                opened.cameraInfo.cameraState.observe(owner, state)
                if (use.onPicture != null) pictures.setAnalyzer(workers, ::look)
            } catch (e: Exception) {
                fail(e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun side(front: Boolean) = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

    /** For photos of this [quality], if the camera has it. CameraX itself says which sizes it can use on this phone. */
    private fun photoIn(quality: PhotoQuality): ImageCapture {
        val chooser = ResolutionFilter { sizes, _ ->
            val offered = PhotoChoice.from(sizes.map { PictureSize(it.width, it.height) }.filter { it.pixels <= most })
            choices.value = offered
            val best = offered.pick(quality)?.size
            // What can't be combined with the live view after all is left out by CameraX, which then takes the next one.
            if (best == null) sizes else sizes.sortedByDescending { it.width == best.w && it.height == best.h }.filter { it.width.toLong() * it.height <= best.pixels }
        }
        return ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(95)
            .setResolutionSelector(
                ResolutionSelector.Builder().setAspectRatioStrategy(fourToThree).setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE).setResolutionFilter(chooser).build(),
            ).setTargetRotation(held)
            .build()
    }

    /** Starts these, and finds out what came of the wishes. */
    private fun start(vararg parts: UseCase?): Camera {
        val opened = provider!!.bindToLifecycle(owner, side(use.front), *listOfNotNull(*parts).toTypedArray())
        camera = opened
        measure()
        photo.resolutionInfo?.resolution?.let { size ->
            val pixels = size.width.toLong() * size.height
            // Larger ones were not to be had, so they are no longer offered.
            if ((choices.value.pick(wanted)?.size?.pixels ?: 0) > pixels) {
                most = pixels
                choices.value = choices.value.filter { it.size.pixels <= pixels }
            }
            chosen.value = choices.value.firstOrNull { it.size.pixels == pixels }
        }
        return opened
    }

    private fun measure() {
        val size = preview.resolutionInfo?.resolution ?: return
        val degrees = camera?.cameraInfo?.getSensorRotationDegrees(ContextCompat.getDisplayOrDefault(context).rotation) ?: return
        proportion.floatValue = if (degrees % 180 == 0) size.width / size.height.toFloat() else size.height / size.width.toFloat()
    }

    private fun startWithLess(tooMuch: PictureSize) {
        Log.w("LiveCamera", "Photos of ${tooMuch.w} x ${tooMuch.h} are too much for this camera")
        most = tooMuch.pixels - 1
        try {
            provider?.unbind(preview, photo, pictures)
            photo = photoIn(wanted)
            camera = start(preview, photo, pictures.takeIf { use.onPicture != null })
        } catch (e: Exception) {
            fail(e)
        }
    }

    override fun choose(quality: PhotoQuality) {
        wanted = quality
        if (closed || provider == null || choices.value.pick(quality) == chosen.value) return
        val before = photo
        try {
            provider?.unbind(before)
            photo = photoIn(quality)
            camera = start(photo)
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun fail(why: Exception) {
        if (closed) return
        Log.w("LiveCamera", "The camera could not be used", why)
        close()
        onProblem(why)
    }

    private fun look(image: ImageProxy) = image.use {
        val start = SystemClock.elapsedRealtime()
        if (start < restUntil) return@use
        try {
            use.onPicture?.invoke(upright(image))
        } catch (e: Exception) {
            // One picture less; the next one comes in a moment.
            Log.w("LiveCamera", "A picture could not be looked at", e)
        } catch (e: OutOfMemoryError) {
            Log.w("LiveCamera", "No memory to look at a picture", e)
        }
        // Half of the time is rest, also on a slow phone: it stays cool and its battery lasts.
        val end = SystemClock.elapsedRealtime()
        restUntil = end + max(MIN_REST, end - start)
    }

    private fun upright(image: ImageProxy): CameraPicture {
        val (w, h) = image.width to image.height
        val plane = image.planes[0]
        val turns = image.imageInfo.rotationDegrees / 90
        if (pixels.size != w * h) pixels = IntArray(w * h)
        copyUpright(plane.buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer(), plane.rowStride / 4, w, h, turns, pixels)
        return if (turns % 2 == 0) CameraPicture(pixels, w, h) else CameraPicture(pixels, h, w)
    }

    override fun hold(rotation: Int) {
        held = rotation
        photo.targetRotation = rotation
        pictures.targetRotation = rotation
    }

    override fun setLight(on: Boolean) {
        if (hasLight.value) camera?.cameraControl?.enableTorch(on)
    }

    override suspend fun focus(x: Float, y: Float, size: Float): Boolean? {
        val open = camera ?: return null
        val action = FocusMeteringAction.Builder(view.meteringPointFactory.createPoint(x, y, size)).setAutoCancelDuration(HOLD_FOCUS, TimeUnit.SECONDS).build()
        if (!open.cameraInfo.isFocusMeteringSupported(action)) return null
        val result = open.cameraControl.startFocusAndMetering(action)
        return suspendCancellableCoroutine { waiting ->
            result.addListener({
                val sharp = try {
                    result.get().isFocusSuccessful
                } catch (e: Exception) {
                    // Another place was asked for meanwhile, or the camera was closed.
                    false
                }
                if (waiting.isActive) waiting.resume(sharp)
            }, ContextCompat.getMainExecutor(context))
        }
    }

    override fun focusFreely() {
        camera?.cameraControl?.cancelFocusAndMetering()
    }

    override suspend fun takePhoto(file: File) = suspendCancellableCoroutine { waiting ->
        photo.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                    // The user may have left meanwhile: then nobody wants the photo any more.
                    if (waiting.isActive) waiting.resume(Unit) else file.delete()
                }

                override fun onError(problem: ImageCaptureException) {
                    file.delete()
                    val advice = if (chosen.value?.size?.isHuge == true) "Try again, or choose a smaller photo size." else "Try again."
                    if (waiting.isActive) waiting.resumeWithException(IOException("The photo could not be taken. $advice", problem))
                }
            },
        )
    }

    override fun close() {
        if (closed) return
        closed = true
        isReady.value = false
        displays.unregisterDisplayListener(turning)
        camera?.cameraInfo?.torchState?.removeObserver(light)
        camera?.cameraInfo?.cameraState?.removeObserver(state)
        pictures.clearAnalyzer()
        provider?.unbind(preview, photo, pictures)
        workers.shutdown()
    }

    private companion object {
        /** Milliseconds between two pictures that are looked at. */
        const val MIN_REST = 60L

        /** Seconds that a place stays sharp after it was asked for: long enough to take a photo of it. */
        const val HOLD_FOCUS = 6L
    }
}
