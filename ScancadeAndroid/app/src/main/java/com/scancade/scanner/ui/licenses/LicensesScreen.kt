package com.scancade.scanner.ui.licenses

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.scancade.scanner.licenses.Licensed
import com.scancade.scanner.licenses.Licenses
import com.scancade.scanner.ui.openWeb
import com.scancade.scanner.ui.pixel.PixelTopBar
import java.io.IOException

/** What the app is made of, from the texts inside it, so it works without internet. */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LicensePages(
        all = remember { licenses(context) },
        read = { file -> readAsset(context, file) },
        onWeb = { address -> openWeb(context, address) },
        onBack = onBack,
        padding = PaddingValues(12.dp),
    ) { back, _, page ->
        BackHandler(onBack = back)
        Scaffold(containerColor = Color.Transparent, topBar = { PixelTopBar("Licenses", back) }) { bars ->
            Box(Modifier.fillMaxSize().padding(bars)) { page() }
        }
    }
}

fun licenses(context: Context): List<Licensed> =
    Licenses.read(readAsset(context, "licenses/licenses.txt").orEmpty()) { index -> Licenses.texts(readAsset(context, index).orEmpty()) }

private fun readAsset(context: Context, file: String): String? = try {
    context.assets.open(file).bufferedReader().use { it.readText() }
} catch (e: IOException) {
    null
}
