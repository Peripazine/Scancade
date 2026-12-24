package com.scancade.scanner.desktop.edit

import com.scancade.scanner.desktop.KnownFolders
import com.scancade.scanner.imaging.Exif
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.turned
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.DosFileAttributes

/** A picture or PDF that can be chosen. */
data class FoundFile(val path: Path, val modified: Long) {
    val name: String get() = path.fileName.toString()
    val isPdf: Boolean get() = name.endsWith(".pdf", ignoreCase = true)
}

/** What a folder holds for someone who looks for pictures: other folders, and the files Scancade can open. */
class FolderContents(val folder: Path, val folders: List<Path>, val files: List<FoundFile>)

/** A folder to start from. */
data class Place(val name: String, val path: Path, val kind: Kind) {
    enum class Kind { PICTURES, DOWNLOADS, DESKTOP, DOCUMENTS, SCANCADE, DRIVE }
}

/** Looking through this computer's folders for pictures. All of it reads the disk, so never on the window's own thread. */
object PictureFolders {

    /** Hidden files and folders are left out, as Windows does. Throws an [IOException] that says why a folder can't be read. */
    fun read(folder: Path, pdfs: Boolean = true): FolderContents {
        val folders = mutableListOf<Path>()
        val files = mutableListOf<FoundFile>()
        try {
            // One level only. This way Windows tells what each thing is together with its name, which stays quick with thousands of photos.
            Files.walkFileTree(folder, emptySet(), 1, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, about: BasicFileAttributes): FileVisitResult {
                    if (about is DosFileAttributes && (about.isHidden || about.isSystem)) return FileVisitResult.CONTINUE
                    if (file.fileName.toString().startsWith(".")) return FileVisitResult.CONTINUE
                    val isFolder = if (about.isSymbolicLink) Files.isDirectory(file) else about.isDirectory
                    when {
                        isFolder -> folders.add(file)
                        PictureFiles.isPicture(file) || (pdfs && Opening.isEditable(file)) -> files.add(FoundFile(file, about.lastModifiedTime().toMillis()))
                    }
                    return FileVisitResult.CONTINUE
                }

                // One file that Windows won't tell about is no reason to hide the others.
                override fun visitFileFailed(file: Path, problem: IOException): FileVisitResult =
                    if (file == folder) throw problem else FileVisitResult.CONTINUE
            })
        } catch (e: NoSuchFileException) {
            throw IOException("This folder isn't there any more.", e)
        } catch (e: java.nio.file.AccessDeniedException) {
            throw IOException("Windows doesn't let Scancade look into this folder.", e)
        } catch (e: IOException) {
            throw IOException("This folder can't be opened just now.", e)
        }
        return FolderContents(folder, folders.sortedWith(compareBy(byName) { it.fileName.toString() }), files)
    }

    fun sorted(files: List<FoundFile>, byName: Boolean): List<FoundFile> {
        val names = compareBy(this.byName, FoundFile::name)
        return files.sortedWith(if (byName) names else compareByDescending(FoundFile::modified).then(names))
    }

    /** As people sort: "Page 2" before "Page 10", and capitals don't matter. */
    val byName: Comparator<String> = Comparator { a, b ->
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val first = a.substring(i).takeWhile { it.isAsciiDigit() }
                val second = b.substring(j).takeWhile { it.isAsciiDigit() }
                val (x, y) = first.trimStart('0') to second.trimStart('0')
                val order = if (x.length != y.length) x.length - y.length else x.compareTo(y)
                if (order != 0) return@Comparator order
                i += first.length
                j += second.length
            } else {
                val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (order != 0) return@Comparator order
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        if (rest != 0) rest else a.compareTo(b)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    /** The usual places for pictures, those that exist. [received] is where scans from the phone go. */
    fun places(received: Path): List<Place> = listOf(
        Place("Pictures", KnownFolders.pictures(), Place.Kind.PICTURES),
        Place("Downloads", KnownFolders.downloads(), Place.Kind.DOWNLOADS),
        Place("Desktop", KnownFolders.desktop(), Place.Kind.DESKTOP),
        Place("Documents", KnownFolders.documents(), Place.Kind.DOCUMENTS),
        Place("From phone", received, Place.Kind.SCANCADE),
    ).filter { Files.isDirectory(it.path) }.distinctBy { it.path }

    /** The folder to show first: [last], or the nearest one above it that is still there, or else the first of the [places]. */
    fun start(last: Path?, places: List<Place>): Path =
        generateSequence(last) { it.parent }.firstOrNull { Files.isDirectory(it) }
            ?: places.firstOrNull()?.path
            ?: Path.of(System.getProperty("user.home"))

    /** A file that is only in the cloud (OneDrive's "Free up space"): reading it would download it. */
    fun isOnlyOnline(file: Path): Boolean = runCatching {
        (Files.getAttribute(file, "dos:attributes") as Int) and ONLY_ONLINE != 0
    }.getOrDefault(false)

    /**
     * A small picture of a file, its longer side about [maxDim]; null if it has none to show. For a PDF from the phone
     * that is its first page.
     */
    fun small(file: FoundFile, maxDim: Int): Raster? = try {
        when {
            file.isPdf -> if (Files.size(file.path) > LARGEST_PDF) null else {
                val first = PdfPages.read(Files.readAllBytes(file.path)).first()
                PictureFiles.small(Exif.withoutTurn(first.jpeg), file.name, maxDim)?.turned(first.rotate / 90)
            }
            Files.size(file.path) > LARGEST_PICTURE -> null
            else -> PictureFiles.small(Files.readAllBytes(file.path), file.name, maxDim)
        }
    } catch (e: IOException) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** Windows' notes that a file isn't on this computer: offline, recall when opened, recall when read. */
    private const val ONLY_ONLINE = 0x1000 or 0x40000 or 0x400000
    private const val LARGEST_PDF = 30L shl 20
    private const val LARGEST_PICTURE = 100L shl 20
}
