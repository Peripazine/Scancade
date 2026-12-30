package com.scancade.scanner.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Draws a screen off-screen, exactly as the window would, and reads QR codes back from the pixels. */
object ScreenRender {

    /** The room inside the window when Scancade opens, in dp: [OpeningSize] without the frame. */
    const val WIDTH_DP = 1181
    const val HEIGHT_DP = 900

    @OptIn(ExperimentalComposeUiApi::class)
    fun render(
        density: Float = 1.5f,
        widthDp: Int = WIDTH_DP,
        heightDp: Int = HEIGHT_DP,
        /** Until this is true, keep drawing frames (and give background work time), up to [settleMs]. */
        settled: () -> Boolean = { true },
        settleMs: Long = 20_000,
        content: @Composable () -> Unit,
    ): BufferedImage {
        val scene = ImageComposeScene(
            width = (widthDp * density).toInt(),
            height = (heightDp * density).toInt(),
            density = Density(density),
            content = content,
        )
        try {
            scene.render(0)
            var time = 500_000_000L
            val until = System.currentTimeMillis() + settleMs
            while (!settled() && System.currentTimeMillis() < until) {
                Thread.sleep(100)
                scene.render(time)
                time += 100_000_000L
            }
            // Pictures made in the background are drawn a frame or two after they arrive.
            repeat(3) {
                Thread.sleep(50)
                scene.render(time)
                time += 100_000_000L
            }
            // A last frame, once layout and the first animations have settled.
            return scene.render(time + 500_000_000).toComposeImageBitmap().toAwtImage()
        } finally {
            scene.close()
        }
    }

    /** Where `gradlew test` keeps the pictures: build/screens. */
    fun save(image: BufferedImage, name: String): File? {
        val dir = System.getProperty("scancade.screens") ?: return null
        val file = File(dir, "$name.png")
        file.parentFile.mkdirs()
        ImageIO.write(image, "png", file)
        return file
    }

    /**
     * Reads the QR code as a phone camera would: pointed at the code, so it fills much of the view.
     * (Across the whole window, the small QR-shaped icon beside "Scan to send" can distract ZXing.)
     * About 3 in 100 codes can't be read when they are seen perfectly straight. No camera sees them so, and turned a
     * little they are all read.
     */
    fun readQr(image: BufferedImage): String {
        val side = (minOf(image.width, image.height) * 0.55).toInt()
        val step = side / 4
        val views = sequence {
            yield(image)
            for (degrees in listOf(0.0, 4.0, -7.0, 11.0)) {
                for (y in 0..(image.height - side) step step) for (x in 0..(image.width - side) step step) {
                    yield(turned(image.getSubimage(x, y, side, side), degrees))
                }
            }
        }
        var last: Exception? = null
        for (view in views) {
            try {
                return decode(view)
            } catch (e: com.google.zxing.NotFoundException) {
                last = e
            }
        }
        throw AssertionError("no QR code found", last)
    }

    private fun turned(image: BufferedImage, degrees: Double): BufferedImage {
        if (degrees == 0.0) return image
        val turned = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        val canvas = turned.createGraphics()
        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        canvas.rotate(Math.toRadians(degrees), image.width / 2.0, image.height / 2.0)
        canvas.drawImage(image, 0, 0, null)
        canvas.dispose()
        return turned
    }

    private fun decode(image: BufferedImage): String {
        val pixels = IntArray(image.width * image.height)
        image.getRGB(0, 0, image.width, image.height, pixels, 0, image.width)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels)))
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        return MultiFormatReader().decode(bitmap, hints).text
    }
}
