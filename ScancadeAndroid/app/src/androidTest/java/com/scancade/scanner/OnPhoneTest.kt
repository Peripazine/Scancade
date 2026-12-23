package com.scancade.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentEntity
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.ExportOptions
import com.scancade.scanner.export.ExportQuality
import com.scancade.scanner.imaging.BentPaper
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.FocusFixer
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.stepsOf
import com.scancade.scanner.ocr.OcrEngine
import com.scancade.scanner.reminders.ReminderScheduler
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.SensitiveType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * What only a real phone can show: Google's text recognition, and the speed and memory needed for a
 * 12-megapixel photo. Uses its own temporary files and never touches the saved scans.
 *
 * Don't run it with "connectedAndroidTest" on a phone with real scans: that removes the app, and the
 * scans with it. See the README for the safe way.
 */
@RunWith(AndroidJUnit4::class)
class OnPhoneTest {

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ScancadeApp
    private val folder = File(app.cacheDir, "phone-test").apply { mkdirs() }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private val receipt = listOf(
        "GOLDEN BAKERY" to "", "123 Rizal Ave., Manila" to "", "OFFICIAL RECEIPT" to "", "Date: 12/18/2026" to "",
        "Pandesal" to "50.00", "Ensaymada" to "120.00", "SUBTOTAL" to "170.00", "VAT 12%" to "20.40", "TOTAL" to "190.40",
        "CASH" to "500.00", "CHANGE" to "309.60", "Card 4111 1111 1111 1111" to "", "juan.cruz@example.com" to "", "Tel 0917 123 4567" to "",
    )

