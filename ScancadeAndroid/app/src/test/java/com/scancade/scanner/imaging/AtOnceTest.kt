package com.scancade.scanner.imaging

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.data.PageFilter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import kotlin.math.min

/** Pages are worked on by all cores at once. That must give exactly what one core gives, row after row. */
@RunWith(AndroidJUnit4::class)
class AtOnceTest {

    private fun reader(page: Bitmap) = RowReader { y, row -> page.getPixels(row, 0, page.width, 0, y, page.width, 1) }

    private fun pixels(page: Bitmap) = IntArray(page.width * page.height).also { page.getPixels(it, 0, page.width, 0, 0, page.width, page.height) }

    private fun oneAfterTheOther(page: Bitmap, steps: List<RowFilter>): IntArray {
        val (w, h) = page.width to page.height
        val out = pixels(page)
        val row = IntArray(w)
        for (y in 0 until h) {
            out.copyInto(row, 0, y * w, (y + 1) * w)
            steps.forEach { it.cleanRows(row, y, 1) }
            row.copyInto(out, y * w)
        }
        return out
    }

    @Test
    fun filtersGiveTheSameOnAllCores() {
        val pages = mapOf("card" to Pictures.underALamp(Pictures.card()), "screen" to Pictures.photoOfAScreen(dark = false), "dark screen" to Pictures.photoOfAScreen(dark = true))
        for ((what, page) in pages) for (filter in PageFilter.entries - PageFilter.ORIGINAL) {
            val alone = oneAfterTheOther(page, stepsOf(filter, page.width, page.height, reader(page)))
            assertArrayEquals("$filter on a $what", alone, pixels(ImageProcessor.applyFilter(page, filter)))
        }
    }

    @Test
    fun aCopyOfAStepLeavesTheStepAlone() {
        val page = Pictures.photoOfAScreen(dark = false)
        val (w, h) = page.width to page.height
        val all = pixels(page)
        for (filter in PageFilter.entries - PageFilter.ORIGINAL) for (step in stepsOf(filter, w, h, reader(page))) {
            fun rows(by: RowFilter, y: Int) = all.copyOfRange(y * w, y * w + w * min(3, h - y)).also { by.cleanRows(it, y, it.size / w) }
            val before = rows(step, 40)
            val other = step.another()
            for (y in 0 until h step 97) rows(other, y)
            assertArrayEquals("$filter", before, rows(step, 40))
            assertArrayEquals("$filter, its copy", before, rows(other, 40))
        }
    }

    @Test
    fun resultsStayInOrder() {
        val numbers = (1..500).toList()
        assertEquals(numbers.map { it * 3 }, numbers.mapAtOnce { it * 3 })
        assertEquals(listOf(null, 2, null), listOf(1, 2, 3).mapAtOnce { n -> n.takeIf { it == 2 } })
        assertTrue(emptyList<Int>().mapAtOnce { it }.isEmpty())
    }

    @Test
    fun aProblemOnAnotherCoreIsToldAsItIs() = repeat(20) {
        val problem = IOException("The picture could not be read.")
        val told = runCatching { (1..64).toList().mapAtOnce { if (it == 64) throw problem else it } }.exceptionOrNull()
        assertSame(problem, told)
    }
}
