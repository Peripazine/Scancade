package com.scancade.scanner.expenses

import com.scancade.scanner.ui.pixel.PixelArt
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.max

/**
 * The report for Excel. For each currency there are two sheets: the list, which can be changed, sorted and added to,
 * and the report about it, where everything is worked out by formulas and so follows the list.
 */
class ReportWorkbook(private val type: ReportType) {

    fun of(report: ExpenseReport): Workbook {
        val book = Workbook(report.title)
        val banner = ReportPages(type).banner(report.title).draw(BANNER_WIDE)
        val robot = PixelArt.Robot.let { Pixels(it.width, it.height, it.argb) }.enlarged(12)
        for (part in report.parts) {
            val own = if (report.parts.size > 1) " ${part.currency}" else ""
            Sheets(report.title, part, book, "Report$own", "Expenses$own").fill(banner, robot, several = own.isNotEmpty())
        }
        return book
    }

    private class Sheets(val title: String, val part: ExpenseReport.Part, val book: Workbook, val reportName: String, val listName: String) {

        private val end = max(5000, part.expenses.size + 1000)
        private fun column(letter: Char) = "${Workbook.quoted(listName)}!\$$letter\$$FIRST:\$$letter\$$end"
        private val dates = column('A')
        private val shops = column('B')
        private val amounts = column('D')

        private val money = if (Amounts.centsOf(part.currency) == 0 && part.expenses.all { (it.amount ?: BigDecimal.ZERO).stripTrailingZeros().scale() <= 0 }) "#,##0" else "#,##0.00"

        fun fill(banner: Pixels, robot: Pixels, several: Boolean) {
            report(banner, several)
            list(robot)
        }

        // -------------------------------------------------------------- the report

        /** Each of the four tiles is seven columns wide: an edge, a yellow strip, three for what it says, and an edge; then a gap. */
        private fun tile(i: Int) = 2 + i * 7

        private fun report(banner: Pixels, several: Boolean) {
            val sheet = book.sheet(reportName)
            sheet.width(1, 2f)
            for (i in 0..3) {
                val at = tile(i)
                sheet.width(at, EDGE)
                sheet.width(at + 1, STRIP)
                for (c in at + 2..at + 4) sheet.width(c, BODY)
                sheet.width(at + 5, EDGE)
                sheet.width(at + 6, 2f)
            }
            val lastColumn = tile(3) + 6

            // The title is on the picture, and in the cells behind it for whoever can't see that.
            val wide = 2f * 5 + 4 * (2 * EDGE + STRIP + 3 * BODY)
            for (row in 1..BANNER_ROWS) sheet.height(row, wide * Workbook.LETTER * 0.75f * banner.height / banner.width / BANNER_ROWS)
            sheet.text(1, 1, title, Look(size = 20, bold = true, color = "FFFFFF", fill = NAVY))
            sheet.merge(1, 1, lastColumn, Look(fill = NAVY), toRow = BANNER_ROWS)
            sheet.picture(banner, title, Workbook.Place(1, 1), Workbook.Place(BANNER_ROWS, lastColumn))

            val strip = BANNER_ROWS + 1
            sheet.height(strip, 20f)
            for (c in 1..lastColumn) sheet.empty(strip, c, Look(fill = NAVY))
            fun day(word: String) = Look(size = 10, color = SKY, fill = NAVY, format = "\"$word \"d mmmm yyyy", across = "left")
            sheet.formula(strip, tile(0), "MIN($dates)", part.first, day("From"))
            sheet.merge(strip, tile(0), tile(0) + 5, day("From"))
            sheet.formula(strip, tile(1), "MAX($dates)", part.last, day("to"))
            sheet.merge(strip, tile(1), tile(1) + 5, day("to"))
            if (several) {
                val look = Look(size = 10, bold = true, color = YELLOW, fill = NAVY, across = "right")
                sheet.text(strip, tile(3), "In ${part.currency}", look)
                sheet.merge(strip, tile(3), tile(3) + 5, look)
            }

            val charts = strip + 10
            val monthEnd = charts + part.months.size
            val shopEnd = charts + part.shops.size
            tiles(sheet, strip + 2, charts, monthEnd - 1)
            sheet.height(charts - 3, 12f)
            sheet.height(charts - 2, 20f)
            sheet.height(charts - 1, 5f)
            heading(sheet, charts - 2, tile(0), "By month")
            heading(sheet, charts - 2, tile(2), "By shop")
            months(sheet, charts, monthEnd)
            shops(sheet, charts, shopEnd)

            var row = max(monthEnd, shopEnd) + 2
            val missing = "SUMPRODUCT((LEN($dates)+LEN($shops)>0)*(LEN($amounts)=0))"
            note(sheet, row++, lastColumn, PROBLEM) { look ->
                formula(row - 1, 2, "IF($missing=0,\"\",\"Without a total: \"&$missing&\". Type it in the coloured cells of the list.\")",
                    if (part.withoutTotal == 0) "" else "Without a total: ${part.withoutTotal}. Type it in the coloured cells of the list.", look)
            }
            note(sheet, row, lastColumn, MUTED) { look -> text(row, 2, "Change or add rows on the \"$listName\" sheet, and this page follows.", look) }
        }

