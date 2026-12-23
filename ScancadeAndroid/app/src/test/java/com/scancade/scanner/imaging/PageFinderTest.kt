package com.scancade.scanner.imaging

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Whether cards and pages come out straight, on photos of 720 x 960. */
class PageFinderTest {

    private val w = 720
    private val h = 960

    private val wood = rgb(140, 95, 65)
    private val cream = rgb(225, 210, 180)
    private val white = rgb(236, 236, 236)
    private val blue = rgb(50, 80, 140)

    private fun rgb(r: Int, g: Int, b: Int) = colour(r.toFloat(), g.toFloat(), b.toFloat())

    /** Something [wide] x [tall], turned by [degrees] in the middle of the photo. [look] gives its colour at a place on it, or null for a hole. */
    private class Thing(val wide: Float, val tall: Float, val degrees: Double, val look: (Float, Float) -> Int?)

    private fun photo(table: Int, thing: Thing, cloth: ((Float, Float) -> Int)? = null): IntArray {
        val c = cos(Math.toRadians(thing.degrees)).toFloat()
        val s = sin(Math.toRadians(thing.degrees)).toFloat()
        fun at(x: Float, y: Float): Int? {
            val (dx, dy) = x - w / 2f to y - h / 2f
            val px = dx * c + dy * s + thing.wide / 2
            val py = -dx * s + dy * c + thing.tall / 2
            return if (px < 0 || py < 0 || px >= thing.wide || py >= thing.tall) null else thing.look(px, py)
        }
        val random = Random(7)
        return IntArray(w * h) { i ->
            val (x, y) = (i % w).toFloat() to (i / w).toFloat()
            val colour = at(x, y) ?: if (at(x - 3, y - 3) != null) rgb(60, 50, 45) else cloth?.invoke(x, y) ?: table
            // Light that falls off to the bottom, and a little noise.
            val k = 0.95f - 0.2f * y / h
            val noise = random.nextInt(13) - 6
            rgb(
                (((colour shr 16) and 255) * k + noise).toInt().coerceIn(0, 255),
                (((colour shr 8) and 255) * k + noise).toInt().coerceIn(0, 255),
                ((colour and 255) * k + noise).toInt().coerceIn(0, 255),
            )
        }
    }

    /** An ID with round corners and pictures in several pale colours, some of them up to its edge. */
    private fun card(degrees: Double, wide: Float = 500f): Thing {
        val tall = wide * 54 / 85.6f
        val r = wide * 3.18f / 85.6f
        return Thing(wide, tall, degrees) { x, y ->
            val cx = x.coerceIn(r, wide - r)
            val cy = y.coerceIn(r, tall - r)
            when {
                hypot(x - cx, y - cy) > r -> null
                x in wide * .06f..wide * .28f && y in tall * .35f..tall * .8f -> rgb(90, 110, 150)
                x in wide * .4f..wide * .8f && (y / tall * 12).toInt() % 2 == 0 && (x / 5).toInt() % 3 > 0 -> rgb(45, 45, 55)
                y > tall * .55f && x > wide * .6f -> rgb(232, 175, 175)
                y > tall * .7f -> rgb(175, 195, 228)
                else -> rgb(214, 222, 226)
            }
        }
    }

    /** The corners lie within [percent] % of the longest side, and no side leans by more than [degrees]. */
    private fun assertFound(name: String, thing: Thing, table: Int, percent: Double = 1.0, degrees: Double = 0.6) =
        check(name, PageFinder.find(photo(table, thing), w, h), thing, percent, degrees)

