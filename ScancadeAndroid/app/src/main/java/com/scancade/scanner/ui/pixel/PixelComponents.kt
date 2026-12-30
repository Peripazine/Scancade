package com.scancade.scanner.ui.pixel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.scancade.scanner.data.DocCategory
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/** The palette: deep navy screens, teal light, and arcade yellow for anything you can act on. */
object Px {
    val Night = Color(0xFF081426)
    val Navy = Color(0xFF0B2040)
    val Panel = Color(0xFF12304F)
    val PanelHigh = Color(0xFF1B456F)
    val Line = Color(0xFF2F6699)
    val Cyan = Color(0xFF2FD0FF)
    val Teal = Color(0xFF2ED3B7)
    val Yellow = Color(0xFFFFD60A)
    val YellowDark = Color(0xFFB07F00)
    val Ink = Color(0xFF141000)
    val Muted = Color(0xFFA6C2DD)
    val Coral = Color(0xFFFF6B86)
    val CoralDark = Color(0xFF9C2B45)
    val Violet = Color(0xFFC3A1FF)
    val Orange = Color(0xFFFFA94D)

    fun of(category: DocCategory): Color = when (category) {
        DocCategory.RECEIPT -> Yellow
        DocCategory.INVOICE -> Cyan
        DocCategory.ID_CARD -> Coral
        DocCategory.CONTRACT -> Violet
        DocCategory.LETTER -> Teal
        DocCategory.NOTES -> Orange
        DocCategory.OTHER -> Muted
        DocCategory.UNKNOWN -> Color.White
    }
}

/** Corners cut in two square steps instead of a curve. */
class PixelCorners(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(size: Dp) : this(CornerSize(size), CornerSize(size), CornerSize(size), CornerSize(size))

    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) =
        PixelCorners(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        if (topStart + topEnd + bottomEnd + bottomStart == 0f) return Outline.Rectangle(size.toRect())
        val ltr = layoutDirection == LayoutDirection.Ltr
        val w = size.width
        val h = size.height
        fun step(corner: Float) = (corner / 2f).roundToInt().toFloat()
        val tl = step(if (ltr) topStart else topEnd)
        val tr = step(if (ltr) topEnd else topStart)
        val br = step(if (ltr) bottomEnd else bottomStart)
        val bl = step(if (ltr) bottomStart else bottomEnd)
        val path = Path().apply {
            moveTo(0f, 2 * tl); lineTo(tl, 2 * tl); lineTo(tl, tl); lineTo(2 * tl, tl); lineTo(2 * tl, 0f)
            lineTo(w - 2 * tr, 0f); lineTo(w - 2 * tr, tr); lineTo(w - tr, tr); lineTo(w - tr, 2 * tr); lineTo(w, 2 * tr)
            lineTo(w, h - 2 * br); lineTo(w - br, h - 2 * br); lineTo(w - br, h - br); lineTo(w - 2 * br, h - br); lineTo(w - 2 * br, h)
            lineTo(2 * bl, h); lineTo(2 * bl, h - bl); lineTo(bl, h - bl); lineTo(bl, h - 2 * bl); lineTo(0f, h - 2 * bl)
            close()
        }
        return Outline.Generic(path)
    }
}

/** A label whose right end is a pixel staircase, like the prize tags on a game card. */
private object StairEnd : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: androidx.compose.ui.unit.Density): Outline {
        val steps = 4
        val rise = size.height / steps
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            for (i in 1..steps) {
                val x = size.width - (i - 1) * rise * 0.5f
                lineTo(x, i * rise)
                if (i < steps) lineTo(size.width - i * rise * 0.5f, i * rise)
            }
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

private val Corner6 = PixelCorners(6.dp)

// ------------------------------------------------------------------ surfaces

@Composable
fun PixelBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val cell = 4.dp.roundToPx().coerceAtLeast(1)
                val image = PixelArt.backdrop(
                    ceil(size.width / cell).toInt().coerceAtLeast(1),
                    ceil(size.height / cell).toInt().coerceAtLeast(1),
                )
                onDrawBehind {
                    drawImage(image, dstSize = IntSize(image.width * cell, image.height * cell), filterQuality = FilterQuality.None)
                }
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}

