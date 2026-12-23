package com.scancade.scanner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What different phones get to choose from. */
class PhotoQualityTest {

    private fun offered(vararg sizes: Pair<Int, Int>) = PhotoChoice.from(sizes.map { (w, h) -> PictureSize(w, h) })
    private fun List<PhotoChoice>.labels() = map { it.label }

    @Test
    fun aPhoneWith12Megapixels() {
        val choices = offered(320 to 240, 640 to 480, 960 to 720, 1440 to 1080, 1920 to 1440, 1920 to 1080, 3648 to 2736, 3840 to 2160, 4000 to 3000, 4032 to 3024, 4080 to 3060)
        assertEquals(listOf("HD · 1.6 MP", "FHD · 2.8 MP", "4K · 12 MP"), choices.labels())
        assertEquals("the largest that is as good as the same", PictureSize(4080, 3060), choices.last().size)
    }

    @Test
    fun aPhoneWith50Megapixels() {
        val choices = offered(8160 to 6120, 4080 to 3060, 1920 to 1440, 1280 to 960)
        assertEquals(listOf("HD · 1.2 MP", "FHD · 2.8 MP", "4K · 12 MP", "Max · 50 MP"), choices.labels())
        assertEquals("not without being asked", "4K · 12 MP", choices.pick(PhotoQuality.USUAL)!!.label)
        assertEquals(listOf(false, false, false, true), choices.map { it.size.isHuge })
    }

    @Test
    fun photosThatWouldOnlyBeSlowAreNotOffered() {
        assertEquals(listOf("4K · 12 MP", "Max · 50 MP"), offered(16320 to 12240, 12000 to 9000, 8160 to 6120, 4080 to 3060).labels())
    }

    @Test
    fun simplePhonesHaveFewerChoices() {
        val eight = offered(3264 to 2448, 2048 to 1536, 1600 to 1200, 1280 to 960, 640 to 480)
        assertEquals(listOf("HD · 1.2 MP", "FHD · 3.1 MP", "Max · 8 MP"), eight.labels())
        val five = offered(2592 to 1944, 1280 to 960)
        assertEquals(listOf("HD · 1.2 MP", "Max · 5 MP"), five.labels())
        for (phone in listOf(eight, five)) assertEquals("the usual one is the best it has", phone.last(), phone.pick(PhotoQuality.USUAL))
        assertEquals(listOf("Max · 0.3 MP"), offered(640 to 480, 320 to 240).labels())
    }

    @Test
    fun aNameIsNeverUsedTwiceForTheSameSize() {
        assertEquals(listOf("4K · 12 MP"), offered(4080 to 3060, 640 to 480).labels())
        assertEquals(listOf("4K · 12 MP"), offered(4080 to 3060, 4080 to 3060).labels())
    }

    @Test
    fun whatIsNotThereIsReplacedByTheNextLargerOne() {
        val choices = offered(4080 to 3060, 1920 to 1440)
        assertEquals("FHD · 2.8 MP", choices.pick(PhotoQuality.HD)!!.label)
        assertEquals("4K · 12 MP", choices.pick(PhotoQuality.MAX)!!.label)
        val gap = offered(8160 to 6120, 1920 to 1440)
        assertEquals(listOf("FHD · 2.8 MP", "Max · 50 MP"), gap.labels())
        assertEquals("never the slow one by itself", "FHD · 2.8 MP", gap.pick(PhotoQuality.USUAL)!!.label)
        assertEquals("Max · 50 MP", gap.pick(PhotoQuality.MAX)!!.label)
    }

    /** Then CameraX decides by itself, and the picker isn't shown. */
    @Test
    fun aCameraWithoutUsualSizesHasNoChoice() {
        assertEquals(emptyList<PhotoChoice>(), offered(1920 to 1080, 0 to 0))
        assertNull(offered().pick(PhotoQuality.HD))
    }
}
