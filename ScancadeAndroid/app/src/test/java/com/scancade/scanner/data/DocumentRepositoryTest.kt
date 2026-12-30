package com.scancade.scanner.data

import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.Pictures
import com.scancade.scanner.TestApp
import com.scancade.scanner.imaging.BentPaper
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.imaging.Pixels
import com.scancade.scanner.imaging.Spot
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.sign.PlacedMark
import com.scancade.scanner.smart.DateEdits
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.NamingLanguage
import com.scancade.scanner.smart.PageText
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.abs

/** The real database and files, with a stand-in for text recognition and alarms. */
@RunWith(AndroidJUnit4::class)
class DocumentRepositoryTest {

    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val repository = app.container.repository
    private val dao = app.container.database.dao()

    private fun scanned(w: Int = 800, h: Int = 1100, filter: PageFilter? = null) =
        ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), w, h)), filter)

    private fun broken() = ScannedPage(Uri.fromFile(app.container.files.newCameraFile().apply { writeText("not a picture") }))

    private suspend fun textRead() = withTimeout(20_000) { repository.processing.first { it.isEmpty() } }

    private fun filesOf(id: Long) = File(app.filesDir, "docs/$id").listFiles().orEmpty().map { it.path }.toSet()

    private val receipt = listOf("GOLDEN BAKERY", "OFFICIAL RECEIPT", "Date: 12/18/2026", "TOTAL 190.40", "CASH 500.00")

    @Test
    fun savesPagesAtFullSizeAndNamesTheDocument() = runBlocking<Unit> {
        app.reader.lines = receipt
        val pages = listOf(scanned(2252, 3374), scanned(filter = PageFilter.INVERT))
        val id = repository.createFromScan(pages)
        textRead()

        val saved = repository.getPages(id)
        assertEquals(listOf(0, 1), saved.map { it.position })
        assertEquals("the usual filter, and the chosen one", listOf(PageFilter.MAGIC, PageFilter.INVERT), saved.map { it.filterEnum })
        for (path in listOf(saved[0].originalPath, saved[0].imagePath)) assertEquals(2252 to 3374, ImageProcessor.sizeOf(path))
        assertEquals(saved.flatMap { listOf(it.originalPath, it.imagePath) }.toSet(), filesOf(id))
        assertTrue("no copies left behind", pages.none { File(it.uri.path!!).exists() })

        val doc = repository.getDocument(id)!!
        assertEquals("Receipt · Golden Bakery · 18 Dec 2026", doc.title)
        assertEquals(DocCategory.RECEIPT, doc.categoryEnum)
        assertEquals(190.40, doc.totalAmount!!, 0.001)
    }

    @Test
    fun oneBadPageDoesNotLoseTheOthers() = runBlocking<Unit> {
        val error = runCatching { repository.createFromScan(listOf(scanned(), broken(), scanned())) }.exceptionOrNull()
        assertTrue("$error", error is ImportException && error.message!!.startsWith("Only 2 of 3 pages were saved."))
        val doc = repository.observeLibrary("").first().single()
        assertEquals(2, doc.pageCount)
        textRead()
    }

    @Test
    fun nothingIsLeftOfAScanThatFailedCompletely() = runBlocking<Unit> {
        assertTrue(runCatching { repository.createFromScan(listOf(broken())) }.isFailure)
        assertTrue(repository.observeLibrary("").first().isEmpty())
        assertTrue(File(app.filesDir, "docs").listFiles().orEmpty().isEmpty())
    }

    /** An update closes the app: it has to wait for this. */
    @Test
    fun knowsWhenEverythingIsSaved() = runBlocking<Unit> {
        withTimeout(1_000) { repository.allSaved() }
        val pages = List(5) { scanned(1600, 2200) }
        val screen = async(kotlinx.coroutines.Dispatchers.Default) { repository.createFromScan(pages) }
        while (dao.getUnreadPages().isEmpty()) delay(5)
        screen.cancelAndJoin()
        withTimeout(30_000) { repository.allSaved() }
        assertEquals(List(5) { PageFilter.MAGIC }, repository.getPages(1).map { it.filterEnum })
        runCatching { repository.createFromScan(listOf(broken())) }
        withTimeout(1_000) { repository.allSaved() }
        textRead()
    }

    @Test
    fun leavingTheScreenDoesNotStopSaving() = runBlocking<Unit> {
        val pages = List(6) { scanned(1600, 2200) }
        val screen = async(kotlinx.coroutines.Dispatchers.Default) { repository.createFromScan(pages) }
        while (dao.getUnreadPages().isEmpty()) delay(5)
        screen.cancelAndJoin()
        withTimeout(20_000) { while (repository.observeLibrary("").first().single().pageCount < 6) delay(20) }
        withTimeout(30_000) { while (repository.getPages(1).any { it.filterEnum != PageFilter.MAGIC }) delay(50) }
        textRead()
    }

    @Test
    fun rotatingAndFilteringKeepEveryPixelAndLeaveNoOldFiles() = runBlocking<Unit> {
        val id = repository.createFromScan(listOf(scanned(1500, 2100)))
        val pageId = repository.getPages(id).single().id
        repository.rotate(pageId)
        repeat(3) { repository.rotate(pageId) }
        repository.setFilter(pageId, PageFilter.ORIGINAL)
        repository.setFilter(pageId, PageFilter.SHARPEN)
        textRead()
        val page = repository.getPages(id).single()
        assertEquals(1500 to 2100, ImageProcessor.sizeOf(page.imagePath))
        assertEquals(setOf(page.originalPath, page.imagePath), filesOf(id))
    }

    @Test
    fun aNewNameIsNeverOverwritten() = runBlocking<Unit> {
        app.reader.lines = receipt
        val id = repository.createFromScan(listOf(scanned()))
        repository.rename(id, "  Lunch  ")
        textRead()
        repository.addPages(id, listOf(scanned()))
        textRead()
        assertEquals("Lunch", repository.getDocument(id)!!.title)
    }

    /** Also those from before there was a name for it: they are saved the same way. */
    @Test
    fun aScanIsUnrecognizedUntilItsTypeIsKnown() = runBlocking<Unit> {
        app.reader.lines = listOf("Bring the blue folder")
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        assertEquals(DocCategory.UNKNOWN, repository.getDocument(id)!!.categoryEnum)
        assertEquals("as earlier versions saved it", "OTHER", repository.getDocument(id)!!.category)
        app.reader.lines = receipt
        repository.addPages(id, listOf(scanned()))
        textRead()
        assertEquals(DocCategory.RECEIPT, repository.getDocument(id)!!.categoryEnum)

        app.reader.lines = emptyList()
        val blank = repository.createFromScan(listOf(scanned()))
        textRead()
        assertEquals(DocCategory.UNKNOWN, repository.getDocument(blank)!!.categoryEnum)
        repository.setCategory(blank, DocCategory.OTHER)
        assertEquals("called a document by the user", DocCategory.OTHER, repository.getDocument(blank)!!.categoryEnum)
    }

    @Test
    fun totalsFollowThePagesAndTheType() = runBlocking<Unit> {
        val id = repository.createFromScan(listOf(scanned(), scanned()))
        textRead()
        val (first, second) = repository.getPages(id)
        dao.setPageText(first.id, "Some notes about lunch", null)
        dao.setPageText(second.id, receipt.joinToString("\n"), null)

        repository.setCategory(id, DocCategory.RECEIPT)
        assertEquals(190.40, repository.getDocument(id)!!.totalAmount!!, 0.001)
        repository.setCategory(id, DocCategory.OTHER)
        assertEquals("the user's choice stays", DocCategory.OTHER, repository.getDocument(id)!!.categoryEnum)

        repository.addPages(id, listOf(scanned()))
        textRead()
        assertEquals("also after more pages", DocCategory.OTHER, repository.getDocument(id)!!.categoryEnum)
        repository.deletePage(repository.getPages(id).last().id)

        repository.deletePage(second.id)
        assertNull("its page is gone", repository.getDocument(id)!!.totalAmount)
        repository.deletePage(first.id)
        assertTrue(filesOf(id).isEmpty())
    }

    @Test
    fun movesPages() = runBlocking<Unit> {
        val id = repository.createFromScan(List(3) { scanned(200, 300) })
        val (a, b, c) = repository.getPages(id).map { it.id }
        repository.movePage(a, 1)
        repository.movePage(c, 1)
        assertEquals(listOf(b, a, c), repository.getPages(id).map { it.id })
        textRead()
    }

    @Test
    fun remindersAreSetOnceAndGoWithTheDocument() = runBlocking<Unit> {
        val id = repository.createFromScan(listOf(scanned(200, 300)))
        val time = System.currentTimeMillis() + 100_000
        assertTrue(repository.addReminder(id, "Bill", "Due", time))
        assertFalse(repository.addReminder(id, "Bill", "Due", time))
        assertEquals(1, app.alarms.set.size)
        textRead()

        app.alarms.set.clear()
        repository.resume().join()
        assertEquals("set again after a move to a new phone", 1, app.alarms.set.size)

        repository.deleteDocument(id)
        assertTrue(app.alarms.set.isEmpty())
        assertTrue(repository.observeAllReminders().first().isEmpty())
        assertFalse(File(app.filesDir, "docs/$id").exists())
    }

    @Test
    fun readsTextThatWasInterruptedLastTime() = runBlocking<Unit> {
        val id = repository.createFromScan(listOf(scanned(200, 300)))
        textRead()
        val page = repository.getPages(id).single()
        dao.deletePage(page.id)
        dao.insertPage(page.copy(ocrText = null))
        app.reader.lines = receipt
        repository.resume().join()
        textRead()
        assertTrue(repository.getPages(id).single().ocrText!!.contains("GOLDEN BAKERY"))
    }

    @Test
    fun aPageThatCannotBeReadIsStillSaved() = runBlocking<Unit> {
        app.reader.fails = true
        val id = repository.createFromScan(listOf(scanned(200, 300)))
        textRead()
        assertEquals("", repository.getPages(id).single().ocrText)
    }

    @Test
    fun searchTakesSymbolsLiterally() = runBlocking<Unit> {
        app.reader.lines = listOf("Save 50% today", "file_name")
        repository.createFromScan(listOf(scanned(200, 300)))
        textRead()
        suspend fun hits(query: String) = repository.observeLibrary(query).first().size
        assertEquals(listOf(1, 1, 0, 0, 0), listOf(hits("50%"), hits("FILE_NAME"), hits("5%y"), hits("fileXname"), hits("\\")))
    }

    @Test
    fun cleansUpOldTemporaryFilesOnly() {
        val files = app.container.files
        val old = files.newCameraFile().apply { writeText("x"); setLastModified(System.currentTimeMillis() - 2 * 86_400_000L) }
        val recent = files.newCameraFile().apply { writeText("x") }
        files.purgeTemporary()
        assertFalse(old.exists())
        assertTrue(recent.exists())
    }

    @Test
    fun theTableCanBeHiddenAndShownAgain() = runBlocking<Unit> {
        val photo = Pictures.photo(File.createTempFile("photo", ".jpg"), curled = true)
        val cut = app.container.files.newCameraFile()
        val corners = ImageProcessor.findPage(photo.path)
        ImageProcessor.cutOut(photo.path, corners, cut)
        val edges = ImageProcessor.findEdges(photo.path, corners)!!
        val id = repository.createFromScan(listOf(ScannedPage(Uri.fromFile(cut), PageFilter.ORIGINAL, edges)))
        textRead()
        fun topMiddle(path: String) = ImageProcessor.decode(path).let { Color.red(it.getPixel(it.width / 2, 6)) }
        val clean = repository.getPages(id).single()
        assertEquals(edges.asText(), clean.edges)
        assertTrue("wood in the page as scanned", topMiddle(clean.originalPath) < 130)
        assertTrue("none in the page as shown", topMiddle(clean.imagePath) > 190)

        val asSaved = PageShape(Corners.WHOLE, null)
        repository.reshape(clean.id, asSaved, PageFilter.ORIGINAL, null)
        val plain = repository.getPages(id).single()
        assertNull(plain.edges)
        assertEquals("exactly the page as scanned", clean.originalPath, plain.originalPath)
        assertEquals(plain.originalPath, plain.imagePath)
        assertEquals(setOf(plain.originalPath), filesOf(id))

        // Found again on the page alone, as when it is edited later.
        val found = ImageProcessor.findEdges(plain.originalPath, asSaved, earlier = true)
        assertTrue("found on the page alone", found != null)
        repository.reshape(clean.id, asSaved, PageFilter.ORIGINAL, found)
        assertTrue("hidden again", topMiddle(repository.getPages(id).single().imagePath) > 190)
        repository.setFilter(clean.id, PageFilter.SHARPEN)
        repeat(4) { repository.rotate(clean.id) }
        textRead()
        val turned = repository.getPages(id).single()
        assertTrue("still hidden after a filter and a full turn", turned.edges != null && topMiddle(turned.imagePath) > 190)
        assertEquals(setOf(turned.originalPath, turned.imagePath), filesOf(id))
        photo.delete()
    }

    @Test
    fun aPageWithoutTableStaysAsItIs() = runBlocking<Unit> {
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        val before = repository.getPages(id)
        val page = before.single()
        assertNull(ImageProcessor.findEdges(page.originalPath, PageShape(Corners.WHOLE, null), earlier = true))
        repository.reshape(page.id, PageShape(Corners.WHOLE, null), page.filterEnum, null)
        assertEquals(before, repository.getPages(id))
    }

    @Test
    fun aSavedPageCanBeFlattenedAndCutAgain() = runBlocking<Unit> {
        val photo = Pictures.photoOf(BentPaper(), File.createTempFile("photo", ".jpg"))
        val cut = app.container.files.newCameraFile()
        ImageProcessor.cutOut(photo.path, ImageProcessor.findPage(photo.path), cut)
        val id = repository.createFromScan(listOf(ScannedPage(Uri.fromFile(cut), PageFilter.GRAYSCALE)))
        textRead()
        val saved = repository.getPages(id).single()
        app.reader.lines = receipt

        val (sw, sh) = ImageProcessor.sizeOf(saved.originalPath)!!
        val shape = ImageProcessor.shapeOf(saved.originalPath, Corners.WHOLE, earlier = true)
        assertTrue("bent", shape.bend != null)
        repository.reshape(saved.id, shape, PageFilter.GRAYSCALE, null)
        textRead()
        val flat = repository.getPages(id).single()
        val (w, h) = ImageProcessor.sizeOf(flat.originalPath)!!
        assertTrue("cut again", flat.originalPath != saved.originalPath)
        assertEquals("as saved", sh / sw.toFloat(), h / w.toFloat(), 0.005f)
        assertEquals(PageFilter.GRAYSCALE, flat.filterEnum)
        assertEquals("only the new page is left", setOf(flat.originalPath, flat.imagePath), filesOf(id))
        assertTrue("its text was read again", flat.ocrText!!.contains("GOLDEN BAKERY"))

        // The top half only, turned a quarter to the right.
        val top = Corners(Spot(0f, 0f), Spot(1f, 0f), Spot(1f, 0.5f), Spot(0f, 0.5f))
        repository.reshape(flat.id, PageShape(top.turned(), null), PageFilter.ORIGINAL, null)
        textRead()
        val half = repository.getPages(id).single()
        assertEquals(half.originalPath, half.imagePath)
        val (hw, hh) = ImageProcessor.sizeOf(half.originalPath)!!
        assertTrue("$hw x $hh from $w x $h", abs(hw - h / 2) < h * 0.03f && abs(hh - w) < w * 0.03f)
        assertEquals(setOf(half.originalPath), filesOf(id))
        photo.delete()
    }

    private fun ink(): File = File(app.container.files.newCameraFile().path.removeSuffix("jpg") + "png").apply {
        writeBytes(MarkShelf.png(Pixels(60, 30, IntArray(60 * 30) { 0xFF0000C0.toInt() })))
    }

    /** How blue a page is there. */
    private fun blueAt(page: PageEntity, x: Float, y: Float): Int {
        val picture = ImageProcessor.decode(page.imagePath, 800)
        return picture.getPixel((x * picture.width).toInt(), (y * picture.height).toInt()).let { Color.blue(it) - Color.red(it) }
    }

    @Test
    fun aNewPageCanBeSignedAlready() = runBlocking<Unit> {
        val picture = ink()
        val scan = scanned(1000, 1400)
        val id = repository.createFromScan(
            listOf(
                scan.copy(filter = PageFilter.ORIGINAL, marks = listOf(PlacedMark(picture.path, 0.7f, 0.9f, 0.3f, 0.5f))),
                scanned(1000, 1400).copy(filter = PageFilter.ORIGINAL),
            ),
        )
        textRead()
        val (first, second) = repository.getPages(id)
        assertTrue(blueAt(first, 0.7f, 0.9f) > 120)
        assertTrue(blueAt(first, 0.2f, 0.9f) < 40 && blueAt(second, 0.7f, 0.9f) < 40)
        assertNull(second.marks)
        assertFalse("the page has its own copy", picture.exists())
        val own = PlacedMark.read(first.marks).single()
        assertTrue("by its name alone", '/' !in own.file && File(app.container.files.folderOf(id), own.file).exists())

        // Cropped to its lower half, with the signature elsewhere and a second one.
        val another = ink()
        val lower = PageShape(Corners(Spot(0f, 0.5f), Spot(1f, 0.5f), Spot(1f, 1f), Spot(0f, 1f)), null)
        val now = listOf(repository.marksOf(first).single().copy(x = 0.2f, y = 0.5f), PlacedMark(another.path, 0.8f, 0.2f, 0.2f, 0.5f))
        repository.reshape(first.id, lower, PageFilter.ORIGINAL, null, null, now)
        textRead()
        val half = repository.getPages(id).first()
        assertTrue(blueAt(half, 0.2f, 0.5f) > 120 && blueAt(half, 0.8f, 0.2f) > 120)
        assertTrue("not where it was", blueAt(half, 0.7f, 0.8f) < 40)
        assertFalse(another.exists())
        assertEquals(2, filesOf(id).count { it.endsWith(".png") })

        // Without a word about them they stay on the paper, and an empty list takes them all off.
        repository.reshape(first.id, PageShape(Corners.WHOLE, null), PageFilter.GRAYSCALE, null)
        assertEquals(2, PlacedMark.read(repository.getPages(id).first().marks).size)
        repository.reshape(first.id, PageShape(Corners.WHOLE, null), PageFilter.ORIGINAL, null, null, emptyList())
        assertNull(repository.getPages(id).first().marks)
        assertEquals(0, filesOf(id).count { it.endsWith(".png") })
    }

    @Test
    fun nobodyIsToldThatAPageIsSignedWhenItIsNot() = runBlocking<Unit> {
        val gone = PlacedMark("${app.cacheDir}/camera/gone.png", 0.5f, 0.5f, 0.3f, 0.5f)
        val error = runCatching { repository.createFromScan(listOf(scanned(1000, 1400).copy(marks = listOf(gone)))) }.exceptionOrNull()
        assertTrue("$error", error!!.message!!.startsWith("The pages are saved, but not every signature is on them"))
        textRead()
        val doc = repository.observeLibrary("").first().single()
        assertNull(repository.getPages(doc.document.id).single().marks)
        assertEquals("no empty files", 0, filesOf(doc.document.id).count { it.endsWith(".png") })
    }

    @Test
    fun anUpdateReadsEarlierScansAgain() = runBlocking<Unit> {
        repository.resume().join()
        app.reader.lines = listOf("Name:", "OFFICIAL RECEIPT", "T0TAL")
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        app.reader.lines = receipt
        repository.resume().join()
        assertNull("not at every start", repository.getDocument(id)!!.totalAmount)
        app.container.settings.readingVersion = 1
        repository.resume().join()
        assertEquals("Receipt · Golden Bakery · 18 Dec 2026", repository.getDocument(id)!!.title)
        app.reader.fails = true
        app.container.settings.readingVersion = 1
        repository.resume().join()
        assertEquals("a failed attempt doesn't lose the text", 190.40, repository.getDocument(id)!!.totalAmount!!, 0.001)
    }

    @Test
    fun scansFromTheFirstVersionAreKept() = runBlocking<Unit> {
        app.openOrCreateDatabase("old.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `autoNamed` INTEGER NOT NULL, `docDate` INTEGER, `totalAmount` REAL, `currency` TEXT, `merchant` TEXT)")
            db.execSQL("CREATE TABLE `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `originalPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, `filter` TEXT NOT NULL, `ocrText` TEXT, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_pages_documentId` ON `pages` (`documentId`)")
            db.execSQL("CREATE TABLE `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_reminders_documentId` ON `reminders` (`documentId`)")
            db.execSQL("INSERT INTO documents VALUES (1, 'Lunch', 'RECEIPT', 5, 6, 0, NULL, 12.5, 'PHP', 'Cafe')")
            db.execSQL("INSERT INTO pages VALUES (3, 1, 0, '/a.jpg', '/b.jpg', 'MAGIC', 'TOTAL 12.50')")
            db.version = 1
        }
        val database = ScancadeDatabase.create(app, "old.db")
        assertEquals("Lunch" to false, database.dao().getDocument(1)!!.run { title to typeChosen })
        assertEquals(PageEntity(3, 1, 0, "/a.jpg", "/b.jpg", "MAGIC", "TOTAL 12.50", edges = null), database.dao().getPages(1).single())
        database.close()
    }

    @Test
    fun scansFromTheVersionBeforeAreKept() = runBlocking<Unit> {
        app.openOrCreateDatabase("before.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `autoNamed` INTEGER NOT NULL, `docDate` INTEGER, `totalAmount` REAL, `currency` TEXT, `merchant` TEXT)")
            db.execSQL("CREATE TABLE `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `originalPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, `filter` TEXT NOT NULL, `ocrText` TEXT, `edges` TEXT, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_pages_documentId` ON `pages` (`documentId`)")
            db.execSQL("CREATE TABLE `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_reminders_documentId` ON `reminders` (`documentId`)")
            db.execSQL("INSERT INTO documents VALUES (1, 'Lunch', 'RECEIPT', 5, 6, 0, 7, 12.5, 'PHP', 'Cafe')")
            db.execSQL("INSERT INTO pages VALUES (3, 1, 0, '/a.jpg', '/b.jpg', 'MAGIC', 'TOTAL 12.50', '0,1,2')")
            db.execSQL("INSERT INTO reminders VALUES (4, 1, 'Pay', 'Due', 99)")
            db.version = 2
        }
        val database = ScancadeDatabase.create(app, "before.db")
        assertEquals(DocumentEntity(1, "Lunch", "RECEIPT", 5, 6, false, 7, 12.5, "PHP", "Cafe"), database.dao().getDocument(1))
        assertEquals(PageEntity(3, 1, 0, "/a.jpg", "/b.jpg", "MAGIC", "TOTAL 12.50", edges = "0,1,2"), database.dao().getPages(1).single())
        assertEquals(ReminderEntity(4, 1, "Pay", "Due", 99), database.dao().getRemindersAfter(0).single())
        database.close()
    }

    @Test
    fun scansFromTheVersionWithoutCorrectionsAreKept() = runBlocking<Unit> {
        app.openOrCreateDatabase("third.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `autoNamed` INTEGER NOT NULL, `docDate` INTEGER, `totalAmount` REAL, `currency` TEXT, `merchant` TEXT, `typeChosen` INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `originalPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, `filter` TEXT NOT NULL, `ocrText` TEXT, `edges` TEXT, `ocrSure` TEXT, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_pages_documentId` ON `pages` (`documentId`)")
            db.execSQL("CREATE TABLE `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_reminders_documentId` ON `reminders` (`documentId`)")
            db.execSQL("INSERT INTO documents VALUES (1, 'Lunch', 'RECEIPT', 5, 6, 0, 7, 12.5, 'PHP', 'Cafe', 1)")
            db.execSQL("INSERT INTO pages VALUES (3, 1, 0, '/a.jpg', '/b.jpg', 'MAGIC', 'TOTAL 12.50', '0,1,2', '99')")
            db.execSQL("INSERT INTO reminders VALUES (4, 1, 'Pay', 'Due', 99)")
            db.version = 3
        }
        val database = ScancadeDatabase.create(app, "third.db")
        assertEquals(DocumentEntity(1, "Lunch", "RECEIPT", 5, 6, false, 7, 12.5, "PHP", "Cafe", typeChosen = true, corrected = false), database.dao().getDocument(1))
        assertEquals(PageEntity(3, 1, 0, "/a.jpg", "/b.jpg", "MAGIC", "TOTAL 12.50", ocrSure = "99", edges = "0,1,2"), database.dao().getPages(1).single())
        assertEquals(ReminderEntity(4, 1, "Pay", "Due", 99), database.dao().getRemindersAfter(0).single())
        database.close()
    }

    @Test
    fun scansFromTheVersionWithoutDateCorrectionsAreKept() = runBlocking<Unit> {
        app.openOrCreateDatabase("fourth.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `autoNamed` INTEGER NOT NULL, `docDate` INTEGER, `totalAmount` REAL, `currency` TEXT, `merchant` TEXT, `typeChosen` INTEGER NOT NULL DEFAULT 0, `corrected` INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `originalPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, `filter` TEXT NOT NULL, `ocrText` TEXT, `edges` TEXT, `ocrSure` TEXT, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_pages_documentId` ON `pages` (`documentId`)")
            db.execSQL("CREATE TABLE `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_reminders_documentId` ON `reminders` (`documentId`)")
            db.execSQL("INSERT INTO documents VALUES (1, 'Lunch', 'RECEIPT', 5, 6, 0, 7, 12.5, 'PHP', 'Cafe', 1, 1)")
            db.execSQL("INSERT INTO pages VALUES (3, 1, 0, '/a.jpg', '/b.jpg', 'MAGIC', 'TOTAL 12.50', '0,1,2', '99')")
            db.execSQL("INSERT INTO reminders VALUES (4, 1, 'Pay', 'Due', 99)")
            db.version = 4
        }
        val database = ScancadeDatabase.create(app, "fourth.db")
        assertEquals(DocumentEntity(1, "Lunch", "RECEIPT", 5, 6, false, 7, 12.5, "PHP", "Cafe", typeChosen = true, corrected = true), database.dao().getDocument(1))
        assertEquals(PageEntity(3, 1, 0, "/a.jpg", "/b.jpg", "MAGIC", "TOTAL 12.50", ocrSure = "99", edges = "0,1,2"), database.dao().getPages(1).single())
        assertEquals(ReminderEntity(4, 1, "Pay", "Due", 99), database.dao().getRemindersAfter(0).single())
        database.close()
    }

    @Test
    fun scansFromTheVersionWithoutLetterSizesAreKept() = runBlocking<Unit> {
        app.openOrCreateDatabase("fifth.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `autoNamed` INTEGER NOT NULL, `docDate` INTEGER, `totalAmount` REAL, `currency` TEXT, `merchant` TEXT, `typeChosen` INTEGER NOT NULL DEFAULT 0, `corrected` INTEGER NOT NULL DEFAULT 0, `dateEdits` TEXT)")
            db.execSQL("CREATE TABLE `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `originalPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, `filter` TEXT NOT NULL, `ocrText` TEXT, `edges` TEXT, `ocrSure` TEXT, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_pages_documentId` ON `pages` (`documentId`)")
            db.execSQL("CREATE TABLE `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_reminders_documentId` ON `reminders` (`documentId`)")
            db.execSQL("INSERT INTO documents VALUES (1, 'Lunch', 'RECEIPT', 5, 6, 0, 7, 12.5, 'PHP', 'Cafe', 1, 1, NULL)")
            db.execSQL("INSERT INTO pages VALUES (3, 1, 0, '/a.jpg', '/b.jpg', 'MAGIC', 'TOTAL 12.50', '0,1,2', '99')")
            db.execSQL("INSERT INTO reminders VALUES (4, 1, 'Pay', 'Due', 99)")
            db.version = 5
        }
        val database = ScancadeDatabase.create(app, "fifth.db")
        assertEquals(DocumentEntity(1, "Lunch", "RECEIPT", 5, 6, false, 7, 12.5, "PHP", "Cafe", typeChosen = true, corrected = true), database.dao().getDocument(1))
        assertEquals(PageEntity(3, 1, 0, "/a.jpg", "/b.jpg", "MAGIC", "TOTAL 12.50", ocrSure = "99", edges = "0,1,2"), database.dao().getPages(1).single())
        assertEquals(ReminderEntity(4, 1, "Pay", "Due", 99), database.dao().getRemindersAfter(0).single())
        database.close()
    }

    @Test
    fun scansFromTheVersionWithoutSignaturesAreKept() = runBlocking<Unit> {
        app.openOrCreateDatabase("sixth.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `autoNamed` INTEGER NOT NULL, `docDate` INTEGER, `totalAmount` REAL, `currency` TEXT, `merchant` TEXT, `typeChosen` INTEGER NOT NULL DEFAULT 0, `corrected` INTEGER NOT NULL DEFAULT 0, `dateEdits` TEXT)")
            db.execSQL("CREATE TABLE `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `originalPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, `filter` TEXT NOT NULL, `ocrText` TEXT, `edges` TEXT, `ocrSure` TEXT, `ocrSizes` TEXT, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_pages_documentId` ON `pages` (`documentId`)")
            db.execSQL("CREATE TABLE `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `title` TEXT NOT NULL, `message` TEXT NOT NULL, `triggerAt` INTEGER NOT NULL, FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX `index_reminders_documentId` ON `reminders` (`documentId`)")
            db.execSQL("INSERT INTO documents VALUES (1, 'Lunch', 'RECEIPT', 5, 6, 0, 7, 12.5, 'PHP', 'Cafe', 1, 1, NULL)")
            db.execSQL("INSERT INTO pages VALUES (3, 1, 0, '/a.jpg', '/b.jpg', 'MAGIC', 'TOTAL 12.50', '0,1,2', '99', '31')")
            db.execSQL("INSERT INTO reminders VALUES (4, 1, 'Pay', 'Due', 99)")
            db.version = 6
        }
        val database = ScancadeDatabase.create(app, "sixth.db")
        assertEquals(DocumentEntity(1, "Lunch", "RECEIPT", 5, 6, false, 7, 12.5, "PHP", "Cafe", typeChosen = true, corrected = true), database.dao().getDocument(1))
        assertEquals(PageEntity(3, 1, 0, "/a.jpg", "/b.jpg", "MAGIC", "TOTAL 12.50", ocrSure = "99", ocrSizes = "31", edges = "0,1,2"), database.dao().getPages(1).single())
        assertEquals(ReminderEntity(4, 1, "Pay", "Due", 99), database.dao().getRemindersAfter(0).single())
        database.close()
    }

    private suspend fun datesOf(id: Long): List<DetectedDate> =
        DocAnalyzer.analyze(repository.getPages(id).map { PageText(it.ocrText.orEmpty()) }, edits = DateEdits.read(repository.getDocument(id)!!.dateEdits)).dates

    /** The name and the date of the scan follow a corrected date, and reading the page again doesn't undo it. */
    @Test
    fun correctedDatesStay() = runBlocking<Unit> {
        app.reader.lines = listOf("SAMPLE POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 01/12/2026", "Due date 12/19/2026", "TOTAL AMOUNT DUE 654.32")
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        val issued = datesOf(id).single { it.kind == DateKind.ISSUED }
        assertEquals("Invoice · Sample Power Co. · 12 Jan 2026", repository.getDocument(id)!!.title)
        val right = LocalDate.of(2026, 11, 12)
        repository.correctDate(id, issued, right, DateKind.ISSUED)
        suspend fun check(why: String) {
            val doc = repository.getDocument(id)!!
            assertEquals(why, right, doc.day)
            assertEquals(why, "Invoice · Sample Power Co. · 12 Nov 2026", doc.title)
            assertEquals(why, listOf(right, LocalDate.of(2026, 12, 19)), datesOf(id).map { it.date })
        }
        check("saved")
        app.container.settings.readingVersion = 1
        repository.resume().join()
        check("read again after an update")
        repository.addPages(id, listOf(scanned()))
        textRead()
        check("another page")

        repository.correctDate(id, datesOf(id).first { it.kind == DateKind.DUE }, null, DateKind.DUE)
        repository.correctDate(id, null, LocalDate.of(2027, 1, 11), DateKind.CUT_OFF)
        assertEquals(listOf(DateKind.ISSUED, DateKind.CUT_OFF), datesOf(id).map { it.kind })
        assertEquals("the total and the shop weren't touched", 654.32 to "Sample Power Co.", repository.getDocument(id)!!.let { it.totalAmount to it.shop })
    }

    /** Both ways of correcting the date of a bill say the same afterwards. */
    @Test
    fun theReportAndTheListOfDatesAgree() = runBlocking<Unit> {
        app.reader.lines = listOf("SAMPLE POWER CO.", "STATEMENT OF ACCOUNT", "Bill date 01/12/2026", "Due date 12/19/2026", "TOTAL AMOUNT DUE 654.32")
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        val expense = repository.getDocument(id)!!.asExpense("PHP")
        repository.correct(expense.copy(date = LocalDate.of(2026, 11, 12)))
        assertEquals("corrected in the report", LocalDate.of(2026, 11, 12), datesOf(id).single { it.kind == DateKind.ISSUED }.date)

        repository.correctDate(id, datesOf(id).single { it.kind == DateKind.ISSUED }, LocalDate.of(2026, 11, 13), DateKind.ISSUED)
        assertEquals("corrected in the list", LocalDate.of(2026, 11, 13), repository.getDocument(id)!!.day)
        assertEquals("Invoice · Sample Power Co. · 13 Nov 2026", repository.getDocument(id)!!.title)

        repository.correct(repository.getDocument(id)!!.asExpense("PHP").copy(date = LocalDate.of(2026, 12, 19)))
        assertEquals("the due date was chosen for the report; the bill is still from the same day", LocalDate.of(2026, 11, 13), datesOf(id).single { it.kind == DateKind.ISSUED }.date)
        assertEquals(LocalDate.of(2026, 12, 19), repository.getDocument(id)!!.day)
        repository.correctDate(id, datesOf(id).single { it.kind == DateKind.ISSUED }, LocalDate.of(2026, 11, 14), DateKind.ISSUED)
        assertEquals("what was chosen stays", LocalDate.of(2026, 12, 19), repository.getDocument(id)!!.day)
    }

    /** What the user says is on a receipt stays, whatever is read from it later. */
    @Test
    fun correctionsAreNeverOverwritten() = runBlocking<Unit> {
        app.reader.lines = listOf("G0LDEN BAKERV", "OFFICIAL RECEIPT", "Date: 12/18/2026", "TOTAL 790.40", "CASH 500.00")
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        val read = repository.getDocument(id)!!
        assertEquals(790.40, read.totalAmount!!, 0.001)
        val expense = read.asExpense("PHP")
        assertEquals(LocalDate.of(2026, 12, 18) to "790.40", expense.date to expense.amount!!.toPlainString())

        val right = expense.copy(shop = "Golden Bakery", date = LocalDate.of(2026, 12, 16), amount = BigDecimal("190.40"), currency = "USD")
        repository.correct(right)
        fun check(why: String) = runBlocking {
            val doc = repository.getDocument(id)!!
            assertEquals(why, right.copy(scan = doc.title), doc.asExpense("PHP"))
            assertEquals(why, "Receipt · Golden Bakery · 16 Dec 2026", doc.title)
            assertEquals(why, DocCategory.RECEIPT, doc.categoryEnum)
        }
        check("saved, and the name says the same")
        repository.addPages(id, listOf(scanned()))
        textRead()
        check("another page was added")
        repository.nameAgain().join()
        check("named again")
        app.container.settings.readingVersion = 1
        repository.resume().join()
        check("read again after an update")
        val shown = DocAnalyzer.analyze(app.reader.lines.joinToString("\n")).correctedBy(repository.getDocument(id))
        assertEquals("Golden Bakery" to 190.40, shown.merchant to shown.total!!.amount)

        repository.correct(right.copy(amount = null, shop = "", isInvoice = true))
        val doc = repository.getDocument(id)!!
        assertEquals("Invoice · 16 Dec 2026", doc.title)
        assertNull(doc.totalAmount)
        assertNull(doc.shop)
        assertEquals(DocCategory.INVOICE, doc.categoryEnum)
        assertNull("nothing is made up for it", doc.asExpense("PHP").amount)
    }

    @Test
    fun severalScansAreSortedAndDeletedTogether() = runBlocking<Unit> {
        app.reader.lines = receipt
        val ids = List(4) { repository.createFromScan(listOf(scanned())) }
        textRead()
        suspend fun listed() = repository.observeLibrary("").first().map { it.document.id }
        val chosen = listed().filter { it != ids[1] }
        repository.setCategory(chosen, DocCategory.INVOICE)
        assertEquals("they come first and stay in their order", chosen + ids[1], listed())
        assertEquals(listOf(DocCategory.INVOICE, DocCategory.RECEIPT, DocCategory.INVOICE, DocCategory.INVOICE), ids.map { repository.getDocument(it)!!.categoryEnum })
        repository.addReminder(ids[0], "Title", "Message", System.currentTimeMillis() + 86_400_000)
        repository.deleteDocuments(listOf(ids[0], ids[3], 999_999))
        assertEquals(setOf(ids[1], ids[2]), listed().toSet())
        assertEquals(setOf("${ids[1]}", "${ids[2]}"), File(app.filesDir, "docs").list().orEmpty().toSet())
        assertTrue(repository.observeAllReminders().first().isEmpty())
    }

    @Test
    fun correctingLeavesANameTheUserGaveAlone() = runBlocking<Unit> {
        app.reader.lines = receipt
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        repository.rename(id, "Lunch with the team")
        repository.correct(repository.getDocument(id)!!.asExpense("PHP").copy(shop = "Golden Bakery 2"))
        repository.getDocument(id)!!.let { assertEquals("Lunch with the team" to "Golden Bakery 2", it.title to it.shop) }
        app.container.settings.setAutoName(false)
        val other = repository.createFromScan(listOf(scanned()))
        textRead()
        val before = repository.getDocument(other)!!.title
        repository.setCategory(other, DocCategory.RECEIPT)
        repository.correct(repository.getDocument(other)!!.asExpense("PHP").copy(shop = "Golden Bakery 3"))
        assertEquals("naming is switched off", before, repository.getDocument(other)!!.title)
    }

    @Test
    fun namesHandwritingInTheChosenLanguages() = runBlocking<Unit> {
        app.reader.sure = 0.4f
        app.reader.lines = listOf("Pidkke Bal keomp")
        val id = repository.createFromScan(listOf(scanned()))
        val typed = repository.createFromScan(listOf(scanned()))
        textRead()
        repository.rename(typed, "Pidkke Bal")
        repository.nameAgain().join()
        assertTrue("words the user typed count as right", repository.getDocument(id)!!.title.startsWith("Pidkke Bal"))
        repository.deleteDocument(typed)
        repository.nameAgain().join()
        assertEquals("Pickle Ball Accomplishments", repository.getDocument(id)!!.title)

        app.container.settings.setNamingLanguages(emptySet())
        repository.nameAgain().join()
        assertEquals("as it was read", "Pidkke Bal keomp", repository.getDocument(id)!!.title)

        app.container.settings.setNamingLanguages(NamingLanguage.entries.toSet())
        List(5) { repository.nameAgain() }.last().join()
        assertEquals("Pickle Ball Accomplishments", repository.getDocument(id)!!.title)
        repository.rename(id, "Trophies")
        repository.nameAgain().join()
        assertEquals("Trophies", repository.getDocument(id)!!.title)
    }

    @Test
    fun aPageNobodyCanReadIsNamedByItsDate() = runBlocking<Unit> {
        app.reader.sure = 0.15f
        app.reader.lines = listOf("Xqzvwk Qxjzkv")
        val id = repository.createFromScan(listOf(scanned()))
        textRead()
        val title = repository.getDocument(id)!!.title
        assertTrue(title, title.matches(Regex("""Scan \d{1,2} [A-Z][a-z]{2} \d{4}, \d\d:\d\d""")))
    }

    @Test
    fun scansMovedFromAnotherFolderAreFound() = runBlocking<Unit> {
        val folder = File(app.filesDir, FileStore.DOCS)
        val own = File(folder, "1/own_original.jpg").path
        ScancadeDatabase.create(app, "moved.db").run {
            val id = dao().insertDocument(DocumentEntity(title = "Lunch"))
            val moved = "/data/user/0/com.example.other/files/docs/1/"
            dao().appendPage(PageEntity(documentId = id, position = 0, originalPath = "${moved}a_original.jpg", imagePath = "${moved}b_magic.jpg"))
            dao().appendPage(PageEntity(documentId = id, position = 0, originalPath = own, imagePath = own))
            dao().appendPage(PageEntity(documentId = id, position = 0, originalPath = "/a.jpg", imagePath = "/a.jpg"))
            close()
        }
        repeat(2) {
            val database = ScancadeDatabase.create(app, "moved.db")
            val pages = database.dao().getAllPages()
            assertEquals(File(folder, "1/a_original.jpg"), File(pages[0].originalPath))
            assertEquals(File(folder, "1/b_magic.jpg"), File(pages[0].imagePath))
            assertEquals("a page already here keeps its path", own to own, pages[1].originalPath to pages[1].imagePath)
            assertEquals("/a.jpg", pages[2].originalPath)
            database.close()
        }
    }
}
