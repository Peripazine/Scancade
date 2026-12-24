package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.LicenseFiles
import com.scancade.scanner.ui.licenses.LicensePages
import com.scancade.scanner.ui.pixel.PixelTopBar

/** What the app is made of, from the texts that come with it, so it works without internet. */
@Composable
fun LicensesScreen(onBack: () -> Unit, onWeb: (String) -> Unit, startAt: String? = null) {
    LicensePages(
        all = remember { LicenseFiles.all() },
        read = LicenseFiles::read,
        onWeb = onWeb,
        onBack = onBack,
        padding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
        startAt = startAt,
    ) { back, scroll, page ->
        Column(Modifier.fillMaxSize()) {
            PixelTopBar("Licenses", onBack = back, modifier = Modifier.padding(horizontal = 4.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                VerticalScrollbar(
                    rememberScrollbarAdapter(scroll),
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 6.dp, bottom = 8.dp),
                )
                Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { page() }
            }
        }
    }
}
