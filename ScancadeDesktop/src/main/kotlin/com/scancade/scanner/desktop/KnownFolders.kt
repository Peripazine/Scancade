package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.edit.Place
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.UUID
import javax.swing.filechooser.FileSystemView

/** Where this person's own folders are. Windows is asked, because OneDrive or the person may have moved them. */
object KnownFolders {

    fun pictures(): Path = ask("33E28130-4E1E-4676-835A-98395C3BC3BB") ?: inHome("Pictures")
    fun downloads(): Path = ask("374DE290-123F-4565-9164-39C4925E467B") ?: inHome("Downloads")
    fun desktop(): Path = ask("B4BFCC3A-DB2C-424C-B029-7FE99A87C641") ?: inHome("Desktop")
    fun documents(): Path = ask("FDD39AD0-238F-46AF-ADB4-6C85480369C7") ?: inHome("Documents")

    /** Drives, USB sticks and memory cards that can be read just now, by the names Windows shows. */
    fun drives(): List<Place> = File.listRoots().orEmpty().filter { Files.isReadable(it.toPath()) }.map { root ->
        val name = runCatching { FileSystemView.getFileSystemView().getSystemDisplayName(root) }.getOrNull()
        Place(name?.takeIf { it.isNotBlank() } ?: root.path, root.toPath(), Place.Kind.DRIVE)
    }

    private fun inHome(name: String): Path = Paths.get(System.getProperty("user.home"), name)

    private fun ask(folder: String): Path? {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return null
        return runCatching {
            val at = PointerByReference()
            if (Shell.INSTANCE.SHGetKnownFolderPath(guid(folder), 0, null, at) != 0) return null
            try {
                Paths.get(at.value.getWideString(0)).takeIf { Files.isDirectory(it) }
            } finally {
                Ole.INSTANCE.CoTaskMemFree(at.value)
            }
        }.getOrNull()
    }

    /** As Windows keeps it in memory: the first three parts with their lowest byte first. */
    private fun guid(text: String): ByteArray {
        val id = UUID.fromString(text)
        return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putInt((id.mostSignificantBits ushr 32).toInt())
            .putShort((id.mostSignificantBits ushr 16).toShort())
            .putShort(id.mostSignificantBits.toShort())
            .order(ByteOrder.BIG_ENDIAN).putLong(id.leastSignificantBits)
            .array()
    }

    @Suppress("FunctionName")
    private interface Shell : Library {
        fun SHGetKnownFolderPath(folder: ByteArray, flags: Int, token: Pointer?, path: PointerByReference): Int

        companion object {
            val INSTANCE: Shell by lazy { Native.load("shell32", Shell::class.java) }
        }
    }

    @Suppress("FunctionName")
    private interface Ole : Library {
        fun CoTaskMemFree(memory: Pointer)

        companion object {
            val INSTANCE: Ole by lazy { Native.load("ole32", Ole::class.java) }
        }
    }
}
