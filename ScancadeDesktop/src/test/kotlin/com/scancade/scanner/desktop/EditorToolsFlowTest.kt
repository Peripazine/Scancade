package com.scancade.scanner.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.CoveredPage
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.MadeUpWords
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.InkPicker
import com.scancade.scanner.sign.MarkKind
import com.scancade.scanner.sign.MarkPainter
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.sign.Stamp
import com.scancade.scanner.ui.capture.MarkWidth
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Clicks through the editor's tools in the real app screen (no window). */
@OptIn(ExperimentalTestApi::class)
internal class EditorToolsFlowTest : EditorToolsSetUp() {

    private fun ComposeUiTest.open(vararg photos: Path, reader: PageReader? = null): ReceiverModel {
        val settings = SettingsStore(home.resolve("settings.properties"))
        settings.save(Prefs("Test PC", out, remember = false), null, null)
        Files.createDirectories(out)
        val model = ReceiverModel(settings, HistoryStore(home.resolve("history.json")), scope, loopbackOnly = true, quietMs = 200, recycle = { Files.deleteIfExists(it) }, checkMs = 100)
        this@EditorToolsFlowTest.model = model
        model.start()
        val next = photos.toMutableList()
        setContent { ScancadeApp(model, null, choosePictures = { listOf(next.removeAt(0)) }, newWorkFolder = { work }, signatures = signatures, reader = { reader }) }
        return model
    }

    private fun ComposeUiTest.waitFor(text: String) = waitUntil("\"$text\" is shown", 30_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.waitForThing(what: String) =
        waitUntil("\"$what\" is there", 30_000) { onAllNodesWithContentDescription(what, substring = true).fetchSemanticsNodes().isNotEmpty() }

    /** What the window shows now, for looking at it. */
    private fun ComposeUiTest.keep(name: String) = ScreenRender.save(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), name)

    private fun ComposeUiTest.press(text: String) = onAllNodesWithText(text).onLast().performClick()

    private fun ComposeUiTest.importOne() {
        onNodeWithText("Import").performClick()
        waitForThing("Page with ")
    }

    private fun ComposeUiTest.drawSignature() {
        waitForThing("Place to sign")
        onAllNodesWithContentDescription("Place to sign").onFirst().performMouseInput {
            moveTo(Offset(width * 0.15f, height * 0.6f))
            press()
            for (i in 1..30) moveTo(Offset(width * (0.15f + i * 0.02f), height * (0.6f - 0.3f * sin(i / 4f))), delayMillis = 12)
            release()
        }
        waitForIdle()
    }

    @Test
    fun drawsASignatureOncePutsItOnAPageAndSavesIt() = runComposeUiTest {
        val model = open(photo("paper", plain()))
        importOne()
        press("Sign")
        waitFor("Add your signature once")
        onNodeWithContentDescription("New signature").performClick()
        press("Blue")
        drawSignature()
        keep("55-new-signature")
        press("Save")
        waitFor("Drag it into place")
        waitForThing("The page")
        keep("56-signed")
        val shelf = MarkShelf(signatures.toFile())
        assertEquals(listOf(MarkKind.SIGNATURE), shelf.marks.value.map { it.kind })
        press("Done")
        waitForThing("Page with ")

        // A second one with one click, and taken off again.
        press("Sign")
        waitForThing("Use ${shelf.marks.value.single().name}")
        onAllNodesWithContentDescription("Use ${shelf.marks.value.single().name}").onFirst().performClick()
        waitFor("Drag it into place")
        onNodeWithContentDescription("Take off the page").performClick()
        waitFor("Click one to move it")
        press("Done")
        waitForThing("Page with ")

        press("Save")
        waitFor("Save 1 page")
        press("JPG")
        mainClock.autoAdvance = false
        press("Save")
        waitUntil("it is saved", 60_000) { model.received.value.isNotEmpty() }
        val picture = ImageProcessor.decode(model.received.value.single().path)
        val (x, y, much) = ink(picture)
        assertTrue(much > 300, "$much")
        assertTrue(x in 0.5f..0.9f && y in 0.7f..0.95f, "where one signs, but at $x, $y")
    }

