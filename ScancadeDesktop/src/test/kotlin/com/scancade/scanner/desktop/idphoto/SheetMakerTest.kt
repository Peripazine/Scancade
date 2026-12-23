package com.scancade.scanner.desktop.idphoto

import com.scancade.scanner.desktop.MadeUpPerson
import com.scancade.scanner.desktop.edit.SaveFormat
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.PhotoPaper
import com.scancade.scanner.idphoto.PhotoSize
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.imaging.ImageProcessor
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** ID photo sheets come out in the sizes they are printed in. A drawn person, nobody real. */
class SheetMakerTest {

    private val root = Files.createTempDirectory("scancade-sheet")
    private val out = root.resolve("saved")
    private val photo = root.resolve("portrait.png").also { ImageIO.write(MadeUpPerson.portrait(), "png", it.toFile()) }
    private val frame = PhotoFrame.OUTLINE.inside(1280, 720)

    @After
    fun tearDown() {
        ImageProcessor.forget()
        root.toFile().deleteRecursively()
    }

    @Test
    fun aPdfHasEveryPhotoInItsRealSizeButHoldsThePictureOnce() {
        val plan = SheetPlan(PhotoPaper.A4, false, mapOf(PhotoSize.TWO to 4, PhotoSize.PASSPORT to 2))
        val file = SheetMaker.make(photo, frame, plan, SaveFormat.PDF, out).single()
        assertEquals("ID photos A4.pdf", file.fileName.toString())
        val pdf = Files.readString(file, Charsets.ISO_8859_1)
        assertTrue("/MediaBox [0 0 595.28 841.89]" in pdf)
        assertEquals(2, Regex("/Subtype /Image").findAll(pdf).count(), "one picture for each size")
        // 2 inches are 144 points; 3.5 x 4.5 cm are 99.21 x 127.56.
        assertEquals(4, Regex("""\n?q 144\.00 0 0 144\.00 """).findAll(pdf).count())
        assertEquals(2, Regex("""q 99\.21 0 0 127\.56 """).findAll(pdf).count())
        assertEquals("ID photos A4 (1).pdf", SheetMaker.make(photo, frame, plan, SaveFormat.PDF, out).single().fileName.toString().replace("(2)", "(1)"), "nothing is replaced")
    }

    @Test
    fun aJpgIsTheWholeSheetAt300DotsPerInch() {
        val plan = SheetPlan(PhotoPaper.R4, false, mapOf(PhotoSize.TWO to 2))
        val file = SheetMaker.make(photo, frame, plan, SaveFormat.JPG, out).single()
        assertEquals("ID photos 4R.jpg", file.fileName.toString())
        val picture = ImageIO.read(file.toFile())
        assertEquals(setOf(1200, 1800), setOf(picture.width, picture.height))
        val bytes = Files.readAllBytes(file)
        assertEquals(listOf(1, 300 shr 8, 300 and 0xFF), listOf(bytes[13].toInt(), bytes[14].toInt(), bytes[15].toInt() and 0xFF), "says its resolution")
        // White border, then the light wall behind the person, with a grey line around it.
        assertEquals(255, picture.getRGB(20, 20) and 0xFF)
        val inside = picture.getRGB(71 + 40, 71 + 40)
        assertTrue((inside and 0xFF) in 190..245, Integer.toHexString(inside))
        assertTrue((0 until 12).any { (picture.getRGB(65 + it, 300) and 0xFF) < 175 }, "a line to cut along")
        // The face is in the middle of the photo.
        val skin = java.awt.Color(picture.getRGB(71 + 300, 71 + 330))
        assertTrue(skin.red > skin.blue + 40, "$skin")
    }

    @Test
    fun severalSheetsGetAFolderOfTheirOwn() {
        val plan = SheetPlan(PhotoPaper.R4, false, mapOf(PhotoSize.TWO to 6))
        val files = SheetMaker.make(photo, frame, plan, SaveFormat.JPG, out)
        assertEquals(plan.sheets().size, files.size)
        assertTrue(files.size > 1)
        assertEquals("ID photos 4R", files[0].parent.fileName.toString())
        assertEquals(listOf("ID photos 4R_1.jpg", "ID photos 4R_2.jpg"), files.take(2).map { it.fileName.toString() })
    }

    @Test
    fun aTurnedPhotoIsCutOutTheRightWayUp() {
        // Lying on its side, as some cameras save it; turned once to the right it stands.
        val upright = MadeUpPerson.portrait(720, 1280, head = 500.0)
        val lying = java.awt.image.BufferedImage(1280, 720, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 1280) for (x in 0 until 720) lying.setRGB(y, 719 - x, upright.getRGB(x, y))
        val file = root.resolve("lying.png").also { ImageIO.write(lying, "png", it.toFile()) }
        val head = SheetMaker.cutOut(file, PhotoFrame.around(null, 720, 1280, turns = 1))
        val expected = SheetMaker.cutOut(root.resolve("upright.png").also { ImageIO.write(upright, "png", it.toFile()) }, PhotoFrame.around(null, 720, 1280, turns = 0))
        assertEquals(expected.width, head.width)
        var off = 0L
        for (i in head.pixels.indices) off += kotlin.math.abs((head.pixels[i] and 0xFF) - (expected.pixels[i] and 0xFF))
        assertTrue(off / head.pixels.size < 3, "differs by ${off / head.pixels.size}")
    }

    @Test
    fun problemsLeaveNothingBehind() {
        assertFailsWith<IOException> { SheetMaker.make(photo, frame, SheetPlan(counts = emptyMap()), SaveFormat.PDF, out) }
        val broken = root.resolve("broken.jpg").also { Files.write(it, "no picture".toByteArray()) }
        assertFailsWith<IOException> { SheetMaker.make(broken, frame, SheetPlan(), SaveFormat.PDF, out) }
        assertTrue(!Files.exists(out) || Files.list(out).use { it.count() } == 0L)
    }
}
