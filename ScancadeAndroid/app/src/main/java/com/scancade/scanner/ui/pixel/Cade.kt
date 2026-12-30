package com.scancade.scanner.ui.pixel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.min

// This file is the same in both apps.

/** One moment of what Cade does: how he looks, how high he is off the ground, and what is above him, that much higher. */
class CadePose(val look: Sprite = PixelArt.Robot, val up: Int = 0, val over: Sprite? = null, val overUp: Int = 0, val millis: Long = 65)

/** The robot in the banner. Whoever touches him sees a little move, each time the next one. */
@Stable
class Cade {
    var pose by mutableStateOf(REST)
        private set
    private var isMoving = false
    private var next = 0

    /** Comes back when he stands still again. A touch in the meantime changes nothing. */
    suspend fun touch() {
        if (isMoving) return
        isMoving = true
        try {
            val move = MOVES[next]
            next = (next + 1) % MOVES.size
            if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) {
                // Animations are switched off: only his eye shows that he is glad.
                pose = CadePose(PixelArt.RobotHappy)
                delay(900)
            } else for (moment in move) {
                pose = moment
                delay(moment.millis)
            }
        } finally {
            pose = REST
            isMoving = false
        }
    }

    companion object {
        val REST = CadePose()

        private fun hop(look: Sprite, vararg heights: Int) = heights.map { CadePose(look, it) }

        /** Glad about it; looks who that is; can't wait to scan. */
        val MOVES: List<List<CadePose>> = listOf(
            hop(PixelArt.RobotHappy, 2, 4, 5, 6, 6, 5, 4, 2, 0, 1) +
                listOf(0, 1, 2, 3).map { CadePose(PixelArt.RobotHappy, 0, PixelArt.Heart, it, 90) } + CadePose(PixelArt.RobotHappy, 0, PixelArt.Heart, 4, 480),
            listOf(
                CadePose(PixelArt.RobotLeft, millis = 380), CadePose(PixelArt.Robot, millis = 80), CadePose(PixelArt.RobotRight, millis = 380), CadePose(PixelArt.Robot, millis = 160),
                CadePose(PixelArt.RobotBlinking, millis = 110), CadePose(PixelArt.Robot, millis = 110), CadePose(PixelArt.RobotBlinking, millis = 110),
            ),
            hop(PixelArt.RobotLit, 2, 3, 4, 3, 2, 0) + hop(PixelArt.RobotLit, 2, 3, 4, 3, 2, 0) +
                listOf(0, 1, 0, 1, 0).map { CadePose(if (it == 0) PixelArt.RobotLit else PixelArt.Robot, 0, PixelArt.Spark, it, 120) },
        )
    }
}

private val images = HashMap<Sprite, ImageBitmap>()

/** Only from the thread that draws. */
private fun imageOf(sprite: Sprite) = images.getOrPut(sprite) { pixelsToImage(sprite.argb, sprite.width, sprite.height) }

/** How many art pixels of this size it takes to fill so many real ones. */
internal fun cellsIn(pixels: Int, cell: Int): Int = ceil(pixels / cell.toFloat()).toInt().coerceAtLeast(1)

/** Cade in front of a scene that was made without him. */
internal fun DrawScope.drawCade(pose: CadePose, scene: PixelArt.Scenery, cell: Int) {
    fun draw(sprite: Sprite, x: Int, y: Int) = drawImage(
        imageOf(sprite), dstOffset = IntOffset(x * cell, y * cell), dstSize = IntSize(sprite.width * cell, sprite.height * cell), filterQuality = FilterQuality.None,
    )
    draw(pose.look, scene.robotX, scene.robotY - pose.up)
    pose.over?.let { draw(it, scene.robotX + (PixelArt.Robot.width - it.width) / 2, scene.robotY - it.height - 2 - pose.overUp) }
}

/** The place in the scene where he can be touched, a little larger than he is. */
@Composable
internal fun BoxScope.CadeSpot(cade: Cade, cell: Int) {
    val scope = rememberCoroutineScope()
    Box(
        Modifier.matchParentSize()
            .layout { spot, limits ->
                val (wide, high) = limits.maxWidth to limits.maxHeight
                val (x, y) = PixelArt.robotSpot(cellsIn(wide, cell), cellsIn(high, cell))
                val placed = spot.measure(Constraints.fixed(min(wide, (PixelArt.Robot.width + 2 * AROUND) * cell), min(high, (PixelArt.Robot.height + 2 * AROUND) * cell)))
                layout(wide, high) { placed.place((x - AROUND) * cell, (y - AROUND) * cell) }
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "say hello") { scope.launch { cade.touch() } }
            .semantics { contentDescription = "Cade, Scancade's robot" },
    )
}

/** Art pixels on every side of him. */
private const val AROUND = 3
