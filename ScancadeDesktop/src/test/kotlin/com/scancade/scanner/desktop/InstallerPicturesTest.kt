package com.scancade.scanner.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.image.BufferedImage

/**
 * Draws the installer's pictures, in the sizes Inno Setup shows at each Windows scale, so that the pixels stay
 * square: build/screens/installer-*.png. Copies are kept in src/main/packaging for the installer to use.
 */
class InstallerPicturesTest {

    private fun logo(factor: Int): BufferedImage {
        val size = AppIcon.GRID * factor
        return BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            .apply { setRGB(0, 0, size, size, AppIcon.scale(AppIcon.framed(), AppIcon.GRID, factor), 0, size) }
    }

    /** The logo at the top right of every page, clear around it. */
    @Test
    fun logos() {
        for (size in listOf(58, 77, 97, 124, 159)) {
            val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val logo = logo((size * 0.86f / AppIcon.GRID).toInt()) // some room around it
            val at = (size - logo.width) / 2
            image.createGraphics().apply { drawImage(logo, at, at, null) }.dispose()
            assertEquals("clear around the logo", 0, image.getRGB(0, 0))
            ScreenRender.save(image, "installer-logo-$size")
        }
    }

    /** The night scene beside the last page. */
    @Test
    fun panels() {
        val art = logo(1).toComposeImageBitmap()
        for ((width, height) in listOf(202 to 386, 269 to 515, 336 to 643, 403 to 772, 534 to 1022)) {
            val image = ScreenRender.render(width / 202f, widthDp = 203, heightDp = 388) {
                ScancadeTheme {
                    Box(Modifier.fillMaxSize()) {
                        ScanScene()
                        Column(Modifier.align(Alignment.TopCenter).padding(top = 44.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                            Image(art, null, Modifier.size(96.dp), filterQuality = FilterQuality.None)
                            Text(
                                "SCANCADE",
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 28.sp, lineHeight = 30.sp, shadow = Shadow(Px.Night, Offset(4f, 4f), blurRadius = 0.1f)),
                            )
                        }
                    }
                }
            }.getSubimage(0, 0, width, height)
            ScreenRender.save(image, "installer-panel-$width")
        }
    }
}
