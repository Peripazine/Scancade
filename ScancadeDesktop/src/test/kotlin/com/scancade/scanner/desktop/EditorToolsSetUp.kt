package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.MadeUpBook
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.sign.InkDot
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.Pen
import com.scancade.scanner.sign.Stamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.sin

/** Made-up pages, books and signatures for the tests of the editor's tools. */
internal abstract class EditorToolsSetUp {


    protected val home: Path = Files.createTempDirectory("scancade-tools")
    protected val work: Path = home.resolve("editing").resolve("one")
    protected val out: Path = home.resolve("saved")
    protected val signatures: Path = home.resolve("signatures")
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    protected var model: ReceiverModel? = null

    @After
    fun tearDown() {
        model?.stop()
        scope.cancel()
        ImageProcessor.forget()
        home.toFile().deleteRecursively()
    }

    protected fun photo(name: String, picture: Pixels): Path =
        home.resolve("$name.jpg").also { ImageProcessor.save(Raster(picture.w, picture.h, picture.argb), it, 95) }

    protected fun editorOf(vararg photos: Path, taken: Boolean = false): Editor {
        val opened = if (taken) Opening.taken(photos.toList(), work) else Opening.pictures(photos.toList(), work)
        return Editor("Imported pictures", "Sample", opened.pages, work).also { editor ->
            editor.pages.toList().forEach { if (!it.looked) editor.found(it.id, editor.findCorners(it)) }
        }
    }

    protected fun Editor.page(i: Int = 0): EditPage = pages[i]
    protected fun Raster.board() = Pixels(width, height, pixels)

    protected val book = MadeUpBook(seed = 5)

    protected val strokes = listOf(List(80) { InkDot(0.1f + it * 0.006f, 0.3f + 0.1f * sin(it / 5f) * (1 - it / 110f), 0.004f) })

    protected fun signature(editor: Editor, rgb: Int = Stamp.BLUE): Pair<String, Float> {
        val picture = Pen.picture(strokes, rgb)!!
        val file = editor.newFile("Mark", "png").also { Files.write(it, MarkShelf.png(picture)) }
        return file.toString() to picture.h / picture.w.toFloat()
    }

    protected fun plain(w: Int = 900, h: Int = 1200) = Pixels(w, h, IntArray(w * h) { 0xFFF4F2EE.toInt() })

    /** The middle of what is blue, and how much that is. */
    protected fun ink(picture: Raster): Triple<Float, Float, Int> {
        var (n, sumX, sumY) = Triple(0, 0L, 0L)
        for (i in picture.pixels.indices) if ((picture.pixels[i] and 0xFF) - (picture.pixels[i] shr 16 and 0xFF) > 60) {
            n++
            sumX += i % picture.width
            sumY += i / picture.width
        }
        return Triple(sumX / maxOf(n, 1).toFloat() / picture.width, sumY / maxOf(n, 1).toFloat() / picture.height, n)
    }
}
