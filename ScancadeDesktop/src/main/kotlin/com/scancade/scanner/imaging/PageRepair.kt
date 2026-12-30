package com.scancade.scanner.imaging

import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.WordList
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// This file is the same in both apps.

/** A page that was photographed once more, after what lay on it was moved. */
internal class SecondPhoto private constructor(
    private val first: PlacedPiece,
    private val second: PlacedPiece,
    private val firstTall: Double,
    private val secondTall: Double,
    /** What it shows, laid over the page of the first photo. */
    val again: Pixels,
) {
    /** Where a place on the page is in this photo; both from 0 to 1. */
    fun placeOf(x: Double, y: Double, out: DoubleArray) {
        first.onSheet(x, y * firstTall) { u, v -> second.inPhoto(u, v, out) }
        out[1] /= secondTall
    }

    companion object {
        /**
         * Finds the [page], seen straight on, in another [photo], both with their longer side about
         * [SheetPiece.LOOK_DIM]. Null if it isn't the same page, or if there is too little on it to go by.
         */
        fun of(page: Pixels, photo: Pixels, size: Int = ObjectFinder.DIM): SecondPhoto? {
            val pieces = listOf(page, photo).mapAtOnce { SheetPiece.of(it.argb, it.w, it.h) }
            val link = SheetJoiner.link(pieces[0], pieces[1]) ?: return null
            val layout = SheetJoiner.arrange(pieces, mapOf((0 to 1) to link))
            if (layout.placed.size < 2) return null
            val first = layout.placed.first { it.index == 0 }
            val second = layout.placed.first { it.index == 1 }
            val k = min(1f, size / max(page.w, page.h).toFloat())
            val (w, h) = (page.w * k).roundToInt().coerceAtLeast(2) to (page.h * k).roundToInt().coerceAtLeast(2)
            val seen = SecondPhoto(first, second, pieces[0].tall, pieces[1].tall, Pixels(w, h))
            val at = DoubleArray(2)
            val sampler = Sampler(photo, 0, 0, photo.w, photo.h)
            for (i in seen.again.argb.indices) {
                seen.placeOf((i % w + 0.5) / w, (i / w + 0.5) / h, at)
                seen.again.argb[i] = if (at[0] in 0.0..1.0 && at[1] in 0.0..1.0) sampler.at(at[0] * photo.w, at[1] * photo.h) else 0
            }
            return seen
        }
    }
}

/** Colours between the pixels of a part of a picture. */
internal class Sampler(private val part: Pixels, private val left: Int, private val top: Int, w: Int, h: Int) {
    private val right = left + min(w, part.w) - 1
    private val bottom = top + min(h, part.h) - 1

    fun at(x: Double, y: Double): Int {
        val fx = (x - 0.5).coerceIn(left.toDouble(), right.toDouble())
        val fy = (y - 0.5).coerceIn(top.toDouble(), bottom.toDouble())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(right, x0 + 1)
        val y1 = min(bottom, y0 + 1)
        val (a, b) = part.argb[(y0 - top) * part.w + x0 - left] to part.argb[(y0 - top) * part.w + x1 - left]
        val (c, d) = part.argb[(y1 - top) * part.w + x0 - left] to part.argb[(y1 - top) * part.w + x1 - left]
        val across = ((fx - x0) * 256).toInt()
        val down = ((fy - y0) * 256).toInt()
        fun mix(shift: Int): Int {
            val upper = ((a shr shift) and 255) * (256 - across) + ((b shr shift) and 255) * across
            val lower = ((c shr shift) and 255) * (256 - across) + ((d shr shift) and 255) * across
            return ((upper * (256 - down) + lower * down) shr 16) shl shift
        }
        return 0xFF shl 24 or mix(16) or mix(8) or mix(0)
    }
}

/**
 * Takes what is under a [mask] off a [page], which is seen straight on, its longer side about [ObjectFinder.DIM]: paper
 * goes there in the colour of the paper around it, or what the [second] photo shows of it. With the same page in [large]
 * it works out how lines, areas and pictures go on.
 */
internal class PageRepair(seen: Pixels, private val mask: PageMask, private val second: SecondPhoto? = null, private val large: Pixels? = null) {

    constructor(things: PageThings, mask: PageMask, second: SecondPhoto? = null) : this(things.small, mask, second, things.page)