fun Modifier.pixelPanel(fill: Color = Px.Panel, border: Color = Px.Line, shape: Shape = Corner6): Modifier =
    clip(shape).background(fill).border(2.dp, border, shape)

@Composable
fun PixelPanel(
    modifier: Modifier = Modifier,
    fill: Color = Px.Panel,
    border: Color = Px.Line,
    padding: PaddingValues = PaddingValues(14.dp),
    spacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().pixelPanel(fill, border).padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
fun PixelIcon(icon: Sprite, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp) {
    Icon(icon.painter, contentDescription, modifier.size(size), tint)
}

@Composable
fun PixelPicture(sprite: Sprite, width: Dp, modifier: Modifier = Modifier) {
    Image(sprite.painter, contentDescription = null, modifier = modifier.size(width, width * sprite.height / sprite.width))
}

// ------------------------------------------------------------------ buttons

enum class ButtonKind(val face: Color, val edge: Color, val content: Color) {
    PRIMARY(Px.Yellow, Px.YellowDark, Px.Ink),
    SECONDARY(Px.PanelHigh, Color(0xFF0C2745), Color.White),
    DANGER(Px.Coral, Px.CoralDark, Px.Night),
}

/** A chunky key that sinks when pressed. */
@Composable
fun PixelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Sprite? = null,
    kind: ButtonKind = ButtonKind.PRIMARY,
    enabled: Boolean = true,
    large: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val depth = 4.dp
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = if (large) 60.dp else 48.dp)
            .drawBehind {
                val edge = depth.toPx()
                val sink = if (pressed) edge * 0.75f else 0f
                drawOutline(Corner6.createOutline(size, layoutDirection, this), if (focused) Px.Cyan else kind.edge)
                val face = Size(size.width, size.height - edge)
                translate(top = sink) {
                    drawOutline(Corner6.createOutline(face, layoutDirection, this), kind.face)
                    val line = 2.dp.toPx()
                    drawRect(Color.White.copy(alpha = 0.35f), Offset(6.dp.toPx(), line), Size(face.width - 12.dp.toPx(), line))
                }
            }
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + depth),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.offset { IntOffset(0, if (pressed) 3.dp.roundToPx() else 0) },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) PixelIcon(icon, contentDescription = null, tint = kind.content, size = if (large) 28.dp else 20.dp)
            Text(
                text,
                color = kind.content,
                style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** By how many degrees the icons on buttons are turned, for a phone that is held sideways while its screen stays as it is. */
val LocalIconAngle = staticCompositionLocalOf<() -> Float> { { 0f } }

@Composable
fun PixelIconButton(
    icon: Sprite, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = LocalContentColor.current,
) {
    val angle = LocalIconAngle.current
    Box(
        modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(3.dp)
            .pixelPanel(),
        contentAlignment = Alignment.Center,
    ) { PixelIcon(icon, contentDescription, Modifier.graphicsLayer { rotationZ = angle() }, tint) }
}

/** One choice in a row; the chosen one is outlined in yellow. With [several], more than one can be chosen. */
@Composable
fun PixelChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: Sprite? = null,
    several: Boolean = false,
    /** It does something, rather than being one of several choices. */
    button: Boolean = false,
) {
    val color = if (selected) Px.Yellow else Color.White
    Row(
        modifier
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .then(
                if (button) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                else if (several) Modifier.toggleable(selected, enabled, Role.Checkbox) { onClick() }
                else Modifier.selectable(selected, enabled, Role.RadioButton, onClick = onClick),
            )
            .padding(vertical = 4.dp)
            .pixelPanel(fill = if (selected) Px.Night else Px.Panel, border = if (selected) Px.Yellow else Px.Line)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) PixelIcon(icon, contentDescription = null, tint = color, size = 16.dp)
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Small label on a picture or panel. */
@Composable
fun PixelTag(text: String, modifier: Modifier = Modifier, icon: Sprite? = null, accent: Color = Color.White) {
    Row(
        modifier.clip(PixelCorners(4.dp)).background(Px.Night.copy(alpha = 0.9f)).padding(horizontal = 7.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) PixelIcon(icon, contentDescription = null, tint = accent, size = 13.dp)
        Text(text, color = accent, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Yellow strip for the one number that matters on a card. */
@Composable
fun PrizeTag(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Text(
        text,
        modifier.background(Px.Yellow, StairEnd).padding(start = 10.dp, end = 20.dp, top = 8.dp, bottom = 7.dp),
        color = Px.Ink,
        style = MaterialTheme.typography.labelMedium,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// ------------------------------------------------------------------ settings controls

/** The whole row toggles, so it is easy to hit. */
@Composable
fun PixelSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).toggleable(checked, enabled, Role.Switch, onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
        }
        Spacer(Modifier.width(14.dp))
        Box(
            Modifier.size(56.dp, 30.dp).pixelPanel(fill = if (checked) Color(0xFF5A4B00) else Px.Night, border = if (checked) Px.Yellow else Px.Line).padding(5.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(20.dp).background(if (checked) Px.Yellow else Px.Muted, PixelCorners(4.dp)))
        }
    }
}

/** The little box of something that can be ticked. What is around it takes the taps. */
@Composable
fun PixelTick(checked: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.size(24.dp).pixelPanel(fill = if (checked) Px.Yellow else Px.Night, border = if (checked) Px.Yellow else Px.Line, shape = PixelCorners(4.dp)),
        contentAlignment = Alignment.Center,
    ) { if (checked) PixelIcon(PixelIcons.Check, contentDescription = null, tint = Px.Ink, size = 16.dp) }
}

@Composable
fun PixelCheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelTick(checked)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

// ------------------------------------------------------------------ progress

/**
 * Counts from 0 to [count] - 1 over and over, a step every [millis]. For the endless animations: pixel art moves in
 * steps anyway, and a smooth animation would wake the app for every frame of the screen, 120 times a second.
 * It rests while the app isn't on screen, or if animations are switched off in the phone's settings.
 */
@Composable
private fun rememberSteps(count: Int, millis: Long): State<Int> {
    val step = remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(count, millis, lifecycle) {
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                waitInEndlessLoop(millis)
                step.intValue = (step.intValue + 1) % count
            }
        }
    }
    return step
}

