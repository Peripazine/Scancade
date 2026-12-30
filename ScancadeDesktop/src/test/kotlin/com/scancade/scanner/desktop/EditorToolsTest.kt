package com.scancade.scanner.desktop

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.CoveredPage
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.ObjectWork
import com.scancade.scanner.imaging.PageRepair
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.imaging.difference
import com.scancade.scanner.imaging.luminance
import com.scancade.scanner.sign.PlacedMark
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.hypot
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The two pages of a book, things that lie on a page, and signatures, in the desktop's editor. Everything is made up. */
internal class EditorToolsTest : EditorToolsSetUp() {

    private fun Corners.apart(other: Corners) = list.zip(other.list).maxOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }

    // ------------------------------------------------------------------ books

    @Test
    fun aBookIsSplitIntoItsPagesAndPutTogetherAgain() {
        val editor = editorOf(photo("book", book.photo()))
        val both = editor.page()
        val halves = editor.halvesOf(both)
        editor.replace(both.id, halves)
        assertEquals(2, editor.pages.size)
        assertTrue(editor.changed)
        val left = Corners(book.at(0, 0f, 0f), book.at(0, 1f, 0f), book.at(0, 1f, 1f), book.at(0, 0f, 1f))
        val right = Corners(book.at(1, 0f, 0f), book.at(1, 1f, 0f), book.at(1, 1f, 1f), book.at(1, 0f, 1f))
        assertTrue(editor.page(0).frame.apart(left) < 0.03f, "left: ${editor.page(0).frame.apart(left)}")
        assertTrue(editor.page(1).frame.apart(right) < 0.03f, "right: ${editor.page(1).frame.apart(right)}")
        for (page in editor.pages) {
            assertTrue(editor.look(page).isBent, "its pages are made flat")
            val flat = editor.render(page, 800)
            assertTrue(flat.height > flat.width, "upright: ${flat.width} x ${flat.height}")
        }
        assertEquals(2, editor.save(out, "Book", SaveFormat.JPG).size)

        editor.rejoin(editor.page(1))
        assertEquals(listOf(both), editor.pages.toList())
        assertEquals(both.id, editor.selectedId)
    }

    @Test
    fun aBookThatLiesOnItsSideIsSplitToo() {
        val upright = book.photo()
        val turned = Pixels(upright.h, upright.w).also { t -> for (y in 0 until t.h) for (x in 0 until t.w) t.argb[y * t.w + x] = upright.argb[(upright.h - 1 - x) * upright.w + y] }
        val editor = editorOf(photo("book on its side", turned))
        // Turned back by hand first, as anybody would.
        editor.change(editor.page().id) { it.copy(turns = 3) }
        editor.replace(editor.page().id, editor.halvesOf(editor.page()))
        for (page in editor.pages) {
            val flat = editor.render(page, 800)
            assertTrue(flat.height > flat.width, "upright: ${flat.width} x ${flat.height}")
            assertTrue(editor.look(page).isBent)
        }
        val straight = editorOf(photo("book", upright))
        straight.replace(straight.page().id, straight.halvesOf(straight.page()))
        // The left page first here, too.
        for (i in 0..1) {
            val asUpright = Corners.of(editor.page(i).frame.list.map { Spot(it.y, 1 - it.x) })
            assertTrue(asUpright.apart(straight.page(i).frame) < 0.01f, "page $i: off by ${asUpright.apart(straight.page(i).frame)}")
        }
    }

    // ------------------------------------------------------------------ things on the page

    @Test
    fun aPenIsTakenOffAPageAndCanComeBack() {
        val covered = CoveredPage(0.5)
        val editor = editorOf(photo("pen", covered.photo()), taken = true)
        val page = editor.page()
        val things = ObjectWork.open(page.source, page.frame)
        val mask = things.likely()
        assertFalse(mask.isEmpty, "the pen is found")
        val cleaned = editor.newFile("Page", "jpg")
        ObjectWork.save(page.source, page.frame, PageRepair(things.small, mask), null, cleaned)
        editor.removedObjects(page.id, cleaned)

        /** How bright it is where the pen lies: dark, and white paper once it is gone. */
        fun light(picture: Raster) = picture.pixels.indices.filter { covered.farFromPen((it % picture.width + 0.5) / picture.width, (it / picture.width + 0.5) / picture.height) < -6 }
            .map { luminance(picture.pixels[it]).toDouble() }.average()
        val before = editor.render(page.copy(filter = PageFilter.ORIGINAL), 900)
        val after = editor.render(editor.page().copy(filter = PageFilter.ORIGINAL), 900)
        assertEquals(before.width to before.height, after.width to after.height)
        assertTrue(light(before) < 100, "${light(before)}")
        assertTrue(light(after) > 190, "${light(after)}")

        editor.putObjectsBack(page.id)
        assertEquals(page.source, editor.page().source)
        assertEquals(null, editor.page().before)
    }

    @Test
    fun whatAPenHidComesFromASecondPhoto() {
        val (first, second) = CoveredPage(0.35) to CoveredPage(0.7, 0.4)
        val editor = editorOf(photo("first", first.photo()), taken = true)
        val page = editor.page()
        val other = photo("second", second.photo(lean = 0.05, light = 0.9, seed = 2))
        val things = ObjectWork.open(page.source, page.frame)
        val seen = assertNotNull(ObjectWork.second(things, other))
        val repair = PageRepair(things.small, things.likely(), seen)
        assertFalse(repair.isStillThere)
        val out = editor.newFile("Page", "jpg")
        ObjectWork.save(page.source, page.frame, repair, other, out)
        val clean = photo("clean", CoveredPage(null).photo())
        fun cut(path: Path) = ImageProcessor.flatten(path, page.frame, 1200).board()
        fun under(u: Double, v: Double) = first.farFromPen(u, v) < -4
        val (was, now) = difference(cut(page.source), cut(clean), ::under) to difference(cut(out), cut(clean), ::under)
        assertTrue(now < was / 3, "off by $was before, by $now after")
        assertEquals(null, ObjectWork.second(things, photo("another", book.photo())), "another page is no help")
    }

    // ------------------------------------------------------------------ signatures

    @Test
    fun aSignatureStaysOnItsPlaceWhateverIsDoneToThePage() {
        val editor = editorOf(photo("paper", plain()))
        val id = editor.page().id
        editor.change(id) { it.copy(filter = PageFilter.ORIGINAL) }
        val (file, ratio) = signature(editor)
        editor.sign(id, listOf(PlacedMark(file, 0.7f, 0.8f, 0.3f, ratio)))
        val (x, y, much) = ink(editor.render(editor.page(), 1200))
        assertEquals(0.7f, x, 0.03f)
        assertEquals(0.8f, y, 0.02f)

        // Turned to the right: what was at the bottom is at the left now.
        editor.change(id) { it.copy(turns = 1) }
        val turned = editor.render(editor.page(), 1200)
        assertEquals(1200 to 900, turned.width to turned.height)
        ink(turned).let { (tx, ty, n) ->
            assertEquals(1 - y, tx, 0.02f)
            assertEquals(x, ty, 0.02f)
            assertEquals(1f, n / much.toFloat(), 0.05f)
        }
        // As if the signed page had been turned as a whole.
        val whole = ImageProcessor.rotate(editor.render(editor.page().copy(turns = 0), 1200), 1)
        assertTrue(difference(turned.board(), whole.board()) { _, _ -> true } < 0.5)

        // Only its lower half, and back.
        editor.change(id) { it.copy(turns = 0, corners = Corners(Spot(0f, 0.5f), Spot(1f, 0.5f), Spot(1f, 1f), Spot(0f, 1f))) }
        ink(editor.render(editor.page(), 1200)).let { (tx, ty, n) ->
            assertEquals(x, tx, 0.02f)
            assertEquals((y - 0.5f) * 2, ty, 0.03f)
            assertEquals(1f, n / much.toFloat(), 0.05f)
        }
        // The upper half has none.
        editor.change(id) { it.copy(corners = Corners(Spot(0f, 0f), Spot(1f, 0f), Spot(1f, 0.5f), Spot(0f, 0.5f))) }
        assertEquals(0, ink(editor.render(editor.page(), 1200)).third)
        editor.change(id) { it.copy(corners = Corners.WHOLE) }
        assertEquals(much, ink(editor.render(editor.page(), 1200)).third)
    }

    @Test
    fun aSignedPageIsSavedWithItsSignatureOrNotAtAll() {
        val source = photo("paper", plain())
        val before = Files.readAllBytes(source)
        val editor = editorOf(source)
        val id = editor.page().id
        editor.change(id) { it.copy(filter = PageFilter.ORIGINAL) }
        val (file, ratio) = signature(editor)
        editor.sign(id, listOf(PlacedMark(file, 0.5f, 0.5f, 0.4f, ratio)))
        for (format in listOf(SaveFormat.JPG, SaveFormat.PNG)) {
            val saved = editor.save(out, "Signed", format).single()
            assertTrue(ink(ImageProcessor.decode(saved)).third > 500, "$format")
        }
        assertContentEquals(before, Files.readAllBytes(source), "the picture itself is not changed")
        Files.delete(Path.of(file))
        val another = editorOf(source)
        another.sign(another.page().id, listOf(PlacedMark(file, 0.5f, 0.5f, 0.4f, ratio)))
        val files = Files.list(out).use { it.count() }
        assertFailsWith<IOException> { another.save(out, "Gone", SaveFormat.PDF) }
        assertEquals(files, Files.list(out).use { it.count() }, "nothing is left half done")
    }
}