    /** What it lay on is in its shadow, and has to become as bright as the rest. */
    private val shade = PageShade.around(seen, mask)

    private val page = shade?.off(seen) ?: seen

    private val paper = PaperField.of(page, mask)

    /** How much brighter the first photo is than the second one, for each colour. */
    private val light = second?.let { PaperField.ratio(page, it.again, mask + thingsIn(it.again)) }

    /** The colour of the paper everywhere. On a cover there is none that all others could be compared with. */
    private val ground by lazy { PaperField.lightOn(page, mask)?.takeUnless { PaperField.isCover(it) } }

    /** How the page goes on where nothing shows what is there. A second photo usually shows all of it. */
    private val guess by lazy { large?.let { PageGuess.of(shade?.off(it) ?: it, mask, ground, paper) } }

    /** What can be seen of the page although it is marked. */
    private val anyway by lazy { large?.let { SeenAnyway.of(shade?.off(it) ?: it, mask, paper) } }

    /** Which pixels of the large page nobody can see. */
    private val unseen: BooleanArray? get() = anyway?.unseen

    /** The page to read: without the thing, but with all that can be seen beside it. */
    fun toRead(of: Pixels): Pixels {
        val done = preview(of)
        val (hides, marked) = (unseen ?: return done) to marked!!
        val clear = shade?.off(of) ?: of
        val rim = anyway!!.rim
        for (i in done.argb.indices) if (marked[i] && !hides[i] && !rim[i]) done.argb[i] = clear.argb[i]
        return done
    }

    /** And which are marked. */
    private val marked: BooleanArray? get() = anyway?.marked

    /** Letters of the page that are written where some were hidden, taken from elsewhere on it. */
    private var written: List<Stamp> = emptyList()
    private var words: CutWords? = null

    /**
     * Completes words that were hidden in part, where there is one clear answer. Someone has to read the page first:
     * [text] is [toRead], and [lines] is what it says. On covers nothing is completed.
     */
    fun complete(text: Pixels, lines: List<OcrLine>, list: WordList): List<CutWords.Completed> {
        if (ground == null) return emptyList()
        val words = CutWords(text, unseen ?: return emptyList(), marked ?: return emptyList(), lines, list).also { words = it }
        return words.find().also(::write)
    }

    /** Leaves only these of the words completed. */
    fun write(completed: List<CutWords.Completed>) {
        written = words?.written(completed).orEmpty()
    }

    /** Grain of the paper, so that what is painted looks like the rest. */
    private val grain = grainOf()

    /** Whether the second photo still shows the same thing in the same place. */
    val isStillThere: Boolean = second?.again?.let { isIn(it, light!!) } ?: false

    private fun isIn(again: Pixels, light: PaperField): Boolean {
        var thing = 0
        var same = 0
        for (i in mask.cells.indices) {
            if (!mask.cells[i]) continue
            val (x, y) = (i % page.w + 0.5f) / page.w to (i / page.w + 0.5f) / page.h
            var differs = 0f
            var changed = 0f
            for (k in 0..2) {
                val shift = 16 - 8 * k
                val here = (page.argb[i] shr shift) and 255
                differs = max(differs, abs(here - paper.at(x, y, k)))
                changed = max(changed, abs(here - ((again.argb[i] shr shift) and 255) * light.at(x, y, k)))
            }
            if (differs < 34) continue
            thing++
            if (changed < 20) same++
        }
        return thing > 0 && same > thing * 0.55f
    }

    /** The page as it will look. */
    fun preview(of: Pixels): Pixels {
        val done = Pixels(of.w, of.h, of.argb.copyOf())
        val again = second?.again ?: return done.also { paint(it, Corners.WHOLE, null as Shown?) }
        val sampler = Sampler(again, 0, 0, again.w, again.h)
        paint(done, Corners.WHOLE, Shown { x, y, _ -> sampler.at(x * again.w, y * again.h) })
        return done
    }

    /** Does it in a [photo] in which the page lies between [corners], with what [neededOf] took from the second one. */
    fun paint(photo: PixelBoard, corners: Corners, needed: Part?) {
        if (second == null || needed == null) return paint(photo, corners, null as Shown?)
        paint(photo, corners, Shown { x, y, at ->
            second.placeOf(x, y, at)
            if (at[0] in 0.0..1.0 && at[1] in 0.0..1.0) needed.colours.at(at[0] * needed.w, at[1] * needed.h) else 0
        })
    }

