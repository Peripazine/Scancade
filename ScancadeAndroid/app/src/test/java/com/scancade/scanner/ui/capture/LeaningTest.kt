package com.scancade.scanner.ui.capture

import com.scancade.scanner.imaging.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class LeaningTest {
    private val random = Random(5)
    private val leaning = Leaning()
    private var now = 1000L

    /** The phone turned to the left by so many degrees and raised by so many, for so many milliseconds, in a hand that isn't quite still. */
    private fun hold(left: Int, raised: Int, time: Int = 1000, shaking: Float = 0.4f) = repeat(time / 60) {
        val (a, b) = left * PI / 180 to raised * PI / 180
        fun shake() = random.nextGaussian().toFloat() * shaking
        leaning.feel((9.81 * sin(b) * sin(a)).toFloat() + shake(), (9.81 * sin(b) * cos(a)).toFloat() + shake(), (9.81 * cos(b)).toFloat() + shake(), now)
        now += 60
    }

    @Test
    fun tellsAllFourWaysToHoldIt() {
        for ((degrees, quarters) in listOf(0 to 0, 90 to 1, 180 to 2, 270 to 3, 0 to 0, 270 to 3, 90 to 1)) {
            hold(degrees, 80)
            assertEquals("turned by $degrees", quarters, leaning.quarters)
            assertFalse(leaning.isFlat)
        }
    }

    @Test
    fun knowsNothingOnATable() {
        hold(90, 6, 4000)
        assertNull(leaning.quarters)
        assertTrue(leaning.isFlat)
    }

    @Test
    fun staysAsItWasAboveATable() {
        hold(90, 60)
        for (lean in listOf(0, 90, 180, 270, 45)) {
            hold(lean, 20, 3000, shaking = 1.2f)
            assertEquals("leaning to $lean", 1, leaning.quarters)
            assertTrue(leaning.isFlat)
        }
        // Its upper end hangs down a little, as it does when somebody looks over it.
        hold(270, 45, 3000)
        assertEquals(1, leaning.quarters)
        hold(270, 75)
        assertEquals("but not when it really is turned", 3, leaning.quarters)
    }

    @Test
    fun doesNotJumpToAndFroHalfway() {
        hold(0, 70)
        for (degrees in listOf(40, 50, 45, 52, 38)) hold(degrees, 70, 600)
        assertEquals(0, leaning.quarters)
        hold(65, 70)
        assertEquals(1, leaning.quarters)
        for (degrees in listOf(50, 40, 45, 38)) hold(degrees, 70, 600)
        assertEquals(1, leaning.quarters)
        hold(25, 70)
        assertEquals(0, leaning.quarters)
        // A swing that is over at once is none.
        hold(90, 70, 180)
        hold(0, 70)
        assertEquals(0, leaning.quarters)
    }

    @Test
    fun whatSomebodySaidCountsUntilThePhoneIsRaised() {
        val phone = HeldPhone()
        phone.show(0)
        fun lie(left: Int, raised: Int, time: Int) = repeat(time / 60) {
            val (a, b) = left * PI / 180 to raised * PI / 180
            phone.feel((9.81 * sin(b) * sin(a)).toFloat(), (9.81 * sin(b) * cos(a)).toFloat(), (9.81 * cos(b)).toFloat(), now)
            now += 60
        }
        lie(0, 5, 600)
        assertTrue(phone.isFlat)
        assertEquals(0, phone.turn)
        assertFalse(phone.isKnown)
        phone.lieDown()
        assertEquals(1, phone.turn)
        phone.turnByHand()
        phone.turnByHand()
        assertEquals(3, phone.turn)
        lie(0, 40, 2000)
        assertEquals("a little isn't enough", 3, phone.turn)
        lie(0, 75, 1000)
        assertEquals(0, phone.turn)
        // Photos that have to fit together stay as they are.
        phone.isFixed = true
        lie(90, 75, 1000)
        assertEquals(0, phone.turn)
        phone.isFixed = false
        lie(90, 75, 100)
        assertEquals(1, phone.turn)
        // A tablet's screen turns with it.
        phone.show(1)
        assertEquals(0, phone.turn)
    }

    @Test
    fun placesAreFoundOnTheScreen() {
        val phone = HeldPhone()
        // The upper left corner of what somebody sees who has turned the phone to the left is at the screen's upper right.
        for ((quarters, x, y) in listOf(Triple(0, 0.1f, 0.2f), Triple(1, 0.8f, 0.1f), Triple(2, 0.9f, 0.8f), Triple(3, 0.2f, 0.9f))) {
            while (phone.turn != quarters) phone.turnByHand()
            val spot = phone.onScreen(Spot(0.1f, 0.2f))
            assertEquals(x, spot.x, 1e-6f)
            assertEquals(y, spot.y, 1e-6f)
        }
    }
}
