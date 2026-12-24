package com.scancade.scanner.export

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Saves copies of files in the phone's Downloads, in a folder called Scancade, where people and other apps find them. */
class PhoneDownloads(
    private val context: Context,
    /** Before Android 10, apps write into that folder themselves, and people must allow it once. Tests set it. */
    private val olderPhone: () -> Boolean = { Build.VERSION.SDK_INT < 29 },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val needsPermission: Boolean
        get() = olderPhone() && ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED

    /** Like [keep], but once started it is finished even if people leave the screen, which stops whoever waits for this. */
    suspend fun finish(make: suspend () -> ExportResult): String = scope.async { keep(make()) }.await()

    /**
     * Saves all files that were [made] for this, or none, and deletes those temporary ones. Several get a folder of
     * their own. What is there already is never replaced: a second copy gets a number. Returns where they are, in words.
     */
    suspend fun keep(made: ExportResult): String = withContext(Dispatchers.IO) {
        val undo = mutableListOf<() -> Unit>()
        try {
            val own = made.folder?.trim('.', ' ')?.ifEmpty { null }
            // Nobody sees the copies before all of them are complete, not even if the phone switches off meanwhile.
            val (folder, show) = if (olderPhone() || Build.VERSION.SDK_INT < 29) {
                val folder = if (own == null) FOLDER else unused("$FOLDER/$own") { File(downloads(), it).exists() }
                folder to made.files.map { ensureActive(); copy(it, folder, undo) }
            } else {
                val folder = if (own == null) FOLDER else unused("$FOLDER/$own", ::holdsFiles)
                folder to made.files.map { ensureActive(); add(it, folder, made.mime, undo) }
            }
            // People who stopped it until here find nothing of it.
            ensureActive()
            val names = show.map { it() }
            val what = names.singleOrNull()?.let { "\"$it\" is" } ?: "${names.size} pictures are"
            "$what now in Downloads › ${folder.replace("/", " › ")}."
        } catch (e: Throwable) {
            undo.asReversed().forEach { runCatching(it) }
            throw e
        } finally {
            made.delete()
        }
    }

    /** [folder], or with a number behind it, so that two scans with the same name aren't mixed. */
    private fun unused(folder: String, isUsed: (String) -> Boolean): String =
        generateSequence(0) { it + 1 }.map { if (it == 0) folder else "$folder ($it)" }.first { !isUsed(it) }

    /** Android only tells about files that Scancade itself saved there. */
    @RequiresApi(29)
    private fun holdsFiles(folder: String): Boolean = runCatching {
        context.contentResolver.query(
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf("${Environment.DIRECTORY_DOWNLOADS}/$folder/"), null,
        )?.use { it.count > 0 }
    }.getOrNull() ?: false

    /** Gives back what shows the copy under its name, which it returns. Android deletes a copy that is never shown. */
    @RequiresApi(29)
    private fun add(file: File, folder: String, mime: String, undo: MutableList<() -> Unit>): () -> String {
        val store = context.contentResolver
        var refused: Throwable? = null
        fun entry(name: String) = runCatching {
            store.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$folder")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })
        }.onFailure { refused = it }.getOrNull()
        val name = visible(file.name)
        // Android counts up to about thirty files with the same name, and refuses more.
        val uri = entry(name) ?: entry(withTime(name)) ?: throw IOException(CLOSED, refused)
        undo += { store.delete(uri, null, null) }
        (store.openOutputStream(uri, "w") ?: throw IOException(CLOSED)).use { out -> file.inputStream().use { it.copyTo(out) } }
        return {
            val shown = store.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            if (shown < 1) throw IOException(CLOSED)
            runCatching {
                store.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull() ?: name
        }
    }

    @Suppress("DEPRECATION") // The only way there is on those phones.
    private fun downloads() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    /** Like [add], for older phones: until the copy is shown, it has a name that file apps hide. */
    private fun copy(file: File, folder: String, undo: MutableList<() -> Unit>): () -> String {
        val ours = File(downloads(), FOLDER)
        if (!ours.isDirectory && !ours.mkdirs()) throw IOException(CLOSED)
        // Left behind when the phone or Scancade stopped in the middle of saving.
        val longAgo = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1)
        ours.listFiles { left -> left.name.startsWith(PART) && left.lastModified() < longAgo }?.forEach { it.delete() }
        val part = File(ours, "$PART${UUID.randomUUID()}")
        undo += { part.delete() }
        part.outputStream().use { out ->
            file.inputStream().use { it.copyTo(out) }
            out.fd.sync()
        }
        return {
            val place = File(downloads(), folder)
            if (!place.isDirectory) {
                if (!place.mkdirs()) throw IOException(CLOSED)
                undo += { place.delete() } // Only if nothing is in it.
            }
            val name = visible(file.name)
            var copies = 0
            var target = File(place, name)
            while (!target.createNewFile()) target = File(place, "${name.substringBeforeLast('.')} (${++copies}).${file.extension}")
            undo += { target.delete() }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            // Or it isn't listed before the phone restarts.
            MediaScannerConnection.scanFile(context, arrayOf(target.path), null, null)
            target.name
        }
    }

    /** Files whose name starts with a dot aren't shown. */
    private fun visible(name: String) = if (name.startsWith(".")) "_$name" else name

    private fun withTime(name: String) =
        "${name.substringBeforeLast('.')} ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss"))}.${name.substringAfterLast('.')}"

    companion object {
        const val FOLDER = "Scancade"
        const val PERMISSION = Manifest.permission.WRITE_EXTERNAL_STORAGE
        private const val PART = ".scancade-part-"
        private const val CLOSED = "The Downloads folder can't be opened."
    }
}
