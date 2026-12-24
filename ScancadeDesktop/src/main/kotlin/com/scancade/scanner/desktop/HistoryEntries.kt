package com.scancade.scanner.desktop

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.arranged
import com.scancade.scanner.data.byName
import com.scancade.scanner.desktop.receive.ReceivedFile
import java.nio.file.Path
import java.time.Instant

/** One line of the History: a file that came alone, or all those that were sent together, in the order they were sent. */
class HistoryEntry(val id: String, val files: List<ReceivedFile>) {

    val isGroup: Boolean get() = files.size > 1
    val size: Long = files.sumOf { it.size }
    val arrived: Instant = files.maxOf { it.receivedAt }
    val device: String get() = files.first().device

    /** What its files are, or null if they aren't all the same. */
    val kind: DocCategory? get() = files.map { it.kind }.distinct().singleOrNull()

    /** The scan's name, if its pictures have a folder of their own in the [saveFolder], or else its first file's. */
    fun title(saveFolder: Path): String {
        val folder = files.map { it.path.parent }.distinct().singleOrNull()
        return if (folder?.parent != null && folder.parent == saveFolder) folder.fileName.toString()
        else "${files.first().name} and ${files.size - 1} more"
    }

    /** "3 pictures", or "3 files" when they are of several kinds. */
    val count: String
        get() = when {
            files.all { it.mime.startsWith("image/") } -> plural(files.size, "picture")
            files.all { it.mime == "application/pdf" } -> plural(files.size, "PDF")
            else -> plural(files.size, "file")
        }
}

/** The History as it is shown: [files], newest first, with those that came together in one place. */
fun entriesOf(files: List<ReceivedFile>): List<HistoryEntry> =
    // The files saved by one press of Save have the same time, and are in their order already.
    files.groupBy { it.entryId }.map { (id, together) -> HistoryEntry(id, together.sortedBy { it.receivedAt }) }

/** How the History is sorted; [says] is that in the middle of a sentence. */
enum class HistoryOrder(val label: String, val says: String) {
    NEWEST("Newest first", "newest first"),
    OLDEST("Oldest first", "oldest first"),
    NAME("Name, A to Z", "by name"),

    /** Where the user put them. */
    OWN("Your own order", "in your own order");

    /** [entries] are given with the newest first, and [own] is the user's own order, by their ids. */
    fun sort(entries: List<HistoryEntry>, own: List<String>, saveFolder: Path): List<HistoryEntry> = when (this) {
        NEWEST -> entries
        OLDEST -> entries.asReversed()
        NAME -> entries.sortedWith(compareBy(byName) { if (it.isGroup) it.title(saveFolder) else it.files.single().name })
        OWN -> entries.arranged(own) { it.id }
    }

    companion object {
        fun of(name: String?): HistoryOrder = entries.firstOrNull { it.name == name } ?: NEWEST
    }
}

/** What kind of document it is, as far as that is known. */
val ReceivedFile.kind: DocCategory get() = type ?: DocCategory.UNKNOWN

/** Tells the files of the History apart: the same place can have been used twice. */
val ReceivedFile.id: String get() = path.toString() + receivedAt

/** The line of the History that a file belongs to. It stays the same when others of that line are gone. */
val ReceivedFile.entryId: String get() = batch ?: id
