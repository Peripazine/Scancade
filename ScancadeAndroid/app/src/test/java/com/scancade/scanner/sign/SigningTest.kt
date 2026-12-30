package com.scancade.scanner.sign

import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.Spot
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

// This file is the same in both apps.

/** Signatures and stamps, apart from their screens. All of them are made up. */
class SigningTest {

    /** A made-up signature: a wave that gets smaller, and a line below it. */
    private val strokes = listOf(
        List(80) { InkDot(0.1f + it * 0.006f, 0.3f + 0.1f * sin(it / 5f) * (1 - it / 110f), 0.004f) },
        listOf(InkDot(0.12f, 0.44f, 0.003f), InkDot(0.55f, 0.42f, 0.003f)),
    )

    private fun white(w: Int, h: Int) = Pixels(w, h, IntArray(w * h) { -1 })
    private fun Pixels.green(x: Int, y: Int) = argb[y * w + x] shr 8 and 0xFF

    // ------------------------------------------------------------------ places

    private val mark = PlacedMark("a b.png", 0.7f, 0.8f, 0.3f, 0.4f, 10f)

    @Test
    fun placesAreKeptAsText() {
        val marks = listOf(mark, PlacedMark("c.png", 0f, 1f, 1.5f, 2f))
        assertEquals(marks, PlacedMark.read(PlacedMark.write(marks)))
        assertNull(PlacedMark.write(emptyList()))
        for (wrong in listOf(null, "", "x", "1 2 3", "0.5 0.5 NaN 1 0 a.png", "0.5 0.5 0 1 0 a.png", "0.5 0.5 0.1 1 0 ", "a 0.5 0.1 1 0 a.png")) assertEquals("$wrong", emptyList<PlacedMark>(), PlacedMark.read(wrong))
    }

    @Test
    fun turnsWithThePage() {
        // Four quarters lead back to where it was.
        var it = mark
        var tall = 1.4f
        repeat(4) { _ -> it = it.turned(tall); tall = 1 / tall }
        assertEquals(mark.x, it.x, 1e-4f)
        assertEquals(mark.y, it.y, 1e-4f)
        assertEquals(mark.wide, it.wide, 1e-4f)
        assertEquals(mark.angle, it.angle, 1e-3f)
        val once = mark.turned(1.4f)
        // Bottom right goes to the bottom left; on the page that is wider now it is a smaller share.
        assertTrue(once.x < 0.5f && once.y > 0.5f)
        assertEquals(0.3f / 1.4f, once.wide, 1e-4f)
        assertEquals(100f, once.angle, 1e-3f)
    }

    @Test
    fun staysWhereItIsWhenThePageIsCutOutAgain() {
        // The right lower part of a page of 1000 x 1400, 500 x 700.
        val part = Corners(Spot(0.5f, 0.5f), Spot(1f, 0.5f), Spot(1f, 1f), Spot(0.5f, 1f))
        val now = mark.cutOut(part, 1.4f, 1.4f)!!
        assertEquals(0.4f, now.x, 1e-3f)
        assertEquals(0.6f, now.y, 1e-3f)
        assertEquals(0.6f, now.wide, 1e-3f)
        assertEquals(10f, now.angle, 0.05f)
        val whole = mark.cutOut(Corners.WHOLE, 1.4f, 1.4f)!!
        assertEquals(mark.wide, whole.wide, 1e-3f)
        assertNull("it was cut off", mark.copy(x = 0.2f).cutOut(part, 1.4f, 1.4f))
        // Cut out turned to the right: the same as turning it.
        val turned = mark.cutOut(Corners.WHOLE.turned(1), 1.4f, 1 / 1.4f)!!
        val expected = mark.turned(1.4f)
        assertEquals(expected.x, turned.x, 1e-3f)
        assertEquals(expected.y, turned.y, 1e-3f)
        assertEquals(expected.wide, turned.wide, 1e-3f)
        assertEquals(expected.angle, turned.angle, 0.05f)
    }

