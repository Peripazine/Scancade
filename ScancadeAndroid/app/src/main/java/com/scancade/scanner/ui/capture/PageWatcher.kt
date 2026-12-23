package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.PageFinder
import com.scancade.scanner.imaging.Spot
import kotlin.math.abs
import kotlin.math.max

/**
 * Follows the page through what the camera sees, picture by picture. Its corners stay calm: a hand is never quite
 * still, a shape seen only once is no page yet, and one that is missed for a moment is most likely still there.
 */
internal class PageWatcher(private val find: (IntArray, Int, Int, Corners?) -> Corners? = PageFinder::follow) {

    private var page: Corners? = null
    /** Something else that was seen last time, but not before. */
    private var other: Corners? = null
    private var missed = 0

    /** Where the page is now, or null as long as there is none. */
    fun look(pixels: IntArray, w: Int, h: Int): Corners? {
        val shown = page
        val found = find(pixels, w, h, shown)
        val same = if (found == null || shown == null) null else found.near(shown, STILL)
        val again = if (found == null) null else other?.let { found.near(it, STILL) }
        when {
            same != null -> {
                page = shown!!.towards(same)
                other = null
                missed = 0
            }
            again != null -> {
                page = again
                other = null
                missed = 0
            }
            else -> {
                other = found
                if (shown != null && ++missed > PATIENCE) page = null
            }
        }
        return page
    }

    /** This shape, beginning with the same corner as [other], or null if it is somewhere else. */
    private fun Corners.near(other: Corners, within: Float): Corners? {
        val turned = List(4) { turned(it) }.minBy { it.awayFrom(other) }
        return turned.takeIf { it.awayFrom(other) < within }
    }

    /** How far the corner that differs most is away, as a share of the picture. */
    private fun Corners.awayFrom(other: Corners): Float {
        val (mine, others) = list to other.list
        return mine.indices.maxOf { max(abs(mine[it].x - others[it].x), abs(mine[it].y - others[it].y)) }
    }

    /** Most of the way there: fast enough to follow a hand, and slow enough not to tremble. */
    private fun Corners.towards(to: Corners): Corners {
        val (from, goal) = list to to.list
        return Corners.of(List(4) { Spot(from[it].x + (goal[it].x - from[it].x) * 0.6f, from[it].y + (goal[it].y - from[it].y) * 0.6f) })
    }

    private companion object {
        /** A page that moved by less than this share of the picture is the same one. */
        const val STILL = 0.07f
        /** How many pictures in a row it may be missed. */
        const val PATIENCE = 3
    }
}