        private fun note(sheet: Workbook.Sheet, row: Int, lastColumn: Int, color: String, say: Workbook.Sheet.(Look) -> Unit) {
            val look = Look(size = 9, color = color, across = "left")
            sheet.say(look)
            sheet.merge(row, 2, lastColumn - 1, look)
        }

        private fun heading(sheet: Workbook.Sheet, row: Int, column: Int, text: String) {
            val look = Look(size = 12, bold = true, color = NAVY, across = "left")
            sheet.text(row, column, text, look.copy(under = YELLOW))
            sheet.merge(row, column, column + 12, look.copy(under = YELLOW))
        }

        private fun tiles(sheet: Workbook.Sheet, top: Int, firstMonth: Int, lastMonth: Int) {
            val count = "COUNT($amounts)"
            val documents = "SUMPRODUCT(--(LEN($dates)+LEN($shops)+LEN($amounts)>0))"
            // Each box is read by itself, so each says which money it is.
            val full = "\"${part.currency} \"$money"
            val number = Look(size = 15, bold = true, color = NAVY, fill = PANEL, format = full, across = "left", shrink = true)
            val small = Look(size = 9, color = MUTED, fill = PANEL, across = "left", shrink = true)
            fun months(column: Int) = "\$${Workbook.letters(column)}\$$firstMonth:\$${Workbook.letters(column)}\$$lastMonth"
            val (names, sums) = months(tile(0)) to months(tile(1) + 3)
            val busiest = part.busiest?.takeIf { it.total.signum() > 0 }
            val hasMonths = part.months.isNotEmpty()

            for (i in 0..3) {
                frame(sheet, top, tile(i))
                val at = tile(i) + 2
                sheet.text(top + 1, at, listOf("Total", "Average", "Highest", "Busiest month")[i], small)
                when (i) {
                    0 -> {
                        sheet.formula(top + 2, at, "SUM($amounts)", part.total, number)
                        sheet.formula(top + 3, at, "$documents&IF($documents=1,\" document\",\" documents\")", ReportPages.plural(part.expenses.size, "document"), small)
                    }
                    1 -> {
                        sheet.formula(top + 2, at, "IF($count=0,0,AVERAGE($amounts))", if (part.count == 0) BigDecimal.ZERO else part.total.divide(BigDecimal(part.count), 10, RoundingMode.HALF_UP), number)
                        sheet.text(top + 3, at, "per document", small)
                    }
                    2 -> {
                        sheet.formula(top + 2, at, "MAX($amounts)", part.highest?.amount ?: BigDecimal.ZERO, number)
                        sheet.formula(top + 3, at, "IF($count=0,\"\",INDEX($shops,MATCH(MAX($amounts),$amounts,0))&\"\")", part.highest?.shop.orEmpty(), small)
                    }
                    else -> {
                        val month = number.copy(format = "mmmm yyyy")
                        if (hasMonths) {
                            sheet.formula(top + 2, at, "IF(MAX($sums)=0,\"-\",INDEX($names,MATCH(MAX($sums),$sums,0)))", busiest?.month?.atDay(1) ?: "-", month)
                            sheet.formula(top + 3, at, "MAX($sums)", part.busiest!!.total, small.copy(format = full))
                        } else {
                            sheet.text(top + 2, at, "-", month)
                        }
                    }
                }
                for (row in top + 1..top + 3) sheet.merge(row, at, at + 2, if (row == top + 2) number else small)
            }
            sheet.height(top - 1, 12f)
            sheet.height(top, THIN)
            sheet.height(top + 1, 17f)
            sheet.height(top + 2, 24f)
            sheet.height(top + 3, 17f)
            sheet.height(top + 4, THIN)
        }

