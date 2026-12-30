package com.scancade.scanner.sign

import com.scancade.scanner.imaging.Pixels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

// This file is the same in both apps.

enum class MarkKind { SIGNATURE, STAMP }

/** A signature or stamp that is kept for the next time. A [stamp] made of words is drawn anew each time; the others are pictures. */
data class SavedMark(val id: String, val kind: MarkKind, val name: String, val stamp: Stamp? = null)

/**
 * The user's signatures and stamps. They stay in one [folder] of the app's own, are never sent anywhere, and are neither
 * written to a log nor put into a message about a problem.
 */
class MarkShelf(private val folder: File) {
    private val list = File(folder, "list.txt")
    private val kept by lazy { MutableStateFlow(load()) }

    /** The newest last. Reads a small file the first time. */
    val marks: StateFlow<List<SavedMark>> get() = kept.asStateFlow()

    fun fileOf(mark: SavedMark) = File(folder, "${mark.id}.png")

    @Synchronized
    fun add(kind: MarkKind, name: String, picture: Pixels): SavedMark {
        // The list first: a picture that isn't in it when it is read is taken for one that was lost.
        val before = kept.value
        val mark = SavedMark(UUID.randomUUID().toString(), kind, tidy(name))
        folder.mkdirs()
        try {
            fileOf(mark).writeBytes(png(picture))
            save(before + mark)
        } catch (e: IOException) {
            fileOf(mark).delete()
            throw e
        }
        return mark
    }

    /** The same stamp is kept only once. */
    @Synchronized
    fun add(stamp: Stamp): SavedMark {
        kept.value.firstOrNull { it.stamp == stamp }?.let { return it }
        val mark = SavedMark(UUID.randomUUID().toString(), MarkKind.STAMP, tidy(stamp.name), stamp)
        save(kept.value + mark)
        return mark
    }

    @Synchronized
    fun rename(id: String, name: String) = save(kept.value.map { if (it.id == id) it.copy(name = tidy(name)) else it })

    @Synchronized
    fun delete(id: String) {
        val mark = kept.value.firstOrNull { it.id == id } ?: return
        save(kept.value - mark)
        fileOf(mark).delete()
    }

    /** A name that isn't taken yet: "Signature", "Signature 2" and so on. */
    fun freeName(kind: MarkKind): String {
        val first = if (kind == MarkKind.SIGNATURE) "Signature" else "Stamp"
        val taken = kept.value.map { it.name }.toSet()
        return if (first !in taken) first else (2..Int.MAX_VALUE).first { "$first $it" !in taken }.let { "$first $it" }
    }

    /** All or nothing: whatever happens meanwhile, the list is the old or the new one. */
    private fun save(marks: List<SavedMark>) {
        folder.mkdirs()
        val fresh = File(folder, "list.new")
        FileOutputStream(fresh).use {
            it.write(marks.joinToString("\n") { mark -> "${mark.id}\t${mark.kind}\t${mark.stamp?.write().orEmpty()}\t${mark.name}" }.toByteArray())
            // On the disk before it takes the old one's place, or a power cut could leave an empty list.
            it.fd.sync()
        }
        // In one step, so that there is always a list. REPLACE_EXISTING would delete the old one first.
        Files.move(fresh.toPath(), list.toPath(), StandardCopyOption.ATOMIC_MOVE)
        kept.value = marks
    }

    private fun load(): List<SavedMark> {
        val lines = try {
            list.readLines()
        } catch (e: IOException) {
            emptyList()
        }
        val known = lines.mapNotNull { line ->
            val parts = line.split('\t')
            val kind = MarkKind.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: return@mapNotNull null
            if (parts.size < 4 || !ID.matches(parts[0])) return@mapNotNull null
            SavedMark(parts[0], kind, parts[3], Stamp.read(parts[2])).takeIf { it.stamp != null || fileOf(it).isFile }
        }.distinctBy { it.id }
        // A picture is never lost because the list was.
        val others = folder.listFiles().orEmpty().filter { it.extension == "png" && ID.matches(it.nameWithoutExtension) }.map { it.nameWithoutExtension } - known.map { it.id }.toSet()
        return known + others.sorted().map { SavedMark(it, MarkKind.SIGNATURE, "Signature") }
    }

    /** One line without anything the list uses itself. */
    private fun tidy(name: String) = name.replace(Regex("\\s+"), " ").trim().take(60).ifEmpty { "Signature" }

    companion object {
        private val ID = Regex("[0-9a-f-]{36}")

        fun png(picture: Pixels): ByteArray = com.scancade.scanner.expenses.Pixels(picture.w, picture.h, picture.argb).png()
    }
}