    /** What the second photo shows at a place on the page, or 0 for nothing. The array is there to be used. */
    private fun interface Shown {
        fun at(x: Double, y: Double, place: DoubleArray): Int
    }

    private fun paint(photo: PixelBoard, corners: Corners, shown: Shown?) {
        val view = View.through(
            corners.list.flatMap { listOf(it.x.toDouble(), it.y.toDouble()) }.toDoubleArray(),
            doubleArrayOf(0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0),
        ) ?: return
        val back = view.back()
        val (left, top, right, bottom) = bounds(back, photo.w, photo.h)
        val w = right - left
        if (w <= 0 || bottom <= top) return
        val stamps = large?.let { PageStamps(it.w, it.h, (anyway!!.letters + anyway!!.parts).filter { seen -> written.none { it.covers(seen) } } + written, anyway!!.rim) }
        (top until bottom).chunked(64).mapAtOnce { rows ->
            val row = IntArray(w)
            val at = DoubleArray(2)
            val near by lazy(LazyThreadSafetyMode.NONE) { guess?.let { Near(photo, back, it) } }
            val much = FloatArray(1)
            val guessed = FloatArray(3)
            val more = floatArrayOf(1f, 1f, 1f)
            for (y in rows) {
                photo.read(row, left, y, w, 1)
                var changed = false
                for (x in 0 until w) view.at((left + x + 0.5) / photo.w, (y + 0.5) / photo.h) { u, v ->
                    if (u < 0 || v < 0 || u > 1 || v > 1) return@at
                    val share = ((mask.at(u.toFloat(), v.toFloat()) - 0.2f) / 0.6f).coerceIn(0f, 1f)
                    if (shade != null) for (k in 0..2) more[k] = shade.at(u.toFloat(), v.toFloat(), k)
                    if (share == 0f) return@at
                    changed = true
                    val from = shown?.at(u, v, at) ?: 0
                    val speck = if (from == 0) speckAt(left + x, y) else 0f
                    if (from == 0) near?.colourAt(left + x, y, u, v, speck, guessed)
                    if (from == 0 && near != null) stamps?.at(u, v, much)?.let { near!!.write(it, left + x, y, u, v, much[0], guessed) }
                    var made = 0xFF
                    for (k in 0..2) {
                        val shift = 16 - 8 * k
                        val new = if (from == 0) { if (near == null) paper.at(u.toFloat(), v.toFloat(), k) + speck else guessed[k] }
                        else ((from shr shift) and 255) * light!!.at(u.toFloat(), v.toFloat(), k)
                        val old = min(255f, ((row[x] shr shift) and 255) * more[k])
                        made = (made shl 8) or (old + (new - old) * share).roundToInt().coerceIn(0, 255)
                    }
                    row[x] = made
                }
                if (changed) photo.write(row, left, y, w, 1)
            }
        }
        if (shade != null) brighten(photo, view, shade)
    }

    /** Takes the shadow away from around the mask. Only once all else is done, as pieces from there are needed as they were. */
    private fun brighten(photo: PixelBoard, view: View, shade: PageShade) {
        val (left, top, right, bottom) = bounds(view.back(), photo.w, photo.h)
        val w = right - left
        (top until bottom).chunked(64).mapAtOnce { rows ->
            val row = IntArray(w)
            for (y in rows) {
                photo.read(row, left, y, w, 1)
                var changed = false
                for (x in 0 until w) view.at((left + x + 0.5) / photo.w, (y + 0.5) / photo.h) { u, v ->
                    if (u < 0 || v < 0 || u > 1 || v > 1 || mask.at(u.toFloat(), v.toFloat()) > 0.2f) return@at
                    val (r, g, b) = Triple(shade.at(u.toFloat(), v.toFloat(), 0), shade.at(u.toFloat(), v.toFloat(), 1), shade.at(u.toFloat(), v.toFloat(), 2))
                    if (r < 1.004f && g < 1.004f && b < 1.004f) return@at
                    val c = row[x]
                    row[x] = 0xFF shl 24 or (lit(c shr 16, r) shl 16) or (lit(c shr 8, g) shl 8) or lit(c, b)
                    changed = true
                }
                if (changed) photo.write(row, left, y, w, 1)
            }
        }
    }

