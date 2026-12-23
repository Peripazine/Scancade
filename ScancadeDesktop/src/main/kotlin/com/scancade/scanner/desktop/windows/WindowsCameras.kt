package com.scancade.scanner.desktop.windows

import com.scancade.scanner.desktop.camera.CameraInfo
import com.scancade.scanner.desktop.camera.CameraProblem
import com.scancade.scanner.desktop.camera.Cameras
import com.scancade.scanner.desktop.camera.Frames
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import java.nio.file.Path
import kotlin.math.abs

/**
 * The cameras of this computer, built in or on a USB port, through the part of Windows that its own Camera app uses
 * (Media Foundation). Everything here must stay on the thread that [start]ed it.
 */
@Suppress("FunctionName")
object WindowsCameras : Cameras {

    private interface Ole : Library {
        fun CoInitializeEx(reserved: Pointer?, kind: Int): Int
        fun CoUninitialize()
        fun CoTaskMemFree(memory: Pointer?)
    }

    private interface Platform : Library {
        fun MFStartup(version: Int, flags: Int): Int
        fun MFShutdown(): Int
        fun MFCreateAttributes(made: PointerByReference, size: Int): Int
        fun MFCreateMediaType(made: PointerByReference): Int
    }

    private interface Sources : Library {
        fun MFEnumDeviceSources(attributes: Pointer, made: PointerByReference, count: IntByReference): Int
    }

    private interface Readers : Library {
        fun MFCreateSourceReaderFromMediaSource(source: Pointer, attributes: Pointer?, made: PointerByReference): Int
        fun MFCreateSourceReaderFromURL(address: WString, attributes: Pointer?, made: PointerByReference): Int
    }

    private val ole: Ole by lazy { Native.load("ole32", Ole::class.java) }
    private val platform: Platform by lazy { Native.load("mfplat", Platform::class.java) }
    private val sources: Sources by lazy { Native.load("mf", Sources::class.java) }
    private val readers: Readers by lazy { Native.load("mfreadwrite", Readers::class.java) }

    /** Some editions of Windows come without its media parts. */
    private fun <T> using(work: () -> T): T = try {
        work()
    } catch (e: UnsatisfiedLinkError) {
        throw CameraProblem.NoMediaParts()
    }

    private fun start() {
        ole.CoInitializeEx(null, 0)
        check(platform.MFStartup(0x00020070, 1))
    }

    private fun stop() {
        platform.MFShutdown()
        ole.CoUninitialize()
    }

    override fun list(): List<CameraInfo> = if (!isWindows) emptyList() else using {
        start()
        try {
            withDevices { devices -> devices.map { CameraInfo(it.textOf(SYMBOLIC_LINK), it.textOf(FRIENDLY_NAME).ifBlank { "Camera" }) } }
        } finally {
            stop()
        }
    }

    private fun <T> withDevices(use: (List<Com>) -> T): T = attributes().use { wanted ->
        wanted.run(24, SOURCE_TYPE, VIDEO_CAPTURE)
        val list = PointerByReference()
        val count = IntByReference()
        check(sources.MFEnumDeviceSources(wanted.pointer, list, count))
        val devices = if (count.value == 0) emptyList() else list.value.getPointerArray(0, count.value).map(::Com)
        try {
            use(devices)
        } finally {
            devices.forEach { it.close() }
            ole.CoTaskMemFree(list.value)
        }
    }

    private fun attributes(): Com = PointerByReference().also { check(platform.MFCreateAttributes(it, 2)) }.let { Com(it.value) }

    private fun Com.textOf(key: Pointer): String {
        val made = PointerByReference()
        if (call(13, key, made, IntByReference()) < 0) return ""
        return try {
            made.value.getWideString(0)
        } finally {
            ole.CoTaskMemFree(made.value)
        }
    }

    override fun open(camera: CameraInfo): Frames = using {
        start()
        try {
            val source = withDevices { devices ->
                val device = devices.firstOrNull { it.textOf(SYMBOLIC_LINK) == camera.id } ?: throw CameraProblem.Unplugged()
                device.get(33, MEDIA_SOURCE)
            }
            try {
                val made = PointerByReference()
                readerSettings().use { check(readers.MFCreateSourceReaderFromMediaSource(source.pointer, it.pointer, made)) }
                Reader(Com(made.value), source)
            } catch (e: Throwable) {
                source.call(12)
                source.close()
                throw e
            }
        } catch (e: Throwable) {
            stop()
            throw explained(e)
        }
    }

