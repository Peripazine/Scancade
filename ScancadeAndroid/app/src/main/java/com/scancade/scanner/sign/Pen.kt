package com.scancade.scanner.sign

import com.scancade.scanner.imaging.Pixels
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// This file is the same in both apps.

/** A dot of ink with the radius [r]. Everything is a share of the width of what is drawn on. */
data class InkDot(val x: Float, val y: Float, val r: Float)

/** A signature as it is drawn: every stroke is a line of dots. */
object Pen {
    const val THIN = 0.0024f
    const val THICK = 0.0058f

    /** The next dot of a stroke, [millis] after the [last] one: a quick pen leaves a thinner line. Null if it hardly moved. */
    fun next(last: InkDot, x: Float, y: Float, millis: Long): InkDot? {
        val far = hypot(x - last.x, y - last.y)
        if (far < 0.0015f) return null
        val speed = far / max(1L, millis)
        val wanted = THICK - (THICK - THIN) * min(1f, speed / 0.0028f)
        // Real ink doesn't change from one moment to the next.
        return InkDot(x, y, last.r + (wanted - last.r) * 0.25f)
    }

    /** The same stroke with round bends, as many short straight pieces. */
    fun smooth(stroke: List<InkDot>): List<InkDot> {
        if (stroke.size < 3) return stroke
        val out = ArrayList<InkDot>(stroke.size * 4)
        out += stroke.first()
        var from = stroke.first()
        for (i in 1 until stroke.size) {
            val bend = stroke[i]
            val to = if (i == stroke.lastIndex) bend else middle(bend, stroke[i + 1])
            val steps = ceil(hypot(to.x - from.x, to.y - from.y) / 0.004f).toInt().coerceIn(1, 24)
            for (s in 1..steps) {
                val t = s / steps.toFloat()
                val (a, b, c) = Triple((1 - t) * (1 - t), 2 * t * (1 - t), t * t)
                out += InkDot(from.x * a + bend.x * b + to.x * c, from.y * a + bend.y * b + to.y * c, from.r * a + bend.r * b + to.r * c)
            }
            from = to
        }
        return out
    }

    private fun middle(a: InkDot, b: InkDot) = InkDot((a.x + b.x) / 2, (a.y + b.y) / 2, (a.r + b.r) / 2)

    /** What was drawn, cut to its size, in one colour and see-through around it. Null if there is nothing. */
    fun picture(strokes: List<List<InkDot>>, rgb: Int): Pixels? {
        val dots = strokes.flatten()
        if (dots.isEmpty()) return null
        val (left, top) = dots.minOf { it.x - it.r } to dots.minOf { it.y - it.r }
        val (width, height) = dots.maxOf { it.x + it.r } - left to dots.maxOf { it.y + it.r } - top
        val k = min(2000f, min(1500 / width, 900 / height))
        val (w, h) = (width * k).roundToInt() + 4 to (height * k).roundToInt() + 4
        val much = FloatArray(w * h)
        for (stroke in strokes) {
            val line = smooth(stroke).map { InkDot((it.x - left) * k + 2, (it.y - top) * k + 2, it.r * k) }
            if (line.size == 1) piece(much, w, h, line[0], line[0])
            for (i in 1 until line.size) piece(much, w, h, line[i - 1], line[i])
        }
        return Pixels(w, h, IntArray(much.size) { (much[it] * 255).roundToInt() shl 24 or (rgb and 0xFFFFFF) })
    }

    private fun piece(much: FloatArray, w: Int, h: Int, a: InkDot, b: InkDot) {
        val r = max(a.r, b.r) + 1
        val (dx, dy) = b.x - a.x to b.y - a.y
        val long = dx * dx + dy * dy
        for (y in max(0, floor(min(a.y, b.y) - r).toInt())..min(h - 1, ceil(max(a.y, b.y) + r).toInt())) {
            for (x in max(0, floor(min(a.x, b.x) - r).toInt())..min(w - 1, ceil(max(a.x, b.x) + r).toInt())) {
                val (px, py) = x + 0.5f - a.x to y + 0.5f - a.y
                val t = if (long == 0f) 0f else ((px * dx + py * dy) / long).coerceIn(0f, 1f)
                val (ex, ey) = px - dx * t to py - dy * t
                val inside = (a.r + (b.r - a.r) * t - sqrt(ex * ex + ey * ey) + 0.5f).coerceIn(0f, 1f)
                if (inside > much[y * w + x]) much[y * w + x] = inside
            }
        }
    }

    /** For keeping what was drawn when the screen is made anew. */
    fun write(strokes: List<List<InkDot>>): String =
        strokes.joinToString("\n") { stroke -> stroke.joinToString(" ") { "${(it.x * FINE).roundToInt()} ${(it.y * FINE).roundToInt()} ${(it.r * FINE).roundToInt()}" } }

    fun read(text: String): List<List<InkDot>> = text.lines().mapNotNull { line ->
        line.split(' ').mapNotNull { it.toIntOrNull() }.chunked(3).filter { it.size == 3 }.map { (x, y, r) -> InkDot(x / FINE, y / FINE, r / FINE) }.ifEmpty { null }
    }

    private const val FINE = 20000f
}
