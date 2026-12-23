package com.scancade.scanner.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import java.io.Closeable
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchService
import kotlin.concurrent.thread

/**
 * Keeps Scancade to one running copy per [home] folder. Two at once would write over each other's history
 * and settings, and only one of them could have the usual port, which a remembered phone looks for.
 * Starting Scancade again brings the window that is already open to the front instead.
 *
 * The first copy holds a lock on a file, which Windows lets go of by itself when Scancade closes, however
 * that happens. A later copy asks for the window by leaving a small file next to it.
 */
class OneCopy(private val home: Path) : Closeable {

    private val request = home.resolve("show")
    private var channel: FileChannel? = null
    private var lock: FileLock? = null
    private var watch: WatchService? = null

    /**
     * True when this copy should go on and open its window. False when another copy has the window and has
     * brought it to the front. If the other one doesn't answer within [patienceMs] (it hangs, or is just
     * closing), this copy goes on.
     */
    fun claim(patienceMs: Long = 4_000): Boolean {
        try {
            if (tryLock()) return true
            allowOthersToComeForward()
            Files.write(request, byteArrayOf())
            val end = System.nanoTime() + patienceMs * 1_000_000
            while (System.nanoTime() < end) {
                Thread.sleep(50)
                if (!Files.exists(request)) return false
                if (tryLock()) {
                    Files.deleteIfExists(request)
                    return true
                }
            }
            Files.deleteIfExists(request)
        } catch (e: IOException) {
            // A folder that can't be written to is no reason not to start.
        }
        return true
    }

    /** Calls [show], on a thread of its own, each time another copy asks for the window. */
    fun onRequest(show: () -> Unit) {
        if (lock == null) return
        val service = try {
            home.fileSystem.newWatchService().also { home.register(it, ENTRY_CREATE, ENTRY_MODIFY) }
        } catch (e: IOException) {
            return
        }
        watch = service
        thread(isDaemon = true, name = "scancade-one-copy") {
            runCatching {
                while (true) {
                    // Asked while the window was still opening, perhaps: so look first, then wait.
                    if (Files.deleteIfExists(request)) show()
                    val key = service.take()
                    key.pollEvents()
                    if (!key.reset()) return@thread
                }
            }
        }
    }

    override fun close() {
        runCatching { watch?.close() }
        runCatching { lock?.release() }
        runCatching { channel?.close() }
        lock = null
    }

    private fun tryLock(): Boolean {
        Files.createDirectories(home)
        val file = channel ?: FileChannel.open(home.resolve("running.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).also { channel = it }
        lock = try {
            file.tryLock()
        } catch (e: OverlappingFileLockException) {
            null
        }
        return lock != null
    }

    @Suppress("FunctionName")
    private interface User32 : Library {
        fun AllowSetForegroundWindow(process: Int): Boolean
    }

    /** Windows lets only the program just started come to the front, unless that one passes it on. */
    private fun allowOthersToComeForward() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        runCatching { Native.load("user32", User32::class.java).AllowSetForegroundWindow(ANY_PROCESS) }
    }

    private companion object {
        const val ANY_PROCESS = -1
    }
}
