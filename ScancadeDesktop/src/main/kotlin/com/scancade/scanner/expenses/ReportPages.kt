package com.scancade.scanner.expenses

import com.scancade.scanner.ui.pixel.PixelArt
import com.scancade.scanner.ui.pixel.Sprite
import java.math.BigDecimal
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/** The two fonts of a report: [text], and [title] for headings. */
class ReportType(val text: PixelType, val title: PixelType)

/** Colours for paper: Scancade's own, but dark letters on white, so that printing takes little ink. */
internal object Ink {
    const val NAVY = 0xFF0B2040.toInt()
    const val TEXT = 0xFF13263F.toInt()
    const val MUTED = 0xFF4A617D.toInt()
    const val SHADE = 0xFF06111F.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val PANEL = 0xFFEAF3FC.toInt()
    const val BAND = 0xFFF1F7FD.toInt()
    const val LINE = 0xFFB4C8DD.toInt()
    const val BAR = 0xFF2E7BC4.toInt()
    const val BAR_LIGHT = 0xFF6DB5F2.toInt()
    const val BAR_DARK = 0xFF1B4C80.toInt()
    const val YELLOW = 0xFFFFD60A.toInt()
    const val SKY = 0xFFC9E6FA.toInt()
    const val PROBLEM = 0xFFB3243F.toInt()
}

/** Lays a report out on A4 pages. */
class ReportPages(private val type: ReportType) {

    fun of(report: ExpenseReport): List<PixelPage> {
        val pages = mutableListOf<PixelPage>()
        for (part in report.parts) PartPages(report, part, pages).lay()
        pages.forEachIndexed { i, page -> page.foot(i + 1, pages.size) }
        return pages
    }

    /** The night sky with the robot, its page and the [title]. */
    fun banner(title: String): PixelPage {
        val scene = PixelArt.scenery((WIDTH / BLOCK).toInt(), SCENE_HIGH)
        return PixelPage(WIDTH, SCENE_HIGH * BLOCK).apply {
            picture(Pixels(scene.width, scene.height, scene.pixels), 0f, 0f, WIDTH, SCENE_HIGH * BLOCK)
            val (lines, size) = titleLines(title, scene.pageX * BLOCK - EDGE - 12f)
            // The dates come under it.
            var line = 55f - (lines.size - 1) * size * 1.24f
            for (text in lines) {
                titleWords(text, EDGE + size * 0.09f, line + size * 0.09f, size, Ink.SHADE)
                titleWords(text, EDGE, line, size, Ink.WHITE)
                line += size * 1.24f
            }
        }
    }

    private fun PixelPage.titleWords(text: String, x: Float, line: Float, size: Float, color: Int) = words(text, x, line, size, color, titleType(text))

    /** The title font has few letters. */
    private fun titleType(text: String): PixelType = if (type.title.canWrite(text)) type.title else type.text

    private fun titleLines(title: String, room: Float): Pair<List<String>, Float> {
        val font = titleType(title)
        val plain = font.plain(title)
        for (size in floatArrayOf(27f, 23f, 20f)) if (font.width(plain, size) <= room) return listOf(plain) to size
        for (size in floatArrayOf(20f, 17f, 15f)) wrapped(plain, font, size, room).let { if (it.size <= 2) return it to size }
        return wrapped(plain, font, 15f, room, most = 2) to 15f
    }

