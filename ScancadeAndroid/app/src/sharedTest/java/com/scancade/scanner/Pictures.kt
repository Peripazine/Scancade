package com.scancade.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.scancade.scanner.imaging.BentPaper
import com.scancade.scanner.imaging.ImageProcessor
import java.io.File
import java.util.Random
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

object Pictures {

    /** A printed page, exactly as a scanner would cut it out. */
    fun page(file: File, w: Int = 800, h: Int = 1100): File {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            print(this, 0f, 0f, w.toFloat(), h.toFloat())
        }
        ImageProcessor.save(bitmap, file)
        return file
    }

    /** The same page photographed at an angle on a wooden table, in warm light. A [curled] one doesn't fill its corners. */
    fun photo(file: File, w: Int = 1200, h: Int = 1600, curled: Boolean = false): File {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(92, 66, 46))
            drawPath(
                Path().apply {
                    moveTo(w * .16f, h * .12f)
                    if (curled) quadTo(w * .5f, h * .22f, w * .85f, h * .15f) else lineTo(w * .85f, h * .15f)
                    lineTo(w * .90f, h * .88f)
                    lineTo(w * .10f, h * .85f)
                    close()
                },
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(226, 206, 170) },
            )
            print(this, w * .18f, h * .16f, w * .82f, h * .84f)
        }
        ImageProcessor.save(bitmap, file)
        return file
    }

    /** A printed sheet of [paper] on a wooden table. */
    fun photoOf(paper: BentPaper, file: File, w: Int = 1500, h: Int = 2000): File {
        val sheet = Bitmap.createBitmap(1000, 1414, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawColor(Color.rgb(240, 238, 232))
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 30, 28); textSize = 24f }
            drawText("COMMUNITY GARDEN NEWS", 100f, 130f, Paint(ink).apply { textSize = 40f })
            for (i in 0 until 28) drawText("The garden opens early on weekends and visitors bring their own tools ${i + 1}", 100f, 200f + i * 40, ink)
        }
        val (across, down) = 40 to 56
        val places = FloatArray((across + 1) * (down + 1) * 2)
        for (j in 0..down) for (i in 0..across) {
            val at = paper.place(i / across.toDouble(), j / down.toDouble())
            places[(j * (across + 1) + i) * 2] = at.x * w
            places[(j * (across + 1) + i) * 2 + 1] = at.y * h
        }
        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.rgb(92, 66, 46))
            drawBitmapMesh(sheet, across, down, places, 0, null, 0, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        ImageProcessor.save(photo, file)
        return file
    }

    /** A drawn person in front of a light wall; nobody real. The eyes are at 0.42 and 0.58 of the width, 0.36 down. */
    fun portrait(w: Int = 1500, h: Int = 2000): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { picture ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun use(colour: Int) = paint.apply { color = colour }
        with(Canvas(picture)) {
            drawColor(Color.rgb(232, 238, 243))
            scale(w / 100f, w / 100f)
            val down = 100f * h / w * 0.36f
            fun oval(colour: Int, x: Float, y: Float, across: Float, tall: Float) = drawOval(x - across / 2, down + y - tall / 2, x + across / 2, down + y + tall / 2, use(colour))
            val (hair, skin, shade) = Triple(Color.rgb(52, 38, 34), Color.rgb(226, 178, 142), Color.rgb(206, 154, 118))
            oval(hair, 50f, -6f, 47f, 54f)
            drawRoundRect(12f, down + 40f, 88f, down + 140f, 22f, 22f, use(Color.rgb(28, 46, 84)))
            drawRect(42f, down + 20f, 58f, down + 46f, use(shade))
            drawPath(android.graphics.Path().apply { moveTo(40f, down + 39f); lineTo(50f, down + 62f); lineTo(60f, down + 39f); close() }, use(Color.WHITE))
            drawPath(android.graphics.Path().apply { moveTo(48f, down + 50f); lineTo(52f, down + 50f); lineTo(54f, down + 76f); lineTo(50f, down + 82f); lineTo(46f, down + 76f); close() }, use(Color.rgb(172, 40, 52)))
            oval(skin, 50f, 2f, 38f, 52f)
            oval(skin, 30f, 3f, 6f, 11f)
            oval(skin, 70f, 3f, 6f, 11f)
            drawArc(30f, down - 28f, 70f, down + 6f, 180f, 180f, true, use(hair))
            for (x in listOf(42f, 58f)) {
                oval(Color.WHITE, x, 0f, 7f, 4f)
                oval(Color.rgb(48, 34, 28), x, 0f, 3.4f, 3.8f)
                drawRect(x - 4f, down - 6f, x + 4f, down - 4.8f, use(hair))
            }
            oval(shade, 50f, 9f, 4f, 5f)
            oval(Color.rgb(188, 84, 84), 50f, 17f, 13f, 3f)
        }
    }

    /** A made-up ID, 1000 x 631: pale blue on the left to cream on the right, with a face on white, a red and a blue bar. */
    fun card(): Bitmap = Bitmap.createBitmap(1000, 631, Bitmap.Config.ARGB_8888).also { card ->
        Canvas(card).apply {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, 1000f, 0f, Color.rgb(201, 221, 240), Color.rgb(243, 235, 201), Shader.TileMode.CLAMP)
            drawRect(0f, 0f, 1000f, 631f, paint)
            paint.shader = null
            fun box(colour: Int, l: Float, t: Float, r: Float, b: Float) = drawRect(l, t, r, b, paint.apply { color = colour })
            box(Color.rgb(244, 244, 242), 50f, 140f, 300f, 450f)
            paint.color = FACE
            drawOval(105f, 190f, 245f, 390f, paint)
            box(RED, 800f, 30f, 950f, 70f)
            box(BLUE, 800f, 70f, 950f, 110f)
            paint.color = Color.rgb(28, 28, 36)
            listOf("SAMPLE", "JUAN TEST", "JANUARY 1, 2000", "0000-1111-2222").forEachIndexed { i, line -> drawText(line, 350f, 200f + i * 100, paint.apply { textSize = 34f }) }
        }
    }

    val FACE = Color.rgb(224, 176, 144)
    val RED = Color.rgb(200, 32, 44)
    val BLUE = Color.rgb(31, 63, 159)

    /** The same picture under a yellow lamp that stands on the left. */
    fun underALamp(picture: Bitmap): Bitmap {
        val (w, h) = picture.width to picture.height
        val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
        for (i in pixels.indices) {
            val light = 0.88f - 0.2f * (i % w) / w
            val c = pixels[i]
            pixels[i] = Color.rgb((Color.red(c) * light).toInt(), (Color.green(c) * light * 0.91f).toInt(), (Color.blue(c) * light * 0.74f).toInt())
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** The same picture from a lens that is a little out of focus: every spot spread over a disc, with some grain. */
    fun outOfFocus(picture: Bitmap, radius: Float): Bitmap {
        val (w, h) = picture.width to picture.height
        val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
        val linear = FloatArray(256) { (it / 255f).pow(2.2f) }
        val reach = radius.toInt() + 1
        val disc = (-reach..reach).flatMap { y -> (-reach..reach).map { x -> Triple(x, y, (radius + 0.5f - hypot(x.toFloat(), y.toFloat())).coerceIn(0f, 1f)) } }.filter { it.third > 0 }
        val all = disc.map { it.third }.sum()
        val random = Random(7)
        val out = IntArray(w * h) { i ->
            val light = FloatArray(3)
            for ((dx, dy, share) in disc) {
                val c = pixels[(i / w + dy).coerceIn(0, h - 1) * w + (i % w + dx).coerceIn(0, w - 1)]
                for (k in 0..2) light[k] += share * linear[(c shr (16 - 8 * k)) and 0xFF]
            }
            val grain = random.nextGaussian().toFloat()
            fun level(k: Int) = ((light[k] / all).pow(1 / 2.2f) * 255 + grain).toInt().coerceIn(0, 255)
            Color.rgb(level(0), level(1), level(2))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    const val LESSON = "water moves through the living cell"

    /**
     * Study notes on a computer screen, photographed. The camera sees the red, green and blue dots of the
     * screen through its own red, green and blue dots, which gives the well-known stripes.
     */
    fun photoOfAScreen(dark: Boolean, lines: Int = 22, zoom: Float = 1.8f): Bitmap {
        val (sw, sh) = 640 to 60 + lines * 34
        val screen = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        Canvas(screen).apply {
            drawColor(if (dark) Color.rgb(30, 30, 34) else Color.WHITE)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) Color.rgb(228, 228, 230) else Color.rgb(32, 33, 36); textSize = 21f }
            for (i in 0 until lines) drawText("${i + 1}. $LESSON", 40f, 60f + i * 34, ink)
        }
        val shown = IntArray(sw * sh).also { screen.getPixels(it, 0, sw, 0, 0, sw, sh) }
        val linear = FloatArray(256) { (it / 255f).pow(2.2f) }
        val (w, h) = (sw * zoom).toInt() to (sh * zoom).toInt()
        val (cos, sin) = cos(0.04f) to sin(0.04f)
        fun dotAt(x: Int, y: Int) = if (y % 2 == 0) x % 2 else 1 + x % 2
        val seen = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dot = dotAt(x, y)
            var light = 0f
            for (n in 0 until 9) {
                val (px, py) = (x + (n % 3) * 0.38f - w / 2f) / zoom to (y + (n / 3) * 0.38f - h / 2f) / zoom
                val (u, v) = (px * cos - py * sin + sw / 2f).coerceIn(0f, sw - 0.01f) to (px * sin + py * cos + sh / 2f).coerceIn(0f, sh - 0.01f)
                val stripe = ((u % 1f) * 3).toInt()
                // A dark line between two rows of dots.
                if (v % 1f > 0.85f) continue
                light += (if (stripe == dot) 1f else 0.12f) * linear[(shown[v.toInt() * sw + u.toInt()] shr (16 - 8 * stripe)) and 0xFF]
            }
            val (fx, fy) = x / w.toFloat() - 0.5f to y / h.toFloat() - 0.5f
            seen[y * w + x] = light / 9 * 2.6f * (1 - 0.7f * (fx * fx + fy * fy)) * (if (dark) 1.3f else 0.8f) + 0.01f
        }
        val photo = IntArray(w * h) { i ->
            val sum = FloatArray(3)
            val count = IntArray(3)
            for (y in max(0, i / w - 1)..min(h - 1, i / w + 1)) for (x in max(0, i % w - 1)..min(w - 1, i % w + 1)) {
                sum[dotAt(x, y)] += seen[y * w + x]
                count[dotAt(x, y)]++
            }
            fun level(k: Int) = ((sum[k] / max(1, count[k])).coerceIn(0f, 1f).pow(1 / 2.2f) * 255).toInt()
            Color.rgb(level(0), level(1), level(2))
        }
        return Bitmap.createBitmap(photo, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun print(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        val line = (bottom - top) / 24
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 30, 28); textSize = line * 0.6f }
        canvas.drawText("CITY POWER CO.", left + line, top + 2 * line, Paint(ink).apply { textSize = line })
        for (i in 4..21) canvas.drawText("Service charge ${i - 3}     ${i * 37}.50", left + line, top + i * line, ink)
    }
}
