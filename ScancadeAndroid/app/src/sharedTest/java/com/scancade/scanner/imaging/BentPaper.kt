package com.scancade.scanner.imaging

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A sheet of A4 (1000 x 1414) on a table that arches up by [arch] in the middle, photographed from above
 * with the phone tilted by [pitch] degrees and turned by [roll]. Tells where each place of it is in the photo.
 */
class BentPaper(private val arch: Double = 70.0, pitch: Double = 25.0, roll: Double = 3.0) {

    private val tilt = Math.toRadians(pitch)
    private val turn = Math.toRadians(roll)

    private fun across(u: Double): Double {
        var x = 0.0
        for (i in 0 until 60) {
            val slope = arch * PI / 1000 * cos(PI * u * (i + 0.5) / 60)
            x += sqrt(1 - slope * slope) * u * 1000 / 60
        }
        return x
    }

    private val half = across(1.0) / 2

    /** As shares of a photo of 3 x 4, taken with a focal length of [FOCAL] times its width. */
    fun place(u: Double, v: Double): Spot {
        val z = arch * sin(PI * u)
        val (x0, y0) = across(u) - half to v * 1414 - 707
        val (x, y) = x0 * cos(turn) - y0 * sin(turn) to x0 * sin(turn) + y0 * cos(turn)
        val depth = 1700 - (y * sin(tilt) + z * cos(tilt))
        return Spot((0.5 + FOCAL * x / depth).toFloat(), (0.5 + FOCAL * 0.75 * (y * cos(tilt) - z * sin(tilt)) / depth).toFloat())
    }

    val corners get() = Corners.of(listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 0.0 to 1.0).map { (u, v) -> place(u, v) })

    companion object {
        const val FOCAL = 0.92
    }
}