    /** A receipt at an angle on a wooden table, in warm light with a shadow over one side. A [curled] one dips along its top. */
    private fun photo(w: Int = 3000, h: Int = 4000, curled: Boolean = false): File {
        val paper = Bitmap.createBitmap(1500, 2200, Bitmap.Config.ARGB_8888)
        Canvas(paper).apply {
            drawColor(Color.rgb(238, 222, 192))
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 34, 30); textSize = 74f }
            receipt.forEachIndexed { i, (name, price) ->
                drawText(name, 110f, 190f + i * 140, ink)
                if (price.isNotEmpty()) drawText(price, 1390f - ink.measureText(price), 190f + i * 140, ink)
            }
        }
        if (curled) {
            val missing = Path().apply { moveTo(0f, 0f); quadTo(750f, 200f, 1500f, 0f); close() }
            Canvas(paper).drawPath(missing, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        }
        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.rgb(96, 68, 48))
            val corners = floatArrayOf(w * .17f, h * .11f, w * .86f, h * .14f, w * .90f, h * .90f, w * .10f, h * .87f)
            val tilt = Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, 1500f, 0f, 1500f, 2200f, 0f, 2200f), 0, corners, 0, 4) }
            drawBitmap(paper, tilt, Paint(Paint.FILTER_BITMAP_FLAG))
            val shadow = Paint().apply {
                shader = LinearGradient(w * .45f, 0f, w * .7f, h * .2f, Color.TRANSPARENT, Color.argb(110, 0, 0, 0), Shader.TileMode.CLAMP)
            }
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), shadow)
        }
        return File(folder, "photo.jpg").also { ImageProcessor.save(photo, it) }
    }

    private fun <T> timed(what: String, work: () -> T): T {
        val start = SystemClock.elapsedRealtime()
        return work().also { Log.i("OnPhoneTest", "$what: ${SystemClock.elapsedRealtime() - start} ms") }
    }

    @Test
    fun theTableAroundACurledPageIsHidden() {
        val photo = photo(curled = true)
        val corners = ImageProcessor.findPage(photo.path)
        val edges = timed("find table around the page") { ImageProcessor.findEdges(photo.path, corners) }!!
        val page = File(folder, "page.jpg")
        ImageProcessor.cutOut(photo.path, corners, page)
        val scanned = ImageProcessor.decode(page.path)
        val clean = timed("hide it, with Magic color") { ImageProcessor.applyFilter(scanned, PageFilter.MAGIC, edges) }
        for (x in listOf(0.3f, 0.5f, 0.7f)) {
            val at = (scanned.width * x).toInt()
            assertTrue("wood before", Color.blue(scanned.getPixel(at, 12)) < 90)
            assertTrue("white after", Color.blue(clean.getPixel(at, 12)) > 235)
        }
        assertTrue("also found without the photo", timed("find it on the page alone") { ImageProcessor.findEdges(page.path) } != null)
    }

    /** A made-up ID with round corners on a pale sheet, lying on its side and a little askew. */
    private fun cardPhoto(w: Int = 3000, h: Int = 4000): File {
        val (cw, ch) = 1712f to 1080f
        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.rgb(222, 212, 192))
            translate(w / 2f, h / 2f)
            rotate(97f)
            translate(-cw / 2, -ch / 2)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            fun box(colour: Int, l: Float, t: Float, r: Float, b: Float, round: Float = 0f) = drawRoundRect(l, t, r, b, round, round, paint.apply { color = colour })
            box(Color.rgb(90, 80, 70), 10f, 10f, cw + 10, ch + 10, 64f)
            box(Color.rgb(214, 222, 226), 0f, 0f, cw, ch, 64f)
            box(Color.rgb(90, 110, 150), 90f, 380f, 480f, 880f)
            box(Color.rgb(232, 175, 175), 1200f, 500f, cw, 800f)
            paint.color = Color.rgb(35, 35, 45)
            listOf("REPUBLIC OF SAMPLES", "Sample Identification Card", "0000-1111-2222-3333", "Last Name", "SAMPLE", "Given Names", "JUAN TEST", "Date of Birth", "JANUARY 1, 2000")
                .forEachIndexed { i, line -> drawText(line, 620f, 120f + i * 105, paint.apply { textSize = if (i % 2 == 0) 62f else 44f }) }
        }
        return File(folder, "card.jpg").also { ImageProcessor.save(photo, it) }
    }

    @Test
    fun aCrookedCardOnItsSideComesOutStraightAndUpright() = runBlocking<Unit> {
        val photo = cardPhoto()
        val corners = timed("find card") { ImageProcessor.findPage(photo.path) }
        val (w, h) = corners.flatSize(3000, 4000)
        assertEquals("the shape of a card, whichever way it lies: $w x $h", 1712f / 1080, maxOf(w, h).toFloat() / minOf(w, h), 0.03f)
        val reader = OcrEngine()
        val turns = timed("see which way up it goes") { runBlocking { reader.quarterTurns(ImageProcessor.flatten(photo.path, corners, 2000)) } }
        val upright = corners.turned(turns)
        val page = File(folder, "page.jpg")
        ImageProcessor.cutOut(photo.path, upright, page)
        val text = reader.recognizeFile(page.path)
        Log.i("OnPhoneTest", "card: $w x $h, $turns turns, ${text.replace("\n", " | ")}")
        val flat = ImageProcessor.sizeOf(page.path)!!
        assertTrue("wider than tall: $flat", flat.first > flat.second)
        assertEquals("upright", 0, reader.quarterTurns(ImageProcessor.decode(page.path, 2000)))
        assertTrue(text, "JANUARY1,2000" in text.replace(" ", "") && text.indexOf("REPUBLIC") in 0 until text.indexOf("SAMPLE", 15))
        val edges = timed("find its round corners") { ImageProcessor.findEdges(photo.path, upright) }
        val clean = ImageProcessor.applyFilter(ImageProcessor.decode(page.path), PageFilter.MAGIC, edges)
        for ((x, y) in listOf(6 to 6, clean.width - 7 to 6, clean.width - 7 to clean.height - 7, 6 to clean.height - 7)) {
            assertTrue("corner at $x, $y is clean", Color.blue(clean.getPixel(x, y)) > 225)
        }
    }

    @Test
    fun aBentPageComesOutFlatWithItsRealProportions() = runBlocking<Unit> {
        val photo = Pictures.photoOf(BentPaper(), File(folder, "bent.jpg"), 3000, 4000)
        val corners = timed("find bent page") { ImageProcessor.findPage(photo.path) }
        val shape = timed("see how it is bent") { ImageProcessor.shapeOf(photo.path, corners) }
        assertTrue("bent", shape.bend != null)
        val page = File(folder, "page.jpg")
        timed("cut it out flat") { ImageProcessor.cutOut(photo.path, shape, page) }
        val flat = ImageProcessor.decode(page.path)
        Log.i("OnPhoneTest", "flattened: ${flat.width} x ${flat.height}")
        assertEquals("A4", 1.4142f, flat.height / flat.width.toFloat(), 0.01f)
        // The foot of the first line of text is as high on the left of the page as in its middle and on the right.
        val heights = listOf(0.13f, 0.45f, 0.72f).map { across ->
            val columns = (flat.width * across).toInt() until (flat.width * (across + 0.06f)).toInt()
            (flat.height * 0.145f).toInt().let { top -> (top until top + flat.height / 12).filter { y -> columns.count { Color.green(flat.getPixel(it, y)) < 110 } > columns.count() / 12 }.first() }
        }
        Log.i("OnPhoneTest", "first line at $heights")
        assertTrue("level: $heights", heights.max() - heights.min() < flat.height * 0.006f)
        val text = OcrEngine().recognizeFile(page.path)
        assertEquals(text, 28, Regex("visitors bring their own tools").findAll(text).count())
    }

    @Test
    fun aPageSavedBentCanBeFlattenedLaterInGoodTime() = runBlocking<Unit> {
        val photo = Pictures.photoOf(BentPaper(), File(folder, "bent.jpg"), 3000, 4000)
        val saved = File(folder, "saved.jpg")
        ImageProcessor.cutOut(photo.path, ImageProcessor.findPage(photo.path), saved)
        val (sw, sh) = ImageProcessor.sizeOf(saved.path)!!
        val start = SystemClock.elapsedRealtime()
        // What the Edit screen does on opening, then on Save.
        val shape = timed("see how the saved page is bent") { ImageProcessor.shapeOf(saved.path, Corners.WHOLE, earlier = true) }
        assertTrue("bent", shape.bend != null)
        timed("look for background around it") { ImageProcessor.findEdges(saved.path, shape, earlier = true) }
        val page = File(folder, "page.jpg")
        timed("cut it out flat") { ImageProcessor.cutOut(saved.path, shape, page) }
        val took = SystemClock.elapsedRealtime() - start
        val (w, h) = ImageProcessor.sizeOf(page.path)!!
        Log.i("OnPhoneTest", "flattened later: $sw x $sh to $w x $h in $took ms")
        assertEquals("as saved", sh / sw.toFloat(), h / w.toFloat(), 0.005f)
        assertTrue("$took ms", took < 8_000)
        val text = OcrEngine().recognizeFile(page.path)
        assertEquals(text, 28, Regex("visitors bring their own tools").findAll(text).count())
    }

    @Test
    fun aBlurryCardIsCorrectedQuickly() = runBlocking<Unit> {
        val reader = OcrEngine()
        suspend fun wordsRead(page: Bitmap): Int {
            val file = File(folder, "card.jpg")
            ImageProcessor.save(page, file)
            val read = reader.recognizeFile(file.path).uppercase()
            return listOf("SAMPLE", "JUAN", "TEST", "JANUARY", "2000", "0000-1111-2222").count { it in read }
        }
        fun uncorrected(photo: Bitmap, filter: PageFilter): Bitmap {
            val (w, h) = photo.width to photo.height
            val pixels = IntArray(w * h).also { photo.getPixels(it, 0, w, 0, 0, w, h) }
            stepsOf(filter, w, h) { y, row -> photo.getPixels(row, 0, w, 0, y, w, 1) }.filter { it !is FocusFixer }.forEach { it.cleanRows(pixels, 0, h) }
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
        // A photo that is a bit out of focus. With more than this, Magic color loses words whether it is corrected or not.
        for (radius in listOf(2f, 4f)) {
            val photo = Pictures.outOfFocus(Pictures.card(), radius)
            val (before, after) = wordsRead(photo) to wordsRead(ImageProcessor.applyFilter(photo, PageFilter.MAGIC))
            Log.i("OnPhoneTest", "card out of focus by $radius: $before of 6 words read, $after after Magic color")
            assertTrue("out of focus by $radius: $before words, then $after", after >= before)
        }
        // Where the correction helps most: thin grey letters that would vanish in black and white.
        val photo = Pictures.outOfFocus(Pictures.card(), 4f)
        val (without, with) = wordsRead(uncorrected(photo, PageFilter.BLACK_WHITE)) to wordsRead(ImageProcessor.applyFilter(photo, PageFilter.BLACK_WHITE))
        Log.i("OnPhoneTest", "card out of focus by 4, black and white: $without of 6 words read uncorrected, $with corrected")
        assertTrue("$without words, then $with", with > without)
        // As large as a card photographed from close by.
        val large = Bitmap.createScaledBitmap(Pictures.outOfFocus(Pictures.card(), 1.8f), 3600, 2272, true)
        assertTrue("seen as blurry", ImageProcessor.isBlurry(large))
        val start = SystemClock.elapsedRealtime()
        timed("Magic color on a blurry card of 3600 x 2272") { ImageProcessor.applyFilter(large, PageFilter.MAGIC) }
        assertTrue("quick enough", SystemClock.elapsedRealtime() - start < 8_000)
    }

    @Test
    fun notesOnAScreenAreAsReadableWithEveryFilter() = runBlocking<Unit> {
        val reader = OcrEngine()
        val real = Pictures.LESSON.split(" ").associateWith { 22 }
        val worse = mutableListOf<String>()
        for (dark in listOf(false, true)) {
            val photo = Pictures.photoOfAScreen(dark)
            suspend fun wordsRead(filter: PageFilter): Float {
                val file = File(folder, "notes.jpg")
                ImageProcessor.save(ImageProcessor.applyFilter(photo, filter), file)
                val seen = Regex("[a-z]+").findAll(reader.recognizeFile(file.path).lowercase()).groupingBy { it.value }.eachCount()
                return real.entries.sumOf { minOf(it.value, seen[it.key] ?: 0) } / real.values.sum().toFloat()
            }
            val unfiltered = wordsRead(PageFilter.ORIGINAL)
            for (filter in PageFilter.entries - PageFilter.ORIGINAL - PageFilter.PIXEL_ART) {
                val share = wordsRead(filter)
                val result = "%s screen, %s: %.0f%% of the words read, %.0f%% without a filter".format(if (dark) "dark" else "light", filter, share * 100, unfiltered * 100)
                Log.i("OnPhoneTest", result)
                if (share < unfiltered - 0.05f) worse += result
            }
        }
        assertTrue("$worse", worse.isEmpty())
    }

    private fun cutOutPage(): File {
        val photo = photo()
        val corners = timed("find page") { ImageProcessor.findPage(photo.path) }
        listOf(.17f to .11f, .86f to .14f, .90f to .90f, .10f to .87f).zip(corners.list).forEach { (at, found) ->
            assertEquals("corner across", at.first, found.x, 0.035f)
            assertEquals("corner down", at.second, found.y, 0.035f)
        }
        val page = File(folder, "page.jpg")
        timed("cut out page") { ImageProcessor.cutOut(photo.path, corners, page) }
        return page
    }

    @Test
    fun readsAReceiptInAShadow() = runBlocking<Unit> {
        val page = cutOutPage()
        val (w, h) = ImageProcessor.sizeOf(page.path)!!
        assertTrue("$w x $h", w > 2100 && h > 2900)
        val text = OcrEngine().recognizeFile(page.path)
        Log.i("OnPhoneTest", "read: ${text.replace("\n", " | ")}")
        val insights = DocAnalyzer.analyze(text, today = LocalDate.of(2026, 12, 19))
        assertEquals(text, DocCategory.RECEIPT, insights.category)
        assertEquals(text, 190.40, insights.total!!.amount, 0.001)
        assertEquals(text, LocalDate.of(2026, 12, 18), insights.mainDate)
        assertEquals(text, "Golden Bakery", insights.merchant)
    }

    @Test
    fun everyFilterHandlesAFullSizePage() {
        val page = ImageProcessor.decode(cutOutPage().path)
        for (filter in PageFilter.entries) {
            val out = timed("$filter at ${page.width} x ${page.height}") { ImageProcessor.applyFilter(page, filter) }
            assertEquals(page.width to page.height, out.width to out.height)
            if (out !== page) out.recycle()
        }
    }

    @Test
    fun hiddenInfoCannotBeReadFromTheCopy() = runBlocking<Unit> {
        val page = cutOutPage()
        val entity = PageEntity(id = 1, documentId = 1, position = 0, originalPath = page.path, imagePath = page.path)
        val document = DocumentEntity(id = 1, title = "Phone test")
        for (quality in ExportQuality.entries) {
            val copy = app.container.exporter.export(
                document, listOf(entity), ExportOptions(format = ExportFormat.JPEG, quality = quality, redact = SensitiveType.entries.toSet()),
            )
            val text = OcrEngine().recognizeFile(copy.files.single().path)
            copy.delete()
            Log.i("OnPhoneTest", "copy: ${text.replace("\n", " | ")}")
            assertEquals(3, copy.redactedCount)
            assertTrue(text, "TOTAL" in text && "190.40" in text)
            for (secret in listOf("4111", "1111", "juan", "example", "0917", "4567")) assertFalse("$secret in $text", secret in text)
        }
    }

    /** Not a check but a measurement: what the scan screens do with a 12-megapixel photo, one step after the other. */
    @Test
    fun howLongAScanTakes() {
        val photo = Pictures.photoOf(BentPaper(), File(folder, "bent.jpg"), 3000, 4000)
        val page = File(folder, "page.jpg")
        val out = File(folder, "out.jpg")
        val took = LinkedHashMap<String, MutableList<Long>>()
        fun <T> step(what: String, work: () -> T): T {
            val start = SystemClock.elapsedRealtimeNanos()
            return work().also { took.getOrPut(what) { mutableListOf() } += (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000 }
        }
        repeat(5) {
            step("show the photo") { ImageProcessor.flatten(photo.path, Corners.WHOLE, 1400) }
            val corners = step("find the page") { ImageProcessor.findPage(photo.path) }
            step("cut it out to read it") { ImageProcessor.flatten(photo.path, corners, 2000) }
            val shape = step("see how it is bent") { ImageProcessor.shapeOf(photo.path, corners) }
            val edges = step("look for the background") { ImageProcessor.findEdges(photo.path, shape) }
            val preview = step("cut out the preview") { ImageProcessor.flatten(photo.path, shape, 1400) }
            step("see if it is blurry") { ImageProcessor.isBlurry(preview) }
            step("filter the preview") { ImageProcessor.applyFilter(preview, PageFilter.MAGIC, edges) }
            step("cut out the page") { ImageProcessor.cutOut(photo.path, shape, page) }
            val whole = step("open it") { ImageProcessor.decode(page.path) }
            val clean = step("filter it") { ImageProcessor.applyFilter(whole, PageFilter.MAGIC, edges) }
            step("save it") { ImageProcessor.save(clean, out) }
            listOf(whole, clean, preview).forEach { it.recycle() }
        }
        for ((what, times) in took) Log.i("OnPhoneTest", "speed: $what: ${times.sorted()[times.size / 2]} ms of $times")
        Log.i("OnPhoneTest", "speed: altogether ${took.values.sumOf { it.sorted()[it.size / 2] }} ms")
        val whole = ImageProcessor.decode(page.path)
        for (filter in PageFilter.entries) {
            val times = List(3) {
                val start = SystemClock.elapsedRealtimeNanos()
                ImageProcessor.applyFilter(whole, filter).let { if (it !== whole) it.recycle() }
                (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
            }
            Log.i("OnPhoneTest", "speed: $filter at ${whole.width} x ${whole.height}: ${times.min()} ms of $times")
        }
    }

    /** With a number no saved reminder has, so it finds nothing to show and ends quietly. */
    @Test
    fun aReminderGoesOffByItself() {
        val id = 999_999_999L
        val work = WorkManager.getInstance(app)
        val start = SystemClock.elapsedRealtime()
        ReminderScheduler(app).schedule(ReminderEntity(id = id, documentId = 0, title = "Test", message = "Test", triggerAt = System.currentTimeMillis() + 5_000))
        var state: WorkInfo.State?
        do {
            Thread.sleep(250)
            state = work.getWorkInfosForUniqueWork("reminder_$id").get().singleOrNull()?.state
        } while (state != WorkInfo.State.SUCCEEDED && SystemClock.elapsedRealtime() - start < 45_000)
        val took = SystemClock.elapsedRealtime() - start
        Log.i("OnPhoneTest", "reminder: $state after $took ms")
        assertEquals(WorkInfo.State.SUCCEEDED, state)
        assertTrue("not before its time: $took ms", took >= 5_000)
    }
}
