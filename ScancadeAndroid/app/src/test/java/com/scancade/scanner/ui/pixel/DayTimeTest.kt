package com.scancade.scanner.ui.pixel

import android.graphics.Color
import androidx.compose.ui.test.hasContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.ui.ScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

@RunWith(AndroidJUnit4::class)
class DayTimeTest : ScreenTest() {

    @Test
    fun everyHourHasItsSky() {
        val skies = (0..23).map(DayTime::at)
        assertEquals(DayTime.entries.toSet(), skies.toSet())
        assertEquals(listOf(DayTime.NIGHT, DayTime.MORNING, DayTime.MORNING, DayTime.DAY, DayTime.DAY, DayTime.EVENING, DayTime.EVENING, DayTime.NIGHT), listOf(4, 5, 9, 10, 16, 17, 18, 19).map(DayTime::at))
        assertEquals(listOf("Good evening", "Good morning", "Good morning", "Good afternoon", "Good afternoon", "Good evening"), listOf(4, 5, 11, 12, 17, 18).map(::greetingAt))
    }

    /** Reports, the README and the installer show the scene too, and always at night. */
    @Test
    fun nothingChangesWhereNoTimeIsGiven() {
        assertEquals(968963448, PixelArt.scenery(130, 57).pixels.contentHashCode())
        assertEquals(336266645, PixelArt.scenery(210, 59).pixels.contentHashCode())
    }

    @Test
    fun whiteWordsCanBeReadInFrontOfEverySky() {
        for (time in DayTime.entries) for ((w, h) in listOf(96 to 57, 130 to 57, 210 to 59)) {
            val scene = PixelArt.scenery(w, h, time = time)
            assertTrue("nothing is left out", scene.pixels.all { it ushr 24 == 0xFF })
            val behind = (h / 4 until h * 7 / 10).flatMap { y -> (2 until w * 4 / 10).map { x -> 1.05 / (Color.luminance(scene.pixels[y * w + x]) + 0.05) } }
            assertTrue("$time $w: ${behind.average()}", behind.average() > 4.5)
            // Stars and the mountains' edge are thin, and the words have a dark shadow.
            assertTrue("$time $w", behind.count { it < 3 } < behind.size * 0.12)
        }
    }

    @Test
    fun anySizeCanBeDrawn() {
        for (time in DayTime.entries) for ((w, h) in listOf(1 to 1, 3 to 40, 40 to 3, 400 to 20)) assertEquals(w * h, PixelArt.scenery(w, h, time = time).pixels.size)
    }

    @Test
    fun theHomeScreenFollowsTheClock() {
        // The greeting is there at once, the picture when it is known which scans there are.
        fun waitForTheSky(greeting: String) {
            waitFor(greeting)
            waitFor("No scans yet")
            waitUntil("the robot is there") { ui.onAllNodes(hasContentDescription("Cade, Scancade's robot")).fetchSemanticsNodes().size == 1 }
            ui.waitForIdle()
        }
        fun middleOfTheSky(): Int = picture().let { it.getPixel(it.width / 2, ui.onNode(hasContentDescription("Cade, Scancade's robot")).fetchSemanticsNode().boundsInRoot.top.toInt() - 60) }
        waitForTheSky("Good evening")
        val seen = mutableListOf<Int>()
        for ((hour, greeting) in listOf(7 to "Good morning", 13 to "Good afternoon", 17 to "Good afternoon", 22 to "Good evening")) {
            app.hour = hour
            // They come back to it from another screen, or from another app.
            tap("Settings")
            waitFor("Manage signatures")
            tap("Back")
            waitForTheSky(greeting)
            shot("sky-$hour")
            seen += middleOfTheSky()
        }
        assertEquals("four different skies", 4, seen.toSet().size)
        app.hour = 7
        ui.activityRule.scenario.recreate()
        waitForTheSky("Good morning")
        assertNotEquals(seen.last(), middleOfTheSky())
    }

    @Test
    fun smallPhonesShowItToo() {
        for ((screen, letters) in listOf("w320dp-h480dp-port" to 1f, "w320dp-h568dp-port" to 1.5f, "w640dp-h360dp-land" to 1f)) {
            RuntimeEnvironment.setQualifiers("+$screen")
            RuntimeEnvironment.setFontScale(letters)
            for (hour in listOf(8, 12, 18)) {
                app.hour = hour
                ui.activityRule.scenario.recreate()
                waitFor(greetingAt(hour))
                waitFor("Ready\nto scan?")
                shot("sky-${screen.substringBefore("dp-h").drop(1)}-$hour")
            }
        }
    }
}
