package com.scancade.scanner.desktop.edit

import com.scancade.scanner.desktop.receive.FileNames
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/** Files made in [folder], never over an existing one. Made with [all], none of them stays if one of them fails. */
internal class NewFiles private constructor(private val folder: Path) {

    private val made = mutableListOf<Path>()
    private var ownFolder: Path? = null
    private val part = folder.resolve(".scancade-${UUID.randomUUID()}.part")

    /** What is written from now on goes into a new folder of this name. */
    fun inOwnFolder(name: String) {
        ownFolder = writing { FileNames.newFolder(folder, name) }
    }

    fun write(name: String, content: (OutputStream) -> Unit) {
        Explained(writing { Files.newOutputStream(part).buffered() }).use { out ->
            FileNames.setHidden(part, true)
            content(out)
        }
        FileNames.setHidden(part, false)
        made.add(writing { FileNames.moveToFreeName(part, ownFolder ?: folder, name) })
    }

    /** Problems with a page say so themselves; problems with the folder or the disk are explained here. */
    private fun <T> writing(work: () -> T): T = try {
        work()
    } catch (e: IOException) {
        throw IOException(
            "Scancade couldn't save in $folder (${e.message ?: e.javaClass.simpleName}). " +
                "Check there is free space, or choose another folder in Settings.",
            e,
        )
    }

    private inner class Explained(private val to: OutputStream) : FilterOutputStream(to) {
        override fun write(b: Int) = writing { to.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = writing { to.write(b, off, len) }
        override fun flush() = writing { to.flush() }
        override fun close() = writing { to.close() }
    }

    companion object {
        fun all(folder: Path, make: NewFiles.() -> Unit): List<Path> {
            val files = NewFiles(folder)
            try {
                files.writing { Files.createDirectories(folder) }
                files.make()
                return files.made
            } catch (e: Throwable) {
                runCatching { Files.deleteIfExists(files.part) }
                files.made.forEach { runCatching { Files.deleteIfExists(it) } }
                files.ownFolder?.let { runCatching { Files.deleteIfExists(it) } }
                throw e
            }
        }
    }
}
