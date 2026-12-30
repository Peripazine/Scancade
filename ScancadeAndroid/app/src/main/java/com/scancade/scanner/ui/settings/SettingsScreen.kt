package com.scancade.scanner.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.smart.NamingLanguage
import com.scancade.scanner.ui.UpdateSettings
import com.scancade.scanner.ui.appContainer
import com.scancade.scanner.ui.openWeb
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelChip
import com.scancade.scanner.ui.pixel.PixelIcon
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelPanel
import com.scancade.scanner.ui.pixel.PixelSwitchRow
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.Sprite

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit, onOpenSignatures: () -> Unit) {
    val context = LocalContext.current
    val container = appContainer()
    val settings = container.settings
    val autoCapture by settings.autoCapture.collectAsStateWithLifecycle()
    val liveCamera by settings.liveCamera.collectAsStateWithLifecycle()
    val autoName by settings.autoName.collectAsStateWithLifecycle()
    val languages by settings.namingLanguages.collectAsStateWithLifecycle()
    val defaultFilter by settings.defaultFilter.collectAsStateWithLifecycle()
    val paired by settings.pairedComputer.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = { PixelTopBar("Settings", onBack) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsPanel(PixelIcons.Camera, "New scans") {
                PixelSwitchRow(
                    title = "Auto capture",
                    subtitle = "Scan with Google's scanner, which finds the page and takes the picture by itself. " +
                        "When off, you take the picture yourself.",
                    checked = autoCapture,
                    onChange = settings::setAutoCapture,
                )
                PixelSwitchRow(
                    title = "Live view",
                    subtitle = if (autoCapture) {
                        "Only when Auto capture is off."
                    } else {
                        "Shows the page's corners while you point the camera at it. When off, your phone's own camera app opens " +
                            "instead, and the corners are found after the photo."
                    },
                    checked = liveCamera && !autoCapture,
                    onChange = settings::setLiveCamera,
                    enabled = !autoCapture,
                )
                PixelSwitchRow(
                    title = "Smart naming",
                    subtitle = "Name new scans from their content, e.g. \"Receipt · Golden Bakery · 18 Dec 2026\".",
                    checked = autoName,
                    onChange = settings::setAutoName,
                )
                if (autoName) {
                    Text("Smart naming languages", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NamingLanguage.entries.forEach { language ->
                            val chosen = language in languages
                            PixelChip(
                                language.label,
                                selected = chosen,
                                onClick = {
                                    settings.setNamingLanguages(if (chosen) languages - language else languages + language)
                                    container.repository.nameAgain()
                                },
                                several = true,
                            )
                        }
                    }
                    Text(
                        if (languages.isEmpty()) {
                            "No language chosen: titles stay exactly as they were read."
                        } else {
                            "Choose the languages on your papers. Words that were hard to read are corrected to the closest " +
                                "word in these languages. Scans you named yourself never change."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                }
                Text("Filter", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PageFilter.entries.forEach { filter ->
                        PixelChip(filter.label, selected = defaultFilter == filter, onClick = { settings.setDefaultFilter(filter) })
                    }
                }
            }
            SettingsPanel(PixelIcons.Sign, "Signatures and stamps") {
                Text(
                    "Save your signature once, and put it on any page with a tap: open a scan and choose Sign.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Px.Muted,
                )
                PixelButton("Manage signatures", onOpenSignatures, kind = ButtonKind.SECONDARY)
            }
            SettingsPanel(PixelIcons.Computer, "Computer") {
                val computer = paired
                if (computer == null) {
                    Text(
                        "No computer remembered. Use Send to computer on any document and scan the QR code shown by the Scancade desktop app.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Px.Muted,
                    )
                } else {
                    Text("Paired with ${computer.name}", style = MaterialTheme.typography.bodyLarge)
                    PixelButton("Forget this computer", { settings.setPairedComputer(null) }, kind = ButtonKind.SECONDARY)
                }
            }
            SettingsPanel(PixelIcons.Sparkle, "Updates") { UpdateSettings(container.updates, container.updateDownload, container.version) }
            SettingsPanel(PixelIcons.Shield, "Privacy") {
                Text(
                    "Scancade has no account and no ads. Scanning, text recognition, smart naming and " +
                        "personal-info detection all run on this phone, and your scans leave it only when you share " +
                        "them, save a copy to your own Google Drive, or send them to your own computer, encrypted with a key from " +
                        "its QR code. The Google Drive app does the uploading, so Scancade never sees your Google account. Download saves a copy in " +
                        "this phone's Downloads, where other apps can open it. The update check " +
                        "only reads from GitHub which version is the newest and what is new in it. Google's scanning components may send " +
                        "Google usage and performance statistics.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Px.Muted,
                )
            }
            SettingsPanel(PixelIcons.Contract, "Licenses") {
                Text(
                    "Scancade is free to use, change and share under the MIT License. It is made with the work of others, who share " +
                        "it under licenses of their own. The word lists for Smart naming come from SymSpell by Wolf Garbe (MIT), wordfreq " +
                        "by Robyn Speer and FrequencyWords by Hermit Dave (both CC BY-SA 4.0), shortened and combined.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Px.Muted,
                )
                PixelButton("Show the licenses", onOpenLicenses, kind = ButtonKind.SECONDARY)
            }
            SettingsPanel(PixelIcons.Heart, "Support Scancade") {
                Text(
                    "Scancade is free for everyone, and we make it for free. If it helps you, you can support it on Ko-fi, as much or " +
                        "as little as you like. Everyone gets the same app, with or without it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Px.Muted,
                )
                PixelButton("Support on Ko-fi", { openWeb(context, SUPPORT) }, icon = PixelIcons.Heart, kind = ButtonKind.SECONDARY)
                Text("Opens ${SUPPORT.removePrefix("https://")} in your browser.", style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            }
        }
    }
}

private const val SUPPORT = "https://ko-fi.com/peripazine"

@Composable
private fun SettingsPanel(icon: Sprite, title: String, content: @Composable ColumnScope.() -> Unit) {
    PixelPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(icon, contentDescription = null, tint = Px.Yellow)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        content()
    }
}