    private inner class PartPages(val report: ExpenseReport, val part: ExpenseReport.Part, val pages: MutableList<PixelPage>) {

        private lateinit var page: PixelPage
        private var y = 0f

        private val severalYears = part.first.year != part.last.year

        private fun money(amount: BigDecimal) = Amounts.write(amount, part.currency)

        fun lay() {
            first()
            tiles()
            if (part.total.signum() > 0) charts()
            list()
        }

        private fun first() {
            page = banner(report.title).let { drawn -> PixelPage(WIDTH, HIGH).apply { marks += drawn.marks } }.also(pages::add)
            page.words(about(), EDGE + 2f, 75f, 10f, Ink.SHADE, type.text)
            page.words(about(), EDGE + 1f, 74f, 10f, Ink.WHITE, type.text)
            y = SCENE_HIGH * BLOCK + 18f
        }

        private fun about(): String {
            val days = if (part.first == part.last) part.first.format(longDay) else "${part.first.format(longDay)} to ${part.last.format(longDay)}"
            return if (report.parts.size > 1) "$days, in ${part.currency}" else days
        }

        // -------------------------------------------------------------- the four numbers

        private fun tiles() {
            val gap = 10f
            val wide = (ROOM - 3 * gap) / 4
            val none = "-"
            // Each box is read by itself, so each says which money it is.
            fun full(amount: BigDecimal) = "${part.currency} ${money(amount)}"
            val busiest = part.busiest?.takeIf { it.total.signum() > 0 }
            val numbers = listOf(
                Triple("Total", if (part.count == 0) none else full(part.total), plural(part.expenses.size, "document")),
                Triple("Average", if (part.count == 0) none else full(part.average), "per document"),
                Triple("Highest", part.highest?.let { full(it.amount!!) } ?: none, part.highest?.shop.orEmpty()),
                Triple("Busiest month", busiest?.month?.format(if (severalYears) longMonthAndYear else longMonth) ?: none, busiest?.let { full(it.total) }.orEmpty()),
            )
            // All in the size that the longest one needs.
            val longest = numbers.maxOf { (_, number) -> type.text.width(type.text.plain(number), 1f) }
            val size = floatArrayOf(14f, 13f, 12f, 11f, 10f, 9f, 8f, 7f).firstOrNull { longest * it <= wide - 20f } ?: 6f
            numbers.forEachIndexed { i, (name, number, about) ->
                val x = EDGE + i * (wide + gap)
                page.panel(x, y, wide, TILE_HIGH)
                page.fill(x + 3 * PIXEL, y + 3 * PIXEL, 2 * PIXEL, TILE_HIGH - 6 * PIXEL, Ink.YELLOW)
                val left = x + 13f
                val room = wide - 20f
                page.words(name, left, y + 18f, 8f, Ink.MUTED, type.text)
                page.words(number, left, y + 36f, size, Ink.NAVY, type.text)
                page.words(cut(about, 8f, room), left, y + 51f, 8f, Ink.MUTED, type.text)
            }
            y += TILE_HIGH + 22f
        }

        // -------------------------------------------------------------- spending by month and by shop

        private fun charts() {
            val columns = part.months.size + if (part.earlier != null) 1 else 0
            if (columns <= 5) {
                val left = 200f
                val gap = 28f
                val high = max(96f, shopsHigh())
                monthChart(EDGE, left, high)
                shopChart(EDGE + left + gap, ROOM - left - gap)
                y += 14f + high + 24f
            } else {
                monthChart(EDGE, ROOM, 92f)
                y += 14f + 92f + 24f
                shopChart(EDGE, ROOM)
                y += 14f + shopsHigh() + 24f
            }
        }

        private fun shopsHigh() = (part.shops.size + if (part.otherShops != null) 1 else 0) * SHOP_HIGH

        private fun heading(text: String, x: Float) {
            page.fill(x, y - 5f, 5f, 5f, Ink.YELLOW)
            page.words(text, x + 10f, y, 10f, Ink.NAVY, type.text)
        }

        private fun monthChart(x: Float, wide: Float, high: Float) {
            heading("By month", x)
            val sums = listOfNotNull(part.earlier?.let { "Earlier" to it }) +
                part.months.map { it.month.format(if (severalYears) monthAndYear else shortMonth) to it.total }
            val most = sums.maxOf { it.second }.toFloat()
            val bottom = y + 14f + high - 16f
            val room = high - 16f - 12f
            val each = wide / sums.size
            val thick = snap((each * 0.5f).coerceIn(12f, 34f))
            sums.forEachIndexed { i, (name, sum) ->
                val middle = x + each * (i + 0.5f)
                val tall = if (sum.signum() == 0) 0f else max(PIXEL, snap(sum.toFloat() / most * room))
                page.block(middle - thick / 2, bottom - tall, thick, tall)
                if (sum.signum() != 0) page.words(Amounts.brief(sum), middle, bottom - tall - 4f, 8f, Ink.TEXT, type.text, align = 0.5f)
                page.words(name, middle, bottom + 12f, 8f, Ink.MUTED, type.text, align = 0.5f)
            }
            page.fill(x, bottom, wide, PIXEL, Ink.NAVY)
        }

        private fun shopChart(x: Float, wide: Float) {
            heading("By shop", x)
            val sums = part.shops.map { it.shop to it.total } + listOfNotNull(part.otherShops?.let { "Other shops" to it })
            val most = sums.maxOf { it.second }.toFloat()
            val names = minOf(wide * 0.38f, sums.maxOf { type.text.width(type.text.plain(it.first.ifEmpty { NO_NAME }), 8f) })
            val numbers = sums.maxOf { type.text.width(money(it.second), 8f) }
            val room = wide - names - 8f - 6f - numbers
            sums.forEachIndexed { i, (shop, sum) ->
                val top = y + 14f + i * SHOP_HIGH
                page.words(cut(shop.ifEmpty { NO_NAME }, 8f, names), x, top + 9f, 8f, Ink.TEXT, type.text)
                val long = if (sum.signum() == 0) 0f else max(PIXEL, snap(sum.toFloat() / most * room))
                page.block(x + names + 8f, top, long, 12f)
                page.words(money(sum), x + names + 8f + long + 6f, top + 9f, 8f, Ink.TEXT, type.text)
            }
        }

        // -------------------------------------------------------------- the list

        private val right = EDGE + ROOM
        private val shopAt = EDGE + 86f
        private val amounts = part.expenses.maxOf { it.amount?.let { a -> type.text.width(money(a), 9f) } ?: 0f }
        private val amountRoom = max(type.text.width("Amount (${part.currency})", 9f), max(amounts, type.text.width(NO_TOTAL, 9f)))
        private val kindAt = right - 8f - amountRoom - 66f

        private fun head() {
            page.fill(EDGE, y, ROOM, HEAD_HIGH, Ink.NAVY)
            page.fill(EDGE, y + HEAD_HIGH - PIXEL, ROOM, PIXEL, Ink.YELLOW)
            val line = y + 14f
            page.words("Date", EDGE + 8f, line, 9f, Ink.WHITE, type.text)
            page.words("Shop", shopAt, line, 9f, Ink.WHITE, type.text)
            page.words("Type", kindAt, line, 9f, Ink.WHITE, type.text)
            page.words("Amount (${part.currency})", right - 8f, line, 9f, Ink.WHITE, type.text, align = 1f)
            y += HEAD_HIGH
        }

        /** A new page, with the title and the headings of the list again. */
        private fun next() {
            page = PixelPage(WIDTH, HIGH).also(pages::add)
            page.fill(0f, 0f, WIDTH, 44f, Ink.NAVY)
            page.fill(0f, 44f, WIDTH, 2 * PIXEL, Ink.YELLOW)
            page.sprite(PixelArt.Robot, WIDTH - EDGE - 28f, 8f, 28f, Ink.NAVY)
            page.titleWords(cut(report.title, 13f, 240f, titleType(report.title)), EDGE, 27f, 13f, Ink.WHITE)
            page.words(about(), WIDTH - EDGE - 40f, 27f, 8f, Ink.SKY, type.text, align = 1f)
            y = 64f
            head()
        }

        private fun list() {
            head()
            part.expenses.forEachIndexed { i, expense ->
                val shop = wrapped(type.text.plain(expense.shop.ifEmpty { NO_NAME }), type.text, 9f, kindAt - shopAt - 12f, most = 3)
                val high = ROW_HIGH + (shop.size - 1) * 11f
                // The last row keeps the total company.
                val needed = high + if (i == part.expenses.lastIndex) TOTAL_HIGH else 0f
                if (y + needed > BOTTOM) next()
                if (i % 2 == 1) page.fill(EDGE, y, ROOM, high, Ink.BAND)
                page.fill(EDGE, y + high - 0.5f, ROOM, 0.5f, Ink.LINE)
                val line = y + 12.5f
                page.words(expense.date.format(shortDay), EDGE + 8f, line, 9f, Ink.TEXT, type.text)
                shop.forEachIndexed { k, words -> page.words(words, shopAt, line + k * 11f, 9f, Ink.TEXT, type.text) }
                page.words(expense.kind, kindAt, line, 9f, Ink.MUTED, type.text)
                page.words(expense.amount?.let(::money) ?: NO_TOTAL, right - 8f, line, 9f, if (expense.amount == null) Ink.PROBLEM else Ink.TEXT, type.text, align = 1f)
                y += high
            }
            page.fill(EDGE, y, ROOM, 2 * PIXEL, Ink.NAVY)
            page.words("Total", EDGE + 8f, y + 20f, 12f, Ink.NAVY, type.text)
            page.words("${part.currency} ${money(part.total)}", right - 8f, y + 20f, 12f, Ink.NAVY, type.text, align = 1f)
            if (part.withoutTotal > 0) {
                page.words("Not counted: ${plural(part.withoutTotal, "document")} without a total", EDGE + 8f, y + 34f, 8f, Ink.PROBLEM, type.text)
            }
            y += TOTAL_HIGH
        }
    }

