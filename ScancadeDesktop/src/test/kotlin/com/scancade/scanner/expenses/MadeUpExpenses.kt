package com.scancade.scanner.expenses

import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/** Receipts of shops that don't exist. */
object MadeUpExpenses {

    val type: ReportType by lazy {
        fun font(name: String, file: String): PixelType =
            PixelType(name, listOf("src/main/res/font", "src/main/resources/font").map { File(it, file) }.first { it.exists() }.readBytes())
        ReportType(font("ScancadePixel", "scancade_pixel.ttf"), font("ScancadeTitle", "scancade_title.ttf"))
    }

    fun one(day: String, shop: String, amount: String?, invoice: Boolean = false, currency: String = "PHP", id: Long = 0) =
        Expense(id, LocalDate.parse(day), shop, invoice, amount?.let(::BigDecimal), currency, "${if (invoice) "Invoice" else "Receipt"} · $shop")

    val quarter = listOf(
        one("2026-12-18", "Example Cafe", "465.00"),
        one("2026-10-03", "Sample Mart", "1245.50"),
        one("2026-10-10", "Example Power Co.", "2345.67", invoice = true),
        one("2026-10-18", "Example Cafe", "320.00"),
        one("2026-11-07", "Sample Mart", "986.25"),
        one("2026-11-10", "Example Power Co.", "2198.40", invoice = true),
        one("2026-11-21", "Demo Hardware", "1575.00"),
        one("2026-12-05", "Sample Mart", "1410.75"),
        one("2026-12-10", "Example Power Co.", "2410.10", invoice = true),
    )

    /** Everything that is hard: many months and shops, long and strange names, missing totals, large sums and three currencies. */
    val hard: List<Expense> = buildList {
        val shops = listOf(
            "Sample Mart", "SAMPLE MART", "Example Power Co.", "Example Cafe", "Demo Hardware", "Café Muñoz & Sons <Main St.>", "=1+1", "Shop * ? ~ 24/7",
            "Example International Trading and General Merchandise Corporation, North Avenue Branch", "Šárka's Bücherei", "", "Test Fuel", "東京 Sample", "Made-up Pharmacy", "@handle",
        )
        for (i in 0 until 95) add(one("%d-%02d-%02d".format(2025 + (i + 3) / 60, 1 + (i * 7) % 12, 1 + (i * 11) % 28), shops[i % shops.size], if (i % 17 == 5) null else "${(i * 7919) % 90000 + 12}.${10 + i % 90}", invoice = i % 4 == 0, id = i.toLong()))
        add(one("2016-02-29", "Example Archive", "10.00", id = 200))
        add(one("2026-03-01", "Example Machines", "1234567.89", id = 201))
        for (i in 0 until 6) add(one("2026-0${i + 1}-15", "Sample Store ${i % 2}", "${i * 13 + 5}.99", currency = "USD", id = 300L + i))
        add(one("2026-05-05", "Example Ramen", "1200", currency = "JPY", id = 400))
    }
}
