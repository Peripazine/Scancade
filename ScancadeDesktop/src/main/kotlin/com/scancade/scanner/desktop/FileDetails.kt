package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.imaging.PictureFiles
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** What only the file itself can tell. Anything that can't be read is null. */
data class FileDetails(
    val size: Long? = null,
    val changed: Instant? = null,
    /** Width and height the right way up, in pixels. */
    val pixels: Pair<Int, Int>? = null,
    /** Width and height of each page as it is shown, in points. */
    val pages: List<PdfPages.Sheet> = emptyList(),
) {
    companion object {
        /** Reads the file, so it isn't for the window's own thread. */
        fun of(path: Path): FileDetails? {
            val size = runCatching { Files.size(path) }.getOrNull() ?: return null
            return FileDetails(
                size = size,
                changed = runCatching { Files.getLastModifiedTime(path).toInstant() }.getOrNull(),
                pixels = if (PictureFiles.isPicture(path)) runCatching { PictureFiles.sizeOf(path) }.getOrNull() else null,
                // A PDF from another program may be packed in a way that isn't read here, and a huge one isn't worth the memory.
                pages = if (isPdf(path.fileName.toString()) && size <= LARGEST_PDF) {
                    runCatching { PdfPages.sheets(Files.readAllBytes(path)) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                },
            )
        }

        private const val LARGEST_PDF = 200_000_000L
    }
}

private fun isPdf(name: String) = name.endsWith(".pdf", ignoreCase = true)

/** The lines of a file's Properties: what each one is about, and what it says. */
fun propertiesOf(file: ReceivedFile, details: FileDetails?, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, String>> = buildList {
    val size = details?.size ?: file.size
    add("Name" to file.name)
    add("Kind" to file.kind.label)
    add("Type" to typeOf(file))
    add("Size" to if (size < 1_000) formatSize(size) else "${formatSize(size)} (${"%,d".format(Locale.ROOT, size)} bytes)")
    details?.pages?.takeIf { it.isNotEmpty() }?.let { pages ->
        add("Pages" to pages.size.toString())
        add("Paper" to if (pages.all { it.isLike(pages.first()) }) paperOf(pages.first()) else "Different sizes")
    }
    details?.pixels?.let { (width, height) ->
        val millions = width.toLong() * height / 1_000_000.0
        add("Picture" to "$width × $height pixels" + if (millions >= 0.95) " (${millions.roundToInt()} MP)" else "")
    }
    val here = file.device == ReceiverModel.THIS_COMPUTER
    add((if (here) "Saved" else "Received") to moment.format(file.receivedAt.atZone(zone)))
    // Saving takes a moment; a change is what somebody did later.
    details?.changed?.takeIf { it > file.receivedAt.plusSeconds(60) }?.let { add("Changed" to moment.format(it.atZone(zone))) }
    add((if (here) "Made on" else "Sent from") to file.device)
    file.path.parent?.let { add("Folder" to it.toString()) }
}

private val moment = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", Locale.ENGLISH)

private fun typeOf(file: ReceivedFile): String {
    val ending = file.name.substringAfterLast('.', "").uppercase()
    return when {
        isPdf(file.name) || file.mime == "application/pdf" -> "PDF document"
        ending == "JPG" || ending == "JPEG" -> "JPG picture"
        file.mime.startsWith("image/") -> if (ending.isEmpty()) "Picture" else "$ending picture"
        ending == "XLSX" -> "Excel workbook"
        ending == "CSV" -> "Table (CSV, opens in Excel)"
        file.mime.startsWith("text/") -> "Text"
        ending.isEmpty() -> "File"
        else -> "$ending file"
    }
}

private fun PdfPages.Sheet.isLike(other: PdfPages.Sheet) = abs(width - other.width) < 3 && abs(height - other.height) < 3

private fun paperOf(sheet: PdfPages.Sheet): String {
    fun cm(points: Double) = "%.1f".format(Locale.ROOT, points * 2.54 / 72).removeSuffix(".0")
    val sides = "${cm(sheet.width)} × ${cm(sheet.height)} cm"
    val usual = PaperSize.entries.filter { it != PaperSize.FIT }.firstOrNull {
        sheet.isLike(PdfPages.Sheet(it.short.toDouble(), it.long.toDouble())) || sheet.isLike(PdfPages.Sheet(it.long.toDouble(), it.short.toDouble()))
    } ?: return sides
    return usual.label + (if (sheet.width > sheet.height) ", sideways" else "") + " ($sides)"
}