    /** A film in place of a camera, for the tests: everything after the camera itself is the same. */
    internal fun openFilm(file: Path): Frames = using {
        start()
        try {
            val made = PointerByReference()
            readerSettings().use { check(readers.MFCreateSourceReaderFromURL(WString(file.toString()), it.pointer, made)) }
            Reader(Com(made.value), null)
        } catch (e: Throwable) {
            stop()
            throw explained(e)
        }
    }

    /** Lets Windows turn whatever a camera sends into plain pixels. */
    private fun readerSettings(): Com = attributes().apply { run(21, ADVANCED_PROCESSING, 1) }

    private fun explained(e: Throwable): Throwable = when ((e as? WindowsError)?.code) {
        0x80070005.toInt() -> CameraProblem.NotAllowed()
        0xC00D3704.toInt(), 0xC00D3EA3.toInt(), 0x80070020.toInt(), 0x800700AA.toInt() -> CameraProblem.InUse()
        0xC00D3EA2.toInt(), 0x80070002.toInt(), 0x8007001F.toInt(), 0x800703E3.toInt(), 0xC00D3E85.toInt() -> CameraProblem.Unplugged()
        else -> e
    }

    /** One size and speed that a camera offers. */
    internal data class Offer(val index: Int, val width: Int, val height: Int, val perSecond: Float)

    /**
     * The sharpest pictures that still come often enough to see oneself move. Beyond [MOST] pixels, a webcam only makes
     * the computer work harder.
     */
    internal fun best(offers: List<Offer>): Offer? {
        val usable = offers.filter { it.width >= 160 && it.height >= 120 }.ifEmpty { offers }
        val fitting = usable.filter { it.width.toLong() * it.height <= MOST }.ifEmpty { usable }
        val smooth = fitting.filter { it.perSecond >= 14 }.ifEmpty { fitting }
        return smooth.maxWithOrNull(compareBy<Offer> { it.width.toLong() * it.height }.thenBy { -abs(it.perSecond - 30) })
    }

    private const val MOST = 3840L * 2160

    private class Reader(private val reader: Com, private val source: Com?) : Frames {

        override val width: Int
        override val height: Int
        private val stride: Int
        private var closed = false

        init {
            try {
                val offers = generateSequence(0) { it + 1 }.take(1000).map { i ->
                    val type = PointerByReference()
                    if (reader.call(5, VIDEO, i, type) < 0) null else Com(type.value).use { offer ->
                        val (w, h) = offer.pair(FRAME_SIZE)
                        val (frames, seconds) = offer.pair(FRAME_RATE)
                        Offer(i, w, h, if (seconds == 0) 0f else frames / seconds.toFloat())
                    }
                }.takeWhile { it != null }.filterNotNull().toList()
                val chosen = best(offers) ?: throw WindowsError(0xC00D36B9.toInt())
                // The size of the camera first, and only then plain pixels: asked for both at once, some cameras refuse.
                reader.get(5, VIDEO, chosen.index).use { reader.call(7, VIDEO, null, it) }
                pixels(chosen).use { reader.run(7, VIDEO, null, it) }
                reader.get(6, VIDEO).use { type ->
                    val (w, h) = type.pair(FRAME_SIZE)
                    width = w
                    height = h
                    val across = IntByReference()
                    stride = if (type.call(7, STRIDE, across) >= 0 && across.value != 0) across.value else w * 4
                }
                if (width <= 0 || height <= 0) throw WindowsError(0xC00D36B4.toInt())
            } catch (e: Throwable) {
                reader.close()
                throw e
            }
        }

        private fun pixels(size: Offer): Com = PointerByReference().also { check(platform.MFCreateMediaType(it)) }.let { Com(it.value) }.apply {
            run(24, MAJOR_TYPE, VIDEO_TYPE)
            run(24, SUBTYPE, RGB32)
            run(22, FRAME_SIZE, (size.width.toLong() shl 32) or size.height.toLong())
        }

