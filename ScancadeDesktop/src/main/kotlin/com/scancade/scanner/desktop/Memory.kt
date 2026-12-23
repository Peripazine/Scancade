package com.scancade.scanner.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import org.jetbrains.skia.Graphics
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Gives memory back to Windows once the work on pictures has paused. Java keeps what it needed for the
 * largest photo until it next cleans up by itself, and in a window that only waits, that may be never.
 */
object Memory {

    private const val PAUSE_SECONDS = 3L

    private val timer = Executors.newSingleThreadScheduledExecutor { job ->
        Thread(job, "scancade-memory").apply { isDaemon = true }
    }
    private var next: ScheduledFuture<*>? = null
    private var deeply = false

    /**
     * Call it after each piece of work: the clean-up waits until none has come for a few seconds.
     * [deep] is for when a larger job is over: starting, editing, or being looked at. Windows may then also use
     * the memory of everything that isn't needed just to wait for a phone; it brings back what is touched again.
     */
    @Synchronized
    fun freeSoon(deep: Boolean = false) {
        if (deep) deeply = true
        next?.cancel(false)
        next = timer.schedule(::clean, PAUSE_SECONDS, TimeUnit.SECONDS)
    }

    private fun clean() {
        free()
        val all = synchronized(this) { deeply.also { deeply = false } }
        if (!all || !System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        runCatching {
            val kernel = Native.load("kernel32", Kernel32::class.java)
            kernel.K32EmptyWorkingSet(kernel.GetCurrentProcess())
        }
    }

    private fun free() {
        // Pictures no longer shown, then the smaller copies Skia made to draw them.
        System.gc()
        runCatching { Graphics.purgeResourceCache() }
    }

    @Suppress("FunctionName")
    private interface Kernel32 : Library {
        fun GetCurrentProcess(): Pointer
        fun K32EmptyWorkingSet(process: Pointer): Boolean
    }
}