    // ------------------------------------------------------------------ pieces

    private fun PixelPage.foot(number: Int, of: Int) {
        fill(EDGE, HIGH - 40f, ROOM, 0.5f, Ink.LINE)
        sprite(PixelArt.Robot, EDGE, HIGH - 34f, 16f, Ink.WHITE)
        words("Made with Scancade", EDGE + 22f, HIGH - 23f, 8f, Ink.MUTED, type.text)
        words("Page $number of $of", WIDTH - EDGE, HIGH - 23f, 8f, Ink.MUTED, type.text, align = 1f)
    }

    private fun PixelPage.sprite(sprite: Sprite, x: Float, y: Float, wide: Float, behind: Int) =
        picture(pictureOf(sprite, behind), x, y, wide, wide * sprite.height / sprite.width)

    private val pictures = HashMap<Pair<Sprite, Int>, Pixels>()

    /** The same picture each time, so that a PDF holds it once. */
    private fun pictureOf(sprite: Sprite, behind: Int) = pictures.getOrPut(sprite to behind) { Pixels(sprite.width, sprite.height, sprite.argb).over(behind) }

    /** A panel with stepped corners, like those in the app. */
    private fun PixelPage.panel(x: Float, y: Float, w: Float, h: Float) {
        val p = PIXEL
        fun shape(x: Float, y: Float, w: Float, h: Float, color: Int) {
            fill(x + 2 * p, y, w - 4 * p, p, color)
            fill(x + p, y + p, w - 2 * p, p, color)
            fill(x, y + 2 * p, w, h - 4 * p, color)
            fill(x + p, y + h - 2 * p, w - 2 * p, p, color)
            fill(x + 2 * p, y + h - p, w - 4 * p, p, color)
        }
        shape(x, y, w, h, Ink.NAVY)
        shape(x + p, y + p, w - 2 * p, h - 2 * p, Ink.PANEL)
    }