/** The hour it is now. Somebody may leave the screen open, so while it is shown the clock is looked at once a minute, and right away when they come back. */
@Composable
fun rememberHour(now: () -> Int): Int {
    val hour = remember { mutableIntStateOf(now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                hour.intValue = now()
                waitInEndlessLoop(60_000)
            }
        }
    }
    return hour.intValue
}

/** delay, for something that goes on as long as the screen is there: tests, which wait for a screen to come to rest, skip it. */
private suspend fun waitInEndlessLoop(millis: Long) {
    val policy = currentCoroutineContext()[InfiniteAnimationPolicy]
    if (policy == null) delay(millis) else policy.onInfiniteOperation { delay(millis) }
}

private const val BLOCKS = 16

/** A loading bar made of blocks. Without [progress], three lit blocks run along it. */
@Composable
fun PixelProgress(modifier: Modifier = Modifier, progress: Float? = null) {
    val lit: (Int) -> Boolean
    if (progress != null) {
        val filled = (progress.coerceIn(0f, 1f) * BLOCKS).roundToInt()
        lit = { it < filled }
    } else {
        val head by rememberSteps(count = BLOCKS + 3, millis = 68)
        lit = { it in head - 3 until head }
    }
    val semantics = if (progress != null) Modifier.progressSemantics(progress.coerceIn(0f, 1f)) else Modifier.progressSemantics()
    Box(
        modifier
            .then(semantics)
            .fillMaxWidth()
            .height(14.dp)
            .background(Px.Night)
            .border(2.dp, Px.Line)
            .drawBehind {
                val inset = 4.dp.toPx()
                val gap = 2.dp.toPx()
                val block = (size.width - 2 * inset - gap * (BLOCKS - 1)) / BLOCKS
                for (i in 0 until BLOCKS) {
                    if (lit(i)) drawRect(Px.Yellow, Offset(inset + i * (block + gap), inset), Size(block, size.height - 2 * inset))
                }
            },
    )
}

