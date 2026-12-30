package com.scancade.scanner.desktop

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Files copied from the Android app, so the desktop does exactly what the phone does: TransferCrypto.kt
 * (used by the app), the phone's TransferClient.kt and PairingInfo.kt (used by these tests to play the
 * phone), and the page editing code (finding the page, flattening, the filters, background removal,
 * the paper sizes and the PDF writer). When the Android project sits beside this one, check they are still the same.
 */
class SharedCodeTest {

    private val android = File(System.getProperty("scancade.android") ?: "../ScancadeAndroid")
    private val phoneCode = File(android, "app/src/main/java/com/scancade/scanner")

    private fun same(phoneFile: String, here: String) {
        val original = File(phoneCode, phoneFile)
        assumeTrue("the Android project is not beside this one", original.isFile)
        assertEquals(original.readText().replace("\r\n", "\n"), File(here).readText().replace("\r\n", "\n"), "$phoneFile has drifted from the phone's copy")
    }

    @Test
    fun cryptoIsThePhonesOwn() = same("transfer/TransferCrypto.kt", "src/main/kotlin/com/scancade/scanner/transfer/TransferCrypto.kt")

    @Test
    fun phoneClientIsThePhonesOwn() = same("transfer/TransferClient.kt", "src/test/kotlin/com/scancade/scanner/transfer/TransferClient.kt")

    @Test
    fun pairingParserIsThePhonesOwn() = same("transfer/PairingInfo.kt", "src/test/kotlin/com/scancade/scanner/transfer/PairingInfo.kt")

    @Test
    fun pageEditingIsThePhonesOwn() {
        val shared = listOf(
            "BlackWhite", "Corners", "EvenLight", "FocusFixer", "MagicColor", "MoreFilters", "PageBend", "PageEdges",
            "PageFilters", "PageFinder", "PageLines", "PageSigns", "PageTones", "PaperColour", "ScreenSmoother", "SmoothGrid", "TextLines",
            "LargeSheet", "SheetJoiner", "SheetPainter", "SheetPiece",
            "BookFold", "PageMask", "PaperField", "ObjectFinder", "PageRepair", "PageGuess", "SeamCut", "PageThings", "PageShade", "PageRules", "PageAreas", "PageStamps", "CutWords",
        )
        shared.forEach { same("imaging/$it.kt", "src/main/kotlin/com/scancade/scanner/imaging/$it.kt") }
        // The others in the phone's imaging folder open and save its pictures, which the desktop does in its own way.
        val phoneOnly = File(phoneCode, "imaging").listFiles()!!.map { it.name.removeSuffix(".kt") }.toSet() - shared.toSet()
        assertEquals(setOf("ImageProcessor", "SheetWork", "BookWork", "ObjectWork", "SignWork"), phoneOnly, "the phone has new picture code that the desktop doesn't have yet")
    }

    @Test
    fun whatIsMadeOfThePagesIsThePhonesOwn() {
        val shared = listOf(
            "data/DocCategory", "export/JpegResolution", "export/PageLayouts", "export/Placement", "idphoto/PhotoFrame", "idphoto/SheetPlan",
            "smart/Dates", "smart/DocAnalyzer", "smart/Headings", "smart/Misreading", "smart/Readings", "smart/SensitiveDataDetector", "smart/TextLayout", "smart/TitleFixer", "smart/WordList", "smart/Words",
            "ui/capture/CornerEditor", "ui/capture/CropTools", "ui/capture/PageOutline", "ui/capture/PageWatcher", "ui/capture/SheetBench", "ui/idphoto/FrameDrawing", "ui/idphoto/SheetViews",
            "ui/capture/MaskEditor", "ui/capture/MarkWidth", "ui/capture/CompletedWords", "sign/PlacedMark", "sign/Pen", "sign/InkPicker", "sign/Stamp", "sign/MarkShelf", "sign/MarkFormat", "ui/sign/MarkPlacer", "ui/sign/SignaturePad", "ui/sign/MarkViews",
            "ui/layout/EvenRows", "ui/layout/PaperSizeDialog", "ui/layout/PaperView", "ui/layout/PlacementEditor", "data/ListOrder", "ui/pixel/Moving", "ui/pixel/PixelArt", "ui/pixel/Cade", "ui/pixel/DayTime", "ui/pixel/PixelCalendar",
        )
        shared.forEach { same("$it.kt", "src/main/kotlin/com/scancade/scanner/$it.kt") }
    }

    @Test
    fun expenseReportIsThePhonesOwn() {
        val shared = File(phoneCode, "expenses").listFiles().orEmpty().map { "expenses/${it.name}" } + "ui/expenses/ExpenseViews.kt"
        shared.forEach { same(it, "src/main/kotlin/com/scancade/scanner/$it") }
        assertTrue(shared.size > 5, "the report's code was looked for")
    }

    @Test
    fun licensesPageIsThePhonesOwn() = listOf("licenses/Licenses", "ui/licenses/LicenseViews").forEach { same("$it.kt", "src/main/kotlin/com/scancade/scanner/$it.kt") }

    @Test
    fun pdfWriterIsThePhonesOwn() = same("export/JpegPdfWriter.kt", "src/main/kotlin/com/scancade/scanner/export/JpegPdfWriter.kt")

    @Test
    fun paperSizesAreThePhonesOwn() = same("export/PaperSize.kt", "src/main/kotlin/com/scancade/scanner/export/PaperSize.kt")

    @Test
    fun updateCheckIsThePhonesOwn() = same("update/Updates.kt", "src/main/kotlin/com/scancade/scanner/update/Updates.kt")

    @Test
    fun newsReaderIsThePhonesOwn() = same("update/News.kt", "src/main/kotlin/com/scancade/scanner/update/News.kt")

    @Test
    fun updateDownloadIsThePhonesOwn() = same("update/UpdateDownload.kt", "src/main/kotlin/com/scancade/scanner/update/UpdateDownload.kt")

    @Test
    fun filtersAreThePhonesOwn() {
        val entities = File(phoneCode, "data/Entities.kt")
        assumeTrue("the Android project is not beside this one", entities.isFile)
        val text = entities.readText().replace("\r\n", "\n")
        val start = text.indexOf("/** Saved by name, so these names must not change. */\nenum class PageFilter")
        assertTrue(start >= 0, "PageFilter is no longer in the phone's Entities.kt")
        val enum = text.substring(start, text.indexOf("\n}\n", start) + 3)
        val here = File("src/main/kotlin/com/scancade/scanner/data/PageFilter.kt").readText().replace("\r\n", "\n")
        assertTrue(here.endsWith(enum), "PageFilter has drifted from the phone's copy")
    }
}
