package com.scancade.scanner.desktop

import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Point2D
import java.awt.geom.QuadCurve2D
import java.awt.image.BufferedImage

/** A drawn person, nobody real, looking into the camera in front of a light wall. */
object MadeUpPerson {

    /** The head is [head] pixels tall, from the crown to the chin, and its eyes are around [x], [y], 0.27 heads apart. */
    fun portrait(width: Int = 1280, height: Int = 720, x: Double = width / 2.0, y: Double = height * 0.42, head: Double = height * 0.5): BufferedImage =
        BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().run {
                setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                paint = GradientPaint(0f, 0f, Color(224, 230, 236), 0f, height.toFloat(), Color(200, 208, 216))
                fillRect(0, 0, width, height)
                translate(x, y)
                scale(head / 200, head / 200)
                person()
                dispose()
            }
        }

    private fun oval(cx: Double, cy: Double, w: Double, h: Double) = Ellipse2D.Double(cx - w / 2, cy - h / 2, w, h)

    /** The eyes are at 0 and 54 apart, in a head that is 200 tall. */
    private fun Graphics2D.person() {
        val skin = Color(226, 178, 146)
        val shade = Color(188, 136, 106)
        val hair = Color(38, 28, 24)
        color = hair; fill(oval(0.0, -18.0, 172.0, 186.0))
        color = Color(38, 66, 110); fill(oval(0.0, 205.0, 330.0, 190.0))
        color = shade; fillRect(-32, 70, 64, 56)
        color = Color(240, 240, 240); fill(shape(-40, 112, 0, 156, 40, 112, 56, 128, 0, 186, -56, 128))
        color = skin; fill(oval(-72.0, 6.0, 20.0, 40.0)); fill(oval(72.0, 6.0, 20.0, 40.0))
        paint = RadialGradientPaint(Point2D.Double(0.0, 4.0), 104f, floatArrayOf(0f, 0.72f, 1f), arrayOf(Color(236, 192, 160), skin, shade))
        fill(oval(0.0, 6.0, 142.0, 186.0))
        // Shadows in the sockets, below the nose and below the lips.
        color = Color(150, 100, 76, 90)
        for (place in listOf(oval(-27.0, -4.0, 44.0, 26.0), oval(27.0, -4.0, 44.0, 26.0), oval(0.0, 40.0, 38.0, 10.0), oval(0.0, 72.0, 34.0, 8.0))) fill(place)
        color = hair
        fill(Path2D.Double().apply { moveTo(-72.0, -20.0); quadTo(-62.0, -88.0, 0.0, -90.0); quadTo(62.0, -88.0, 72.0, -20.0); quadTo(48.0, -62.0, 8.0, -58.0); quadTo(-44.0, -58.0, -72.0, -20.0); closePath() })
        for (side in listOf(-1.0, 1.0)) {
            color = Color(248, 246, 242); fill(oval(27 * side, 0.0, 30.0, 14.0))
            color = Color(60, 38, 24); fill(oval(27 * side, 0.0, 14.0, 14.0))
            color = Color(10, 8, 8); fill(oval(27 * side, 0.0, 7.0, 7.0))
            color = Color.WHITE; fill(oval(27 * side + 2, -2.5, 3.0, 3.0))
            stroke = BasicStroke(3f); color = Color(60, 40, 32); draw(QuadCurve2D.Double(11 * side, 1.0, 27 * side, -13.0, 43 * side, 1.0))
            stroke = BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); color = Color(46, 32, 26); draw(QuadCurve2D.Double(10 * side, -17.0, 28 * side, -26.0, 46 * side, -15.0))
            color = Color(120, 70, 52); fill(oval(7 * side, 36.0, 7.0, 5.0))
        }
        color = Color(244, 206, 178, 150); fill(oval(0.0, 18.0, 10.0, 40.0))
        color = Color(176, 82, 76); fill(oval(0.0, 58.0, 46.0, 13.0))
        stroke = BasicStroke(2f); color = Color(110, 44, 42); draw(QuadCurve2D.Double(-23.0, 57.0, 0.0, 62.0, 23.0, 57.0))
    }

    private fun shape(vararg at: Int) = Path2D.Double().apply {
        for (i in at.indices step 2) if (i == 0) moveTo(at[0].toDouble(), at[1].toDouble()) else lineTo(at[i].toDouble(), at[i + 1].toDouble())
        closePath()
    }
}