    /** Brings what goes to a hidden place from where it is in the [photo], pixel by pixel, so that it is as sharp as there. */
    private inner class Near(private val photo: PixelBoard, private val back: View, private val guess: PageGuess) {
        private val tiles = HashMap<Int, IntArray>()

        private fun pixel(x: Int, y: Int): Int {
            val (px, py) = x.coerceIn(0, photo.w - 1) to y.coerceIn(0, photo.h - 1)
            val (tx, ty) = px / TILE to py / TILE
            if (tiles.size > MOST_TILES) tiles.clear()
            val tile = tiles.getOrPut(ty * (photo.w / TILE + 1) + tx) {
                IntArray(TILE * TILE).also {
                    val w = min(TILE, photo.w - tx * TILE)
                    val h = min(TILE, photo.h - ty * TILE)
                    if (w == TILE) photo.read(it, tx * TILE, ty * TILE, w, h)
                    else {
                        val narrow = IntArray(w * h)
                        photo.read(narrow, tx * TILE, ty * TILE, w, h)
                        for (row in 0 until h) narrow.copyInto(it, row * TILE, row * w, (row + 1) * w)
                    }
                }
            }
            return tile[(py - ty * TILE) * TILE + px - tx * TILE]
        }

        /** The colour for the pixel ([px], [py]) of the photo, which is at ([u], [v]) on the page. */
        fun colourAt(px: Int, py: Int, u: Double, v: Double, speck: Float, out: FloatArray) {
            val (w, h) = guess.w to guess.h
            val gx = (u * w - 0.5).coerceIn(0.0, w - 1.001)
            val gy = (v * h - 0.5).coerceIn(0.0, h - 1.001)
            val (x0, y0) = gx.toInt() to gy.toInt()
            val (fx, fy) = (gx - x0).toFloat() to (gy - y0).toFloat()
            out.fill(0f)
            var lastX = Int.MIN_VALUE
            var lastY = 0
            var seen = 0
            for (n in 0..3) {
                val (x, y) = x0 + n % 2 to y0 + n / 2
                val share = (if (n % 2 == 0) 1 - fx else fx) * (if (n < 2) 1 - fy else fy)
                val slot = guess.slot(x, y)
                if (slot < 0) {
                    for (k in 0..2) out[k] += share * paper.at(u.toFloat(), v.toFloat(), k) / groundAt(u, v, k)
                    continue
                }
                val from = guess.sourceOf(slot)
                if (from < 0) {
                    for (k in 0..2) out[k] += share * (guess.colourOf(slot, k) + speck / 235f)
                    continue
                }
                val (dx, dy) = from % w - x to from / w - y
                if (dx != lastX || dy != lastY) {
                    lastX = dx
                    lastY = dy
                    seen = back.at(u + dx / w.toDouble(), v + dy / h.toDouble()) { a, b ->
                        // By whole pixels, so that nothing gets softer.
                        pixel(px + (a * photo.w - px - 0.5).roundToInt(), py + (b * photo.h - py - 0.5).roundToInt())
                    }
                }
                for (k in 0..2) {
                    out[k] += share * (((seen shr (16 - 8 * k)) and 255) * moreAt(u + dx / w.toDouble(), v + dy / h.toDouble(), k) / groundAt(u + dx / w.toDouble(), v + dy / h.toDouble(), k) + guess.shiftOf(slot, k))
                }
            }
            for (k in 0..2) out[k] *= groundAt(u, v, k)
        }

        /** Lays the ink of a letter over what is in [out]. */
        fun write(letter: Stamp, px: Int, py: Int, u: Double, v: Double, share: Float, out: FloatArray) {
            val (fromU, fromV) = u - letter.dx / large!!.w.toDouble() to v - letter.dy / large.h.toDouble()
            val c = back.at(fromU, fromV) { a, b ->
                if (letter.dx == 0f && letter.dy == 0f) pixel(px, py) else pixel(px + (a * photo.w - px - 0.5).roundToInt(), py + (b * photo.h - py - 0.5).roundToInt())
            }
            for (k in 0..2) {
                val paper = letter.ground?.get(k) ?: groundAt(fromU, fromV, k)
                out[k] *= 1 - (1 - (((c shr (16 - 8 * k)) and 255) * moreAt(fromU, fromV, k) / paper).coerceAtMost(1f)) * share
            }
        }

        private fun moreAt(u: Double, v: Double, k: Int) = shade?.at(u.toFloat(), v.toFloat(), k) ?: 1f

        private fun groundAt(u: Double, v: Double, k: Int) = ground?.at(u.toFloat(), v.toFloat(), k)?.coerceAtLeast(24f) ?: 235f
    }