        private fun Com.pair(key: Pointer): Pair<Int, Int> {
            val both = LongByReference()
            return if (call(8, key, both) < 0) 0 to 0 else (both.value ushr 32).toInt() to both.value.toInt()
        }

        override fun next(into: IntArray): Boolean {
            val flags = IntByReference()
            val sample = PointerByReference()
            // A camera sometimes has nothing to show for a moment, above all while it starts.
            repeat(200) {
                try {
                    reader.run(9, VIDEO, 0, IntByReference(), flags, LongByReference(), sample)
                } catch (e: WindowsError) {
                    throw explained(e)
                }
                if (flags.value and 1 != 0) throw CameraProblem.Unplugged()
                if (flags.value and 2 != 0) return false
                val got = sample.value
                if (got != null) {
                    Com(got).use { it.get(41).use { buffer -> copy(buffer, into) } }
                    return true
                }
                Thread.sleep(5)
            }
            throw CameraProblem.NoPicture()
        }

        private fun copy(buffer: Com, into: IntArray) {
            val data = PointerByReference()
            val across = IntByReference()
            val flat = PointerByReference()
            // Asked this way, Windows says itself where the top row is; it is at the end for some cameras.
            if (buffer.call(0, FLAT_BUFFER, flat) >= 0) {
                Com(flat.value).use { picture ->
                    picture.run(3, data, across)
                    try {
                        rows(data.value, across.value, into)
                    } finally {
                        picture.call(4)
                    }
                }
                return
            }
            val length = IntByReference()
            buffer.run(3, data, IntByReference(), length)
            try {
                if (length.value < abs(stride).toLong() * height) throw CameraProblem.NoPicture()
                rows(if (stride < 0) data.value.share(-stride.toLong() * (height - 1)) else data.value, stride, into)
            } finally {
                buffer.call(4)
            }
        }

        private fun rows(top: Pointer, across: Int, into: IntArray) {
            for (y in 0 until height) top.read(y.toLong() * across, into, y * width, width)
            // The fourth byte means nothing here, and is 0 for many cameras.
            for (i in 0 until width * height) into[i] = into[i] or (0xFF shl 24)
        }

        override fun close() {
            if (closed) return
            closed = true
            reader.close()
            // Only this switches the camera's light off.
            source?.call(12)
            source?.close()
            stop()
        }
    }

    private const val VIDEO = 0xFFFFFFFC.toInt()

    private val SOURCE_TYPE by lazy { guid("c60ac5fe-252a-478f-a0ef-bc8fa5f7cad3") }
    private val VIDEO_CAPTURE by lazy { guid("8ac3587a-4ae7-42d8-99e0-0a6013eef90f") }
    private val FRIENDLY_NAME by lazy { guid("60d0e559-52f8-4fa2-bbce-acdb34a8ec01") }
    private val SYMBOLIC_LINK by lazy { guid("58f0aad8-22bf-4f8a-bb3d-d2c4978c6e2f") }
    private val MEDIA_SOURCE by lazy { guid("279a808d-aec7-40c8-9c6b-a6b492c78a66") }
    private val ADVANCED_PROCESSING by lazy { guid("0f81da2c-b537-4672-a8b2-a681b17307a3") }
    private val MAJOR_TYPE by lazy { guid("48eba18e-f8c9-4687-bf11-0a74c9f96a8f") }
    private val SUBTYPE by lazy { guid("f7e34c9a-42e8-4714-b74b-cb29d72c35e5") }
    private val FRAME_SIZE by lazy { guid("1652c33d-d6b2-4012-b834-72030849a37d") }
    private val FRAME_RATE by lazy { guid("c459a2e8-3d2c-4e44-b132-fee5156c7bb0") }
    private val STRIDE by lazy { guid("644b4e48-1e02-4516-b0eb-c01ca9d49ac6") }
    private val VIDEO_TYPE by lazy { guid("73646976-0000-0010-8000-00aa00389b71") }
    private val RGB32 by lazy { guid("00000016-0000-0010-8000-00aa00389b71") }
    private val FLAT_BUFFER by lazy { guid("7dc9d5f9-9ed9-44ec-9bbf-0600bb589fbb") }
}
