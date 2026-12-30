package com.scancade.scanner.desktop

import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.SYNC
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

/**
 * The small files Scancade keeps for itself. On Windows, a virus scanner or a backup can hold such a file for a moment.
 * That is no reason to lose the settings or the history, so both ways are tried again a few times.
 */
internal object OwnFile {

    /** What is written in it, or null if it isn't there or can't be read at all. */
    fun read(file: Path): String? = try {
        patiently { String(Files.readAllBytes(file), Charsets.UTF_8) }
    } catch (e: IOException) {
        null
    }

    /** Replaces it in one step: whoever reads it gets the old text or the new one, and so does the next start after a power cut. */
    fun write(file: Path, text: String) {
        Files.createDirectories(file.parent)
        val temp = file.resolveSibling(file.fileName.toString() + ".new")
        // SYNC: it is on the disk before it takes the old one's place.
        patiently { Files.write(temp, text.toByteArray(Charsets.UTF_8), CREATE, WRITE, TRUNCATE_EXISTING, SYNC) }
        // The other way, REPLACE_EXISTING, deletes the old file first.
        patiently { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE) }
    }

    private inline fun <T> patiently(work: () -> T): T {
        var tries = 0
        while (true) {
            try {
                return work()
            } catch (e: NoSuchFileException) {
                throw e
            } catch (e: IOException) {
                if (++tries == TRIES) throw e
                Thread.sleep(PAUSE_MS)
            }
        }
    }

    private const val TRIES = 8
    private const val PAUSE_MS = 30L
}
