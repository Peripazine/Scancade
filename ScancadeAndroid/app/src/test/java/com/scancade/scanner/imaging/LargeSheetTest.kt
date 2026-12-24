package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

// This file is the same in both apps.

class LargeSheetTest {

    private val sheet = MadeUpSheet()

    private fun pieceOf(photo: Pixels) = SheetPiece.of(photo.argb, photo.w, photo.h)

    private fun arranged(photos: List<Pixels>): SheetLayout {
        val pieces = photos.map(::pieceOf)
        val links = HashMap<Pair<Int, Int>, SheetLink>()
        for (i in pieces.indices) for (j in i + 1 until pieces.size) SheetJoiner.link(pieces[i], pieces[j])?.let { links[i to j] = it }
        return SheetJoiner.arrange(pieces, links)
    }

    private fun joined(photos: List<Pixels>) = photos.foldIndexed(LargeSheet.EMPTY) { i, sheet, photo -> sheet.plus("photo ${i + 1}", pieceOf(photo)) }

    private fun paint(sheet: LargeSheet, photos: List<Pixels>, orientation: (Int) -> Int = { 1 }, upright: (Int) -> Pixels = { photos[it] }, most: Int = 4_000_000): Pair<SheetPainter, Pixels> {
        val painter = sheet.painter(most, 6000) { name -> upright(sheet.names.indexOf(name)).let { it.w to it.h } }
        val canvas = Pixels(painter.w, painter.h)
        painter.paint(canvas) { i, use -> use(photos[i], orientation(i)) }
        return painter to canvas
    }

    @Test
    fun photosOfAPosterMeetExactly() {
        val shots = sheet.four()
        val layout = arranged(shots.mapIndexed { i, shot -> shot.take(i) })
        assertEquals("not joined", emptyList<Int>(), layout.left)
        val (usual, most) = MadeUpSheet.apart(layout, shots)
        assertTrue("$usual px apart, at most $most", usual < 1.5 && most < 8)
    }

    @Test
    fun theOrderDoesNotMatter() {
        val shots = sheet.four()
        // The first two don't touch each other until the third is there.
        val order = listOf(shots[1], sheet.Shot(0.28, 0.75, 0.5), shots[0], shots[3])
        val layout = arranged(order.mapIndexed { i, shot -> shot.take(i) })
        assertEquals(emptyList<Int>(), layout.left)
        assertTrue(MadeUpSheet.apart(layout, order).first < 1.5)
    }

    @Test
    fun aPhotoTurnedByAQuarterFindsItsPlace() {
        val (first, second) = sheet.four()
        val photo = second.take()
        val turned = Pixels(photo.h, photo.w, IntArray(photo.argb.size) { i -> photo.argb[(photo.h - 1 - i % photo.h) * photo.w + i / photo.h] })
        val both = joined(listOf(first.take(), turned))
        assertEquals(listOf("photo 1", "photo 2"), both.joined)
        // Upright like the first one, and beside it.
        val (painter, _) = paint(both, listOf(first.take(), turned))
        assertTrue("${painter.w} x ${painter.h}", painter.w > 1300 && painter.h in 1100..1400)
    }

    @Test
    fun partsThatShareNothingAreNotJoined() {
        val apart = joined(listOf(sheet.Shot(0.2, 0.2, 0.36).take(), sheet.Shot(0.8, 0.8, 0.36).take()))
        assertEquals(1, apart.joined.size)
        assertEquals(1, apart.left.size)
        assertTrue(apart.saysMuch("photo 2"))
        // The same kind of letters, but another sheet.
        val other = MadeUpSheet(seed = 2)
        assertEquals(1, joined(listOf(sheet.four()[0].take(), other.four()[1].take())).left.size)
    }

    @Test
    fun emptyAndTinyPhotosDoNoHarm() {
        val blank = Pixels(900, 1200, IntArray(900 * 1200) { 0xFFF0F0F0.toInt() })
        val some = joined(listOf(blank, sheet.four()[0].take(), Pixels(1, 1), Pixels(40, 1600), Pixels(3, 2), blank))
        assertEquals(6, some.names.size)
        assertEquals(1, some.joined.size)
        assertFalse(some.saysMuch("photo 1"))
        assertFalse(some.saysMuch("photo 3"))
        val photos = listOf(blank, sheet.four()[0].take(), Pixels(1, 1), Pixels(40, 1600), Pixels(3, 2), blank)
        paint(some, photos)
        assertEquals(emptyList<String>(), LargeSheet.EMPTY.joined)
    }

    @Test
    fun removingAPhotoKeepsTheOthers() {
        val photos = sheet.four().mapIndexed { i, shot -> shot.take(i) }
        val all = joined(photos)
        assertEquals(4, all.joined.size)
        val three = all.without("photo 2")
        assertEquals(listOf("photo 1", "photo 3", "photo 4"), three.joined)
        assertEquals(three.names, three.without("something else").names)
        val back = three.plus("photo 5", pieceOf(photos[1]))
        assertEquals(listOf("photo 1", "photo 3", "photo 4", "photo 5"), back.joined)
        assertEquals(emptyList<String>(), back.names.fold(back) { now, name -> now.without(name) }.names)
    }

