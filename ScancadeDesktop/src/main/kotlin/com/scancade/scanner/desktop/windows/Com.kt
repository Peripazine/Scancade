package com.scancade.scanner.desktop.windows

import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** What Windows answered when something didn't work, such as 0x80070005 for "not allowed". */
class WindowsError(val code: Int) : IOException("Windows error 0x${"%08X".format(code)}")

internal val isWindows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

/** The 16 bytes that Windows knows an interface or a setting by. */
internal fun guid(text: String): Memory {
    val id = UUID.fromString(text)
    val bytes = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        .putInt((id.mostSignificantBits ushr 32).toInt())
        .putShort((id.mostSignificantBits ushr 16).toShort())
        .putShort(id.mostSignificantBits.toShort())
        .order(ByteOrder.BIG_ENDIAN).putLong(id.leastSignificantBits)
    return Memory(16).apply { write(0, bytes.array(), 0, 16) }
}

/** The answer of a call that isn't an object's; an error becomes a [WindowsError]. */
internal fun check(result: Int): Int = if (result < 0) throw WindowsError(result) else result

/**
 * An object that belongs to Windows. Its functions have no names here, only their place in the table that every such
 * object begins with: 0 to 2 are the same for all, and those of Windows' newer parts have three more that are.
 * It must be closed, or Windows keeps it.
 */
internal class Com(val pointer: Pointer) : AutoCloseable {

    private val table = pointer.getPointer(0)
    private var closed = false

    fun call(index: Int, vararg values: Any?): Int {
        val plain = Array(values.size + 1) { i -> if (i == 0) pointer else values[i - 1].let { if (it is Com) it.pointer else it } }
        return Function.getFunction(table.getPointer(index.toLong() * Native.POINTER_SIZE)).invokeInt(plain)
    }

    fun run(index: Int, vararg values: Any?): Int = check(call(index, *values))

    /** For a function whose last value is a place to put an object; null if it puts none there. */
    fun getOrNull(index: Int, vararg values: Any?): Com? {
        val place = PointerByReference()
        run(index, *values, place)
        return place.value?.let(::Com)
    }

    fun get(index: Int, vararg values: Any?): Com = getOrNull(index, *values) ?: throw WindowsError(NOTHING_THERE)

    fun int(index: Int): Int = IntByReference().also { run(index, it) }.value

    /** The same object seen through another of its interfaces. */
    fun asInterface(id: Pointer): Com = get(0, id)

    override fun close() {
        if (closed) return
        closed = true
        call(2)
    }

    companion object {
        /** E_POINTER */
        const val NOTHING_THERE = 0x80004003.toInt()
    }
}

/** Windows' newer parts (WinRT), which its text and face recognition belong to. */
@Suppress("FunctionName")
internal object WinRt {

    private interface Combase : Library {
        fun RoInitialize(kind: Int): Int
        fun RoGetActivationFactory(name: Pointer, interfaceId: Pointer, factory: PointerByReference): Int
        fun WindowsCreateString(text: WString, length: Int, made: PointerByReference): Int
        fun WindowsDeleteString(text: Pointer?): Int
        fun WindowsGetStringRawBuffer(text: Pointer?, length: IntByReference): Pointer?
    }

    private val lib: Combase by lazy { Native.load("combase", Combase::class.java) }

    /** Once on every thread that uses the rest. */
    fun start() {
        lib.RoInitialize(1)
    }

    fun <T> withText(text: String, use: (Pointer) -> T): T {
        val made = PointerByReference()
        check(lib.WindowsCreateString(WString(text), text.length, made))
        try {
            return use(made.value)
        } finally {
            lib.WindowsDeleteString(made.value)
        }
    }

    /** What a class can do without an object of it. */
    fun factory(className: String, interfaceId: String): Com = withText(className) { name ->
        val made = PointerByReference()
        check(lib.RoGetActivationFactory(name, guid(interfaceId), made))
        Com(made.value)
    }

    fun text(of: Com, index: Int): String {
        val made = PointerByReference()
        of.run(index, made)
        try {
            val length = IntByReference()
            val letters = lib.WindowsGetStringRawBuffer(made.value, length) ?: return ""
            return String(letters.getCharArray(0, length.value))
        } finally {
            lib.WindowsDeleteString(made.value)
        }
    }

    private val ASYNC_INFO by lazy { guid("00000036-0000-0000-c000-000000000046") }

    /** Waits until something Windows does in the background is ready, and returns what it made. */
    fun await(operation: Com, patienceMs: Long = 60_000): Com = operation.use {
        it.asInterface(ASYNC_INFO).use { info ->
            val end = System.nanoTime() + patienceMs * 1_000_000
            while (info.int(7) == 0) {
                if (System.nanoTime() > end) {
                    info.call(9)
                    throw IOException("Windows took too long.")
                }
                Thread.sleep(2)
            }
            if (info.int(7) != 1) throw WindowsError(info.int(8))
        }
        it.get(8)
    }

    /** Every object in a list of Windows', used and closed one after the other. */
    fun <T> each(list: Com, use: (Com) -> T): List<T> = List(list.int(7)) { i -> list.get(6, i).use(use) }

    /** A picture as Windows wants it. [format] is 87 for colours as in a Raster, and 62 for one byte of grey per pixel. */
    fun bitmap(data: Memory, format: Int, width: Int, height: Int): Com =
        factory("Windows.Security.Cryptography.CryptographicBuffer", "320b7e22-3cb0-4cdf-8663-1d28910065eb").use { buffers ->
            buffers.get(9, data.size().toInt(), data).use { buffer ->
                factory("Windows.Graphics.Imaging.SoftwareBitmap", "df0385db-672f-4a9d-806e-c2442f343e86").use { it.get(9, buffer, format, width, height) }
            }
        }
}
