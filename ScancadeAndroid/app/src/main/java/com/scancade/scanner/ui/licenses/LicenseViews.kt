package com.scancade.scanner.ui.licenses

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scancade.scanner.licenses.LicenseText
import com.scancade.scanner.licenses.Licensed
import com.scancade.scanner.licenses.Licenses
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.pixelPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** With more texts than this, an entry shows their names, and each opens on its own. */
private const val MOST_TOGETHER = 3

/**
 * The Licenses page: everything the app is made of, then what was tapped, then one of its texts. This file is the same
 * in both apps; [frame] is the screen around it, with a way back and, on a computer, a scroll bar.
 */
@Composable
fun LicensePages(
    all: List<Licensed>,
    read: (String) -> String?,
    onWeb: (String) -> Unit,
    onBack: () -> Unit,
    padding: PaddingValues,
    /** The entry to begin with, for pictures of it. */
    startAt: String? = null,
    frame: @Composable (back: () -> Unit, scroll: LazyListState, page: @Composable () -> Unit) -> Unit,
) {
    var opened by rememberSaveable { mutableStateOf(startAt) }
    var reading by rememberSaveable { mutableStateOf<String?>(null) }
    val one = all.find { it.name == opened }
    val text = one?.texts?.find { it.file == reading }
    val listScroll = rememberLazyListState()
    if (one == null) {
        frame(onBack, listScroll) { Everything(all, listScroll, padding) { opened = it.name } }
        return
    }
    // Coming back from one of its texts, an entry is where it was left.
    key(one.name) {
        val scroll = rememberLazyListState()
        if (text == null) {
            frame({ opened = null }, scroll) { Entry(one, read, scroll, padding, onWeb) { reading = it.file } }
        } else {
            val textScroll = rememberLazyListState()
            frame({ reading = null }, textScroll) { OneText(text, read, textScroll, padding) }
        }
    }
}

@Composable
private fun Everything(all: List<Licensed>, scroll: LazyListState, padding: PaddingValues, onOpen: (Licensed) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), scroll, padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "Scancade is made with the work of many people, who let others use it under these licenses. Choose one to read it.",
                Modifier.padding(bottom = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = Px.Muted,
            )
        }
        items(all) { one -> Choice(one.name, one.license) { onOpen(one) } }
    }
}

@Composable
private fun Entry(one: Licensed, read: (String) -> String?, scroll: LazyListState, padding: PaddingValues, onWeb: (String) -> Unit, onOpen: (LicenseText) -> Unit) {
    val together = one.texts.takeIf { it.size <= MOST_TOGETHER }.orEmpty()
    val texts = together.map { paragraphs(it, read) }
    var showLibraries by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
        item {
            PixelPanel {
                Text(one.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = Px.Yellow)
                Text(one.license, style = MaterialTheme.typography.bodyLarge)
                Text("By ${one.by}", style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
                Text(one.about, style = MaterialTheme.typography.bodyMedium, color = Px.Muted)
                one.web?.let { address -> PixelButton("Open its web page", { onWeb(address) }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY) }
                if (one.libraries.isNotEmpty()) {
                    val what = if (one.libraries.size == 1) "its library" else "its ${one.libraries.size} libraries"
                    PixelButton(if (showLibraries) "Hide $what" else "Show $what", { showLibraries = !showLibraries }, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
                }
                if (showLibraries) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (library in one.libraries) Text(readable(library), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        together.zip(texts).forEach { (text, lines) -> written(text.title, lines) }
        if (together.isEmpty()) items(one.texts) { text -> Choice(text.title, null, Modifier.padding(top = 8.dp)) { onOpen(text) } }
    }
}

@Composable
private fun OneText(text: LicenseText, read: (String) -> String?, scroll: LazyListState, padding: PaddingValues) {
    val lines = paragraphs(text, read)
    LazyColumn(Modifier.fillMaxSize(), scroll, padding) { written(text.title, lines) }
}

/** A heading and the text under it, one item for each paragraph: some of these texts are as long as a book. */
private fun LazyListScope.written(title: String, lines: List<String>) {
    item {
        Text(title, Modifier.padding(top = 16.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Px.Yellow)
    }
    itemsIndexed(lines) { i, line ->
        Text(
            line,
            Modifier
                .fillMaxWidth()
                .background(Px.Night)
                .padding(horizontal = 12.dp)
                .padding(top = if (i == 0) 12.dp else 5.dp, bottom = if (i == lines.lastIndex) 12.dp else 5.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Empty for the moment that reading it takes. */
@Suppress("ProduceStateDoesNotAssignValue") // It does; the code check of Android can't see it.
@Composable
private fun paragraphs(text: LicenseText, read: (String) -> String?): List<String> {
    val lines by produceState(emptyList<String>(), text.file) {
        value = withContext(Dispatchers.IO) { read(text.file)?.let(Licenses::paragraphs) } ?: listOf("This text couldn't be opened.")
    }
    return lines
}

/** "com.google.zxing:core:3.5.3" with room to break the line. */
private fun readable(library: String): String = library.substringBeforeLast(':').replace(":", " : ") + "  " + library.substringAfterLast(':')

@Composable
private fun Choice(title: String, subtitle: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pixelPanel()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
        Text("›", style = MaterialTheme.typography.titleMedium, color = Px.Yellow)
    }
}
