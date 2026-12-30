package com.scancade.scanner.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.scancade.scanner.AppContainer
import com.scancade.scanner.ScancadeApp
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.ui.capture.rememberPhotoScanner
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as ScancadeApp).container

fun Context.findActivity(): Activity {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    error("No activity in context")
}

class DocumentScanner(
    /** Takes new pictures, the way the user chose under Settings > Auto capture. */
    val scan: () -> Unit,
    /** Takes both sides of an ID, one after the other. */
    val scanCard: () -> Unit,
    /** Joins several photos of a sheet that is too large for one. */
    val scanSheet: () -> Unit,
    /** Takes photos of a book while somebody leafs through it, and makes a page of each of its pages. */
    val scanBook: () -> Unit,
    val importPhotos: () -> Unit,
    /** While photos are being turned into pages, the screen to show instead of the caller's own. */
    val screen: (@Composable () -> Unit)?,
)

@Composable
fun rememberDocumentScanner(onScanned: (List<ScannedPage>) -> Unit, onError: (String) -> Unit, onCard: (List<ScannedPage>) -> Unit = onScanned): DocumentScanner {
    val auto by appContainer().settings.autoCapture.collectAsStateWithLifecycle()
    val google = rememberGoogleScanner(onScanned, onError)
    val photos = rememberPhotoScanner(onScanned, onError, onCard)
    // Google's scanner can't say which side is next, so IDs are always scanned here.
    return DocumentScanner(if (auto) google else photos.takePhoto, photos.takeCard, photos.takeSheet, photos.takeBook, photos.importPhotos, photos.screen)
}

/**
 * The ML Kit document scanner: live edge detection, auto-capture, perspective crop, rotate,
 * clean-up (removes fingers, stains) and gallery import, all on-device. It has no setting to
 * turn auto-capture off. Result: the cropped page images.
 */
@Composable
private fun rememberGoogleScanner(onScanned: (List<ScannedPage>) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnScanned by rememberUpdatedState(onScanned)
    val currentOnError by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pages = scan?.pages?.map { ScannedPage(it.imageUri) }.orEmpty()
            if (pages.isNotEmpty()) currentOnScanned(pages)
        }
    }
    // Only loaded when used: with Auto capture off, nothing here depends on Google's scanner.
    val scanner = remember {
        lazy {
            GmsDocumentScanning.getClient(
                GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(100)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
            )
        }
    }
    // The scanner takes a moment to open; a second tap in that time must not open it twice.
    var starting by remember { mutableStateOf(false) }
    return {
        if (!starting) {
            starting = true
            scanner.value.getStartScanIntent(context.findActivity()).addOnCompleteListener { task ->
                starting = false
                if (task.isSuccessful) {
                    // Launching throws if the user has already left this screen. Then there is nothing to open.
                    runCatching { launcher.launch(IntentSenderRequest.Builder(task.result).build()) }
                        .onFailure { Log.w("Scanner", "The screen was closed before the scanner opened", it) }
                } else {
                    Log.w("Scanner", "The scanner did not open", task.exception)
                    val unsupported = (task.exception as? MlKitException)?.errorCode == MlKitException.UNSUPPORTED
                    currentOnError(
                        if (unsupported) {
                            "Google's scanner doesn't run on this phone. Turn off Auto capture in Settings to use your camera instead."
                        } else {
                            "Google's scanner isn't ready. Check your internet connection and try again, or turn off Auto capture in Settings."
                        },
                    )
                }
            }
        }
    }
}

/** Opens Google's QR scanner (no camera permission needed) to read the desktop's pairing code. */
fun scanPairingQr(context: Context, onResult: (String) -> Unit, onError: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()
    GmsBarcodeScanning.getClient(context, options)
        .startScan()
        .addOnSuccessListener { barcode ->
            val raw = barcode.rawValue
            if (raw.isNullOrBlank()) onError("That QR code is empty.") else onResult(raw)
        }
        .addOnFailureListener { e ->
            Log.w("Scanner", "The QR scanner did not open", e)
            onError("The QR scanner isn't ready. Check your internet connection and try again.")
        }
}

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val dayTimeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

fun formatDay(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(dayFormat)

fun formatDayTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(dayTimeFormat)