    @Test
    fun theJoinedPictureLooksLikeTheSheet() {
        val shots = sheet.four()
        val photos = shots.mapIndexed { i, shot -> shot.take(i) }
        val all = joined(photos)
        val (painter, canvas) = paint(all, photos)
        assertFalse(painter.hasGap)
        assertTrue("${canvas.w} x ${canvas.h}", canvas.w in 1300..1700 && canvas.h in 1750..2250)
        // The four corners of the first photo, on the sheet and on the picture, say where to look for everything else.
        val outline = painter.outline(0)!!
        val tall = photos[0].h / photos[0].w.toDouble()
        val seen = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to tall, 0.0 to tall).map { (u, v) -> shots[0].truth(u, v) }
        val view = View.through(
            seen.flatMap { listOf(it.first / sheet.w, it.second / sheet.w) }.toDoubleArray(),
            outline.flatMap { listOf(it.x * canvas.w.toDouble() / 1000, it.y * canvas.h.toDouble() / 1000) }.toDoubleArray(),
        )!!
        var ink = 0
        var right = 0
        for (y in 100 until sheet.h - 100 step 13) for (x in 100 until sheet.w - 100 step 11) {
            // In the middle of something: a dot of a letter, or white with white all around.
            val own = luminance(sheet.pixels.argb[y * sheet.w + x])
            if ((-3..3).any { d -> abs(luminance(sheet.pixels.argb[(y + d) * sheet.w + x]) - own) > 9 || abs(luminance(sheet.pixels.argb[y * sheet.w + x + d]) - own) > 9 }) continue
            val shown = view.at(x / sheet.w.toDouble(), y / sheet.w.toDouble()) { u, v -> luminance(canvas.argb[(v * 1000).toInt().coerceIn(0, canvas.h - 1) * canvas.w + (u * 1000).toInt().coerceIn(0, canvas.w - 1)]) }
            ink++
            if ((own > 128) == (shown > 105)) right++
        }
        assertTrue("$right of $ink places look right", ink > 5000 && right > ink * 0.985)
    }

    @Test
    fun photosStoredOnTheirSideArePaintedUpright() {
        val photos = sheet.four().take(2).mapIndexed { i, shot -> shot.take(i) }
        val both = joined(photos)
        val (_, usual) = paint(both, photos)
        // Stored like phones do it: turned to the left, with a note to turn it to the right (EXIF 6).
        val stored = photos.map { p -> Pixels(p.h, p.w, IntArray(p.argb.size) { i -> p.argb[i % p.h * p.w + p.w - 1 - i / p.h] }) }
        val (_, turned) = paint(both, stored, orientation = { 6 }, upright = { photos[it] })
        assertEquals(usual.w to usual.h, turned.w to turned.h)
        val different = usual.argb.indices.count { abs(luminance(usual.argb[it]) - luminance(turned.argb[it])) > 12 }
        assertTrue("$different of ${usual.argb.size}", different < usual.argb.size / 500)
    }

    @Test
    fun aMissingMiddleIsNoticed() {
        val around = listOf(0.2 to 0.17, 0.5 to 0.15, 0.8 to 0.17, 0.83 to 0.4, 0.82 to 0.62, 0.8 to 0.84, 0.5 to 0.85, 0.2 to 0.84, 0.17 to 0.62, 0.18 to 0.4)
        val photos = around.map { (x, y) -> sheet.Shot(x, y, 0.38, w = 600, h = 640).take() }
        val ring = joined(photos)
        assertEquals("joined ${ring.joined}", photos.size, ring.joined.size)
        assertTrue(paint(ring, photos).first.hasGap)
        val middle = listOf(0.4 to 0.4, 0.6 to 0.4, 0.4 to 0.6, 0.6 to 0.6).map { (x, y) -> sheet.Shot(x, y, 0.38, w = 600, h = 640).take() }
        val filled = middle.foldIndexed(ring) { i, now, photo -> now.plus("middle $i", pieceOf(photo)) }
        assertFalse(paint(filled, photos + middle).first.hasGap)
    }

    @Test
    fun theFrameHoldsNothingButPhotos() {
        val photos = sheet.four().take(3).map { it.take() }
        val (painter, _) = paint(joined(photos), photos)
        val frame = painter.frame
        assertTrue("$frame", frame.isUsable())
        val outlines = (0..2).map { painter.outline(it)!! }
        for (corner in frame.list) assertTrue("$corner is on no photo", outlines.any { o -> corner.x > o.minOf { it.x } - 0.03f && corner.x < o.maxOf { it.x } + 0.03f && corner.y > o.minOf { it.y } - 0.03f && corner.y < o.maxOf { it.y } + 0.03f })
        assertNull(painter.outline(3))
    }

    @Test
    fun theSizeStaysWithinWhatWasAskedFor() {
        val photos = sheet.four().map { it.take() }
        val (painter, _) = paint(joined(photos), photos, most = 200_000)
        assertTrue("${painter.w} x ${painter.h}", painter.w.toLong() * painter.h < 203_000)
    }

    @Test
    fun longPicturesMayBeLongerThanPhotos() {
        assertEquals(4000, longestSideOpened(3000, 4000))
        assertEquals(6000, longestSideOpened(6120, 8160))
        assertEquals(9000, longestSideOpened(9000, 3000))
        assertEquals(12_000, longestSideOpened(30_000, 100))
        assertEquals(1, longestSideOpened(1, 1))
    }

    @Test
    fun aViewAndItsWayBackEndWhereTheyBegan() {
        val view = View.through(doubleArrayOf(0.0, 0.0, 1.0, 0.0, 1.0, 1.3, 0.0, 1.3), doubleArrayOf(0.1, 0.05, 1.0, 0.0, 1.1, 1.3, 0.05, 1.2))
        assertNotNull(view)
        val back = view!!.back()
        for ((x, y) in listOf(0.2 to 0.3, 0.9 to 1.1, 0.5 to 0.5)) {
            val far = view.at(x, y) { u, v -> back.at(u, v) { p, q -> hypot(p - x, q - y) } }
            assertTrue("$far", far < 1e-6)
        }
    }
}
