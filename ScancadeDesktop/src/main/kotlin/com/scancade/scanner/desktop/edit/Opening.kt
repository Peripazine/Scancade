package com.scancade.scanner.desktop.edit

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.SettingsStore
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Exif
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.LargeSheet
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.SheetWork
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Turns files into pages for the editor. Reads files: call it off the window's thread. */
object Opening {

    /** The pages made, and a sentence for each file that couldn't be opened. */
    class Opened(val pages: List<EditPage>, val problems: List<String>) {
        /** One message for everything that went wrong, or null. */
        val problem: String?
            get() = when (problems.size) {
                0 -> null
                1 -> problems.single()
                else -> "${problems.size} files couldn't be opened. ${problems.first()}"
            }
    }

    fun isEditable(path: Path): Boolean = PictureFiles.isPicture(path) || isPdf(path)

    private fun isPdf(path: Path) = path.fileName.toString().endsWith(".pdf", ignoreCase = true)

    /**
     * Pictures chosen on this computer, each as a whole: many are cropped already, and what looks like the page in
     * those may only be a part of it. PDFs among them open as finished pages.
     */
    fun pictures(paths: List<Path>, work: Path): Opened = open(paths, work, photos = true, findPage = false)

    /** Photos just taken with the camera: the page is looked for in each. */
    fun taken(paths: List<Path>, work: Path): Opened = open(paths, work, photos = true, findPage = true)

    /** The photos of a large sheet, joined in the folder [work] and saved there. Its edges are looked for like those of any page. */
    internal fun joined(sheet: LargeSheet, work: Path): EditPage {
        Files.createDirectories(work)
        val picture = work.resolve("Large sheet.jpg")
        val frame = SheetWork.join(sheet, { Paths.get(it) }, picture)
        return EditPage(
            id = EditPage.newId(),
            source = picture,
            from = "${sheet.joined.size} photos",
            earlier = false,
            corners = ImageProcessor.findPage(picture, around = frame) ?: frame,
            filter = PageFilter.MAGIC,
            hideBackground = true,
            looked = true,
        )
    }

    /** A file received from the phone (a finished page, or a PDF of them), to change and save again. */
    fun finished(path: Path, work: Path, mostPages: Int = Int.MAX_VALUE): Opened = open(listOf(path), work, photos = false, findPage = false, mostPages)

    private fun open(paths: List<Path>, work: Path, photos: Boolean, findPage: Boolean, mostPages: Int = Int.MAX_VALUE): Opened {
        val pages = mutableListOf<EditPage>()
        val problems = mutableListOf<String>()
        for (path in paths) {
            val name = path.fileName.toString()
            if (!Files.isRegularFile(path)) {
                problems += "\"$name\" isn't there any more. It may have been moved or deleted."
                continue
            }
            try {
                when {
                    isPdf(path) -> pages += pdfPages(path, work, mostPages)
                    PictureFiles.isPicture(path) -> {
                        PictureFiles.sizeOf(path) ?: throw IOException("\"$name\" can't be opened as a picture. It may be damaged.")
                        pages += EditPage(
                            id = EditPage.newId(),
                            source = path,
                            from = name,
                            earlier = !photos,
                            corners = Corners.WHOLE,
                            filter = if (photos) PageFilter.MAGIC else PageFilter.ORIGINAL,
                            // In a whole picture everything is wanted, also what is around the page.
                            hideBackground = findPage,
                            looked = !findPage,
                        )
                    }
                    else -> throw IOException("\"$name\" isn't a picture or a PDF. Scancade opens JPG, PNG, WEBP, BMP, GIF and PDF files.")
                }
            } catch (e: java.nio.file.NoSuchFileException) {
                problems += "\"$name\" isn't there any more. It may have been moved or deleted."
            } catch (e: OutOfMemoryError) {
                problems += "\"$name\" is too large for this computer's free memory. Close other programs and try again."
            } catch (e: IOException) {
                problems += if (e is PdfPages.NotEditable) "\"$name\" can't be edited. ${e.message}" else e.message ?: "\"$name\" couldn't be opened."
            }
        }
        return Opened(pages, problems)
    }

    private fun pdfPages(path: Path, work: Path, most: Int): List<EditPage> {
        val name = path.fileName.toString()
        if (Files.size(path) > LARGEST_PDF) throw PdfPages.NotEditable("It is larger than 1 GB.")
        val read = PdfPages.read(Files.readAllBytes(path), most)
        Files.createDirectories(work)
        val id = UUID.randomUUID().toString().take(8)
        return read.mapIndexed { i, page ->
            val file = work.resolve("$id-page-${i + 1}.jpg")
            // PDFs say themselves how a page is turned; a camera's note inside the picture doesn't count there.
            Files.write(file, Exif.withoutTurn(page.jpeg))
            EditPage(
                id = EditPage.newId(),
                source = file,
                from = if (read.size == 1) name else "$name, page ${i + 1}",
                earlier = true,
                corners = Corners.WHOLE,
                turns = page.rotate / 90,
                filter = PageFilter.ORIGINAL,
                hideBackground = false,
                looked = true,
            )
        }
    }

    private const val LARGEST_PDF = 1L shl 30

    /** Where pages taken out of PDFs wait while they are edited; each editor has its own folder. */
    fun newWorkFolder(home: Path = SettingsStore.homeFolder()): Path = home.resolve("editing").resolve(UUID.randomUUID().toString())

    /** Folders left behind when Scancade was closed while editing; they hold copies of private pages. */
    fun cleanUp(home: Path = SettingsStore.homeFolder(), olderThan: Duration = Duration.ofMinutes(10)) {
        val editing = home.resolve("editing")
        if (!Files.isDirectory(editing)) return
        val before = Instant.now().minus(olderThan)
        runCatching {
            Files.list(editing).use { folders ->
                folders.filter { runCatching { Files.getLastModifiedTime(it).toInstant().isBefore(before) }.getOrDefault(false) }
                    .forEach { runCatching { it.toFile().deleteRecursively() } }
            }
        }
    }

    /** Whether a picture has only the name that a camera or another program gave it. */
    fun saysNothing(path: Path): Boolean =
        Regex("""\p{L}+""").findAll(path.fileName.toString().substringBeforeLast('.')).all { it.value.lowercase() in meaningless }

    /** The words in names such as IMG_20260314, Screenshot (2), WhatsApp Image 2026-03-14 at 10.11 or Photo 1. */
    private val meaningless = setOf(
        "img", "dsc", "dscn", "dscf", "pxl", "mvimg", "mp", "fb", "wa", "cam", "photo", "image", "picture", "pic", "scan", "scanned",
        "screenshot", "whatsapp", "signal", "received", "untitled", "document", "file", "copy", "of", "at", "am", "pm",
    )

    /** A name to save under: the first file's own, and "edited" when it was a file from the phone. */
    fun suggestedName(paths: List<Path>, edited: Boolean): String {
        val first = paths.firstOrNull()?.fileName?.toString()?.substringBeforeLast('.')?.ifBlank { null } ?: "Scancade pages"
        return if (edited) "$first edited" else first
    }
}