    @Test
    fun followsThePaperFromOneCropToTheNext() {
        // A photo as tall as wide: a crop is as tall as its share of it.
        val tall = { it: Corners -> (it.bottomLeft.y - it.topLeft.y) / (it.topRight.x - it.topLeft.x) }
        fun crop(left: Float, top: Float, right: Float, bottom: Float) = Corners(Spot(left, top), Spot(right, top), Spot(right, bottom), Spot(left, bottom))
        val (then, now) = crop(0.2f, 0.2f, 0.7f, 0.8f) to crop(0.1f, 0.1f, 0.9f, 0.9f)
        val mark = PlacedMark("a", 0.6f, 0.5f, 0.4f, 0.5f, 30f)
        // In the photo it is at 0.5 and 0.5, and 0.2 wide.
        val wider = PlacedMark.moved(listOf(mark), then, now, tall).single()
        assertEquals(0.5f, wider.x, 1e-3f)
        assertEquals(0.5f, wider.y, 1e-3f)
        assertEquals(0.25f, wider.wide, 1e-3f)
        assertEquals(30f, wider.angle, 0.1f)
        val back = PlacedMark.moved(listOf(wider), now, then, tall).single()
        assertEquals(mark.x, back.x, 1e-3f)
        assertEquals(mark.wide, back.wide, 1e-3f)
        assertEquals("cut off", emptyList<PlacedMark>(), PlacedMark.moved(listOf(mark), then, crop(0.6f, 0.1f, 0.9f, 0.9f), tall))
        assertEquals(listOf(mark), PlacedMark.moved(listOf(mark), then, then, tall))
    }

    @Test
    fun isPaintedWhereItStandsAndNowhereElse() {
        val solid = Pixels(400, 200, IntArray(400 * 200) { 0xFF102030.toInt() })
        val page = white(1000, 1400)
        MarkPainter.paint(page, solid, PlacedMark("x", 0.5f, 0.5f, 0.2f, 0.5f))
        assertEquals(0xFF102030.toInt(), page.argb[700 * 1000 + 500])
        assertEquals(0xFF102030.toInt(), page.argb[655 * 1000 + 405])
        assertEquals(-1, page.argb[700 * 1000 + 398])
        assertEquals(-1, page.argb[648 * 1000 + 500])
        // Turned upright it is as tall as it was wide.
        val upright = white(1000, 1400)
        MarkPainter.paint(upright, solid, PlacedMark("x", 0.5f, 0.5f, 0.2f, 0.5f, 90f))
        assertEquals(0xFF102030.toInt(), upright.argb[605 * 1000 + 500])
        assertEquals(-1, upright.argb[700 * 1000 + 440])
        // Half of it beyond the edge, or all of it, or hardly anything: nothing breaks.
        for (at in listOf(0f, 1f, -3f, 4f)) for (wide in listOf(0.0001f, 0.3f, 1.6f)) MarkPainter.paint(page, solid, PlacedMark("x", at, at, wide, 0.5f, 33f))
    }

    @Test
    fun whatIsSeeThroughLetsThePageShow() {
        val half = Pixels(100, 100, IntArray(100 * 100) { if (it % 100 < 50) 0 else 0x80000000.toInt() })
        val page = white(300, 300)
        MarkPainter.paint(page, half, PlacedMark("x", 0.5f, 0.5f, 0.5f, 1f))
        assertEquals(255, page.green(100, 150))
        assertEquals(127f, page.green(200, 150).toFloat(), 2f)
        assertTrue(page.argb.all { it ushr 24 == 0xFF })
    }

    // ------------------------------------------------------------------ the pen

    @Test
    fun aDrawnSignatureBecomesAPicture() {
        val picture = Pen.picture(strokes, Stamp.BLUE)!!
        assertTrue("${picture.w} x ${picture.h}", picture.w in 900..1504 && picture.h in 300..904)
        val ink = picture.argb.count { it ushr 24 > 128 } / picture.argb.size.toFloat()
        assertTrue("$ink of it is ink", ink in 0.01f..0.12f)
        assertTrue(picture.argb.all { it and 0xFFFFFF == Stamp.BLUE })
        assertNull(Pen.picture(emptyList(), 0))
        assertNotNull("a dot is something too", Pen.picture(listOf(listOf(InkDot(0.5f, 0.5f, 0.004f))), 0))
    }

