package com.scancade.scanner.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scancade.scanner.R
import com.scancade.scanner.ui.pixel.PixelBackground
import com.scancade.scanner.ui.pixel.PixelCorners
import com.scancade.scanner.ui.pixel.Px

private val PixelText = FontFamily(Font(R.font.scancade_pixel))
private val PixelTitle = FontFamily(Font(R.font.scancade_title))

/** Scancade is always dark, like the arcade cabinets it is named after. */
private val Colors = darkColorScheme(
    primary = Px.Yellow,
    onPrimary = Px.Ink,
    primaryContainer = Px.PanelHigh,
    onPrimaryContainer = Color.White,
    secondary = Px.Cyan,
    onSecondary = Px.Night,
    secondaryContainer = Color(0xFF143E5C),
    onSecondaryContainer = Color(0xFFC9F3FF),
    tertiary = Px.Teal,
    onTertiary = Px.Night,
    background = Px.Navy,
    onBackground = Color.White,
    surface = Px.Panel,
    onSurface = Color.White,
    surfaceVariant = Px.PanelHigh,
    onSurfaceVariant = Px.Muted,
    surfaceContainerLowest = Px.Night,
    surfaceContainerLow = Px.Panel,
    surfaceContainer = Px.Panel,
    surfaceContainerHigh = Px.Panel,
    surfaceContainerHighest = Px.PanelHigh,
    inverseSurface = Color(0xFFF3F7FF),
    inverseOnSurface = Px.Night,
    inversePrimary = Px.YellowDark,
    outline = Px.Line,
    outlineVariant = Color(0xFF1F4A73),
    error = Px.Coral,
    onError = Px.Night,
)

private fun style(family: FontFamily, size: TextUnit, line: TextUnit) =
    TextStyle(fontFamily = family, fontSize = size, lineHeight = line, letterSpacing = 0.sp)

// 16sp and 13.33sp make each font pixel a whole number of screen pixels on common phones.
private val Small = (40f / 3f).sp
private val Type = Typography(
    displaySmall = style(PixelTitle, 30.sp, 32.sp),
    headlineMedium = style(PixelTitle, 24.sp, 27.sp),
    headlineSmall = style(PixelTitle, 20.sp, 24.sp),
    titleLarge = style(PixelTitle, 20.sp, 24.sp),
    titleMedium = style(PixelTitle, 16.sp, 20.sp),
    titleSmall = style(PixelText, 16.sp, 20.sp),
    bodyLarge = style(PixelText, 16.sp, 21.sp),
    bodyMedium = style(PixelText, Small, 19.sp),
    bodySmall = style(PixelText, Small, 18.sp),
    labelLarge = style(PixelText, 16.sp, 20.sp),
    labelMedium = style(PixelText, Small, 17.sp),
    labelSmall = style(PixelText, 12.sp, 15.sp),
)

private val PixelShapes = Shapes(
    extraSmall = PixelCorners(4.dp),
    small = PixelCorners(6.dp),
    medium = PixelCorners(6.dp),
    large = PixelCorners(8.dp),
    extraLarge = PixelCorners(8.dp),
)

@Composable
fun ScancadeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, shapes = PixelShapes) {
        PixelBackground(content = content)
    }
}
