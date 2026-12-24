package com.scancade.scanner.desktop

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.scancade.scanner.desktop.camera.CameraProblem
import com.scancade.scanner.desktop.camera.Cameras
import com.scancade.scanner.desktop.camera.PretendCameras
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.ui.CameraActions
import com.scancade.scanner.desktop.ui.CameraScreen
import com.scancade.scanner.desktop.ui.CameraUse
import com.scancade.scanner.desktop.ui.EditorActions
import com.scancade.scanner.desktop.ui.EditorDialog
import com.scancade.scanner.desktop.ui.EditorScreen
import com.scancade.scanner.desktop.ui.IdDialog
import com.scancade.scanner.desktop.ui.IdPhotoActions
import com.scancade.scanner.desktop.ui.IdPhotoScreen
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.ui.layout.Placing
import com.scancade.scanner.ui.layout.PlacementEditor
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import javax.imageio.ImageIO

/** Draws the camera and ID screens with made-up pages and a drawn person, in a usual window and in the smallest one. */
class IdScreensTest {

    private val root = Files.createTempDirectory("scancade-idscreens")
    private val shown = Paths.get("C:\\Users\\Sample\\Downloads\\Scancade")
    private val prefs = Prefs("SAMPLE-PC", shown, remember = false)
    private val desk = MadeUpPhotos.pageOnTable(seed = 3, width = 1280, height = 960)
    private val person = root.resolve("portrait.png").also { ImageIO.write(MadeUpPerson.portrait(), "png", it.toFile()) }

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    private fun shoot(name: String, settleMs: Long = 1_500, content: @Composable () -> Unit) {
        for ((size, w, h) in listOf(Triple("usual", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP), Triple("smallest", 900, 640))) {
            val image = ScreenRender.render(1f, w, h, settled = { false }, settleMs = settleMs) { ScancadeTheme(content) }
            ScreenRender.save(image, "$name-$size")
            val seen = HashSet<Int>()
            for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) seen += image.getRGB(x, y)
            assertTrue("$name is drawn", seen.size > 8)
        }
    }

    private fun camera(name: String, use: CameraUse, cameras: Cameras) = shoot(name) {
        CameraScreen(use, cameras, prefs, { root.resolve("photo.jpg") }, CameraActions())
    }

    @Test
    fun theCamera() {
        camera("30-camera-page", CameraUse.PAGES, PretendCameras("Integrated Webcam" to desk.image, "Sample USB Camera with a very long name (1a2b:3c4d)" to desk.image))
        camera("31-camera-portrait", CameraUse.PORTRAIT, PretendCameras("Integrated Webcam" to MadeUpPerson.portrait()))
        camera("32-camera-none", CameraUse.PAGES, Cameras.None)
        camera("33-camera-not-allowed", CameraUse.CARD, PretendCameras("Integrated Webcam" to desk.image).apply { problem = CameraProblem.NotAllowed() })
    }

    @Test
    fun choosingWhatToMakeOfAnId() = shoot("34-ids", 800) { IdDialog({}, {}, {}) }

    @Test
    fun framingAndPrintSheet() {
        shoot("35-frame") { IdPhotoScreen(person, true, SheetPlan(), { null }, shown, false, null, IdPhotoActions()) }
        shoot("36-sheet") { IdPhotoScreen(person, true, SheetPlan(), { null }, shown, false, null, IdPhotoActions(), startFramed = true) }
        val more = listOf("two" to SheetPlan(counts = mapOf(PhotoSize.TWO to 25)), "many" to SheetPlan(PhotoPaper.R4, counts = mapOf(PhotoSize.TWO to 9)), "sideways" to SheetPlan(PhotoPaper.R4, counts = mapOf(PhotoSize.WALLET to 6)))
        for ((name, plan) in more) shoot("36-sheets-$name") { IdPhotoScreen(person, true, plan, { null }, shown, false, null, IdPhotoActions(), startFramed = true) }
        shoot("37-too-small") {
            val small = root.resolve("small.png").also { ImageIO.write(MadeUpPerson.portrait(60, 60, head = 30.0), "png", it.toFile()) }
            IdPhotoScreen(small, false, SheetPlan(), { null }, shown, false, null, IdPhotoActions())
        }
    }

    @Test
    fun savingAnId() {
        val pages = listOf(41, 42).map { seed -> root.resolve("side$seed.jpg").also { Files.write(it, MadeUpScans.pageJpeg(seed, 1011, 638)) } }
        val editor = Editor("ID front and back", "ID card", pages.flatMap { Opening.finished(it, root.resolve("work")).pages }, isId = true, reader = PageReader { emptyList() })
        editor.pages.forEach { page -> editor.look(page); editor.render(page, Editor.THUMB_DIM) }
        shoot("38-save-id") { EditorScreen(editor, shown, null, null, EditorActions(), startDialog = EditorDialog.SAVE) }
        editor.close()
    }

    @Test
    fun placingByHand() {
        val sides = listOf(41, 42).map { seed -> MadeUpScans.pageJpeg(seed, 1011, 638).let { ImageIO.read(it.inputStream()).toComposeImageBitmap() } }
        val sizes = sides.map { it.width to it.height }
        fun start(paper: PaperSize = PaperSize.LETTER) = Placement.of(sizes, PageLayout.ID_STACKED, paper, CardSize.CARD)
        shoot("39-custom") { PlacementEditor(Placing(start()), { start(it) }, CardSize.CARD, "Drag a scan to move it. Drag a corner, or turn the mouse wheel, to resize it. The arrow keys move it by 1 mm.", { sides[it] }, {}, Modifier.background(Px.Night)) }
        val two = start().moved(1, 1).turned(1)
        shoot("39b-custom-two-pages") { PlacementEditor(Placing(two, page = 1), { start(it) }, CardSize.CARD, "Drag a scan to move it.", { sides[it] }, {}, Modifier.background(Px.Night)) }
    }
}
