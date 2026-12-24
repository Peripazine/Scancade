package com.scancade.scanner

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore.MediaColumns
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** The phone's Downloads as Android 10 and later offer them to apps. Robolectric has none of its own. */
class PretendDownloads : ContentProvider() {

    class Entry(val folder: String, val name: String, val mime: String, val file: File, var pending: Boolean)

    val entries = sortedMapOf<Long, Entry>()
    /** Names it refuses, as Android does after about thirty copies. */
    var refuses: (String) -> Boolean = { false }
    /** The storage is full from this file on. */
    var fullAfter = Int.MAX_VALUE

    /** Happens while each file is being written. */
    var whileWriting: () -> Unit = {}

    /** What people see in their Downloads. */
    val seen: Map<String, File> get() = entries.values.filter { !it.pending }.associate { "${it.folder}/${it.name}" to it.file }

    override fun onCreate() = true

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        check(uri.path == "/external_primary/downloads") { "$uri" }
        val folder = values!!.getAsString(MediaColumns.RELATIVE_PATH)
        val wanted = values.getAsString(MediaColumns.DISPLAY_NAME)
        check(!refuses(wanted)) { "Failed to build unique file" }
        val taken = entries.values.filter { it.folder == folder }.map { it.name }
        val base = wanted.substringBeforeLast('.')
        val name = generateSequence(0) { it + 1 }.map { if (it == 0) wanted else "$base ($it).${wanted.substringAfterLast('.')}" }.first { it !in taken }
        val id = (entries.keys.maxOrNull() ?: 0) + 1
        val file = File.createTempFile("download", null)
        val full = entries.size >= fullAfter
        entries[id] = Entry(folder, name, values.getAsString(MediaColumns.MIME_TYPE), file, values.getAsInteger(MediaColumns.IS_PENDING) == 1)
        val address = ContentUris.withAppendedId(uri, id)
        shadowOf(context!!.contentResolver).registerOutputStreamSupplier(address) {
            whileWriting()
            if (!full) file.outputStream() else object : OutputStream() {
                override fun write(b: Int) = throw IOException("write failed: ENOSPC (No space left on device)")
            }
        }
        return address
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        entries.getValue(ContentUris.parseId(uri)).pending = values!!.getAsInteger(MediaColumns.IS_PENDING) == 1
        return 1
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        if (selection != null) {
            check(selection == "relative_path = ?") { selection }
            MatrixCursor(arrayOf(MediaColumns._ID)).apply { entries.filterValues { "${it.folder}/" == selectionArgs!!.single() }.keys.forEach { addRow(arrayOf(it)) } }
        } else {
            MatrixCursor(arrayOf(MediaColumns.DISPLAY_NAME)).apply { addRow(arrayOf(entries.getValue(ContentUris.parseId(uri)).name)) }
        }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = if (entries.remove(ContentUris.parseId(uri)) == null) 0 else 1

    override fun getType(uri: Uri): String? = null

    companion object {
        fun install(): PretendDownloads = Robolectric.buildContentProvider(PretendDownloads::class.java).create("media").get()
    }
}
