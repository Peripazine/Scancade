package com.scancade.scanner.ui.theme

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scancade.scanner.expenses.PixelType
import com.scancade.scanner.expenses.ReportType
import com.scancade.scanner.ui.pixel.PixelBackground
import com.scancade.scanner.ui.pixel.PixelCorners
import com.scancade.scanner.ui.pixel.Px
import kotlin.math.roundToInt

/** The phone app's two pixel fonts, the very same files. */
private fun font(path: String, identity: String) = Font(identity = identity, data = fileOf(path))

private fun fileOf(path: String): ByteArray = Thread.currentThread().contextClassLoader.getResourceAsStream(path)!!.use { it.readBytes() }

/** The same letters for the expense report, which are put into its PDF as well. */
val ReportLetters: ReportType by lazy {
    ReportType(PixelType("ScancadePixel", fileOf("font/scancade_pixel.ttf")), PixelType("ScancadeTitle", fileOf("font/scancade_title.ttf")))
}

private val PixelText = FontFamily(font("font/scancade_pixel.ttf", "ScancadePixel"))
private val PixelTitle = FontFamily(font("font/scancade_title.ttf", "ScancadeTitle"))

/** Scancade is always dark, like the arcade cabinets it is named after. (Same colours as the phone.) */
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

/**
 * The fonts are drawn on a grid: the text font has 10 font pixels to the em, the title font 1000/90.
 * A phone screen is dense enough for any size, but on a computer screen a font pixel that isn't a
 * whole number of screen pixels comes out blurred. So each style takes the phone's size in sp,
 * rounds it to whole font pixels for this screen's scaling, and turns off sub-pixel placement.
 */
private class Face(val family: FontFamily, val emPixels: Float)

private val Text = Face(PixelText, 10f)
private val Title = Face(PixelTitle, 1000f / 90f)

@OptIn(ExperimentalTextApi::class)
private val Crisp = PlatformTextStyle(
    spanStyle = null,
    paragraphStyle = PlatformParagraphStyle(
        FontRasterizationSettings(
            smoothing = FontSmoothing.AntiAlias,
            hinting = FontHinting.None,
            subpixelPositioning = false,
            autoHintingForced = false,
        ),
    ),
)

private fun Density.style(face: Face, phoneSp: Float, phoneLineSp: Float): TextStyle {
    val scale = density * fontScale
    // At least two screen pixels per font pixel: one is too small to read comfortably on a monitor.
    val n = (phoneSp * scale / face.emPixels).roundToInt().coerceAtLeast(2)
    val sizePx = n * face.emPixels
    // Keep the phone's spacing between lines, in whole screen pixels and an even gap, so the baseline lands on a pixel.
    var linePx = (sizePx * phoneLineSp / phoneSp).roundToInt()
    if ((linePx - (sizePx * 1.2f).roundToInt()) % 2 != 0) linePx++
    return TextStyle(
        fontFamily = face.family,
        fontSize = (sizePx / scale).sp,
        lineHeight = (linePx / scale).sp,
        letterSpacing = 0.sp,
        platformStyle = Crisp,
    )
}

/** The phone's type scale (Theme.kt there), snapped to this screen. */
private fun Density.typography() = Typography(
    displaySmall = style(Title, 30f, 32f),
    headlineMedium = style(Title, 24f, 27f),
    headlineSmall = style(Title, 20f, 24f),
    titleLarge = style(Title, 20f, 24f),
    titleMedium = style(Title, 16f, 20f),
    titleSmall = style(Text, 16f, 20f),
    bodyLarge = style(Text, 16f, 21f),
    bodyMedium = style(Text, 40f / 3f, 19f),
    bodySmall = style(Text, 40f / 3f, 18f),
    labelLarge = style(Text, 16f, 20f),
    labelMedium = style(Text, 40f / 3f, 17f),
    labelSmall = style(Text, 12f, 15f),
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
    val density = LocalDensity.current
    val type = remember(density.density, density.fontScale) { density.typography() }
    MaterialTheme(colorScheme = Colors, typography = type, shapes = PixelShapes) {
        // Square scroll bars in the panel line colour, yellow under the mouse (desktop only).
        CompositionLocalProvider(
            LocalScrollbarStyle provides ScrollbarStyle(
                minimalHeight = 32.dp,
                thickness = 8.dp,
                shape = RectangleShape,
                hoverDurationMillis = 120,
                unhoverColor = Px.Line,
                hoverColor = Px.Yellow,
            ),
        ) {
            PixelBackground(content = content)
        }
    }
}
