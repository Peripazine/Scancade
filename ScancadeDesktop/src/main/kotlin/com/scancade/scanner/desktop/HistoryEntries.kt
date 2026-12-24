package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.receive.ReceivedFile
import java.nio.file.Path
import java.time.Instant

/** One line of the History: a file that came alone, or all those that were sent together, in the order they were sent. */
class HistoryEntry(val id: String, val files: List<ReceivedFile>) {

    val isGroup: Boolean get() = files.size > 1
    val size: Long = files.sumOf { it.size }
    val arrived: Instant = files.maxOf { it.receivedAt }
    val device: String get() = files.first().device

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
    files.groupBy { it.batch ?: it.id }.map { (id, together) ->
        // The files saved by one press of Save have the same time, and are in their order already.
        HistoryEntry(if (together.size > 1) id else together.single().id, together.sortedBy { it.receivedAt })
    }

/** Tells the files of the History apart: the same place can have been used twice. */
val ReceivedFile.id: String get() = path.toString() + receivedAt