    @Test
    fun backLeavesTheToolFirstAndOtherToolsWait() = runComposeUiTest {
        open(photo("paper", plain()))
        importOne()
        press("Objects")
        waitForThing("The page. What is marked is red.")
        onAllNodesWithContentDescription("Back")[0].performClick()
        waitForThing("Page with ")
        onNodeWithText("Imported pictures").assertExists()
        press("Sign")
        waitFor("Add your signature once")
        // The blinking cursor would be waited for without end: the clock moves only when told.
        mainClock.autoAdvance = false
        fun click(what: () -> Unit) {
            what()
            repeat(5) { mainClock.advanceTimeByFrame() }
        }
        click { onNodeWithContentDescription("New stamp").performClick() }
        click { press("PAID") }
        keep("57-new-stamp")
        click { press("Use it") }
        waitUntil("the stamp is on the page", 30_000) {
            mainClock.advanceTimeByFrame()
            onAllNodesWithText("Drag it into place", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        mainClock.autoAdvance = true
        // Leaving the tool with Back keeps the stamp, too.
        onAllNodesWithContentDescription("Back")[0].performClick()
        waitForThing("Page with ")
        onAllNodesWithContentDescription("Back")[0].performClick()
        waitFor("Leave without saving?")
    }

    private fun ComposeUiTest.isOn(text: String) = onAllNodes(hasText(text) and isSelected()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun cropTurnsFindsAndTakesAll() = runComposeUiTest {
        open(photo("page", CoveredPage(0.35).photo()), photo("empty", Pixels(600, 800, IntArray(600 * 800) { 0xFF6E6A64.toInt() })))
        importOne()
        press("Crop")
        waitForThing("The whole picture")
        assertTrue(isOn("All"), "imported pictures stay whole")
        fun stage() = onNodeWithContentDescription("The whole picture").fetchSemanticsNode().size
        assertTrue(stage().let { it.height > it.width })
        press("Right")
        waitForIdle()
        assertTrue(stage().let { it.width > it.height }, "the picture is turned at once")
        press("Auto crop")
        waitUntil("the page is found", 30_000) { isOn("Auto crop") }
        assertTrue(!isOn("All"))
        keep("57-crop-turned")
        // A side by its bar: the frame isn't where the page was found any more.
        onNodeWithContentDescription("The whole picture").performMouseInput { moveTo(Offset(width / 2f, height * 0.9f)); press(); moveTo(Offset(width / 2f, height * 0.7f)); release() }
        waitForIdle()
        assertTrue(!isOn("Auto crop") && !isOn("All"))
        press("All")
        assertTrue(isOn("All"))
        press("Left")
        waitForIdle()
        assertTrue(stage().let { it.height > it.width })
        press("Done")
        waitForThing("Page with ")
        // Nothing to be seen on an empty picture, which is said, and changes nothing.
        press("Add pictures")
        waitFor("Page 2 of 2")
        press("Crop")
        waitForThing("The whole picture")
        press("Auto crop")
        waitFor("No page was found.")
        assertTrue(isOn("All"))
    }

    @Test
    fun aBookIsSplitWithOneClick() = runComposeUiTest {
        open(photo("book", book.photo()))
        importOne()
        press("Split book")
        waitFor("Page 1 of 2")
        waitForThing("Page with ")
        // Auto crop goes back to this page, not to both pages of the book.
        press("Crop")
        waitForThing("The whole picture")
        assertTrue(isOn("Auto crop"))
        press("All")
        waitUntil("the whole picture is taken", 10_000) { isOn("All") && !isOn("Auto crop") }
        press("Auto crop")
        waitUntil("this page is taken again", 10_000) { isOn("Auto crop") && !isOn("All") }
        press("Done")
        waitForThing("Page with ")
        press("Join pages")
        waitFor("Page 1 of 1")
        waitForThing("Page with ")
        onNodeWithText("Split book").assertExists()
    }

    @Test
    fun aPenIsRemovedWithTheHelpOfASecondPhoto() = runComposeUiTest {
        open(photo("first", CoveredPage(0.35).photo()), photo("wrong", book.photo()), photo("second", CoveredPage(0.7, 0.4).photo(seed = 2)))
        importOne()
        press("Crop")
        waitFor("Drag the corners and sides onto the page.")
        press("Auto crop")
        waitUntil("the page is found", 30_000) { onAllNodes(hasText("Auto crop") and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        keep("57-crop")
        press("Done")
        waitForThing("Page with ")
        press("Objects")
        waitFor("What is red will be removed")
        press("Unmark all")
        waitFor("Click what lies on the page")
        onNodeWithText("Remove").assertIsNotEnabled()
        onNodeWithContentDescription("Width of the mark").performMouseInput { click(Offset(width - 3f, height / 2f)) }
        waitUntil("the width is remembered", 5_000) { model!!.prefs.value.markWidth >= MarkWidth.WIDE - 4 }
        onNodeWithContentDescription("The page. What is marked is red.").performMouseInput { moveTo(center) }
        keep("59-width")
        onNodeWithContentDescription("Undo").performClick()
        waitFor("What is red will be removed")
        press("Remove")
        waitForThing("The page without what was marked")
        keep("58-object-removed")
        press("Second photo")
        waitFor("wasn't recognized in the second photo")
        press("Second photo".takeIf { onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() } ?: "Other photo")
        waitFor("What was hidden comes from the second photo")
        press("Done")
        waitFor("Put the objects back")
        waitForThing("Page with ")
        press("Put the objects back")
        waitUntil("they are back", 30_000) { onAllNodesWithText("Put the objects back").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aCutWordIsCompletedAndCanBeLeftAsItWas() = runComposeUiTest {
        val words = MadeUpWords(MadeUpWords.REST + "write the following words in a notebook" + MadeUpWords.REST, 6, 6, 5, 7)
        open(photo("words", words.page), reader = { words.readIn(it.width) })
        importOne()
        press("Objects")
        waitForThing("The page. What is marked is red.")
        if (onAllNodesWithText("What is red will be removed", substring = true).fetchSemanticsNodes().isNotEmpty()) press("Unmark all")
        waitFor("Click what lies on the page")
        onNodeWithContentDescription("The page. What is marked is red.").performMouseInput {
            // Along its upper and its lower side.
            for (y in listOf(words.top + 14f, words.bottom - 14f)) {
                fun place(i: Int) = Offset(width * (words.left + 8 + (words.right - words.left - 16) * i / 8f) / words.w, height * y / words.h)
                moveTo(place(0))
                press()
                for (i in 1..8) moveTo(place(i), delayMillis = 16)
                release()
            }
        }
        waitFor("What is red will be removed")
        press("Remove")
        waitForThing("The page without what was marked")
        onNodeWithText("Check them, and click one that is wrong", substring = true).assertExists()
        onNodeWithText("notebook").assertIsOn()
        keep("61-word-completed")
        /** How dark it is on the screen where the letters were hidden. */
        fun ink(): Double {
            val shown = onNodeWithContentDescription("The page without what was marked").captureToImage().toAwtImage()
            val dark = (words.top until words.bottom step 2).flatMap { y -> (words.left until words.right step 2).map { x -> 255 - (shown.getRGB(shown.width * x / words.w, shown.height * y / words.h) shr 8 and 255) } }
            return dark.average()
        }
        val with = ink()
        press("notebook")
        onNodeWithText("notebook").assertIsOff()
        waitUntil("the letters are gone", 30_000) { ink() < with * 0.6 }
        press("notebook")
        waitUntil("the letters are back", 30_000) { ink() > with * 0.95 }
        press("Done")
        waitFor("Put the objects back")
    }

    /** Straight from Crop to Sign, and what is on the paper stays there when it is cropped again. */
    @Test
    fun aPageIsSignedRightAfterCrop() = runComposeUiTest {
        MarkShelf(signatures.toFile()).add(Stamp("PAID", Stamp.BLUE))
        val model = open(photo("paper", plain()))
        importOne()
        press("Crop")
        waitForThing("The whole picture")
        keep("62-crop-sign")
        press("Sign or stamp it")
        waitFor("Add your signature once")
        onAllNodesWithContentDescription("Use PAID").onFirst().performClick()
        waitFor("Drag it into place")
        press("Done")
        waitForThing("Page with ")
        press("Crop")
        waitForThing("The whole picture")
        // The lowest fifth is cut off: the stamp moves down on what is left.
        onNodeWithContentDescription("The whole picture").performMouseInput { moveTo(Offset(width * 0.3f, height - 2f)); press(); moveTo(Offset(width * 0.3f, height * 0.9f)); moveTo(Offset(width * 0.3f, height * 0.94f)); release() }
        press("Done")
        waitForThing("Page with ")
        press("Save")
        waitFor("Save 1 page")
        press("JPG")
        mainClock.autoAdvance = false
        press("Save")
        waitUntil("it is saved", 60_000) { model.received.value.isNotEmpty() }
        val picture = ImageProcessor.decode(model.received.value.single().path)
        val whole = plain()
        assertTrue(picture.height < picture.width * whole.h / whole.w * 0.97f, "${picture.width} x ${picture.height}")
        val (x, y, much) = ink(picture)
        assertTrue(much > 300, "$much")
        // On the whole page it was 0.84 of the way down.
        assertTrue(x in 0.25f..0.35f && y in 0.87f..0.92f, "at $x, $y")
    }

    @Test
    fun signaturesAreManagedFromTheMainScreen() = runComposeUiTest {
        open()
        onNodeWithText("Signatures").performClick()
        waitFor("Draw your signature once")
        keep("63-signatures")
        onAllNodesWithContentDescription("Back")[0].performClick()
        onNodeWithText("Large sheet").assertExists()
    }

    @Test
    fun signaturesAreDownloadedForOtherPrograms() = runComposeUiTest {
        val shelf = MarkShelf(signatures.toFile())
        val drawn = Pen.picture(strokes, Stamp.BLUE)!!
        shelf.add(MarkKind.SIGNATURE, "Mine: A/B", drawn)
        shelf.add(Stamp("PAID", Stamp.GREEN))
        val model = open()
        onNodeWithText("Signatures").performClick()
        waitForThing("Download Mine: A/B")
        onNodeWithContentDescription("Download Mine: A/B").performClick()
        waitFor("Best for putting it on other documents")
        keep("64-signature-download")
        // The message goes by itself after a while, which a clock that runs ahead would skip.
        mainClock.autoAdvance = false
        press("PNG, see-through")
        waitUntil("it says where it is", 10_000) {
            mainClock.advanceTimeByFrame()
            onAllNodesWithText("It's in your Scancade folder and in the History", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        keep("65-signature-downloaded")
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithContentDescription("Download Mine: A/B").performClick()
        press("JPG, on white")
        waitUntil("the JPG is there", 10_000) { model.received.value.size == 2 }
        // A second copy never takes the place of the first.
        onNodeWithContentDescription("Download PAID").performClick()
        press("PNG, see-through")
        waitUntil("the stamp is there", 10_000) { model.received.value.size == 3 }
        onNodeWithContentDescription("Download PAID").performClick()
        press("PNG, see-through")
        waitUntil("both copies are there", 10_000) { model.received.value.size == 4 }
        val files = model.received.value.map { it.path }.reversed()
        assertEquals(4, files.toSet().size)
        assertTrue(files.all { java.nio.file.Files.isRegularFile(it) && it.parent == files[0].parent }, "$files")
        val names = files.map { it.fileName.toString() }
        assertTrue(names[0].startsWith("Mine") && names[0].endsWith("A-B.png") && names[1].endsWith("A-B.jpg"), "$names")
        assertEquals("PAID.png", names[2])
        assertTrue(names[3].startsWith("PAID") && names[3].endsWith(".png"), "$names")

        val png = assertNotNull(SignWork.read(files[0].toString()))
        assertEquals(drawn.w to drawn.h, png.w to png.h)
        assertTrue(drawn.argb.indices.all { drawn.argb[it] ushr 24 == png.argb[it] ushr 24 })
        val jpg = assertNotNull(SignWork.read(files[1].toString()))
        assertTrue(jpg.argb.all { it ushr 24 == 0xFF } && jpg.w > drawn.w && jpg.h > drawn.h)
        for (corner in listOf(0, jpg.w - 1, jpg.argb.size - 1)) assertTrue((0..2).all { jpg.argb[corner] shr (8 * it) and 0xFF > 250 }, "white")
        // Both can be taken in again, on a phone or another computer, and look the same.
        for (file in files.take(2)) {
            val again = assertNotNull(InkPicker.trimmed(assertNotNull(SignWork.inkOf(file))))
            assertEquals(drawn.h / drawn.w.toFloat(), again.h / again.w.toFloat(), 0.03f, "$file has its shape")
            val ink = again.argb.filter { it ushr 24 > 240 }
            assertTrue(ink.size > 200 && ink.count { (it and 0xFF) > (it shr 16 and 0xFF) + 60 } > ink.size * 0.9, "$file is still blue")
        }
    }

    @Test
    fun cadeMovesWhenHeIsClicked() = runComposeUiTest {
        open()
        waitForThing("Cade, Scancade's robot")
        mainClock.autoAdvance = false
        val spot = onNodeWithContentDescription("Cade, Scancade's robot")
        fun look() = spot.captureToImage().toAwtImage().let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width).toList() }
        val still = look()
        repeat(3) { round ->
            spot.performClick()
            var moved = 0
            repeat(20) {
                mainClock.advanceTimeBy(100)
                if (look() != still) moved++
                if (it == 3) keep("66-cade-$round")
            }
            assertTrue(moved in 4..18, "move $round: $moved")
            assertEquals(still, look(), "he stands still again")
        }
    }

    @Test
    fun signaturesAreManagedInSettings() = runComposeUiTest {
        MarkShelf(signatures.toFile()).add(Stamp("PAID", Stamp.GREEN))
        val paper = plain(1200, 900)
        val picture = Pen.picture(strokes, Stamp.BLUE)!!
        MarkPainter.paint(paper, picture, PlacedMark("x", 0.5f, 0.5f, 0.6f, picture.h / picture.w.toFloat()))
        open(photo("empty", plain(900, 700)), photo("note", paper))
        onAllNodes(hasContentDescription("Settings")).onFirst().performClick()
        onNodeWithText("Manage signatures").performScrollTo()
        keep("60-settings-signatures")
        onNodeWithText("Manage signatures").performClick()
        waitFor("Draw your signature once")
        press("New signature")
        waitForThing("Place to sign")
        press("From a picture")
        waitFor("Nothing written was found in this picture")
        press("From a picture")
        waitForThing("What was found in the picture")
        keep("59-signature-from-picture")
        press("Save")
        waitForThing("Rename Signature")
        onNodeWithContentDescription("Delete PAID").performClick()
        press("Delete")
        waitUntil("it is gone", 10_000) { onAllNodesWithContentDescription("Delete PAID").fetchSemanticsNodes().isEmpty() }
        val left = MarkShelf(signatures.toFile()).marks.value.single()
        assertEquals(MarkKind.SIGNATURE, left.kind)
        val saved = assertNotNull(SignWork.read(MarkShelf(signatures.toFile()).fileOf(left).path))
        assertTrue(saved.argb.any { it ushr 24 == 0 } && saved.argb.any { it ushr 24 > 200 }, "only the ink")
        onAllNodesWithContentDescription("Back")[0].performClick()
        onNodeWithText("Manage signatures").assertExists()
    }
}
