package com.scancade.scanner.desktop.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scancade.scanner.desktop.Prefs
import com.scancade.scanner.desktop.plural
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite
import com.scancade.scanner.ui.pixel.pixelPanel

private const val SUPPORT = "https://ko-fi.com/peripazine"

class SettingsActions(
    val back: () -> Unit = {},
    val rename: (String) -> Unit = {},
    val changeFolder: () -> Unit = {},
    val openFolder: () -> Unit = {},
    val setRemember: (Boolean) -> Unit = {},
    val forget: () -> Unit = {},
    val clearHistory: () -> Unit = {},
    val openLicenses: () -> Unit = {},
    val openSignatures: () -> Unit = {},
    val openWeb: (String) -> Unit = {},
)

@Composable
fun SettingsScreen(prefs: Prefs, version: String, historySize: Int, actions: SettingsActions, updates: (@Composable () -> Unit)? = null, scroll: ScrollState = rememberScrollState()) {
    Column(Modifier.fillMaxSize()) {
        PixelTopBar("Settings", onBack = actions.back, modifier = Modifier.padding(horizontal = 4.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            VerticalScrollbar(
                rememberScrollbarAdapter(scroll),
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 6.dp, bottom = 8.dp),
            )
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SettingsPanel(PixelIcons.Computer, "This computer") {
                    Text("Name shown on your phone", style = MaterialTheme.typography.bodyLarge)
                    NameField(prefs.name, actions.rename)
                    Text("The phone says \"Sending to ${prefs.name}\".", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                }
                SettingsPanel(PixelIcons.Folder, "Save files to") {
                    Text(prefs.folder.toString(), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PixelButton("Change…", actions.changeFolder, kind = ButtonKind.SECONDARY)
                        PixelButton("Open folder", actions.openFolder, icon = PixelIcons.Folder)
                    }
                    Text(
                        "Files are never overwritten: a second \"Receipt.pdf\" is saved as \"Receipt (1).pdf\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = Px.Muted,
                    )
                }
                SettingsPanel(PixelIcons.Calendar, "History") {
                    Text(
                        if (historySize == 0) "The history is empty." else "${plural(historySize, "file")} in the history.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "The list of received files stays after Scancade closes. A file you delete, or move out of its " +
                            "folder, leaves the list by itself. Clearing the history empties the list but keeps the files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Px.Muted,
                    )
                    PixelButton(
                        "Clear history",
                        actions.clearHistory,
                        icon = PixelIcons.Trash,
                        kind = ButtonKind.SECONDARY,
                        enabled = historySize > 0,
                    )
                }
                SettingsPanel(PixelIcons.Sign, "Signatures and stamps") {
                    Text(
                        "Save your signature once, and put it on any page with one click: open a page with Edit or Import, then press Sign. " +
                            "They stay on this computer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                    PixelButton("Manage signatures", actions.openSignatures, icon = PixelIcons.Sign, kind = ButtonKind.SECONDARY)
                }
                SettingsPanel(PixelIcons.Phone, "Your phone") {
                    PixelSwitchRow(
                        title = "Remember this phone",
                        subtitle = "Keeps the same code after Scancade restarts, so the phone can send without scanning again. " +
                            "Leave it off on a shared computer.",
                        checked = prefs.remember,
                        onChange = actions.setRemember,
                    )
                    PixelButton(
                        "Forget phone and make a new code",
                        actions.forget,
                        kind = ButtonKind.SECONDARY,
                        enabled = prefs.remember,
                    )
                }
                if (updates != null) SettingsPanel(PixelIcons.Sparkle, "Updates") { updates() }
                SettingsPanel(PixelIcons.Shield, "Privacy") {
                    Text(
                        "Scancade receives files only from your own phone, over your own Wi-Fi: no file goes through the internet " +
                            "or an account. Each file is encrypted with a key that exists only in the QR code on this screen, so " +
                            "others on the network can't read or change it. Scancade only listens while this window is open. " +
                            "The history keeps only names, sizes and times, on this computer. Only updates use the internet: " +
                            "Scancade reads from GitHub which version is the newest and what is new in it, and gets it from there when you want it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                    Text(
                        "If Windows asks whether to allow Scancade on networks, allow it on private networks. " +
                            "Your Wi-Fi must be set to Private in Windows for the phone to reach this computer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                }
                SettingsPanel(PixelIcons.Contract, "Licenses") {
                    Text(
                        "Scancade is free to use, change and share under the MIT License. It is made with the work of others, who " +
                            "share it under licenses of their own.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                    PixelButton("Show the licenses", actions.openLicenses, kind = ButtonKind.SECONDARY)
                }
                SettingsPanel(PixelIcons.Heart, "Support Scancade") {
                    Text(
                        "Scancade is free for everyone, and we make it for free. If it helps you, you can support it on Ko-fi, as much or " +
                            "as little as you like. Everyone gets the same app, with or without it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                    PixelButton("Support on Ko-fi", { actions.openWeb(SUPPORT) }, icon = PixelIcons.Heart, kind = ButtonKind.SECONDARY)
                    Text("Opens ${SUPPORT.removePrefix("https://")} in your browser.", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
                }
                Text("Scancade Desktop $version · transfer protocol v1", style = MaterialTheme.typography.labelSmall, color = Px.Muted)
            }
        }
    }
}

/** Saves when you press Enter or leave the field; an empty name is not saved. */
@Composable
private fun NameField(name: String, onRename: (String) -> Unit) {
    var text by remember(name) { mutableStateOf(name) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    BasicTextField(
        value = text,
        onValueChange = { text = it.filter { c -> c >= ' ' }.take(40) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
        cursorBrush = SolidColor(Px.Yellow),
        interactionSource = source,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onRename(text.trim()) }),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { if (!it.isFocused && text.isNotBlank() && text.trim() != name) onRename(text.trim()) },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .pixelPanel(fill = Px.Night, border = if (focused) Px.Yellow else Px.Line)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) { inner() }
        },
    )
}

@Composable
internal fun SettingsPanel(icon: Sprite, title: String, content: @Composable ColumnScope.() -> Unit) {
    PixelPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(icon, contentDescription = null, tint = Px.Yellow)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        content()
    }
}