    private fun check(name: String, found: Corners?, thing: Thing, percent: Double = 1.0, degrees: Double = 0.6) {
        assertNotNull("$name: not found", found)
        val t = Math.toRadians(thing.degrees)
        val truth = listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (a, b) ->
            val (x, y) = a * thing.wide / 2 to b * thing.tall / 2
            w / 2 + x * cos(t) - y * sin(t) to h / 2 + x * sin(t) + y * cos(t)
        }
        val corners = found!!.list.map { it.x.toDouble() * w to it.y.toDouble() * h }
        // Which of them comes first is up to the finder.
        val first = (0..3).minBy { k -> hypot(corners[k].first - truth[0].first, corners[k].second - truth[0].second) }
        val placed = List(4) { corners[(it + first) % 4] }
        val size = maxOf(thing.wide, thing.tall)
        for (i in 0..3) {
            val off = hypot(placed[i].first - truth[i].first, placed[i].second - truth[i].second) / size * 100
            assertTrue("$name: corner $i is off by $off %", off < percent)
            fun lean(p: List<Pair<Double, Double>>) = atan2(p[(i + 1) % 4].second - p[i].second, p[(i + 1) % 4].first - p[i].first)
            val apart = abs(lean(placed) - lean(truth)).let { if (it > PI) 2 * PI - it else it } * 180 / PI
            assertTrue("$name: side $i leans by $apart degrees", apart < degrees)
        }
    }

    @Test
    fun cardsComeOutStraightAtAnyAngle() {
        for (degrees in listOf(0.0, 5.0, -12.0, 27.0, 43.0, 90.0)) for (table in listOf(wood, blue)) assertFound("card at $degrees", card(degrees), table)
    }

    @Test
    fun findsAPaleCardOnAPaleBackground() {
        for (table in listOf(cream, white)) for (degrees in listOf(0.0, -8.0, 17.0)) assertFound("card at $degrees", card(degrees), table)
    }

    @Test
    fun findsACardThatIsSmallInThePhoto() = assertFound("small card", card(4.0, wide = 290f), wood)

    @Test
    fun findsWhitePaperOnAWhiteSheet() {
        val page = Thing(480f, 680f, 3.0) { x, y -> if (x in 50f..350f && y > 60 && y % 24 < 8 && x % 9 < 6) rgb(50, 50, 55) else rgb(252, 252, 252) }
        assertFound("white page", page, white)
    }

    /** Something patterned under the page, partly as light as the page itself: a shape could run on into it. */
    @Test
    fun aPalePageOnPatternedClothKeepsItsCorners() {
        val page = Thing(400f, 560f, 5.0) { x, y -> if (x in 40f..160f && y in 330f..520f) rgb(170, 140, 85) else rgb(172, 188, 172) }
        val pale = rgb(166, 166, 168)
        val cloth = listOf(rgb(75, 95, 92), rgb(100, 120, 155), rgb(60, 125, 65), pale)
        for (seed in 1..6) {
            val pixels = photo(pale, page) { x, y -> cloth[((x + y * .6f + seed * 37) / 210).toInt() * 3 % 4 xor (((x - y * .8f + 900 + seed * 61) / 260).toInt() % 4)] }
            check("page on cloth $seed", PageFinder.find(pixels, w, h), page, percent = 1.5, degrees = 1.0)
            check("the same live, $seed", PageFinder.follow(pixels, w, h, before = null), page, percent = 2.5, degrees = 1.5)
        }
    }

    /** Several times a second there is less time to look, but the page has to be found all the same. */
    @Test
    fun theLiveViewFindsTheSame() {
        for (degrees in listOf(0.0, -12.0, 27.0)) for (table in listOf(wood, blue, cream)) {
            check("card at $degrees", PageFinder.follow(photo(table, card(degrees)), w, h, before = null), card(degrees), percent = 1.5, degrees = 1.0)
        }
    }

    @Test
    fun whereThePageWasIsOnlyAHint() {
        val card = card(5.0)
        val pixels = photo(wood, card)
        val elsewhere = Corners.of(listOf(Spot(.05f, .05f), Spot(.4f, .05f), Spot(.4f, .3f), Spot(.05f, .3f)))
        check("a wrong hint", PageFinder.follow(pixels, w, h, elsewhere), card)
        val found = PageFinder.find(pixels, w, h)!!
        for (quarters in 0..3) {
            val again = PageFinder.find(pixels, w, h, found.turned(quarters))
            check("its own corners", again, card)
            assertTrue("the page begins at the top left, whatever the hint begins with", abs(again!!.topLeft.x - found.topLeft.x) < .02f && abs(again.topLeft.y - found.topLeft.y) < .02f)
        }
    }

    @Test
    fun keepsTheWholeOfACurledReceipt() {
        val receipt = Thing(320f, 760f, -4.0) { x, y ->
            val bent = 34 * sin(PI * x / 320)
            when {
                y < bent || y > 760 - bent -> null
                x in 30f..250f && y in 80f..680f && y % 24 < 8 && x % 9 < 6 -> rgb(50, 50, 55)
                else -> rgb(250, 250, 248)
            }
        }
        for (table in listOf(wood, blue, rgb(40, 40, 42))) assertFound("curled receipt", receipt, table, percent = 2.0, degrees = 1.5)
    }
}