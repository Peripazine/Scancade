package com.scancade.scanner.ui.pixel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The art is typed by hand, so check that no row lost or gained a pixel. */
class SpriteTest {

    @Test
    fun iconsAreTwelveByTwelve() {
        assertTrue(PixelIcons.all.size > 25)
        PixelIcons.all.forEachIndexed { n, icon ->
            assertEquals("rows in icon $n", 12, icon.rows.size)
            icon.rows.forEachIndexed { y, row ->
                assertEquals("icon $n row $y: $row", 12, row.length)
                assertTrue("icon $n row $y: $row", row.all { it == '#' || it == '.' })
            }
        }
    }

    @Test
    fun artworkIsRectangularAndEveryColourIsKnown() {
        for (sprite in listOf(PixelArt.Robot, PixelArt.Page)) {
            sprite.rows.forEachIndexed { y, row -> assertEquals("row $y: $row", 16, row.length) }
            assertEquals(sprite.width * sprite.height, sprite.argb.size)
        }
    }
}
