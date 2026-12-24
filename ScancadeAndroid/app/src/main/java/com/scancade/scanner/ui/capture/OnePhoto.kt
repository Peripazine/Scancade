package com.scancade.scanner.ui.capture

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.scancade.scanner.export.ShareUtil
import com.scancade.scanner.ui.appContainer
import java.io.File

/** The camera and gallery take a moment to open; a second tap in that time must not open them twice. */
internal class OneTap {
    private var last = 0L

    fun tooSoon(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - last < 1000) return true
        last = now
        return false
    }
}

/** Said when Android may not let this app use the camera: it doesn't ask again after the second no. */
internal const val NO_CAMERA = "Scancade may not use the camera. Allow it in Android's settings under Apps > Scancade > Permissions, or choose a photo you already have."

/** Goes on once the user has allowed the camera, which Android asks them the first time. */
@Composable
internal fun rememberCameraPermission(onAllowed: () -> Unit, onRefused: () -> Unit): () -> Unit =
    rememberPermission(Manifest.permission.CAMERA, onAllowed, onRefused)

/** Goes on once the user has allowed this. */
@Composable
internal fun rememberPermission(permission: String, onAllowed: () -> Unit, onRefused: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnAllowed by rememberUpdatedState(onAllowed)
    val currentOnRefused by rememberUpdatedState(onRefused)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) currentOnAllowed() else currentOnRefused()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            currentOnAllowed()
        } else {
            ask.launch(permission)
        }
    }
}

/**
 * Opens the phone's own camera app for one photo, which it hands over as a file of ours, or null if none was taken.
 * Android may close this app while the camera is open, so what is needed afterwards is saved state.
 */
@Composable
internal fun rememberCamera(onPhoto: (String?) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val files = appContainer().files
    val currentOnPhoto by rememberUpdatedState(onPhoto)
    val currentOnError by rememberUpdatedState(onError)
    /** The file the camera app is writing to. */
    var awaited by rememberSaveable { mutableStateOf<String?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val path = awaited
        awaited = null
        if (path != null && taken && File(path).length() > 0) {
            currentOnPhoto(path)
        } else {
            path?.let { File(it).delete() }
            currentOnPhoto(null)
        }
    }
    fun failed(why: String) {
        awaited = null
        currentOnPhoto(null)
        currentOnError(why)
    }
    // An app that uses the camera itself, as the live view does, needs the permission for the camera app as well.
    return rememberCameraPermission(onRefused = { failed(NO_CAMERA) }, onAllowed = {
        val file = files.newCameraFile()
        awaited = file.path
        try {
            camera.launch(ShareUtil.uriFor(context, file))
        } catch (e: ActivityNotFoundException) {
            failed("No camera app was found on this phone.")
        } catch (e: SecurityException) {
            failed("The camera app could not be opened.")
        }
    })
}
