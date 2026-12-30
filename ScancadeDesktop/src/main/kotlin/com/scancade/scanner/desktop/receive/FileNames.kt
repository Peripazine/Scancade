package com.scancade.scanner.desktop.receive

import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/** Safe Windows file names for what the phone sends, never overwriting what is already there. */
object FileNames {
    const val MAX_LENGTH = 150
    /** Shorter, so that a folder and a file in it stay under the 260 characters many Windows programs can open. */
    const val MAX_FOLDER_LENGTH = 80
    const val FALLBACK = "Scancade file"

    private val illegal = Regex("""[<>:"/\\|?*\u0000-\u001F\u007F]""")

    /** Characters that flip text direction can make "fdp.exe" read as "exe.pdf". */
    private val directionMarks = Regex("""[\u200E\u200F\u202A-\u202E\u2066-\u2069]""")

    private val reserved = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

    private val extensions = mapOf(
        "application/pdf" to listOf("pdf"),
        "image/jpeg" to listOf("jpg", "jpeg"),
        "image/png" to listOf("png"),
        "text/plain" to listOf("txt"),
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to listOf("xlsx"),
    )

    private fun extensionsOf(mime: String?) = extensions[mime?.lowercase()?.substringBefore(';')?.trim()]

    /** The kinds of file the phone sends. */
    val kinds: Set<String> get() = extensions.keys

    /** What a file is, going by its name; null if it isn't of a kind Scancade makes. */
    fun kindOf(name: String): String? = extensionOf(name).lowercase().let { ext -> extensions.entries.firstOrNull { ext in it.value }?.key }

    /** Whether [mime] is a kind of file the phone sends. Anything else, a program for one, has no business here. */
    fun isFromThePhone(mime: String?) = extensionsOf(mime) != null

    /**
     * Strips folders and characters Windows does not allow, avoids reserved device names, keeps the
     * name to [MAX_LENGTH] characters and makes sure the extension matches what the file is.
     */
    fun sanitize(raw: String, mime: String? = null): String {
        var name = allowed(raw.replace('\\', '/').substringAfterLast('/')).ifEmpty { FALLBACK }

        val wanted = extensionsOf(mime)
        if (wanted != null && extensionOf(name).lowercase() !in wanted) name = "$name.${wanted.first()}"

        name = notReserved(name)
        if (name.length > MAX_LENGTH) {
            val ext = extensionOf(name).takeIf { it.isNotEmpty() && it.length <= 10 }?.let { ".$it" } ?: ""
            name = cut(name.dropLast(ext.length), MAX_LENGTH - ext.length).trimEnd(' ', '.') + ext
        }
        return name
    }

    /** The file name for something people gave a [title] themselves: "Notes 12/30" keeps both numbers, as it is no path. */
    fun ofTitle(title: String, extension: String, mime: String): String = sanitize("$title.$extension".replace(Regex("""[/\\]"""), "-"), mime)

    /**
     * The folder a file asks to be put in: the phone sends the pictures of one scan as "Letter/Letter_1.jpg",
     * "Letter/Letter_2.jpg"... Null for a file on its own, and for anything else that looks like a path.
     */
    fun folderOf(raw: String): String? {
        val parts = raw.split('/')
        return if (parts.size == 2 && '\\' !in raw) allowed(parts[0]).ifEmpty { null } else null
    }

    /** Makes a new folder in [parent] called [name], or the first free numbered name. */
    fun newFolder(parent: Path, name: String): Path {
        val clean = cut(notReserved(allowed(name).ifEmpty { FALLBACK }), MAX_FOLDER_LENGTH).trimEnd(' ', '.')
        for (n in 0..9_999) {
            try {
                return Files.createDirectory(parent.resolve(if (n == 0) clean else "$clean ($n)"))
            } catch (e: FileAlreadyExistsException) {
                // Taken; try the next number.
            }
        }
        throw FileAlreadyExistsException(parent.resolve(clean).toString())
    }

    private fun allowed(name: String): String = illegal.replace(directionMarks.replace(name, ""), "_").trim(' ', '.')

    private fun notReserved(name: String): String = if (name.substringBefore('.').trim().uppercase() in reserved) "_$name" else name

    /** "Receipt.pdf", then "Receipt (1).pdf", "Receipt (2).pdf"... */
    fun numbered(name: String, n: Int): String {
        if (n == 0) return name
        val ext = extensionOf(name)
        val stem = if (ext.isEmpty()) name else name.dropLast(ext.length + 1)
        return if (ext.isEmpty()) "$stem ($n)" else "$stem ($n).$ext"
    }

    /**
     * Moves [source] into [folder] as [name], or the first free numbered name. The move itself
     * fails if the name was taken in the meantime, so two files can never land on each other.
     */
    fun moveToFreeName(source: Path, folder: Path, name: String): Path {
        for (n in 0..9_999) {
            val target = folder.resolve(numbered(name, n))
            if (Files.exists(target)) continue
            try {
                return moved(source, target)
            } catch (e: FileAlreadyExistsException) {
                // Someone took it a moment ago; try the next number.
            }
        }
        throw FileAlreadyExistsException(folder.resolve(name).toString())
    }

    /** Virus scanners open a new file for a moment, and until they are done Windows won't let it be renamed. */
    private fun moved(source: Path, target: Path): Path {
        for (wait in listOf(50L, 150L, 300L, 500L, 1_000L)) {
            try {
                return Files.move(source, target)
            } catch (e: FileAlreadyExistsException) {
                throw e
            } catch (e: NoSuchFileException) {
                throw e
            } catch (e: FileSystemException) {
                Thread.sleep(wait)
            }
        }
        return Files.move(source, target)
    }

    /** Files that aren't finished yet are hidden in Explorer. */
    fun setHidden(path: Path, hidden: Boolean) {
        runCatching { Files.setAttribute(path, "dos:hidden", hidden) }
    }

    /** Removes what was left half done in [folder] when Scancade was closed, or the computer went off, partway through. */
    fun removeUnfinished(folder: Path, olderThan: Duration = Duration.ofMinutes(10)) {
        if (!Files.isDirectory(folder)) return
        val before = Instant.now().minus(olderThan)
        runCatching {
            Files.newDirectoryStream(folder, ".scancade-*.part").use { files ->
                files.filter { Files.isRegularFile(it) && Files.getLastModifiedTime(it).toInstant().isBefore(before) }
                    .forEach { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }

    private fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) name.substring(dot + 1) else ""
    }

    /** Shortens without splitting a pair of UTF-16 characters (emoji, some CJK). */
    private fun cut(text: String, length: Int): String {
        var end = length.coerceIn(0, text.length)
        if (end in 1 until text.length && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end)
    }
}