    @Test
    fun strokesAreRoundAndKept() {
        val corner = listOf(InkDot(0f, 0f, 0.004f), InkDot(0.1f, 0f, 0.004f), InkDot(0.1f, 0.1f, 0.004f))
        val round = Pen.smooth(corner)
        assertEquals(corner.first(), round.first())
        assertEquals(corner.last().x, round.last().x, 1e-5f)
        assertTrue("no long straight pieces", round.zipWithNext().all { (a, b) -> hypot(a.x - b.x, a.y - b.y) < 0.011f })
        val again = Pen.read(Pen.write(strokes))
        assertEquals(strokes.map { it.size }, again.map { it.size })
        assertTrue(strokes.flatten().zip(again.flatten()).all { (a, b) -> abs(a.x - b.x) < 1e-4f && abs(a.y - b.y) < 1e-4f })
        assertEquals(emptyList<List<InkDot>>(), Pen.read(""))
    }

    @Test
    fun aQuickPenIsThinnerAndAStillOneAddsNothing() {
        val start = InkDot(0.5f, 0.5f, 0.004f)
        assertNull(Pen.next(start, 0.5005f, 0.5f, 100))
        val slow = Pen.next(start, 0.51f, 0.5f, 100)!!
        val quick = Pen.next(start, 0.55f, 0.5f, 8)!!
        assertTrue(quick.r < start.r && slow.r > start.r)
        assertNotNull("two reports at the same moment", Pen.next(start, 0.55f, 0.5f, 0))
    }

    // ------------------------------------------------------------------ from a photo

    /** The signature on grey-white paper that gets darker to one side, with grain, and a dark table at the left if there is one. */
    private fun photo(table: Boolean, rgb: Int = Stamp.BLUE, seed: Int = 5): Pixels {
        val paper = Pixels(1600, 1200, IntArray(1600 * 1200) { -1 })
        MarkPainter.paint(paper, Pen.picture(strokes, rgb)!!, PlacedMark("x", 0.55f, 0.5f, 0.5f, Pen.picture(strokes, rgb)!!.let { it.h / it.w.toFloat() }))
        val grain = Random(seed)
        for (i in paper.argb.indices) {
            val (x, y) = i % 1600 to i / 1600
            val light = 0.86 - 0.3 * x / 1600 - 0.1 * y / 1200
            val noise = grain.nextInt(-5, 6)
            var c = 0xFF
            for (shift in intArrayOf(16, 8, 0)) {
                val own = if (table && x < 120 + y / 20) 40 else paper.argb[i] shr shift and 0xFF
                c = c shl 8 or (own * light + noise).toInt().coerceIn(0, 255)
            }
            paper.argb[i] = c
        }
        return paper
    }

    @Test
    fun liftsASignatureOffThePaper() {
        for (table in listOf(false, true)) {
            val ink = InkPicker.pick(photo(table))!!
            assertEquals(1600 to 1200, ink.w to ink.h)
            assertEquals("the paper is see-through", 0, ink.argb[1100 * 1600 + 1500] ushr 24)
            assertEquals("the table isn't part of it", 0, ink.argb[600 * 1600 + 30] ushr 24)
            val cut = InkPicker.trimmed(ink)!!
            val drawn = Pen.picture(strokes, 0)!!
            assertEquals("its shape", drawn.w / drawn.h.toFloat(), cut.w / cut.h.toFloat(), 0.12f)
            assertEquals(800f, cut.w.toFloat(), 40f)
            val strong = cut.argb.filter { it ushr 24 > 230 }
            assertTrue(strong.size > 2000)
            val blue = strong.count { (it and 0xFF) > (it shr 16 and 0xFF) + 60 }
            assertTrue("it is still blue", blue > strong.size * 0.95)
        }
    }

