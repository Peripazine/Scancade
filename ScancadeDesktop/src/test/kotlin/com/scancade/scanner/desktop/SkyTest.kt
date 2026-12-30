package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.ui.ReceiveActions
import com.scancade.scanner.desktop.ui.ReceiveScreen
import com.scancade.scanner.ui.theme.ScancadeTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Paths
import java.time.LocalDateTime

class SkyTest {

    /** The main screen at four times of the day, also in `build/screens/`. */
    @Test
    fun theMainScreenFollowsTheClock() {
        val hosts = listOf("192.168.1.20")
        val ready = Status.Ready(Pairing.random().qrPayload("SAMPLE-PC", hosts, 48613), hosts, 48613)
        val prefs = Prefs("SAMPLE-PC", Paths.get("C:\\Users\\Sample\\Downloads\\Scancade"), remember = true)
        val skies = listOf(7, 13, 18, 22).map { hour ->
            val picture = ScreenRender.render(1f, ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP, settled = { false }, settleMs = 1_500) {
                ScancadeTheme { ReceiveScreen(ready, Activity.Waiting, emptyList(), prefs, ReceiveActions(), LocalDateTime.of(2026, 12, 30, hour, 20)) }
            }
            ScreenRender.save(picture, "70-sky-$hour")
            picture.getRGB(picture.width * 3 / 4, picture.height / 6)
        }
        assertEquals("four different skies", 4, skies.toSet().size)
    }
}
