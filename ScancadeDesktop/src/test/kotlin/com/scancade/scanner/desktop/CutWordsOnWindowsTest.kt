package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.windows.WindowsRecognition
import com.scancade.scanner.imaging.PageMask
import com.scancade.scanner.imaging.PageRepair
import com.scancade.scanner.imaging.PageThings
import com.scancade.scanner.imaging.Pixels
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.test.assertEquals

/** Completes cut words with Windows' own reading and the word list that comes with the app. The page is made up. */
internal class CutWordsOnWindowsTest {

    private val lines = listOf(
        "The weather changes from season to season.", "Farmers read the clouds before they plant.",
        "Warm water rises and becomes clouds above the sea.", "Every student should write down the temperature.",
        "Rain fills the rivers and the lakes again.", "Compare your answers with those of another group.",
        "The mountain village has a small library.", "Many children walk to school in the morning.",
    )

    @Test
    fun completesWhatAPenCovers() {
        assumeTrue("this Windows has no text recognition", WindowsRecognition.text != null)
        val (w, h) = 1400 to 1000
        val picture = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val draw = picture.createGraphics()
        draw.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        draw.color = Color(0xF4F2EC)
        draw.fillRect(0, 0, w, h)
        draw.color = Color(0x2A2A2E)
        draw.font = Font("Georgia", Font.PLAIN, 40)
        for ((n, line) in lines.withIndex()) draw.drawString(line, 120, 140 + n * 100)
        /** Where a part of a word stands: from the letter [from] on, [long] letters. */
        fun covers(line: Int, word: String, from: Int, long: Int): IntArray {
            val start = lines[line].indexOf(word) + from
            val metrics = draw.fontMetrics
            val left = 120 + metrics.stringWidth(lines[line].substring(0, start))
            return intArrayOf(left, 140 + line * 100 - 42, metrics.stringWidth(lines[line].substring(start, start + long)), 60)
        }
        val gone = listOf(covers(3, "temperature", 6, 5), covers(6, "mountain", 3, 3), covers(5, "Compare", 0, 7))
        draw.color = Color(0x203A90)
        for ((x, y, wide, high) in gone) draw.fillRect(x, y, wide, high)
        draw.dispose()
        val page = Pixels(w, h, picture.getRGB(0, 0, w, h, null, 0, w))
        val things = PageThings(page)
        val small = things.small
        val mask = PageMask(small.w, small.h, BooleanArray(small.w * small.h) { i ->
            val (x, y) = (i % small.w + 0.5f) * w / small.w to (i / small.w + 0.5f) * h / small.h
            gone.any { (left, top, wide, high) -> x > left - 3 && x < left + wide + 3 && y > top - 3 && y < top + high + 3 }
        })
        val editor = Editor("x", "x", emptyList<EditPage>(), reader = WindowsRecognition.text)
        val words = editor.completeWords(PageRepair(things, mask), page).map { it.becomes }
        // Nothing is left of the third one: it would be a guess.
        assertEquals(setOf("temperature", "mountain"), words.toSet())
    }
}