@Composable
fun PixelLoading(modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PixelPicture(PixelArt.Robot, 64.dp)
        PixelProgress(Modifier.width(140.dp))
    }
}

// ------------------------------------------------------------------ screen furniture

@Composable
fun PixelTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    onTitleClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIconButton(PixelIcons.Back, "Back", onBack)
            Text(
                title,
                modifier = Modifier
                    .weight(1f)
                    .then(if (onTitleClick != null) Modifier.clickable(onClickLabel = "Rename", onClick = onTitleClick) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .semantics { heading() },
                // Titles typed or read from a scan keep their lower case letters.
                style = if (onTitleClick != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
                maxLines = if (onTitleClick != null) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        if (busy) PixelProgress(Modifier.padding(horizontal = 12.dp))
    }
}

/** The control deck along the bottom of a screen. */
@Composable
fun PixelDeck(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Px.Night)
            .drawBehind { drawRect(Px.Line, size = Size(size.width, 2.dp.toPx())) }
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** An icon with a caption, for the control deck. */
@Composable
fun DeckItem(icon: Sprite, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, badge: Int = 0, tint: Color = Color.White) {
    Column(
        modifier
            .heightIn(min = 56.dp)
            .sizeIn(minWidth = 72.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Box {
            PixelIcon(icon, contentDescription = null, tint = tint)
            if (badge > 0) {
                Text(
                    if (badge > 9) "9+" else "$badge",
                    Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-6).dp).background(Px.Coral).padding(horizontal = 4.dp, vertical = 1.dp),
                    color = Px.Night,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        // On a narrow screen with large letters they get as small as they have to.
        val style = MaterialTheme.typography.labelSmall
        val letters = LocalDensity.current.fontScale
        var size by remember(label, letters) { mutableFloatStateOf(1f) }
        Text(
            label, style = style.copy(fontSize = style.fontSize * size), color = tint, maxLines = 1, softWrap = false,
            onTextLayout = { if (it.hasVisualOverflow && size > 0.5f) size *= 0.92f },
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
    }
}

@Composable
fun PixelDialog(
    title: String,
    onDismiss: () -> Unit,
    icon: Sprite? = null,
    iconTint: Color = Px.Yellow,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            PixelPanel(border = Px.Cyan, padding = PaddingValues(18.dp), spacing = 14.dp) {
                if (icon != null) PixelIcon(icon, contentDescription = null, tint = iconTint, size = 36.dp)
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = buttons,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ banner

/** The night scene with the robot; a light sweeps down the page it is scanning. */
@Composable
fun BoxScope.ScanScene(time: DayTime = DayTime.NIGHT) {
    // Down the page and back up again.
    val rows = PixelArt.Page.height - 3
    val step by rememberSteps(count = 2 * rows, millis = 1900L / rows)
    val row by remember { derivedStateOf { if (step < rows) step else 2 * rows - 1 - step } }
    val density = LocalDensity.current
    val cell = with(density) { 3.dp.roundToPx().coerceAtLeast(1) }
    val cade = remember { Cade() }
    Spacer(
        Modifier.matchParentSize().drawWithCache {
            val scene = PixelArt.scenery(cellsIn(size.width.toInt(), cell), cellsIn(size.height.toInt(), cell), withRobot = false, time)
            onDrawBehind {
                drawImage(scene.image, dstSize = IntSize(scene.image.width * cell, scene.image.height * cell), filterQuality = FilterQuality.None)
                val c = cell.toFloat()
                val x = (scene.pageX - 2) * c
                val y = (scene.pageY + 1 + row) * c
                val width = (PixelArt.Page.width + 4) * c
                drawRect(Px.Cyan.copy(alpha = 0.35f), Offset(x, y - c), Size(width, 3 * c))
                drawRect(Color.White, Offset(x, y), Size(width, c))
                drawCade(cade.pose, scene, cell)
            }
        },
    )
    CadeSpot(cade, cell)
}