    @Test
    fun emptyPaperHasNoSignature() {
        val empty = photo(false).let { p -> Pixels(400, 300, IntArray(400 * 300) { p.argb[(it / 400) * 1600 + it % 400] }) }
        assertNull(InkPicker.pick(empty))
        assertNull("all black", InkPicker.pick(Pixels(300, 300, IntArray(90_000) { 0xFF000000.toInt() }))?.let { InkPicker.trimmed(it) })
        assertNull(InkPicker.pick(white(20, 20)))
    }

    @Test
    fun whatIsPaintedOverIsLeftOut() {
        val ink = InkPicker.pick(photo(false))!!
        val all = InkPicker.trimmed(ink)!!
        // Its right half.
        val without = PageMask(533, 400, BooleanArray(533 * 400) { it % 533 > 293 })
        val half = InkPicker.trimmed(ink, without)!!
        assertEquals(0.5f, half.w / all.w.toFloat(), 0.05f)
        assertNull(InkPicker.trimmed(ink, PageMask(533, 400, BooleanArray(533 * 400) { true })))
        assertTrue(InkPicker.inked(all, Stamp.BLACK).argb.all { it and 0xFFFFFF == Stamp.BLACK })
        assertTrue(InkPicker.onPaper(all).argb.all { it ushr 24 == 0xFF })
    }

    // ------------------------------------------------------------------ what is saved

    private val picture = Pen.picture(strokes, Stamp.BLACK)!!

    @Test
    fun signaturesAreKept() {
        val folder = Files.createTempDirectory("shelf").toFile()
        try {
            val shelf = MarkShelf(File(folder, "new"))
            assertEquals("Signature", shelf.freeName(MarkKind.SIGNATURE))
            val first = shelf.add(MarkKind.SIGNATURE, shelf.freeName(MarkKind.SIGNATURE), picture)
            assertEquals("Signature 2", shelf.freeName(MarkKind.SIGNATURE))
            val second = shelf.add(MarkKind.SIGNATURE, "  Second\n\tname ", picture)
            assertEquals("Second name", second.name)
            val stamp = shelf.add(Stamp("PAID", Stamp.RED, dated = true))
            assertEquals("the same one again", stamp, shelf.add(Stamp("PAID", Stamp.RED, dated = true)))
            shelf.rename(first.id, "Work")

            val again = MarkShelf(File(folder, "new"))
            assertEquals(listOf("Work", "Second name", "PAID"), again.marks.value.map { it.name })
            assertEquals(Stamp("PAID", Stamp.RED, dated = true), again.marks.value[2].stamp)
            again.delete(second.id)
            assertFalse(again.fileOf(second).exists())
            again.delete("not there")
            assertEquals(2, MarkShelf(File(folder, "new")).marks.value.size)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun aBrokenListLosesNoSignature() {
        val folder = Files.createTempDirectory("shelf").toFile()
        try {
            val mark = MarkShelf(folder).add(MarkKind.SIGNATURE, "Mine", picture)
            for (broken in listOf("", "\u0000\u0000", "x\ty", "../../a\tSIGNATURE\t\tname")) {
                File(folder, "list.txt").writeText(broken)
                assertEquals(broken, listOf(mark.id), MarkShelf(folder).marks.value.map { it.id })
            }
            // One whose picture is gone isn't offered any more.
            MarkShelf(folder).rename(mark.id, "Mine")
            MarkShelf(folder).fileOf(mark).delete()
            assertEquals(emptyList<SavedMark>(), MarkShelf(folder).marks.value)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun stampsAreKeptAsText() {
        for (stamp in listOf(Stamp("PAID", Stamp.RED), Stamp("Received by us", Stamp.BLACK, framed = false, dated = true), Stamp("", Stamp.GREEN, dated = true))) assertEquals(stamp, Stamp.read(stamp.write()))
        assertNull(Stamp.read(""))
        assertNull(Stamp.read("red 1 1 PAID"))
        assertArrayEquals(arrayOf("PAID", "Date"), arrayOf(Stamp("PAID", 0).name, Stamp("", 0, dated = true).name))
    }
}
