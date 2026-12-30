package com.scancade.scanner.sign

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Perspective
import com.scancade.scanner.imaging.PixelBoard
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.Spot
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

// This file is the same in both apps.

/**
 * A signature or stamp on a page. Its middle is at [x] and [y], both from 0 to 1. It is [wide] of the page's width across
 * and [ratio] times as tall as that, and turned by [angle] degrees to the right. Its picture is in [file].
 */
data class PlacedMark(val file: String, val x: Float, val y: Float, val wide: Float, val ratio: Float, val angle: Float = 0f) {

    /** Where it is after the page was turned a quarter to the right. Before, the page was [tall] times as tall as wide. */
    fun turned(tall: Float): PlacedMark = copy(x = 1 - y, y = x, wide = wide / tall, angle = round(angle + 90))

    /**
     * Where it is after the page was cut out again along [corners]. The page was [tall] times as tall as wide, and is
     * [tallNow] now. Null if it isn't on the page any more.
     */
    fun cutOut(corners: Corners, tall: Float, tallNow: Float): PlacedMark? {
        val way = Perspective(corners)
        val middle = way.toPage(Spot(x, y))
        if (middle.x !in 0f..1f || middle.y !in 0f..1f) return null
        val a = Math.toRadians(angle.toDouble())
        val (byX, byY) = (wide / 2 * cos(a)).toFloat() to (wide / 2 * sin(a) / tall).toFloat()
        val left = way.toPage(Spot(x - byX, y - byY))
        val right = way.toPage(Spot(x + byX, y + byY))
        val (dx, dy) = right.x - left.x to (right.y - left.y) * tallNow
        return copy(x = middle.x, y = middle.y, wide = hypot(dx, dy), angle = round(Math.toDegrees(atan2(dy, dx).toDouble()).toFloat())).takeIf { it.isUsable }
    }

    private val isUsable get() = listOf(x, y, wide, ratio, angle).all { it.isFinite() } && wide in 0.001f..20f && ratio in 0.001f..1000f && file.isNotBlank()

    companion object {
        /** From 0 up to 360. */
        internal fun round(angle: Float): Float = ((angle % 360) + 360) % 360

        /** One line for each, the name of the file last. */
        fun write(marks: List<PlacedMark>): String? =
            marks.joinToString("\n") { "${it.x} ${it.y} ${it.wide} ${it.ratio} ${it.angle} ${it.file}" }.ifEmpty { null }

        fun read(text: String?): List<PlacedMark> = text.orEmpty().lines().mapNotNull { line ->
            val parts = line.split(' ', limit = 6)
            val numbers = parts.take(5).mapNotNull { it.toFloatOrNull() }
            if (parts.size < 6 || numbers.size < 5) return@mapNotNull null
            PlacedMark(parts[5], numbers[0], numbers[1], numbers[2], numbers[3], numbers[4]).takeIf { it.isUsable }
        }

        /**
         * Where [marks] are that were put on a page cut out along [then], once it is cut out of the same photo along [now].
         * A page along such corners is so many times as [tall] as wide. Those that aren't on the page any more are left out.
         */
        fun moved(marks: List<PlacedMark>, then: Corners, now: Corners, tall: (Corners) -> Float): List<PlacedMark> {
            if (marks.isEmpty() || then == now) return marks
            val way = Perspective(then)
            val there = Corners.of(now.list.map(way::toPage))
            val (tallThen, tallNow) = tall(then) to tall(now)
            return marks.mapNotNull { it.cutOut(there, tallThen, tallNow) }
        }
    }
}

/** Puts signatures and stamps on a page, as sharp as the page is. */
object MarkPainter {

    fun paint(page: PixelBoard, picture: Pixels, at: PlacedMark) {
        val across = at.wide * page.w
        val down = across * at.ratio
        if (across < 1 || down < 1) return
        // So that no more than two of its pixels go into one of the page: more would be skipped.
        val ink = Ink.of(picture, floor(picture.w / across).toInt().coerceAtLeast(1))
        val a = Math.toRadians(at.angle.toDouble())
        val (c, s) = cos(a).toFloat() to sin(a).toFloat()
        val (midX, midY) = at.x * page.w to at.y * page.h
        val farX = (abs(across * c) + abs(down * s)) / 2 + 1
        val farY = (abs(across * s) + abs(down * c)) / 2 + 1
        val left = floor(midX - farX).toInt().coerceIn(0, page.w)
        val right = ceil(midX + farX).toInt().coerceIn(left, page.w)
        val top = floor(midY - farY).toInt().coerceIn(0, page.h)
        val bottom = ceil(midY + farY).toInt().coerceIn(top, page.h)
        if (left == right) return
        val row = IntArray(right - left)
        val over = FloatArray(4)
        for (y in top until bottom) {
            page.read(row, left, y, row.size, 1)
            val dy = y + 0.5f - midY
            for (i in row.indices) {
                val dx = left + i + 0.5f - midX
                ink.at(((dx * c + dy * s) / across + 0.5f) * ink.w - 0.5f, ((dy * c - dx * s) / down + 0.5f) * ink.h - 0.5f, over)
                if (over[0] <= 0.002f) continue
                val rest = 1 - over[0]
                val under = row[i]
                row[i] = 0xFF shl 24 or
                    (part(under shr 16, rest, over[1]) shl 16) or (part(under shr 8, rest, over[2]) shl 8) or part(under, rest, over[3])
            }
            page.write(row, left, y, row.size, 1)
        }
    }

    private fun part(under: Int, rest: Float, over: Float) = ((under and 0xFF) * rest + over + 0.5f).toInt().coerceIn(0, 255)

    /** How much ink there is, from 0 to 1, and its colours, already less where there is less of it. */
    private class Ink(val w: Int, val h: Int, private val parts: FloatArray) {

        fun at(x: Float, y: Float, into: FloatArray) {
            into.fill(0f)
            val (left, top) = floor(x).toInt() to floor(y).toInt()
            if (left < -1 || top < -1 || left >= w || top >= h) return
            val (fx, fy) = x - left to y - top
            for (j in 0..1) for (i in 0..1) {
                val (px, py) = left + i to top + j
                if (px !in 0 until w || py !in 0 until h) continue
                val share = (if (i == 0) 1 - fx else fx) * (if (j == 0) 1 - fy else fy)
                val from = (py * w + px) * 4
                for (k in 0..3) into[k] += parts[from + k] * share
            }
        }

        companion object {
            /** Every [times] by [times] pixels of the [picture] become one. */
            fun of(picture: Pixels, times: Int): Ink {
                val (w, h) = (picture.w + times - 1) / times to (picture.h + times - 1) / times
                val parts = FloatArray(w * h * 4)
                val all = (times * times).toFloat()
                for (y in 0 until picture.h) for (x in 0 until picture.w) {
                    val c = picture.argb[y * picture.w + x]
                    val much = (c ushr 24) / 255f / all
                    if (much == 0f) continue
                    val to = (y / times * w + x / times) * 4
                    parts[to] += much
                    parts[to + 1] += (c shr 16 and 0xFF) * much
                    parts[to + 2] += (c shr 8 and 0xFF) * much
                    parts[to + 3] += (c and 0xFF) * much
                }
                return Ink(w, h, parts)
            }
        }
    }
}
