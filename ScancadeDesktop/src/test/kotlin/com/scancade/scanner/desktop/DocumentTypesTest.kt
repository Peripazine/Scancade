package com.scancade.scanner.desktop

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What kind of document the files in the History are. All of them are made up. */
class DocumentTypesTest {

    private lateinit var root: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private val models = mutableListOf<ReceiverModel>()
    private val asked = CopyOnWriteArrayList<List<String>>()

    @Before
    fun setUp() {
        root = Files.createTempDirectory("scancade-types")
        inbox = Files.createDirectories(root.resolve("inbox"))
        SettingsStore(root.resolve("settings.properties")).save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        models.forEach { it.stop() }
        scope.cancel()
        root.toFile().deleteRecursively()
    }

    private fun model(typeOf: ((List<Path>) -> DocCategory?)?) = ReceiverModel(
        SettingsStore(root.resolve("settings.properties")), HistoryStore(root.resolve("history.json")), scope,
        loopbackOnly = true, quietMs = 100, recycle = { Files.deleteIfExists(it) }, typeOf = typeOf,
    ).also { models += it; it.start() }

    private fun noting(type: (List<Path>) -> DocCategory?): (List<Path>) -> DocCategory? = { files ->
        asked += files.map { it.fileName.toString() }
        type(files)
    }

    private fun ReceiverModel.arrive(name: String, folder: Path = inbox, mime: String = "application/pdf", type: DocCategory? = null) {
        val path = Files.write(Files.createDirectories(folder).resolve(name), ByteArray(100))
        onFileSaved(ReceivedFile(name, path, 100, mime, "Sample Test Phone", Instant.now(), type = type))
    }

    private fun ReceiverModel.type(name: String) = received.value.first { it.name == name }.type

