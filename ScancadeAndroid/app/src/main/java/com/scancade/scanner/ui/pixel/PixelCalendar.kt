package com.scancade.scanner.ui.pixel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// This file is the same in both apps.

/**
 * Asks for a day. Material's own window for this is 360 dp wide on every screen, and cut off on narrower ones; here
 * everything gets a little smaller instead. Where there is no height for a calendar, the date is typed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PixelDateDialog(start: LocalDate, confirm: String, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
            val low = maxHeight < 580.dp
            // The calendar counts in midnights UTC. It breaks down at a day outside its years, which a misread date can be.
            val state = rememberDatePickerState(
                initialSelectedDateMillis = start.takeIf { it.year in DatePickerDefaults.YearRange }?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
                initialDisplayMode = if (low) DisplayMode.Input else DisplayMode.Picker,
            )
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density * (maxWidth / WIDE).coerceAtMost(1f), density.fontScale),
                LocalContentColor provides Color.White,
            ) {
                Column(Modifier.width(WIDE).pixelPanel(border = Px.Cyan).padding(4.dp)) {
                    DatePicker(
                        state,
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        title = null,
                        colors = DatePickerDefaults.colors(containerColor = Color.Transparent),
                    )
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                        PixelButton("Cancel", onDismiss, kind = ButtonKind.SECONDARY)
                        PixelButton(
                            confirm,
                            { state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } },
                            enabled = state.selectedDateMillis != null,
                        )
                    }
                }
            }
        }
    }
}

private val WIDE = 370.dp
