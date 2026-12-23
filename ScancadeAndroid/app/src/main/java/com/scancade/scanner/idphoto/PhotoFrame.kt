package com.scancade.scanner.idphoto

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.imaging.storedSpot
import kotlin.math.min

/** Two eyes in a photo: the place between them, and how far they are apart as a share of the photo's width. */
class Eyes(val middle: Spot, val distance: Float)

/**
 * The square part of a photo that is printed. Sizes that are narrower than tall use its middle, so that the head is
 * framed once for all of them. The photo is first turned to the right, [turns] quarters; the middle of the frame is
 * at [x] and [y] of the turned photo's width and height, and its [side] is a share of the shorter of the two.
 *
 * [w] and [h] are always those of the turned photo.
 */
data class PhotoFrame(val x: Float, val y: Float, val side: Float, val turns: Int = 0) {

    private fun shareOfWidth(w: Int, h: Int) = side * min(w, h) / w
    private fun shareOfHeight(w: Int, h: Int) = side * min(w, h) / h

    fun left(w: Int, h: Int): Float = x - shareOfWidth(w, h) / 2
    fun top(w: Int, h: Int): Float = y - shareOfHeight(w, h) / 2

    /** The nearest frame that is completely on the photo and not too small to print. */
    fun inside(w: Int, h: Int): PhotoFrame {
        val fitted = copy(side = side.coerceIn(smallest(w, h), 1f))
        val (acrossHalf, downHalf) = fitted.shareOfWidth(w, h) / 2 to fitted.shareOfHeight(w, h) / 2
        // Rounding can put the two limits a hair the wrong way round.
        return fitted.copy(
            x = if (acrossHalf >= 0.5f) 0.5f else x.coerceIn(acrossHalf, 1 - acrossHalf),
            y = if (downHalf >= 0.5f) 0.5f else y.coerceIn(downHalf, 1 - downHalf),
        )
    }

    /**
     * After two fingers around a spot moved the photo by [panX] and [panY] and made it [zoom] times larger: what was
     * under them still is. All of these are measured in sides of the frame, and the spot from the middle of the frame.
     */
    fun moved(panX: Float, panY: Float, zoom: Float, spotX: Float, spotY: Float, w: Int, h: Int): PhotoFrame {
        val resized = copy(side = (side / zoom).coerceIn(smallest(w, h), 1f))
        return resized.copy(
            x = x + spotX * shareOfWidth(w, h) - (spotX + panX) * resized.shareOfWidth(w, h),
            y = y + spotY * shareOfHeight(w, h) - (spotY + panY) * resized.shareOfHeight(w, h),
        ).inside(w, h)
    }

    /** Where to cut the frame out of the photo as it was before turning. */
    fun corners(w: Int, h: Int): Corners {
        val (across, down) = shareOfWidth(w, h) to shareOfHeight(w, h)
        val left = (x - across / 2).coerceIn(0f, 1f)
        val top = (y - down / 2).coerceIn(0f, 1f)
        val right = (x + across / 2).coerceIn(0f, 1f)
        val bottom = (y + down / 2).coerceIn(0f, 1f)
        val turned = when (turns.mod(4)) { 1 -> 6; 2 -> 3; 3 -> 8; else -> 1 }
        return Corners.of(listOf(Spot(left, top), Spot(right, top), Spot(right, bottom), Spot(left, bottom)).map { storedSpot(it, turned) })
    }

    /** Pixels along one side, in a photo of this size. */
    fun pixels(w: Int, h: Int): Int = (side * min(w, h)).toInt()

    companion object {
        /** Where the head goes in the frame, as shares of its side: how far down it starts and ends, and how wide it is. */
        const val HEAD_TOP = 0.09f
        const val HEAD_BOTTOM = 0.75f
        const val HEAD_WIDTH = 0.48f

        /** With fewer pixels than this a 2×2 inch print is visibly blurry: 150 to an inch. */
        const val SHARP_ENOUGH = 300

        /** A photo with fewer pixels than this on its shorter side is of no use. */
        const val TOO_SMALL = SHARP_ENOUGH / 2

        /** A head is about this many times as tall as the eyes are apart, and the eyes are halfway down. */
        private const val HEAD_IN_EYES = 3.65f

        /** Where the outline is while a selfie is taken: small enough to be filled from an arm's length away. */
        val OUTLINE = PhotoFrame(0.5f, 0.45f, 0.72f)

        private fun smallest(w: Int, h: Int) = (TOO_SMALL.toFloat() / min(w, h)).coerceIn(0.08f, 1f)

        /** Around the head that belongs to these [eyes], or in the middle of the photo if none were found. */
        fun around(eyes: Eyes?, w: Int, h: Int, turns: Int = 0): PhotoFrame {
            if (eyes == null) return PhotoFrame(0.5f, 0.45f, 0.9f, turns).inside(w, h)
            val side = eyes.distance * w * HEAD_IN_EYES / (HEAD_BOTTOM - HEAD_TOP)
            val eyeLine = (HEAD_TOP + HEAD_BOTTOM) / 2
            return PhotoFrame(eyes.middle.x, eyes.middle.y + (0.5f - eyeLine) * side / h, side / min(w, h), turns).inside(w, h)
        }
    }
}
