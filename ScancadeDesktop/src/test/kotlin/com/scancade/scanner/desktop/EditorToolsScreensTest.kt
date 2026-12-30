package com.scancade.scanner.desktop

import androidx.compose.runtime.Composable
import com.scancade.scanner.desktop.ui.EditorActions
import com.scancade.scanner.desktop.ui.EditorScreen
import com.scancade.scanner.desktop.ui.EditorTool
import com.scancade.scanner.desktop.ui.SignaturesScreen
import com.scancade.scanner.imaging.CoveredPage
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.Stamp
import com.scancade.scanner.ui.sign.MarkPictures
import com.scancade.scanner.ui.theme.ReportLetters
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Test

/** Draws the editor's tools into build/screens/, with made-up pages only. */
internal class EditorToolsScreensTest : EditorToolsSetUp() {

    private fun shoot(name: String, content: @Composable () -> Unit) {
        for ((size, density, letters) in listOf(Triple(1588 to 1000, 1f, ""), Triple(ScreenRender.WIDTH_DP to ScreenRender.HEIGHT_DP, 1.5f, "-usual"), Triple(900 to 640, 1f, "-smallest"))) {
            val image = ScreenRender.render(density, size.first, size.second, settled = { false }, settleMs = 2_500) { ScancadeTheme { content() } }
            ScreenRender.save(image, "$name$letters")
        }
    }

    @Test
    fun picturesOfTheTools() {
        val shelf = MarkShelf(signatures.toFile())
        shelf.add(MarkKind.SIGNATURE, "Signature", Pen.picture(strokes, Stamp.BLACK)!!)
        val pictures = MarkPictures(shelf, { ReportLetters }, SignWork::read)
        val covered = editorOf(photo("pen", CoveredPage(0.5).photo()), taken = true)
        shoot("50-objects") { EditorScreen(covered, out, null, null, EditorActions(), startTool = EditorTool.OBJECTS, signatures = pictures) }
        shelf.add(Stamp("APPROVED", Stamp.RED, dated = true))
        shelf.add(Stamp("PAID", Stamp.GREEN))
        val signed = editorOf(photo("paper", CoveredPage(null).photo()), taken = true)
        val (file, ratio) = signature(signed)
        signed.sign(signed.page().id, listOf(PlacedMark(file, 0.65f, 0.85f, 0.35f, ratio)))
        shoot("51-sign") { EditorScreen(signed, out, null, null, EditorActions(), startTool = EditorTool.SIGN, signatures = pictures) }
        shoot("52-editor-tools") { EditorScreen(signed, out, null, null, EditorActions(), signatures = pictures) }
        shoot("53-signatures") { SignaturesScreen(pictures, {}, { _, _ -> }, {}) }
        val book = editorOf(photo("book", book.photo()))
        book.replace(book.page().id, book.halvesOf(book.page()))
        shoot("54-book") { EditorScreen(book, out, null, null, EditorActions(), signatures = pictures) }
    }
}
