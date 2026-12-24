package com.scancade.scanner.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object ShareUtil {

    /** The Google Drive app. AndroidManifest.xml names it too, or Android would say that it isn't there. */
    const val DRIVE = "com.google.android.apps.docs"

    /** An address another app can use for one of our temporary files (see res/xml/file_paths.xml). */
    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun shareFiles(context: Context, files: List<File>, mime: String, title: String = "Share") {
        if (files.isEmpty()) return
        context.startActivity(Intent.createChooser(sending(context, files, mime), title))
    }

    /** Whether files can be saved to Google Drive here: its app is on this phone and not switched off. */
    fun hasDrive(context: Context): Boolean = driveWindow(context, Intent(Intent.ACTION_SEND).setType(PDF)) != null

    /**
     * Opens the upload window of the Google Drive app, where people choose the account and the folder. The app does the
     * uploading, so Scancade needs no Google account and sees nothing of what is in the Drive. False if it doesn't open.
     */
    fun saveToDrive(context: Context, files: List<File>, mime: String): Boolean {
        if (files.isEmpty()) return false
        val intent = sending(context, files, mime)
        val window = driveWindow(context, intent) ?: return false
        return try {
            context.startActivity(intent.setClassName(DRIVE, window))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /** The app may also take texts for other things, such as copying them. The window that takes PDFs is the one that uploads. */
    private fun driveWindow(context: Context, intent: Intent): String? {
        fun able(type: String?) = context.packageManager
            .queryIntentActivities(Intent(intent.action).setType(type).setPackage(DRIVE), 0)
            .map { it.activityInfo }.filter { it.exported }.map { it.name }
        val uploading = able(PDF)
        return able(intent.type).firstOrNull { it in uploading }
    }

    private fun sending(context: Context, files: List<File>, mime: String): Intent {
        val uris = files.map { uriFor(context, it) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        return intent.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun shareText(context: Context, text: String, title: String = "Share text") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    private const val PDF = "application/pdf"
}