        /** A panel with stepped corners, made of very small cells. */
        private fun frame(sheet: Workbook.Sheet, top: Int, at: Int) {
            for (c in at + 1..at + 4) for (row in listOf(top, top + 4)) sheet.empty(row, c, Look(fill = NAVY))
            for (row in top + 1..top + 3) {
                sheet.empty(row, at, Look(fill = NAVY))
                sheet.empty(row, at + 1, Look(fill = YELLOW))
                sheet.empty(row, at + 5, Look(fill = NAVY))
            }
        }

        private fun months(sheet: Workbook.Sheet, from: Int, end: Int) {
            val name = Look(format = "mmm yyyy", across = "left")
            part.months.forEachIndexed { i, month ->
                val row = from + i
                val here = "\$${Workbook.letters(tile(0))}$row"
                row(sheet, row, tile(0), from, end, "SUMIFS($amounts,$dates,\">=\"&$here,$dates,\"<\"&EDATE($here,1))", month.total) {
                    date(row, tile(0), month.month.atDay(1), name)
                    name
                }
            }
            rest(sheet, end, tile(0), from, "Other months", part.earlier)
        }

        private fun shops(sheet: Workbook.Sheet, from: Int, end: Int) {
            val name = Look(across = "left", shrink = true)
            part.shops.forEachIndexed { i, shop ->
                val row = from + i
                val here = if (shop.shop.isEmpty()) "\"\"" else "\$${Workbook.letters(tile(2))}$row"
                row(sheet, row, tile(2), from, end, "SUMPRODUCT(--($shops=$here),$amounts)", shop.total) {
                    text(row, tile(2), shop.shop.ifEmpty { ReportPages.NO_NAME }, name)
                    name
                }
            }
            rest(sheet, end, tile(2), from, "Other shops", part.otherShops)
        }

        /** What the rows above it leave out, also after the list was changed; nothing if that is nothing. */
        private fun rest(sheet: Workbook.Sheet, row: Int, at: Int, from: Int, name: String, now: BigDecimal?) {
            val sum = Workbook.letters(at + 10)
            val above = if (row > from) "SUM(\$$sum$from:\$$sum${row - 1})" else "0"
            row(sheet, row, at, from, row, "IF(ROUND(SUM($amounts)-$above,2)=0,\"\",SUM($amounts)-$above)", now) {
                Look(across = "left").also { formula(row, at, "IF(\$$sum$row=\"\",\"\",\"$name\")", if (now == null) "" else name, it) }
            }
        }

        /** One line of a chart: its name, a bar of blocks, and the sum. */
        private fun row(sheet: Workbook.Sheet, row: Int, at: Int, from: Int, end: Int, formula: String, sum: BigDecimal?, name: Workbook.Sheet.() -> Look) {
            sheet.height(row, 18f)
            sheet.merge(row, at, at + 3, sheet.name())
            val letter = Workbook.letters(at + 10)
            val most = listOfNotNull(if (at == tile(0)) part.earlier else part.otherShops) + if (at == tile(0)) part.months.map { it.total } else part.shops.map { it.total }
            val blocks = Look(size = 9, color = BAR, across = "left")
            val length = "MAX(0.5,\$$letter$row/MAX(\$$letter\$$from:\$$letter\$$end)*$BLOCKS)"
            sheet.formula(row, at + 4, "IF(N(\$$letter$row)=0,\"\",REPT(\"█\",INT($length))&IF(MOD($length,1)>=0.5,\"▌\",\"\"))", bar(sum, most.maxOrNull()), blocks)
            sheet.merge(row, at + 4, at + 9, blocks)
            val number = Look(format = money, across = "right", shrink = true)
            sheet.formula(row, at + 10, formula, sum ?: "", number)
            sheet.merge(row, at + 10, at + 12, number)
        }

