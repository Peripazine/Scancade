package com.scancade.scanner.desktop

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.smart.DocAnalyzer
import java.nio.file.Files
import java.nio.file.Path

/** What kind of document the files of the History are, as far as that can be told without reading them. */
object DocumentTypes {

    /** The files with the same key are one document: the pictures of one scan, which have a folder of their own. */
    fun documentOf(file: ReceivedFile, saveFolder: Path): String {
        val folder = file.path.parent
        return if (file.mime.startsWith("image/") && folder?.parent != null && folder.parent == saveFolder) "in $folder" else file.id
    }

    /** What the phone calls a scan begins with what it is: "Receipt - Corner Shop - 18 Dec 2026", "ID _ Card - Passport". */
    fun fromName(name: String): DocCategory? {
        val first = name.substringBeforeLast('.').substringBefore(" - ").replace(numbered, "").trim()
        if (sheet.matches(first)) return DocCategory.ID_CARD
        if (report.matches(first)) return DocCategory.OTHER
        val said = letters(first)
        return DocCategory.toChoose.firstOrNull { it != DocCategory.OTHER && letters(it.label) == said }
    }

    private fun letters(text: String) = text.filter(Char::isLetter).lowercase()

    /** "Letter_2" and "Letter (2)" are letters. */
    private val numbered = Regex("""(?:_\d+| \(\d+\))+$""")
    /** What Scancade calls a sheet of ID photos, and a report of expenses. */
    private val sheet = Regex("""ID photos\b.*""")
    private val report = Regex("""Expense report\b.*""")
}

/** Finds out what kind of document files are by reading their first pages. Slow, and never in the way: whatever goes wrong, they are just not recognized. */
class TypeReader(
    /** Reads text, if this computer can. Only asked for once there is something to read. */
    private val reader: () -> PageReader?,
    /** Pages taken out of PDFs wait here while they are read. */
    private val newWorkFolder: () -> Path = { Opening.newWorkFolder() },
) {
    /** The kind of the document that these [files] are the pages of; null if it can't be told now, but perhaps another time. */
    fun typeOf(files: List<Path>): DocCategory? {
        val there = files.filter { Files.isRegularFile(it) }.ifEmpty { return null }
        val name = there.first().fileName.toString().lowercase()
        return when {
            Opening.isEditable(there.first()) -> fromPages(there)
            name.endsWith(".txt") -> DocAnalyzer.classify(beginning(there.first()))
            // A table, such as a report of expenses.
            else -> DocCategory.OTHER
        }
    }

    private fun fromPages(files: List<Path>): DocCategory? {
        if (Files.size(files.first()) > LARGEST) return DocCategory.UNKNOWN
        val reader = reader() ?: return null
        val work = newWorkFolder()
        try {
            val pages = files.take(MOST_PAGES).flatMap { Opening.finished(it, work, MOST_PAGES).pages }.take(MOST_PAGES)
            // It can't be opened now: another program may have it.
            if (pages.isEmpty()) return null
            val texts = Editor(title = "", suggestedName = "", pages = emptyList(), reader = reader).read(pages)
            return DocAnalyzer.classify(texts.joinToString("\n\n") { it.text })
        } finally {
            work.toFile().deleteRecursively()
        }
    }

    private fun beginning(file: Path): String = Files.newInputStream(file).use { String(it.readNBytes(MOST_TEXT), Charsets.UTF_8) }

    private companion object {
        /** What a document is stands on its first pages. */
        const val MOST_PAGES = 2
        const val MOST_TEXT = 100_000
        /** Not worth the memory. The phone's own files are far smaller. */
        const val LARGEST = 100_000_000L
    }
}
