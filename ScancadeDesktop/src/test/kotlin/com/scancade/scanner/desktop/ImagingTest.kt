package com.scancade.scanner.desktop

import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.Exif
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.PictureCache
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.imaging.Places
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.imaging.fitting
import com.scancade.scanner.imaging.isSideways
import com.scancade.scanner.imaging.scaled
import com.scancade.scanner.imaging.storedSpot
import com.scancade.scanner.imaging.turned
import org.junit.After
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The desktop's picture code: reading, turning, scaling, and the phone's own page steps (find the page,
 * cut it out flat, filters, background) running on it. Made-up pictures only.
 */
class ImagingTest {

    private val folder: Path = Files.createTempDirectory("scancade-imaging")

    @After
    fun tearDown() {
        ImageProcessor.forget()
        folder.toFile().deleteRecursively()
    }

    private fun write(name: String, bytes: ByteArray): Path = folder.resolve(name).also { Files.write(it, bytes) }

    private fun lum(c: Int) = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000

    private fun Raster.at(x: Int, y: Int) = pixels[y * width + x]

    // ------------------------------------------------------------------ files

    @Test
    fun aPhotoTurnedByItsCameraNoteComesOutUpright() {
        // Stored as the sensor saw it: red on the left, blue on the right; the note says "turn right".
        val image = BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color.RED
        g.fillRect(0, 0, 20, 20)
        g.color = Color.BLUE
        g.fillRect(20, 0, 20, 20)
        g.dispose()
        val bytes = withExif(jpeg(image), orientation = 6, film35 = 26)
        assertEquals(6, Exif.read(bytes).orientation)
        assertEquals(26, Exif.read(bytes).film35)

        val path = write("turned.jpg", bytes)
        assertEquals(20 to 40, PictureFiles.sizeOf(path))
        val upright = PictureFiles.read(path)
        assertEquals(20, upright.width)
        assertEquals(40, upright.height)
        val top = upright.at(10, 6)
        val bottom = upright.at(10, 33)
        assertTrue((top shr 16 and 0xFF) > 180 && (top and 0xFF) < 90, "red at the top: ${Integer.toHexString(top)}")
        assertTrue((bottom and 0xFF) > 180 && (bottom shr 16 and 0xFF) < 90, "blue at the bottom: ${Integer.toHexString(bottom)}")
    }