        private fun bar(sum: BigDecimal?, most: BigDecimal?): String {
            if (sum == null || sum.signum() == 0 || most == null || most.signum() == 0) return ""
            val length = max(0.5, sum.toDouble() / most.toDouble() * BLOCKS)
            return "█".repeat(length.toInt()) + if (length % 1 >= 0.5) "▌" else ""
        }

        // -------------------------------------------------------------- the list

        private fun list(robot: Pixels) {
            val sheet = book.sheet(listName)
            val day = Look(format = "dd mmm yyyy", across = "left", indent = 1)
            val words = Look(across = "left", indent = 1)
            val sum = Look(format = money, across = "right", indent = 1)
            listOf(19f to day, 36f to words, 13f to words, 20f to sum, 46f to words).forEachIndexed { i, (wide, look) -> sheet.width(i + 1, wide, look) }

            val band = Look(fill = NAVY)
            for (row in 1..3) for (c in 1..5) sheet.empty(row, c, band)
            sheet.height(1, 26f)
            sheet.height(2, 18f)
            sheet.height(3, 6f)
            sheet.text(1, 1, title, Look(size = 16, bold = true, color = "FFFFFF", fill = NAVY, across = "left", indent = 1))
            sheet.text(2, 1, "Correct, add or delete rows here: the \"$reportName\" sheet follows.", Look(size = 9, color = SKY, fill = NAVY, across = "left", indent = 1))
            sheet.picture(robot, "The Scancade robot", Workbook.Place(1, 5), Workbook.Place(3, 5), wide = 66)

            sheet.height(4, 22f)
            val shown = Look(size = 10, bold = true, color = NAVY, fill = PANEL, across = "right", indent = 1)
            for (c in 1..5) sheet.empty(4, c, shown)
            sheet.text(4, 1, "Total of the rows that are shown", shown.copy(across = "left"))
            sheet.formula(4, 4, "SUBTOTAL(109,D$FIRST:D$end)", part.total, shown.copy(format = "\"${part.currency} \"$money", shrink = true))

            sheet.height(HEAD, 22f)
            val head = Look(bold = true, color = "FFFFFF", fill = NAVY, under = YELLOW, across = "left", indent = 1)
            listOf("Date", "Shop", "Type", "Amount (${part.currency})", "Scan").forEachIndexed { i, name ->
                sheet.text(HEAD, i + 1, name, if (i == 3) head.copy(across = "right") else head)
            }
            part.expenses.forEachIndexed { i, expense ->
                val row = FIRST + i
                sheet.date(row, 1, expense.date, day)
                sheet.text(row, 2, expense.shop, words)
                sheet.text(row, 3, expense.kind, words)
                expense.amount?.let { sheet.number(row, 4, it, sum) } ?: sheet.empty(row, 4, sum)
                sheet.text(row, 5, expense.scan, words)
            }
            sheet.list(HEAD, Workbook.Place(FIRST + part.expenses.size - 1, 5))
            sheet.colour("D$FIRST:D$end", "AND(LEN(\$A$FIRST)+LEN(\$B$FIRST)>0,LEN(\$D$FIRST)=0)", "FFC9D2")
            sheet.colour("A$FIRST:E$end", "AND(LEN(\$A$FIRST)+LEN(\$B$FIRST)>0,MOD(ROW(),2)=${(FIRST + 1) % 2})", "F1F7FD")
            sheet.choices("C$FIRST:C$end", listOf("Receipt", "Invoice"))
        }
    }

    private companion object {
        const val HEAD = 5
        const val FIRST = 6
        const val BANNER_ROWS = 6
        const val BLOCKS = 18

        /** Of the banner, in pixels: eight for each of its own. */
        const val BANNER_WIDE = 1360

        const val EDGE = 0.43f
        const val STRIP = 0.72f
        const val BODY = 7.6f
        const val THIN = 2.25f

        const val NAVY = "0B2040"
        const val MUTED = "4A617D"
        const val PANEL = "EAF3FC"
        const val BAR = "2E7BC4"
        const val YELLOW = "FFD60A"
        const val SKY = "C9E6FA"
        const val PROBLEM = "B3243F"
    }
}