    /** A bar with a light and a dark edge, as on the app's buttons. */
    private fun PixelPage.block(x: Float, y: Float, w: Float, h: Float) {
        fill(x, y, w, h, Ink.BAR)
        if (w < 3 * PIXEL || h < 3 * PIXEL) return
        fill(x, y, w, PIXEL, Ink.BAR_LIGHT)
        fill(x, y + PIXEL, PIXEL, h - PIXEL, Ink.BAR_LIGHT)
        fill(x + w - PIXEL, y + PIXEL, PIXEL, h - PIXEL, Ink.BAR_DARK)
        fill(x + PIXEL, y + h - PIXEL, w - 2 * PIXEL, PIXEL, Ink.BAR_DARK)
    }

    private fun snap(length: Float) = Math.round(length / PIXEL) * PIXEL

    /** As much of [text] as fits, with "..." if that isn't all. */
    private fun cut(text: String, size: Float, room: Float, font: PixelType = type.text): String {
        val plain = font.plain(text)
        if (font.width(plain, size) <= room) return plain
        val end = (plain.length downTo 0).first { it == 0 || font.width(plain.take(it).trimEnd() + "...", size) <= room }
        return plain.take(end).trimEnd() + "..."
    }

    /** [text] in lines of at most [room]; words that are longer are broken. With [most], the last line ends in "..." if there is more. */
    private fun wrapped(text: String, font: PixelType, size: Float, room: Float, most: Int = Int.MAX_VALUE): List<String> {
        val lines = mutableListOf<String>()
        var rest = text
        while (font.width(rest, size) > room && lines.size < most - 1) {
            val fits = (1..rest.length).last { it == 1 || font.width(rest.take(it), size) <= room }
            val space = rest.lastIndexOf(' ', fits).takeIf { it > 0 } ?: fits
            lines += rest.take(space).trimEnd()
            rest = rest.drop(space).trimStart()
        }
        return lines + cut(rest, size, room, font)
    }

    companion object {
        /** A4, in points. */
        const val WIDTH = 595f
        const val HIGH = 842f

        /** The side of one pixel of the banner, and of the panels' edges. */
        private const val BLOCK = 3.5f
        private const val PIXEL = 1.5f
        private const val SCENE_HIGH = 32

        private const val EDGE = 40f
        private const val ROOM = WIDTH - 2 * EDGE
        private const val BOTTOM = HIGH - 52f
        private const val TILE_HIGH = 60f
        private const val SHOP_HIGH = 19f
        private const val HEAD_HIGH = 21f
        private const val ROW_HIGH = 18f
        private const val TOTAL_HIGH = 40f

        internal const val NO_NAME = "No name"
        private const val NO_TOTAL = "No total"

        private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
        private val longMonth = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)
        private val longMonthAndYear = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
        private val monthAndYear = DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH)

        internal fun plural(count: Int, what: String) = if (count == 1) "1 $what" else "$count ${what}s"
    }
}
