package com.scancade.scanner.data

import android.content.Context
import android.net.Uri
import com.scancade.scanner.imaging.ImageProcessor
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** All scans live in the app's private storage. Only copies leave it, when people share, send or save them somewhere. */
class FileStore(private val context: Context) {

    private val root = File(context.filesDir, DOCS)
    private val exports = File(context.cacheDir, "exports")
    private val camera = File(context.cacheDir, "camera")

    fun newPageFile(documentId: Long, suffix: String, ending: String = "jpg"): File =
        File(folderOf(documentId).apply { mkdirs() }, "${UUID.randomUUID()}_$suffix.$ending")

    /** Where the pages of a document are, and the signatures on them. */
    fun folderOf(documentId: Long) = File(root, documentId.toString())

    /** Copies a scanned page in completely, or leaves nothing behind and throws. */
    fun copyIn(uri: Uri, dest: File) {
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The scanned page could not be opened.")
            input.use { src ->
                FileOutputStream(dest).use { out ->
                    src.copyTo(out)
                    out.fd.sync()
                }
            }
            if (ImageProcessor.sizeOf(dest.path) == null) throw IOException("The scanned page is not a readable picture.")
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
    }

    /**
     * The scanner leaves its own copy of every page in our cache. Once a page is saved that copy is
     * removed, so a document the user deletes is really gone. Pictures outside our cache are not touched.
     */
    fun discardScannerCopy(uri: Uri) {
        if (uri.scheme == "file") uri.path?.let(::discardCopy)
    }

    /** The same for a [path]. */
    fun discardCopy(path: String) {
        val file = File(path).canonicalFile
        if (file.startsWith(context.cacheDir.canonicalFile)) file.delete()
    }

    fun delete(path: String?) {
        if (path != null) File(path).delete()
    }

    fun deleteDocument(documentId: Long) {
        File(root, documentId.toString()).deleteRecursively()
    }

    /**
     * A fresh folder for one export, shared through FileProvider. Each export has its own, because
     * the app that received the last one may still be reading it.
     */
    fun newExportFolder(): File {
        purgeTemporary()
        return File(exports, UUID.randomUUID().toString()).apply { mkdirs() }
    }

    /** Where the phone's camera app puts a photo for us, and where the page cut out of it waits to be saved. */
    fun newCameraFile(): File = File(camera.apply { mkdirs() }, "${UUID.randomUUID()}.jpg")

    /** Whether there is still room for a good number of photos. */
    fun hasRoom(): Boolean = camera.apply { mkdirs() }.usableSpace > 300_000_000

    /** Clears shared copies after an hour, and pages left by cancelled scans after a day. */
    fun purgeTemporary(now: Long = System.currentTimeMillis()) {
        exports.listFiles()?.filter { now - it.lastModified() > TimeUnit.HOURS.toMillis(1) }?.forEach { it.deleteRecursively() }
        context.cacheDir.listFiles { file -> file.isDirectory && (file.name.startsWith("mlkit_docscan") || file == camera) }
            ?.flatMap { it.listFiles().orEmpty().toList() }
            ?.filter { now - it.lastModified() > TimeUnit.DAYS.toMillis(1) }
            ?.forEach { it.deleteRecursively() }
    }

    companion object {
        /** The folder in the app's private storage with one folder of pages for every document. */
        const val DOCS = "docs"
    }
}
