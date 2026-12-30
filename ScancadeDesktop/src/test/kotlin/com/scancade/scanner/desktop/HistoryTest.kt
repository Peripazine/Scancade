package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.receive.ReceivedFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/**
 * The history: kept across restarts, Delete (to the Recycle Bin), Clear history, and files that
 * leave the list by themselves when they are deleted or moved in Explorer. Made-up files only,
 * and the real Recycle Bin is never used: [recycled] records what would have gone there.
 */
class HistoryTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel
    private val recycled = CopyOnWriteArrayList<Path>()
    @Volatile private var recycleFails = false
    @Volatile private var cannotRecycle = emptySet<Path>()

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-history-home")
        inbox = Files.createTempDirectory("scancade-history-inbox")
        SettingsStore(home.resolve("settings.properties")).save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = newModel()
        model.start()
    }

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        listOf(home, inbox).forEach { it.toFile().deleteRecursively() }
    }

    private fun newModel() = ReceiverModel(
        SettingsStore(home.resolve("settings.properties")),
        HistoryStore(home.resolve("history.json")),
        scope,
        loopbackOnly = true,
        quietMs = 200,
        recycle = { path ->
            if (recycleFails || path in cannotRecycle) throw IOException("it may be open in another program")
            recycled.add(path)
            Files.deleteIfExists(path)
        },
        checkMs = 100,
        helloMs = 500,
    )

    private fun restart() {
        model.stop()
        model = newModel()
        model.start()
    }

    /** Made-up files that the phone sends in one go, as the server reports them. Newest last. */
    private fun together(vararg names: String, mime: String = "application/pdf", folder: Path = inbox, at: Instant? = null): List<ReceivedFile> {
        model.onHello("Sample Test Phone")
        return names.map { name ->
            Files.write(Files.createDirectories(folder).resolve(name), ByteArray(1_000))
            model.onFileStarted("Sample Test Phone", name, 1_000)
            model.onFileSaved(ReceivedFile(name, folder.resolve(name), 1_000, mime, "Sample Test Phone", at ?: Instant.now()))
            model.received.value.first()
        }.also { model.onBatchDone("Sample Test Phone", names.size) }
    }

    private fun entries() = entriesOf(model.received.value).map { entry -> entry.files.map { it.name } }

    /** A made-up file arriving from the phone on its own, as the server reports it. */
    private fun arrive(name: String, mime: String = "application/pdf"): ReceivedFile {
        model.onHello("Sample Test Phone")
        val path = inbox.resolve(name)
        val bytes = MadeUpScans.pdf("Made-up $name")
        Files.write(path, bytes)
        model.onFileSaved(ReceivedFile(name, path, bytes.size.toLong(), mime, "Sample Test Phone", Instant.now()))
        return model.received.value.first()
    }

    private fun names() = model.received.value.map { it.name }
    private fun saved() = HistoryStore(home.resolve("history.json")).load().map { it.name }

    /** It would say "Phone connected" for good, and an update would wait for that phone. */
    @Test
    fun aPhoneThatConnectsAndSendsNothingIsForgotten() {
        model.onHello("Sample Test Phone")
        assertEquals(Activity.Connected("Sample Test Phone"), model.activity.value)
        waitFor { model.activity.value == Activity.Waiting }
        model.onHello("Sample Test Phone")
        model.onFileStarted("Sample Test Phone", "Long.pdf", 1_000)
        Thread.sleep(900)
        assertTrue("but not one that is sending", model.activity.value is Activity.Receiving)
    }

    @Test
    fun theHistoryIsKeptAfterARestart() {
        val a = arrive("A.pdf")
        arrive("B.jpg", "image/jpeg")
        arrive("C.txt", "text/plain")
        assertEquals(listOf("C.txt", "B.jpg", "A.pdf"), names())
        restart()
        assertEquals(listOf("C.txt", "B.jpg", "A.pdf"), names())
        val back = model.received.value.last()
        assertEquals(a.path, back.path)
        assertEquals(a.size, back.size)
        assertEquals(a.mime, back.mime)
        assertEquals("Sample Test Phone", back.device)
        assertEquals(a.receivedAt.toEpochMilli(), back.receivedAt.toEpochMilli())
    }

    @Test
    fun filesSentTogetherAreOneEntryAlsoAfterARestart() {
        arrive("Alone.pdf")
        together("Page 1.jpg", "Page 2.jpg", "Page 3.jpg", mime = "image/jpeg")
        // The same names again, straight afterwards, are another send.
        together("Letter.pdf", "Notes.pdf")
        arrive("Last.pdf")
        val expected = listOf(listOf("Last.pdf"), listOf("Letter.pdf", "Notes.pdf"), listOf("Page 1.jpg", "Page 2.jpg", "Page 3.jpg"), listOf("Alone.pdf"))
        assertEquals("in the order they were sent, the newest entry first", expected, entries())
        restart()
        assertEquals(expected, entries())
        val pictures = entriesOf(model.received.value)[2]
        assertEquals("3 pictures", pictures.count)
        assertEquals(3_000L, pictures.size)
        assertEquals("Page 1.jpg and 2 more", pictures.title(inbox))
        assertEquals("every entry has an id of its own", 4, entriesOf(model.received.value).map { it.id }.distinct().size)
    }

    @Test
    fun theUsersOrderIsKeptAndForgetsWhatIsGone() {
        val a = arrive("A.pdf")
        together("Page 1.jpg", "Page 2.jpg", mime = "image/jpeg")
        arrive("B.pdf")
        val ids = entriesOf(model.received.value).map { it.id }
        val own = listOf(ids[2], ids[0], ids[1])
        model.arrange(own)
        fun sorted() = HistoryOrder.OWN.sort(entriesOf(model.received.value), model.ownOrder.value, inbox).map { it.files.first().name }
        assertEquals(listOf("A.pdf", "B.pdf", "Page 1.jpg"), sorted())
        restart()
        assertEquals(own, model.ownOrder.value)
        assertEquals(listOf("A.pdf", "B.pdf", "Page 1.jpg"), sorted())
        // One of two is gone: the other keeps their place.
        model.forget(listOf(model.received.value.first { it.name == "Page 1.jpg" }))
        arrive("C.pdf")
        assertEquals(listOf("C.pdf", "A.pdf", "B.pdf", "Page 2.jpg"), sorted())
        model.forget(listOf(model.received.value.first { it.path == a.path }))
        assertEquals(own.drop(1), model.ownOrder.value)
        restart()
        assertEquals(own.drop(1), model.ownOrder.value)
        model.clearHistory()
        assertEquals(emptyList<String>(), HistoryStore(home.resolve("history.json")).loadOrder())
    }

    @Test
    fun aScanInItsOwnFolderIsCalledLikeItAlsoIfItCameBeforeThisWasKept() {
        // Small pictures can arrive in the same moment.
        together("Plan_1.jpg", "Plan_2.jpg", mime = "image/jpeg", folder = inbox.resolve("Plan"), at = Instant.now())
        assertEquals("Plan", entriesOf(model.received.value).single().title(inbox))
        arrive("Alone.pdf")
        arrive("Also alone.pdf")
        // As Scancade 0.30.1 wrote it: no word about what came together.
        val before = model.received.value.map { it.copy(batch = null) }
        model.stop()
        HistoryStore(home.resolve("history.json")).save(before)
        assertFalse(String(Files.readAllBytes(home.resolve("history.json"))).contains("batch"))
        model = newModel()
        model.start()
        assertEquals(listOf(listOf("Also alone.pdf"), listOf("Alone.pdf"), listOf("Plan_1.jpg", "Plan_2.jpg")), entries())
    }

    @Test
    fun filesSavedInOneGoAreOneEntryToo() {
        fun made(name: String) = inbox.resolve(name).also { Files.write(it, byteArrayOf(1)) }
        model.addSaved(listOf(made("One.pdf")))
        model.addSaved(listOf(made("Scan_1.png"), made("Scan_2.png"), made("Scan_10.png")))
        assertEquals(listOf(listOf("Scan_1.png", "Scan_2.png", "Scan_10.png"), listOf("One.pdf")), entries())
    }

    @Test
    fun deletingAnEntryDeletesAllItsFilesAndTheirFolder() {
        val other = arrive("Other.pdf")
        val folder = inbox.resolve("Plan")
        val pictures = together("Plan_1.jpg", "Plan_2.jpg", "Plan_3.jpg", mime = "image/jpeg", folder = folder)
        // One is gone already when the question is answered.
        Files.delete(pictures[1].path)
        val deleted = java.util.concurrent.atomic.AtomicBoolean()
        model.delete(pictures, onDeleted = { deleted.set(true) }, onError = { throw AssertionError(it) })
        waitFor { deleted.get() }
        assertEquals(listOf("Other.pdf"), names())
        assertEquals(listOf("Other.pdf"), saved())
        assertFalse(Files.exists(folder))
        assertTrue(Files.exists(other.path))
    }

    @Test
    fun whatCouldNotBeDeletedStaysInTheEntryAndIsTold() {
        val files = together("A.pdf", "B.pdf", "C.pdf")
        cannotRecycle = setOf(files[0].path, files[2].path)
        val said = java.util.concurrent.atomic.AtomicReference<String>()
        model.delete(files, onDeleted = { throw AssertionError("not all deleted") }, onError = { said.set(it) })
        waitFor { said.get() != null }
        assertTrue(said.get(), said.get().contains("\"A.pdf\"") && said.get().contains("nor 1 more"))
        assertEquals(listOf(listOf("A.pdf", "C.pdf")), entries())
        assertEquals(listOf(files[1].path), recycled)
    }

    @Test
    fun deleteMovesTheFileToTheRecycleBinAndOffTheList() {
        val a = arrive("A.pdf")
        val b = arrive("B.pdf")
        val deleted = java.util.concurrent.atomic.AtomicBoolean()
        model.delete(a, onDeleted = { deleted.set(true) }, onError = { throw AssertionError(it) })
        waitFor { deleted.get() }
        assertEquals(listOf(a.path), recycled)
        assertFalse(Files.exists(a.path))
        assertTrue("the other file is untouched", Files.exists(b.path))
        assertEquals(listOf("B.pdf"), names())
        assertEquals(listOf("B.pdf"), saved())
    }

    @Test
    fun aFailedDeleteKeepsTheFileAndSaysWhy() {
        val a = arrive("Open elsewhere.pdf")
        recycleFails = true
        val said = java.util.concurrent.atomic.AtomicReference<String>()
        model.delete(a, onDeleted = { throw AssertionError("not deleted") }, onError = { said.set(it) })
        waitFor { said.get() != null }
        val error = said.get()
        assertTrue(error, error.contains("Open elsewhere.pdf") && error.contains("close it and try again"))
        assertTrue(Files.exists(a.path))
        assertEquals(listOf("Open elsewhere.pdf"), names())
    }

    @Test
    fun clearingTheHistoryKeepsTheFiles() {
        val a = arrive("A.pdf")
        val b = arrive("B.pdf")
        model.clearHistory()
        assertTrue(model.received.value.isEmpty())
        assertTrue(Files.exists(a.path) && Files.exists(b.path))
        assertTrue(recycled.isEmpty())
        restart()
        assertTrue("still empty after a restart", model.received.value.isEmpty())
        // New files are listed again.
        arrive("C.pdf")
        assertEquals(listOf("C.pdf"), names())
    }

    @Test
    fun forgettingOneFileKeepsIt() {
        val a = arrive("A.pdf")
        arrive("B.pdf")
        model.forget(listOf(a))
        assertEquals(listOf("B.pdf"), names())
        assertTrue(Files.exists(a.path))
    }

    /** Only Delete may ever touch a file, whatever was done before it. */
    @Test
    fun theListAndTheFilesStayRightInAnyOrderOfSteps() {
        val random = Random(41)
        var listed = emptyList<Path>()
        val onDisk = mutableSetOf<Path>()
        val done = mutableMapOf<String, Int>()
        repeat(200) { step ->
            val entry = entriesOf(model.received.value).randomOrNull(random)
            val what = when (random.nextInt(10)) {
                in 0..2 -> "receive".also {
                    val names = Array(random.nextInt(1, 5)) { "$step-$it.jpg" }
                    val new = together(*names, mime = "image/jpeg", folder = if (random.nextBoolean()) inbox.resolve("Scan $step") else inbox)
                    listed = new.map { it.path }.reversed() + listed
                    onDisk += new.map { it.path }
                }
                3 -> "save here".also {
                    val new = List(random.nextInt(1, 4)) { Files.write(inbox.resolve("$step-saved-$it.pdf"), ByteArray(10)) }
                    model.addSaved(new)
                    listed = new + listed
                    onDisk += new
                }
                4, 5 -> "clear an entry".also { if (entry != null) { model.forget(entry.files); listed = listed - entry.files.map { it.path }.toSet() } }
                6 -> "clear one of its files".also { entry?.files?.random(random)?.let { model.forget(listOf(it)); listed = listed.filter { path -> path != it.path } } }
                7 -> "delete an entry".also {
                    if (entry != null) {
                        val gone = entry.files.map { it.path }.toSet()
                        model.delete(entry.files)
                        listed = listed - gone
                        onDisk -= gone
                        // It happens in the background: first the list on the screen, then the one in the file.
                        waitFor { HistoryStore(home.resolve("history.json")).load().none { it.path in gone } }
                    }
                }
                8 -> "clear the same twice".also { if (entry != null) { repeat(2) { model.forget(entry.files) }; listed = listed - entry.files.map { it.path }.toSet() } }
                else -> "restart".also { restart() }
            }
            done.merge(what, 1, Int::plus)
            val now = model.received.value
            assertEquals("step $step: $what", listed, now.map { it.path })
            assertEquals("step $step: $what", listed, HistoryStore(home.resolve("history.json")).load().map { it.path })
            val entries = entriesOf(now)
            assertEquals("each file is in one entry", now.size, entries.flatMap { it.files }.toSet().size)
            assertEquals("no two entries look the same to the list", entries.size, entries.map { it.id }.toSet().size)
            assertEquals("step $step: $what", onDisk, Files.walk(inbox).use { all -> all.filter { Files.isRegularFile(it) }.toList().toSet() })
        }
        assertEquals("every kind of step was tried: $done", 7, done.size)
    }

    @Test
    fun anEntryOfSeveralFilesIsForgottenAsAWhole() {
        arrive("A.pdf")
        val files = together("One.jpg", "Two.jpg", mime = "image/jpeg", folder = inbox.resolve("Scan"))
        arrive("B.pdf")
        model.forget(files)
        assertEquals(listOf("B.pdf", "A.pdf"), names())
        assertTrue(files.all { Files.exists(it.path) })
        restart()
        assertEquals(listOf("B.pdf", "A.pdf"), names())
    }

    @Test
    fun aFileDeletedInTheFolderLeavesTheListByItself() {
        val a = arrive("Deleted in Explorer.pdf")
        val b = arrive("Moved away.pdf")
        arrive("Stays.pdf")
        Files.delete(a.path)
        Files.move(b.path, Files.createDirectories(home.resolve("elsewhere")).resolve(b.name))
        waitFor { names() == listOf("Stays.pdf") }
        waitFor { saved() == listOf("Stays.pdf") }
        assertTrue("Delete wasn't used", recycled.isEmpty())
    }

    @Test
    fun filesDeletedWhileScancadeWasClosedAreGoneWhenItOpens() {
        val a = arrive("A.pdf")
        arrive("B.pdf")
        model.stop()
        Files.delete(a.path)
        model = newModel()
        model.start()
        assertEquals(listOf("B.pdf"), names())
    }

    @Test
    fun aFileOnAnUnpluggedDriveStaysListed() {
        val letter = ('Z' downTo 'G').firstOrNull { !Files.exists(Paths.get("$it:\\")) }
        org.junit.Assume.assumeNotNull(letter)
        val away = ReceivedFile("On a USB stick.pdf", Paths.get("$letter:\\Scans\\On a USB stick.pdf"), 1000, "application/pdf", "Phone", Instant.now())
        val here = arrive("Here.pdf")
        model.stop()
        HistoryStore(home.resolve("history.json")).save(listOf(here, away))
        model = newModel()
        model.start()
        Thread.sleep(400) // a few checks
        assertEquals(listOf("Here.pdf", "On a USB stick.pdf"), names())
    }

    @Test
    fun aDamagedHistoryFileStartsEmpty() {
        model.stop()
        Files.write(home.resolve("history.json"), "{ not json".toByteArray())
        model = newModel()
        model.start()
        assertTrue(model.received.value.isEmpty())
        arrive("A.pdf")
        assertEquals(listOf("A.pdf"), saved())
    }

    @Test
    fun theHistoryKeepsTheNewestThousand() {
        val store = HistoryStore(home.resolve("many.json"))
        val many = (1..HistoryStore.LIMIT + 5).map {
            ReceivedFile("File $it.pdf", inbox.resolve("File $it.pdf"), 10, "application/pdf", "Phone", Instant.ofEpochSecond(it.toLong()))
        }.reversed()
        store.save(many)
        val back = store.load()
        assertEquals(HistoryStore.LIMIT, back.size)
        assertEquals("File ${HistoryStore.LIMIT + 5}.pdf", back.first().name)
    }

    @Test
    fun namesWithAccentsAndSymbolsSurvive() {
        arrive("Café notes ₱ – 21 Dec.pdf")
        restart()
        assertEquals(listOf("Café notes ₱ – 21 Dec.pdf"), names())
        assertNotNull(Files.readAllBytes(home.resolve("history.json")))
    }

    @Test
    fun datesReadNaturally() {
        val zone = ZoneId.of("Asia/Manila")
        val now = LocalDateTime.of(2026, 12, 21, 20, 15)
        fun at(t: LocalDateTime) = t.atZone(zone).toInstant()
        assertEquals("Today 20:04", formatWhen(at(now.minusMinutes(11)), now, zone))
        assertEquals("Today 00:01", formatWhen(at(LocalDateTime.of(2026, 12, 21, 0, 1)), now, zone))
        assertEquals("Yesterday 23:59", formatWhen(at(LocalDateTime.of(2026, 12, 20, 23, 59)), now, zone))
        assertEquals("18 Dec 09:30", formatWhen(at(LocalDateTime.of(2026, 12, 18, 9, 30)), now, zone))
        assertEquals("30 Dec 2025", formatWhen(at(LocalDateTime.of(2025, 12, 30, 9, 30)), now, zone))
        assertTrue(isSameDay(at(now.minusHours(20)), now, zone))
        assertFalse(isSameDay(at(now.minusHours(21)), now, zone))
    }

    private fun waitFor(ms: Long = 5_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out; history: ${names()}")
            Thread.sleep(20)
        }
    }

    @Test
    fun aDamagedHistoryWithTheSameFileTwiceShowsItOnce() {
        val file = arrive("Twice.pdf")
        val store = HistoryStore(home.resolve("history.json"))
        store.save(listOf(file, file, file.copy(size = 5)))
        assertEquals(listOf("Twice.pdf"), store.load().map { it.name })
    }

    @Test
    fun aLongHistoryIsStillCheckedToTheEnd() {
        val files = (1..260).map { n ->
            val path = inbox.resolve("Long $n.pdf")
            Files.write(path, byteArrayOf(1))
            ReceivedFile("Long $n.pdf", path, 1, "application/pdf", "Sample Test Phone", Instant.ofEpochMilli(n.toLong()))
        }
        files.forEach(model::onFileSaved)
        val gone = listOf(1, 99, 100, 101, 200, 260)
        gone.forEach { Files.delete(inbox.resolve("Long $it.pdf")) }
        val end = System.currentTimeMillis() + 5_000
        while (model.received.value.size != 254 && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(254, model.received.value.size)
        assertTrue(model.received.value.none { Files.notExists(it.path) })
    }

    @Test
    fun halfFilesFromAnEarlierRunAreRemovedAndNothingElse() {
        val hourAgo = java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(3600))
        val folder = Files.createDirectories(inbox.resolve("later"))
        val left = Files.write(folder.resolve(".scancade-123.part"), byteArrayOf(1))
        val others = listOf("Receipt.pdf", "scancade-notes.part", ".scancade-list.txt").map { Files.write(folder.resolve(it), byteArrayOf(1)) }
        (others + listOf(left)).forEach { Files.setLastModifiedTime(it, hourAgo) }
        val current = Files.write(folder.resolve(".scancade-456.part"), byteArrayOf(1))
        model.setFolder(folder)
        restart()
        val end = System.currentTimeMillis() + 5_000
        while (Files.exists(left) && System.currentTimeMillis() < end) Thread.sleep(20)
        assertFalse(Files.exists(left))
        assertTrue("one being written now stays, and so does everything else", (others + listOf(current)).all { Files.exists(it) })
    }

    @Test
    fun theNextFileIsNeverCalledDoneBeforeItIs() {
        model.stop()
        model = ReceiverModel(SettingsStore(home.resolve("settings.properties")), HistoryStore(home.resolve("history.json")), scope, loopbackOnly = true, quietMs = 1)
        val file = ReceivedFile("One.pdf", inbox.resolve("One.pdf"), 1, "application/pdf", "Sample Test Phone", Instant.now())
        repeat(400) { n ->
            model.onFileStarted("Sample Test Phone", "One.pdf", 1)
            model.onFileSaved(file)
            // Right about when the wait for the phone's "done" is over.
            val until = System.nanoTime() + 600_000L + n * 4_000L
            while (System.nanoTime() < until) Thread.onSpinWait()
            model.onFileStarted("Sample Test Phone", "Two.pdf", 1)
            Thread.sleep(2)
            assertTrue("round $n: ${model.activity.value}", model.activity.value is Activity.Receiving)
        }
    }
}
