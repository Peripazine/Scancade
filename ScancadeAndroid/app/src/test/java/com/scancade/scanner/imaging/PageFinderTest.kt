package com.scancade.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    /** Its top or bottom isn't a straight line then, but the corners are where they were. */
    @Test
    fun findsTheCornersOfAPageWithOneCurledEnd() {
        for (ends in listOf(48 to 0, 0 to 48, 30 to 30)) {
            val page = Thing(480f, 680f, 3.0) { x, y ->
                val bent = sin(PI * x / 480)
                when {
                    y < ends.first * bent || y > 680 - ends.second * bent -> null
                    x in 60f..400f && y in 90f..600f && y % 24 < 8 && x % 9 < 6 -> rgb(50, 50, 55)
                    else -> rgb(248, 248, 245)
                }
            }
            for (table in listOf(wood, blue, rgb(110, 120, 110))) assertFound("page curled by $ends", page, table, percent = 2.0, degrees = 1.5)
        }
    }

    /** The banner is another colour than the rest of the page, but belongs to it. */
    @Test
    fun aColouredBannerIsPartOfThePage() {
        val page = Thing(460f, 660f, -6.0) { x, y ->
            when {
                y < 120 -> rgb(40, 70, 150)
                x in 50f..380f && y > 170 && y < 600 && y % 24 < 8 && x % 9 < 6 -> rgb(50, 50, 55)
                else -> rgb(246, 246, 244)
            }
        }
        for (table in listOf(wood, cream, rgb(110, 120, 110))) assertFound("page with a banner", page, table)
    }

    /** Held too close, the page goes on beyond the photo: it ends at the photo's own rim then, and nothing of it is trimmed. */
    @Test
    fun aPageThatRunsOffThePhotoEndsAtItsRim() {
        val page = Thing(520f, 1300f, 0.0) { x, y -> if (x in 50f..420f && y > 330 && y % 24 < 8 && x % 9 < 6) rgb(50, 50, 55) else rgb(248, 248, 246) }
        // Its upper part is covered, so that it has an edge at the top.
        for (table in listOf(wood, blue)) {
            val (all, empty) = photo(table, page) to photo(table, Thing(1f, 1f, 0.0) { _, _ -> null })
            val pixels = IntArray(w * h) { i -> if (i / w < 200) empty[i] else all[i] }
            for ((how, found) in listOf("photo" to PageFinder.find(pixels, w, h), "live" to PageFinder.follow(pixels, w, h, before = null))) {
                assertNotNull("$how: not found", found)
                val corners = found!!.list
                assertEquals(how, 1f, corners[2].y, 0f)
                assertEquals(how, 1f, corners[3].y, 0f)
                assertEquals(how, 200f, corners[0].y * h, 6f)
                assertEquals(how, 200f, corners[1].y * h, 6f)
                assertEquals(how, 100f, corners[3].x * w, 6f)
                assertEquals(how, 620f, corners[2].x * w, 6f)
            }
        }
    }

    /** Tiles and planks have straight lines and corners as well. */
    @Test
    fun anEmptyTableIsNoPage() {
        val nothing = Thing(1f, 1f, 0.0) { _, _ -> null }
        val tables = listOf<Pair<String, (Float, Float) -> Int>>(
            "tiles" to { x, y -> if ((x + y * .1f) % 230 < 6 || (y - x * .1f + 100) % 230 < 6) rgb(150, 145, 140) else rgb(205, 200, 192) },
            "planks" to { x, y -> if ((x + y * .05f) % 120 < 4) rgb(90, 60, 40) else rgb(145 + (x / 120).toInt() % 3 * 8, 98, 66) },
            "stripes" to { x, y -> if ((x + y * .3f) % 90 < 45) rgb(190, 60, 60) else rgb(235, 230, 225) },
        )
        for ((name, look) in tables) {
            val pixels = photo(wood, nothing, look)
            assertNull(name, PageFinder.find(pixels, w, h))
            assertNull("$name, live", PageFinder.follow(pixels, w, h, before = null))
        }
    }

    /** Whatever is in the photo, and however small or narrow it is: a shape or none, but never an error. */
    @Test
    fun copesWithAnyPhoto() {
        val random = Random(11)
        val sizes = listOf(1 to 1, 2 to 3, 9 to 9, 1 to 400, 400 to 2, 12 to 700, 960 to 31, 97 to 130, 240 to 240)
        for ((wide, tall) in sizes) for (kind in 0..3) {
            val pixels = IntArray(wide * tall) { i ->
                when (kind) {
                    0 -> random.nextInt() or (0xFF shl 24)
                    1 -> if (i % wide > wide / 3 && i / wide > tall / 3) rgb(250, 250, 250) else rgb(20, 20, 20)
                    2 -> if ((i % wide / 5 + i / wide / 5) % 2 == 0) rgb(255, 255, 255) else rgb(0, 0, 0)
                    else -> rgb(128, 128, 128)
                }
            }
            val before = Corners.of(listOf(Spot(0f, 0f), Spot(1f, 0f), Spot(1f, 1f), Spot(0f, 1f)))
            for (found in listOf(PageFinder.find(pixels, wide, tall), PageFinder.follow(pixels, wide, tall, before))) {
                found?.list?.forEach { assertTrue("$wide x $tall, $kind: $it", it.x in 0f..1f && it.y in 0f..1f) }
            }
        }
    }
}