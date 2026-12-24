package com.scancade.scanner.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scancade.scanner.desktop.ui.AppIcon
import com.scancade.scanner.ui.pixel.Px
import com.scancade.scanner.ui.pixel.SCAN_STEPS
import com.scancade.scanner.ui.pixel.SCAN_STEP_MS
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File

/**
 * Draws the moving picture at the top of the README: the logo, the name, and the light going down the page and
 * back up as it does in the apps. build/screens/readme-banner.gif goes to docs/images/banner.gif.
 */
class ReadmeBannerTest {

    @Test
    fun banner() {
        // On its way back up, the light is at the same places again.
        val down = List(SCAN_STEPS / 2) { draw(it) }
        assertEquals(1440 to 400, down[0].width to down[0].height)
        val frames = down + down.reversed()
        val gif = Gif.of(frames, SCAN_STEP_MS)
        val back = Gif.read(gif)
        assertEquals(frames.size, back.size)
        frames.zip(back).forEachIndexed { i, (drawn, read) -> assertTrue("picture $i has every pixel as it was drawn", same(drawn, read)) }
        assertTrue("${gif.size} bytes", gif.size < 400_000)
        System.getProperty("scancade.screens")?.let { File(it, "readme-banner.gif").apply { parentFile.mkdirs() }.writeBytes(gif) }
    }

    private fun same(a: BufferedImage, b: BufferedImage): Boolean {
        for (y in 0 until a.height) for (x in 0 until a.width) if ((a.getRGB(x, y) xor b.getRGB(x, y)) and 0xFFFFFF != 0) return false
        return true
    }

    private fun draw(step: Int): BufferedImage {
        val logo = BufferedImage(AppIcon.GRID, AppIcon.GRID, BufferedImage.TYPE_INT_ARGB)
            .apply { setRGB(0, 0, AppIcon.GRID, AppIcon.GRID, AppIcon.framed(), 0, AppIcon.GRID) }.toComposeImageBitmap()
        return ScreenRender.render(2f, widthDp = 720, heightDp = 200) {
            ScancadeTheme {
                Box(Modifier.fillMaxSize()) {
                    ScanScene(stillAt = step)
                    Row(Modifier.align(Alignment.TopStart).padding(28.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                        Image(logo, null, Modifier.size(96.dp), filterQuality = FilterQuality.None)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val shadow = Shadow(Px.Night, Offset(8f, 8f), blurRadius = 0.1f)
                            Text("SCANCADE", style = MaterialTheme.typography.displaySmall.copy(fontSize = 56.sp, lineHeight = 58.sp, shadow = shadow))
                            Text(
                                "The private pocket document scanner",
                                Modifier.background(Px.Night.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                                color = Px.Yellow,
                            )
                        }
                    }
                }
            }
        }
    }
}
