package com.scancade.scanner.sign

import com.scancade.scanner.imaging.PaperField
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.Pixels
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/** Lifts a signature or a stamp off the paper it was photographed on. */
object InkPicker {
    /** The longer side of the photo it works on. */
    const val DIM = 1600

    /** The ink in a [photo], at the same place and see-through around it. Null if there is no paper, or nothing on it. */
    fun pick(photo: Pixels): Pixels? {
        val (w, h) = photo.w to photo.h
        val paper = PaperField.of(photo.smaller(700)) ?: return null
        // How much darker than the paper each pixel is, in the colour in which that shows most.
        val dark = FloatArray(w * h)
        val clean = IntArray(w * h)
        val much = IntArray(101)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val c = photo.argb[i]
            var most = 0f
            var plain = 0
            for (k in 0..2) {
                val left = (c shr (16 - 8 * k) and 0xFF) / paper.at((x + 0.5f) / w, (y + 0.5f) / h, k).coerceAtLeast(8f)
                most = max(most, 1 - left)
                plain = plain shl 8 or (left * 255).roundToInt().coerceIn(0, 255)
            }
            dark[i] = most
            clean[i] = plain
            if (most > FAINT * 1.6f) much[(most * 100).toInt().coerceAtMost(100)]++
        }
        val inked = much.sum()
        // Nothing at all, or so much that it can't be paper.
        if (inked < 40 || inked > w * h * 0.6f) return null
        // Pencil is as well on it as a black pen, though it is lighter.
        var seen = 0
        val full = ((0..100).first { seen += much[it]; seen >= inked * 0.6f } / 100f * 0.9f).coerceIn(0.3f, 0.7f)
        val ink = FloatArray(w * h) { ((dark[it] - FAINT) / (full - FAINT)).coerceIn(0f, 1f) }

        val keep = parts(ink, w, h) ?: return null
        val usual = FloatArray(3)
        var n = 0
        for (i in ink.indices) if (keep[i] && ink[i] > 0.95f) {
            for (k in 0..2) usual[k] += (clean[i] shr (16 - 8 * k) and 0xFF).toFloat()
            n++
        }
        if (n == 0) return null
        for (k in 0..2) usual[k] /= n.toFloat()
        return Pixels(w, h, IntArray(w * h) { i ->
            val a = ink[i]
            if (!keep[i] || a <= 0.01f) return@IntArray 0
            var rgb = 0
            for (k in 0..2) {
                // Its own colour, without the paper that shows through it. Where that is most of it, it says little.
                val own = ((clean[i] shr (16 - 8 * k) and 0xFF) - 255 * (1 - a)) / a
                rgb = rgb shl 8 or (usual[k] + (own - usual[k]) * min(1f, a * a * 1.2f)).roundToInt().coerceIn(0, 255)
            }
            (a * 255).roundToInt() shl 24 or rgb
        })
    }

    /** Which pixels belong to something written, rather than to dust, or to a table or a hand that reaches in from the side. */
    private fun parts(ink: FloatArray, w: Int, h: Int): BooleanArray? {
        val part = IntArray(w * h)
        val sizes = arrayListOf(0)
        val touches = arrayListOf(false)
        val open = IntArray(w * h)
        for (start in ink.indices) {
            if (ink[start] < 0.4f || part[start] != 0) continue
            val id = sizes.size
            sizes += 0
            touches += false
            var end = 0
            open[end++] = start
            part[start] = id
            var at = 0
            while (at < end) {
                val i = open[at++]
                val (x, y) = i % w to i / w
                if (x < 2 || y < 2 || x >= w - 2 || y >= h - 2) touches[id] = true
                for (ny in max(0, y - 1)..min(h - 1, y + 1)) for (nx in max(0, x - 1)..min(w - 1, x + 1)) {
                    val next = ny * w + nx
                    if (part[next] == 0 && ink[next] >= 0.4f) {
                        part[next] = id
                        open[end++] = next
                    }
                }
            }
            sizes[id] = end
        }
        val least = max(8, w * h / 120_000)
        fun total(with: (Int) -> Boolean) = sizes.indices.sumOf { if (sizes[it] >= least && with(it)) sizes[it] else 0 }
        val whole = total { !touches[it] }
        // If all of it reaches the edge, it was photographed very closely.
        val anyTouching = whole < 200
        if (anyTouching && total { true } < 60) return null
        val keep = BooleanArray(w * h)
        for (i in part.indices) {
            val id = part[i]
            if (id == 0 || sizes[id] < least || (touches[id] && !anyTouching)) continue
            // With its soft edge.
            val (x, y) = i % w to i / w
            for (ny in max(0, y - 2)..min(h - 1, y + 2)) for (nx in max(0, x - 2)..min(w - 1, x + 2)) keep[ny * w + nx] = true
        }
        return keep
    }

    /** The [ink] without what is marked as not belonging to it, cut to its size. Null if nothing is left. */
    fun trimmed(ink: Pixels, without: PageMask? = null): Pixels? {
        fun there(x: Int, y: Int) = (ink.argb[y * ink.w + x] ushr 24) > 0 &&
            (without == null || !without[(x + 0.5f).times(without.w).div(ink.w).toInt(), (y + 0.5f).times(without.h).div(ink.h).toInt()])
        var (left, top) = ink.w to ink.h
        var (right, bottom) = -1 to -1
        for (y in 0 until ink.h) for (x in 0 until ink.w) if ((ink.argb[y * ink.w + x] ushr 24) > 60 && there(x, y)) {
            left = min(left, x)
            right = max(right, x)
            top = min(top, y)
            bottom = max(bottom, y)
        }
        if (right < 0) return null
        left = max(0, left - 3)
        top = max(0, top - 3)
        right = min(ink.w - 1, right + 3)
        bottom = min(ink.h - 1, bottom + 3)
        val w = right - left + 1
        return Pixels(w, bottom - top + 1, IntArray(w * (bottom - top + 1)) { i ->
            val (x, y) = left + i % w to top + i / w
            if (there(x, y)) ink.argb[y * ink.w + x] else 0
        })
    }

    /** The same writing in another colour. */
    fun inked(picture: Pixels, rgb: Int) = Pixels(picture.w, picture.h, IntArray(picture.argb.size) { picture.argb[it] and (0xFF shl 24) or (rgb and 0xFFFFFF) })

    /** On white paper, to be looked at. */
    fun onPaper(picture: Pixels) = Pixels(picture.w, picture.h, IntArray(picture.argb.size) { i ->
        val c = picture.argb[i]
        val a = c ushr 24
        var rgb = 0xFF
        for (k in 0..2) rgb = rgb shl 8 or ((c shr (16 - 8 * k) and 0xFF) * a + 255 * (255 - a)) / 255
        rgb
    })

    private const val FAINT = 0.13f
}