    private fun waitFor(what: String, ms: Long = 10_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out: $what; read: $asked")
            Thread.sleep(10)
        }
    }

    // ------------------------------------------------------------------ by the name

    @Test
    fun whatThePhoneCallsAScanSaysWhatItIs() {
        val names = mapOf(
            "Receipt - Corner Shop - 18 Dec 2026.pdf" to DocCategory.RECEIPT,
            "Receipt - Corner Shop - 18 Dec 2026 (2).pdf" to DocCategory.RECEIPT,
            "Invoice - Sample Power - 3 Nov 2026.jpg" to DocCategory.INVOICE,
            "ID _ Card - Passport - expires 3 Mar 2031.pdf" to DocCategory.ID_CARD,
            "ID Card - Student ID edited.pdf" to DocCategory.ID_CARD,
            "Contract - Lease of a Room.pdf" to DocCategory.CONTRACT,
            "Letter_2.png" to DocCategory.LETTER,
            "Letter (3).pdf" to DocCategory.LETTER,
            "Notes - Biology.txt" to DocCategory.NOTES,
            "ID photos A4.pdf" to DocCategory.ID_CARD,
            "ID photos A4_2.jpg" to DocCategory.ID_CARD,
            "Expense report 2026-12-24.xlsx" to DocCategory.OTHER,
            "Letterhead - Sample.pdf" to null,
            "Scan 2026-12-24.pdf" to null,
            "Document - Sample.pdf" to null,
            "My receipt.pdf" to null,
            "Receipts.pdf" to null,
            "12345.pdf" to null,
            ".pdf" to null,
            "" to null,
        )
        for ((name, type) in names) assertEquals(type, DocumentTypes.fromName(name), name)
        // Every type that the phone gives a scan is understood, as its files are called.
        for (type in DocCategory.toChoose - DocCategory.OTHER) assertEquals(type, DocumentTypes.fromName(type.label.replace("/", "_") + " - Sample.pdf"))
    }

    // ------------------------------------------------------------------ by reading

    private fun reader(vararg lines: String, reads: MutableList<Int> = mutableListOf()) = PageReader { picture ->
        reads += picture.width
        lines.mapIndexed { row, line -> OcrLine(line.split(" ").mapIndexed { i, word -> OcrWord(word, Box(100f + i * 120, 200f + row * 100, 200f + i * 120, 240f + row * 100)) }) }
    }

    private val receipt = arrayOf("Sample Shop", "Official Receipt", "Cash 200.00", "Change 80.00", "Total 120.00")

    @Test
    fun thePagesSayWhatADocumentIs() {
        val work = root.resolve("work")
        val reads = mutableListOf<Int>()
        fun types(reader: PageReader?) = TypeReader({ reader }) { work }
        val types = types(reader(*receipt, reads = reads))
        val picture = Files.write(inbox.resolve("a.jpg"), MadeUpScans.pageJpeg(1, 620, 877))
        assertEquals(DocCategory.RECEIPT, types.typeOf(listOf(picture)))
        assertEquals(1, reads.size)

        val long = Files.write(inbox.resolve("long.pdf"), phonePdf(List(9) { MadeUpScans.pageJpeg(it, 200, 280) }, 200, 280))
        reads.clear()
        assertEquals(DocCategory.RECEIPT, types.typeOf(listOf(long)))
        assertEquals(2, reads.size, "only the first pages are read")
        assertFalse(Files.exists(work), "no copies of private pages stay behind")
        reads.clear()
        assertEquals(DocCategory.RECEIPT, types.typeOf(List(9) { Files.write(inbox.resolve("b$it.jpg"), MadeUpScans.pageJpeg(it, 200, 280)) }))
        assertEquals(2, reads.size)

        val nothing = types(reader("Lorem ipsum", "dolor sit"))
        assertEquals(DocCategory.UNKNOWN, nothing.typeOf(listOf(picture)))
        assertEquals(DocCategory.UNKNOWN, types(reader()).typeOf(listOf(picture)), "an empty page")
        val text = Files.writeString(inbox.resolve("a.txt"), receipt.joinToString("\n"))
        assertEquals(DocCategory.RECEIPT, types(null).typeOf(listOf(text)), "text needs no reader")
        assertEquals(DocCategory.OTHER, types(null).typeOf(listOf(Files.write(inbox.resolve("a.xlsx"), ByteArray(9)))))
    }

    @Test
    fun whateverIsWrongWithAFileItIsOnlyNotRecognized() {
        val work = root.resolve("work")
        val types = TypeReader({ reader(*receipt) }) { work }
        assertNull(types.typeOf(listOf(inbox.resolve("gone.pdf"))))
        assertNull(types.typeOf(emptyList()))
        assertNull(types.typeOf(listOf(Files.createDirectories(inbox.resolve("folder.pdf")))))
        assertNull(types.typeOf(listOf(Files.write(inbox.resolve("broken.pdf"), ByteArray(500) { it.toByte() }))))
        assertNull(types.typeOf(listOf(Files.write(inbox.resolve("broken.jpg"), ByteArray(500) { it.toByte() }))))
        assertNull(types.typeOf(listOf(Files.write(inbox.resolve("empty.pdf"), ByteArray(0)))))
        assertNull(types.typeOf(listOf(Files.write(inbox.resolve("typed.pdf"), MadeUpScans.pdf("Not a scan")))))
        val picture = Files.write(inbox.resolve("a.jpg"), MadeUpScans.pageJpeg(1, 620, 877))
        assertNull(TypeReader({ null }) { work }.typeOf(listOf(picture)), "this computer can't read text")
        assertEquals(DocCategory.UNKNOWN, TypeReader({ PageReader { throw IllegalStateException("made up") } }) { work }.typeOf(listOf(picture)))
        assertFalse(Files.exists(work))
    }

    // ------------------------------------------------------------------ in the background

    @Test
    fun onlyWhatNobodyHasSaidIsReadAndOnlyOnce() {
        val typeOf = noting { DocCategory.CONTRACT }
        val first = model(null)
        first.arrive("Scan 1.pdf")
        first.arrive("Receipt - Corner Shop - 18 Dec 2026.pdf")
        first.arrive("Scan 2.pdf", type = DocCategory.LETTER)
        assertNull(first.type("Scan 1.pdf"))
        assertEquals(DocCategory.RECEIPT, first.type("Receipt - Corner Shop - 18 Dec 2026.pdf"))
        first.stop()

        val second = model(typeOf)
        waitFor("the old scan is read") { second.type("Scan 1.pdf") == DocCategory.CONTRACT }
        assertEquals(DocCategory.LETTER, second.type("Scan 2.pdf"))
        second.arrive("Scan 3.pdf")
        waitFor("a new scan is read") { second.type("Scan 3.pdf") == DocCategory.CONTRACT }
        waitFor("nothing is left") { second.toRead.value == 0 }
        second.stop()

        val third = model(typeOf)
        Thread.sleep(300)
        assertEquals(listOf(listOf("Scan 1.pdf"), listOf("Scan 3.pdf")), asked.toList())
        assertEquals(DocCategory.CONTRACT, third.type("Scan 1.pdf"))
    }

    @Test
    fun thePicturesOfOneScanAreReadAsOneDocument() {
        val first = model(null)
        first.onHello("Sample Test Phone")
        for (i in 1..3) first.arrive("Plan_$i.jpg", inbox.resolve("Plan"), "image/jpeg")
        for (i in 1..2) first.arrive("Loose $i.jpg", mime = "image/jpeg")
        first.stop()
        val model = model(noting { DocCategory.NOTES })
        waitFor("all are read") { model.received.value.all { it.type == DocCategory.NOTES } }
        assertEquals(setOf(listOf("Plan_1.jpg", "Plan_2.jpg", "Plan_3.jpg"), listOf("Loose 1.jpg"), listOf("Loose 2.jpg")), asked.toSet())
        assertEquals(3, asked.size)
        // One more page of the same scan needn't be read.
        model.arrive("Plan_4.jpg", inbox.resolve("Plan"), "image/jpeg")
        waitFor("the new page is like the others") { model.type("Plan_4.jpg") == DocCategory.NOTES }
        assertEquals(3, asked.size)
    }

    @Test
    fun whatTheUserSaysCountsAlsoWhileItIsRead() {
        val model = model(noting { Thread.sleep(400); DocCategory.CONTRACT })
        model.arrive("Scan 1.pdf")
        waitFor("it is being read") { asked.size == 1 }
        model.setType(model.received.value, DocCategory.NOTES)
        model.arrive("Scan 2.pdf")
        waitFor("the next one is read") { model.type("Scan 2.pdf") == DocCategory.CONTRACT }
        assertEquals(DocCategory.NOTES, model.type("Scan 1.pdf"))
        // One that is deleted meanwhile doesn't come back.
        model.arrive("Scan 3.pdf")
        waitFor("it is being read") { asked.size == 3 }
        model.forget(model.received.value.filter { it.name == "Scan 3.pdf" })
        Thread.sleep(700)
        assertEquals(listOf("Scan 2.pdf", "Scan 1.pdf"), model.received.value.map { it.name })
    }

    @Test
    fun nothingIsReadWhilePagesAreEditedOrFilesArrive() {
        val model = model(noting { DocCategory.CONTRACT })
        model.setBusy(true)
        model.arrive("Scan 1.pdf")
        Thread.sleep(300)
        assertEquals(0, asked.size)
        model.setBusy(false)
        waitFor("it is read afterwards") { model.type("Scan 1.pdf") == DocCategory.CONTRACT }
        model.onFileStarted("Sample Test Phone", "Long.pdf", 1_000)
        model.setType(emptyList(), DocCategory.NOTES)
        Thread.sleep(200)
        assertTrue(model.activity.value is Activity.Receiving)
    }

    @Test
    fun aFileThatCantBeReadIsLeftAloneAndHoldsUpNoOther() {
        val model = model(noting { files ->
            when (files.single().fileName.toString()) {
                "Broken.pdf" -> throw IllegalStateException("made up")
                "Huge.pdf" -> throw OutOfMemoryError("made up")
                "Away.pdf" -> null
                else -> DocCategory.LETTER
            }
        })
        for (name in listOf("Fine.pdf", "Broken.pdf", "Huge.pdf", "Away.pdf")) model.arrive(name)
        waitFor("the good one is read") { model.type("Fine.pdf") == DocCategory.LETTER }
        waitFor("each was looked at") { asked.size == 4 }
        waitFor("nothing is left") { model.toRead.value == 0 }
        assertEquals(setOf("Fine.pdf", "Broken.pdf", "Huge.pdf", "Away.pdf"), asked.map { it.single() }.toSet())
        assertEquals(4, asked.size, "each is tried once")
        for (name in listOf("Broken.pdf", "Huge.pdf", "Away.pdf")) assertNull(model.type(name))
        assertEquals(DocCategory.UNKNOWN, model.received.value.first { it.name == "Away.pdf" }.kind)
    }

    @Test
    fun aFullHistoryIsSortedOut() {
        // Written as Scancade 0.31 did it: no word about types.
        val now = Instant.now()
        val files = List(HistoryStore.LIMIT) { i ->
            ReceivedFile("Scan $i.pdf", Files.write(inbox.resolve("Scan $i.pdf"), ByteArray(1)), 1, "application/pdf", "Sample Test Phone", now.minusSeconds(i.toLong()))
        }
        HistoryStore(root.resolve("history.json")).save(files)
        assertFalse(Files.readString(root.resolve("history.json")).contains("\"type\""))
        val start = System.nanoTime()
        val model = model(noting { DocCategory.OTHER })
        waitFor("all are read", 40_000) { model.received.value.all { it.type == DocCategory.OTHER } }
        println("a history of ${files.size} files: ${(System.nanoTime() - start) / 1_000_000} ms besides the reading itself")
        assertEquals("Scan 0.pdf", asked.first().single(), "the newest first")
        waitFor("it is written down") { HistoryStore(root.resolve("history.json")).load().all { it.type == DocCategory.OTHER } }
    }

    @Test
    fun aDamagedOrNewerHistoryStillOpens() {
        val file = root.resolve("history.json")
        val scan = Files.write(inbox.resolve("Scan.pdf"), ByteArray(3))
        HistoryStore(file).save(listOf(ReceivedFile("Scan.pdf", scan, 3, "application/pdf", "Sample Test Phone", Instant.now(), type = DocCategory.ID_CARD)))
        val good = Files.readString(file)
        assertEquals(DocCategory.ID_CARD, HistoryStore(file).load().single().type)
        for (odd in listOf("\"PASSPORT\"", "\"\"", "null", "7", "[1]", "{\"a\":1}", "\"id_card\"")) {
            Files.writeString(file, good.replace("\"ID_CARD\"", odd))
            assertNull(HistoryStore(file).load().single().type, odd)
        }
    }
}
