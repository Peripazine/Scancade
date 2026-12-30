package com.scancade.scanner.sign

import com.scancade.scanner.expenses.PixelPage
import com.scancade.scanner.expenses.PixelType
import com.scancade.scanner.expenses.ReportType
import com.scancade.scanner.imaging.Pixels
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

// This file is the same in both apps.

/** What a stamp says. A [dated] one also shows the day it is used, and one without words only that. */
data class Stamp(val words: String, val rgb: Int, val framed: Boolean = true, val dated: Boolean = false) {

    fun write(): String = "${rgb and 0xFFFFFF} ${if (framed) 1 else 0} ${if (dated) 1 else 0} $words"

    /** What it is called in a list. */
    val name: String get() = words.ifBlank { "Date" }

    /** As a picture in Scancade's own letters, see-through around them. Null if it says nothing. */
    fun picture(type: ReportType, today: LocalDate): Pixels? {
        val day = if (dated) DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).format(today) else ""
        val lines = listOfNotNull(
            words.trim().ifEmpty { null }?.let { Line(it, type.title, 40f) },
            day.ifEmpty { null }?.let { if (words.isBlank()) Line(it, type.title, 34f) else Line(it, type.text, 22f) },
        )
        if (lines.isEmpty()) return null
        val side = if (framed) 26f else 2f
        val gap = 12f
        val width = max(if (framed) 90f else 8f, lines.maxOf { it.width }) + 2 * side
        val height = lines.sumOf { it.height.toDouble() }.toFloat() + gap * (lines.size - 1) + 2 * side - if (framed) 4f else 0f
        val page = PixelPage(width, height)
        val argb = 0xFF shl 24 or rgb
        if (framed) {
            // Two lines around it, and corners in steps like everything in Scancade.
            for ((at, thick) in listOf(0f to 6f, 10f to 2.5f)) {
                val step = if (at == 0f) 6f else 0f
                page.fill(at + step, at, width - 2 * (at + step), thick, argb)
                page.fill(at + step, height - at - thick, width - 2 * (at + step), thick, argb)
                page.fill(at, at + step, thick, height - 2 * (at + step), argb)
                page.fill(width - at - thick, at + step, thick, height - 2 * (at + step), argb)
            }
        }
        var top = if (framed) side - 2f else side
        for (line in lines) {
            page.words(line.text, width / 2, top + line.up, line.size, argb, line.type, align = 0.5f)
            top += line.height + gap
        }
        val drawn = page.draw((width * 3).roundToInt(), paper = rgb and 0xFFFFFF)
        return Pixels(drawn.width, drawn.height, drawn.argb)
    }

    /** A line of words with how far its letters reach up and down. */
    private class Line(words: String, val type: PixelType, val size: Float) {
        val text = type.plain(words)
        private val boxes = text.flatMap { type.boxes(type.glyph(it)) }
        val up = (boxes.maxOfOrNull { it[3] } ?: 700) * size / 1000
        private val down = (boxes.minOfOrNull { it[1] } ?: 0) * size / 1000
        val height = up - down
        val width = type.width(text, size)
    }

    companion object {
        const val RED = 0xC62828
        const val BLUE = 0x1D3FA8
        const val GREEN = 0x1E7D3A
        const val BLACK = 0x111111

        val COLOURS = listOf("Red" to RED, "Blue" to BLUE, "Green" to GREEN, "Black" to BLACK)
        val WORDS = listOf("APPROVED", "PAID", "RECEIVED", "CONFIDENTIAL", "COPY", "DRAFT", "CANCELLED")

        /** More doesn't fit on one line that can still be read. */
        const val MOST = 32

        fun read(text: String): Stamp? {
            val parts = text.split(' ', limit = 4)
            if (parts.size < 4) return null
            return Stamp(parts[3], parts[0].toIntOrNull() ?: return null, parts[1] == "1", parts[2] == "1")
        }
    }
}
