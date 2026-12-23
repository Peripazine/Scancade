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
import com.scancade.scanner.ui.pixel.ScanScene
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.image.BufferedImage

/** Draws the picture at the top of the README, with the logo and the name: build/screens/readme-banner.png. */
class ReadmeBannerTest {

    @Test
    fun banner() {
        val logo = BufferedImage(AppIcon.GRID, AppIcon.GRID, BufferedImage.TYPE_INT_ARGB)
            .apply { setRGB(0, 0, AppIcon.GRID, AppIcon.GRID, AppIcon.framed(), 0, AppIcon.GRID) }.toComposeImageBitmap()
        val image = ScreenRender.render(2f, widthDp = 720, heightDp = 200) {
            ScancadeTheme {
                Box(Modifier.fillMaxSize()) {
                    ScanScene()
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
        assertEquals(1440 to 400, image.width to image.height)
        ScreenRender.save(image, "readme-banner")
    }
}