    private fun lit(colour: Int, more: Float) = ((colour and 255) * more + 0.5f).toInt().coerceIn(0, 255)

    /** What the mask and the shadow around it cover of a photo of [w] x [h]. */
    private fun bounds(back: View, w: Int, h: Int): List<Int> {
        var (left, top) = 1.0 to 1.0
        var (right, bottom) = 0.0 to 0.0
        for (i in mask.cells.indices) if (mask.cells[i]) for (side in 0..3) {
            back.at((i % mask.w - 1.0 + 3 * (side % 2)) / mask.w, (i / mask.w - 1.0 + 3 * (side / 2)) / mask.h) { x, y ->
                left = min(left, x)
                right = max(right, x)
                top = min(top, y)
                bottom = max(bottom, y)
            }
        }
        shade?.area?.let { (l, t, r, b) ->
            for ((x, y) in listOf(l to t, r to t, r to b, l to b)) back.at(x.toDouble(), y.toDouble()) { px, py ->
                left = min(left, px)
                right = max(right, px)
                top = min(top, py)
                bottom = max(bottom, py)
            }
        }
        return listOf((left * w).toInt(), (top * h).toInt(), (right * w).toInt() + 1, (bottom * h).toInt() + 1)
            .mapIndexed { i, side -> side.coerceIn(0, if (i % 2 == 0) w else h) }
    }

    /** A part of the second photo, which is [w] x [h] pixels large. */
    class Part(val colours: Sampler, val w: Int, val h: Int)

    /** All that is needed of the second photo. After that, it can be closed. */
    fun neededOf(other: PixelBoard): Part {
        val at = DoubleArray(2)
        var (left, top) = 1.0 to 1.0
        var (right, bottom) = 0.0 to 0.0
        for (i in mask.cells.indices) if (mask.cells[i]) {
            second!!.placeOf((i % mask.w + 0.5) / mask.w, (i / mask.w + 0.5) / mask.h, at)
            left = min(left, at[0])
            right = max(right, at[0])
            top = min(top, at[1])
            bottom = max(bottom, at[1])
        }
        val rim = 0.01
        val x = ((left - rim) * other.w).toInt().coerceIn(0, other.w - 1)
        val y = ((top - rim) * other.h).toInt().coerceIn(0, other.h - 1)
        val w = ((right + rim) * other.w).toInt().coerceIn(x + 1, other.w) - x
        val h = ((bottom + rim) * other.h).toInt().coerceIn(y + 1, other.h) - y
        val part = Pixels(w, h)
        other.read(part.argb, x, y, w, h)
        return Part(Sampler(part, x, y, w, h), other.w, other.h)
    }

    private fun thingsIn(again: Pixels): PageMask =
        ObjectFinder.find(again).filter { it.looksLikeOne }.fold(PageMask(page.w, page.h)) { all, thing -> all + thing.mask }

    /** How much neighbours on blank paper differ. */
    private fun grainOf(): Float {
        // Where it is smaller, the grain has gone.
        val from = (large ?: page).argb
        val steps = IntArray(256)
        var all = 0
        for (i in 1 until from.size step max(3, from.size / 400_000)) {
            steps[abs(luminance(from[i]) - luminance(from[i - 1]))]++
            all++
        }
        var sum = 0
        for (step in steps.indices) {
            // Between the whole steps, as if they had been measured more finely.
            if (sum + steps[step] > all * 0.4f) return (1.7f * (step - 0.5f + (all * 0.4f - sum) / steps[step])).coerceIn(0f, 4f)
            sum += steps[step]
        }
        return 0f
    }

    private fun speckAt(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return (((n xor (n ushr 16)) and 1023) / 511.5f - 1) * grain
    }

    private companion object {
        const val TILE = 64
        const val MOST_TILES = 200
    }
}