    @Test
    fun seeThroughPartsLieOnWhitePaper() {
        val image = BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, 0xFF000000.toInt())
        val path = write("clear.png", ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray())
        val read = PictureFiles.read(path)
        assertEquals(0xFF000000.toInt(), read.at(0, 0))
        assertEquals(0xFFFFFFFF.toInt(), read.at(5, 5))
    }

    @Test
    fun aFileThatIsNoPictureSaysSo() {
        val path = write("notes.jpg", "not a picture at all".toByteArray())
        assertNull(PictureFiles.sizeOf(path))
        val e = assertFailsWith<IOException> { PictureFiles.read(path) }
        assertTrue(e.message!!.contains("can't be opened as a picture"), e.message)
        val gone = assertFailsWith<IOException> { PictureFiles.read(folder.resolve("missing.jpg")) }
        assertTrue(gone.message!!.contains("isn't there any more"), gone.message)
    }

    @Test
    fun savedJpgsReadBackAndLeaveNoHalfFiles() {
        val page = Raster.filled(300, 200, 0xFF3366CC.toInt())
        val file = folder.resolve("page.jpg")
        PictureFiles.save(page, file)
        val back = PictureFiles.read(file)
        assertEquals(300, back.width)
        assertEquals(200, back.height)
        val c = back.at(150, 100)
        assertTrue(abs((c shr 16 and 0xFF) - 0x33) < 8 && abs((c and 0xFF) - 0xCC) < 8, Integer.toHexString(c))
        assertEquals(listOf("page.jpg"), Files.list(folder).use { s -> s.map { it.fileName.toString() }.toList() })
    }

    // ------------------------------------------------------------------ pixels

    @Test
    fun turningMovesEveryPixelToTheRightPlace() {
        // 3 x 2:  a b c / d e f
        val src = Raster(3, 2, intArrayOf(1, 2, 3, 4, 5, 6))
        val right = src.turned(1)
        assertEquals(2, right.width)
        assertEquals(3, right.height)
        assertEquals(listOf(4, 1, 5, 2, 6, 3), right.pixels.toList())
        assertEquals(listOf(6, 5, 4, 3, 2, 1), src.turned(2).pixels.toList())
        assertEquals(listOf(3, 6, 2, 5, 1, 4), src.turned(3).pixels.toList())
        assertEquals(src.pixels.toList(), src.turned(4).pixels.toList())
    }

    @Test
    fun makingSmallerAveragesWhatEachPixelCovers() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val checks = Raster(4, 4, IntArray(16) { i -> if ((i % 4 + i / 4) % 2 == 0) black else white })
        val half = checks.scaled(2, 2)
        half.pixels.forEach { assertTrue(abs(lum(it) - 128) <= 1, Integer.toHexString(it)) }
        val big = Raster.filled(5000, 2000, white)
        val fit = big.fitting(1000)
        assertEquals(1000, fit.width)
        assertEquals(400, fit.height)
        assertSame(fit, fit.fitting(1000))
    }

    // ------------------------------------------------------------------ the phone's page steps

    @Test
    fun findsThePageInAPhotoAndCutsItOutFlat() {
        val photo = MadeUpPhotos.pageOnTable(seed = 3)
        val path = write("page on table.jpg", photo.jpeg())
        val found = assertNotNull(ImageProcessor.findPage(path), "the page is found")
        photo.corners.list.zip(found.list).forEach { (want, got) ->
            assertTrue(hypot((want.x - got.x) * 1600, (want.y - got.y) * 1200) < 25, "corner $got should be near $want")
        }
        val shape = ImageProcessor.shapeOf(path, found)
        val page = ImageProcessor.flatten(path, shape, 1400)
        val tall = page.height / page.width.toFloat()
        assertTrue(abs(tall - 1.4142f) < 0.05f, "A4 proportions, got $tall")
        // No table left along the sides: the outermost pixels are paper.
        val edge = (0 until page.width step 7).map { page.at(it, 2) } + (0 until page.height step 7).map { page.at(page.width - 3, it) }
        assertTrue(edge.count { lum(it) > 170 } > edge.size * 0.9, "light edges: ${edge.count { lum(it) > 170 }} of ${edge.size}")
    }

    @Test
    fun aPictureWithoutAPageIsKeptWhole() {
        val plain = BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB)
        val g = plain.createGraphics()
        g.color = Color(120, 160, 200)
        g.fillRect(0, 0, 800, 600)
        g.dispose()
        val path = write("sky.png", ByteArrayOutputStream().also { ImageIO.write(plain, "png", it) }.toByteArray())
        assertNull(ImageProcessor.findPage(path))
        val page = ImageProcessor.flatten(path, Corners.WHOLE, 2000)
        assertEquals(800, page.width)
        assertEquals(600, page.height)
        assertEquals(plain.getRGB(400, 300), page.at(400, 300))
    }

    @Test
    fun theBackgroundAroundALooseCropIsFoundAndRemoved() {
        val photo = MadeUpPhotos.pageOnTable(seed = 5, degrees = 0.0)
        val path = write("loose.jpg", photo.jpeg())
        // A frame a little larger than the sheet, so a strip of table shows all round.
        val loose = Corners.of(photo.corners.list.map { com.scancade.scanner.imaging.Spot(0.5f + (it.x - 0.5f) * 1.06f, 0.5f + (it.y - 0.5f) * 1.06f) })
        val shape = PageShape(loose, null)
        val edges = assertNotNull(ImageProcessor.findEdges(path, shape), "the table shows around the page")
        val cut = ImageProcessor.flatten(path, shape, 1200)
        assertTrue(lum(cut.at(3, cut.height / 2)) < 110, "table at the left before")
        val clean = ImageProcessor.applyFilter(cut, PageFilter.ORIGINAL, edges)
        assertTrue(lum(clean.at(3, clean.height / 2)) > 170, "paper at the left after: ${lum(clean.at(3, clean.height / 2))}")
    }

    @Test
    fun everyFilterRunsAndKeepsTheSize() {
        val photo = MadeUpPhotos.pageOnTable(seed = 7)
        val path = write("filters.jpg", photo.jpeg())
        val page = ImageProcessor.flatten(path, photo.corners, 900)
        for (filter in PageFilter.entries) {
            val out = ImageProcessor.applyFilter(page, filter)
            assertEquals(page.width to page.height, out.width to out.height, filter.name)
            when (filter) {
                PageFilter.ORIGINAL -> assertSame(page, out)
                PageFilter.GRAYSCALE -> out.pixels.forEach { c ->
                    assertTrue(abs((c shr 16 and 0xFF) - (c and 0xFF)) <= 1 && abs((c shr 8 and 0xFF) - (c and 0xFF)) <= 1, "grey: ${Integer.toHexString(c)}")
                }
                PageFilter.INVERT -> assertTrue(out.pixels.map(::lum).average() < 110, "dark paper")
                else -> assertTrue(out.pixels.map(::lum).average() > 150, "${filter.name} keeps the paper light")
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun jpeg(image: BufferedImage) = ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()

    // ------------------------------------------------------------------ every turn, odd sizes, and what is kept

    @Test
    fun everyCameraTurnAgreesWithThePhones() {
        for ((w, h) in listOf(5 to 3, 1 to 4, 4 to 1, 1 to 1)) for (orientation in 1..8) {
            val places = Places.upright(orientation, w, h)
            val upW = if (isSideways(orientation)) h else w
            val upH = if (isSideways(orientation)) w else h
            for (y in 0 until upH) for (x in 0 until upW) {
                val from = storedSpot(Spot((x + 0.5f) / upW, (y + 0.5f) / upH), orientation)
                val at = places.first + (from.x * w).toInt() * places.right + (from.y * h).toInt() * places.down
                assertEquals(y * upW + x, at, "$w x $h, note $orientation, at $x, $y")
            }
        }
    }

    @Test
    fun picturesOfOddSizesGoThroughEverything() {
        val random = kotlin.random.Random(5)
        for ((w, h) in listOf(1 to 1, 2 to 2, 1 to 300, 300 to 1, 7 to 5, 33 to 900, 900 to 33, 129 to 257)) {
            val picture = Raster(w, h, IntArray(w * h) { 0xFF000000.toInt() or random.nextInt(0x1000000) })
            for (filter in PageFilter.entries) {
                val out = ImageProcessor.applyFilter(picture, filter)
                assertEquals(w to h, out.width to out.height, "$filter on $w x $h")
            }
            ImageProcessor.isBlurry(picture)
            for (quarters in 0..3) assertEquals(w * h, picture.turned(quarters).pixels.size)
            val path = write("odd $w x $h.png", png(picture))
            assertEquals(w to h, PictureFiles.sizeOf(path))
            assertEquals(picture.pixels.toList(), PictureFiles.read(path).pixels.toList(), "read back exactly, $w x $h")
            val corners = ImageProcessor.findPage(path) ?: Corners.WHOLE
            val shape = ImageProcessor.shapeOf(path, corners)
            ImageProcessor.findEdges(path, shape)
            assertTrue(ImageProcessor.flatten(path, shape, 1400).pixels.isNotEmpty())
            assertTrue(PictureFiles.jpeg(picture).isNotEmpty())
        }
    }

    private fun png(picture: Raster): ByteArray {
        val image = BufferedImage(picture.width, picture.height, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, picture.width, picture.height, picture.pixels, 0, picture.width)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun onePictureIsReadOnceForAllTheSizesOnScreen() {
        val path = write("large.bin", byteArrayOf(1))
        val cache = PictureCache(sizes = listOf(10, 40))
        var reads = 0
        val asked = mutableListOf<Int>()
        val read = { atLeast: Int -> reads++; asked += atLeast; Raster.filled(80, 60, 0xFF112233.toInt()) }
        assertEquals(40, cache.get(path, 40, read).width)
        assertEquals(10, cache.get(path, 10, read).width)
        assertSame(cache.get(path, 40, read), cache.get(path, 40, read))
        assertEquals(1, reads)
        assertEquals(80, cache.get(path, null, read).width, "the full size is read again: it is never kept")
        assertEquals(2, reads)
        assertEquals(listOf(40, Int.MAX_VALUE), asked, "for the screen, enough for its largest size will do")
        // A picture that is small already is kept whole.
        val small = write("small.bin", byteArrayOf(2))
        cache.get(small, 40) { Raster.filled(30, 20, 1) }
        assertEquals(30, cache.get(small, null) { error("not needed") }.width)
        Files.write(path, byteArrayOf(1, 2))
        cache.get(path, 40, read)
        assertEquals(3, reads, "a file that changed is read again")
    }

    /** For the screen, a large photo is read at a part of its size. The pictures and the page found on them stay the same. */
    @Test
    fun largePhotosAreReadSmallerForTheScreen() {
        fun grey(c: Int) = ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3
        for ((w, h) in listOf(4000 to 3000, 4032 to 3024, 2600 to 3601, 2100 to 1500)) {
            val photo = MadeUpPhotos.pageOnTable(seed = w, width = w, height = h, degrees = 6.0)
            val file = write("photo$w.jpg", withExif(photo.jpeg(), orientation = 6, film35 = 26))
            val whole = PictureFiles.read(file)
            assertEquals(h to w, whole.width to whole.height)
            val part = PictureFiles.read(file, 2000)
            assertTrue(maxOf(part.width, part.height) in 2000..maxOf(w, h), "$w x $h: ${part.width} x ${part.height}")
            if (w >= 4000) assertTrue(part.pixels.size * 3 < whole.pixels.size, "a quarter of the pixels: ${part.width} x ${part.height}")
            for (dim in listOf(300, 960, 2000)) {
                val (a, b) = whole.fitting(dim) to part.fitting(dim)
                assertEquals(a.width to a.height, b.width to b.height)
                val off = a.pixels.indices.sumOf { abs(grey(a.pixels[it]) - grey(b.pixels[it])).toLong() } / a.pixels.size.toDouble()
                assertTrue(off < 2.5, "$w x $h at $dim: $off")
            }
            fun page(from: Raster) = from.fitting(960).let { com.scancade.scanner.imaging.PageFinder.find(it.pixels, it.width, it.height) }
            val (a, b) = assertNotNull(page(whole)) to assertNotNull(page(part))
            for ((p, q) in a.list.zip(b.list)) assertTrue(hypot(p.x - q.x, p.y - q.y) < 0.004f, "$w x $h: $a, $b")
        }
        // Nothing is gained with small photos or other kinds of files: those are read whole.
        val png = write("page.png", PictureFiles.png(Raster.filled(2400, 1200, 0xFFEEEEEE.toInt())))
        assertEquals(2400, PictureFiles.read(png, 2000).width)
        assertEquals(620, PictureFiles.read(write("small.jpg", MadeUpScans.pageJpeg(1, 620, 877)), 2000).width)
    }

    @Test
    fun theOldestPicturesGoFirstAndNothingComesBackAfterClosing() {
        val cache = PictureCache(sizes = listOf(10), budget = 250)
        val reads = mutableListOf<String>()
        fun get(name: String) = cache.get(folder.resolve(name), 10) { reads += name; Raster.filled(20, 20, 1) }
        get("a"); get("b"); get("a"); get("c") // 100 pixels each: b was used longest ago.
        reads.clear()
        get("a"); get("c")
        assertEquals(emptyList(), reads)
        get("b")
        assertEquals(listOf("b"), reads)
        // The editor closes while a photo is still being read.
        cache.get(folder.resolve("d"), 10) { cache.clear(); Raster.filled(20, 20, 1) }
        reads.clear()
        get("d")
        assertEquals(listOf("d"), reads, "it wasn't kept")
    }
}
