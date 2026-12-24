package com.scancade.scanner.desktop

import java.time.LocalDate
import java.io.ByteArrayOutputStream
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.expenses.MadeUpExpenses
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.desktop.ui.ReceiveActions
import com.scancade.scanner.desktop.ui.ReceiveScreen
import com.scancade.scanner.imaging.PictureFiles
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.transfer.TransferClient
import com.scancade.scanner.transfer.TransferCrypto
import com.scancade.scanner.transfer.TransferException
import com.scancade.scanner.ui.theme.ScancadeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The phone's own sending code (TransferClient.kt and PairingInfo.kt, copied unchanged from the
 * Android app) plays the phone: it reads the desktop's QR code, connects over the network on this
 * computer and sends made-up scans, while the desktop app's model receives them.
 */
class PhoneEndToEndTest {

    private lateinit var home: Path
    private lateinit var inbox: Path
    private lateinit var phone: File
    private lateinit var store: SettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var model: ReceiverModel

    @Before
    fun setUp() {
        home = Files.createTempDirectory("scancade-home")
        inbox = Files.createTempDirectory("scancade-inbox")
        phone = Files.createTempDirectory("scancade-phone").toFile()
        store = SettingsStore(home.resolve("settings.properties"))
        store.save(Prefs("Test PC", inbox, remember = false), null, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        model = newModel()
        model.start()
    }

    // Deleting in these tests never touches the real Recycle Bin.
    private fun newModel() = ReceiverModel(
        store, HistoryStore(home.resolve("history.json")), scope,
        loopbackOnly = true, quietMs = 1_500, recycle = { Files.deleteIfExists(it) },
    )

    @After
    fun tearDown() {
        model.stop()
        scope.cancel()
        listOf(home.toFile(), inbox.toFile(), phone).forEach { it.deleteRecursively() }
    }

    /** What the phone gets from the camera, through its own parser. */
    private fun scanQr(m: ReceiverModel = model): PairingInfo {
        val status = m.status.value
        assertTrue("$status", status is Status.Ready)
        return PairingInfo.fromJson((status as Status.Ready).payload) ?: throw AssertionError("the phone can't read ${status.payload}")
    }

    @Test
    fun phoneSendsMadeUpScansEndToEnd() = runBlocking<Unit> {
        val info = scanQr()
        assertEquals("Test PC", info.name)
        assertEquals(listOf("127.0.0.1"), info.hosts)
        assertEquals(model.port, info.port)
        assertEquals(32, info.key.size)

        val files = listOf(
            MadeUpScans.write(phone, "Receipt - Sample Store - 21 Dec 2026.pdf", MadeUpScans.pdf("Made-up receipt")) to "application/pdf",
            MadeUpScans.write(phone, "Sample letter - page 1.jpg", MadeUpScans.pageJpeg(1)) to "image/jpeg",
            MadeUpScans.write(phone, "Sample letter - page 2.jpg", MadeUpScans.pageJpeg(2)) to "image/jpeg",
            // Over two chunks of 1 MiB, so the chunking is used end to end.
            MadeUpScans.write(phone, "Café notes ₱.txt", "Made-up line of notes.\n".repeat(120_000).toByteArray()) to "text/plain",
        )

        val seen = CopyOnWriteArrayList<Activity>()
        val watcher = scope.launch { model.activity.collect { seen += it } }

        val client = TransferClient()
        val connection = client.connect(info)
        assertEquals("Test PC", connection.name)
        assertFalse(connection.trusted)
        waitFor { model.activity.value is Activity.Connected }
        assertEquals("Sample Test Phone", (model.activity.value as Activity.Connected).device)

        var lastSent = 0L
        for ((file, mime) in files) client.sendFile(connection, info, file, mime) { sent, _ -> lastSent = sent }
        assertEquals(files.last().first.length(), lastSent)
        client.finish(connection, info, files.size)

        waitFor { model.activity.value is Activity.Done }
        val done = model.activity.value as Activity.Done
        assertEquals(files.map { it.first.name }, done.files.map { it.name })
        for ((file, _) in files) {
            assertArrayEquals(file.name, file.readBytes(), Files.readAllBytes(inbox.resolve(file.name)))
        }
        val newestFirst = files.map { it.first.name }.reversed()
        assertEquals(newestFirst, model.received.value.map { it.name })
        assertEquals("one entry, as they were sent", listOf(files.map { it.first.name }), entriesOf(model.received.value).map { entry -> entry.files.map { it.name } })
        assertTrue("went through receiving: $seen", seen.any { it is Activity.Receiving && it.number == 4 })
        assertEquals("no half-written files left", files.size, Files.list(inbox).use { it.count() }.toInt())
        watcher.cancel()

        // Closed and opened again, the history is still there, with the right sizes.
        model.stop()
        model = newModel()
        model.start()
        assertEquals(newestFirst, model.received.value.map { it.name })
        assertEquals(files.map { it.first.length() }.reversed(), model.received.value.map { it.size })
    }

    @Test
    fun pngPicturesArriveLikeJpgs() = runBlocking<Unit> {
        val info = scanQr()
        val client = TransferClient()
        val connection = client.connect(info)
        val png = PictureFiles.png(PictureFiles.read(MadeUpScans.pageJpeg(4), "page"))
        val files = (1..2).map { MadeUpScans.write(phone, "Plan_$it.png", png) }
        for (file in files) client.sendFile(connection, info, file, "image/png", "Plan", DocCategory.CONTRACT) { _, _ -> }
        waitFor { model.received.value.size == files.size }
        assertTrue("${model.received.value}", model.received.value.all { it.type == DocCategory.CONTRACT })
        client.finish(connection, info, 2)
        waitFor { model.activity.value is Activity.Done }
        assertArrayEquals(png, Files.readAllBytes(inbox.resolve("Plan").resolve("Plan_2.png")))
        assertEquals(listOf("image/png", "image/png"), model.received.value.map { it.mime })
        assertTrue("can be edited", model.received.value.all { com.scancade.scanner.desktop.edit.Opening.isEditable(it.path) })
    }

    @Test
    fun anExcelReportArrivesAsItWasMade() = runBlocking<Unit> {
        val info = scanQr()
        val client = TransferClient()
        val connection = client.connect(info)
        val format = ReportFormat.EXCEL
        val report = ExpenseReport("Expense report", MadeUpExpenses.quarter)
        val made = ByteArrayOutputStream().also { format.write(report, MadeUpExpenses.type, it) }.toByteArray()
        val file = MadeUpScans.write(phone, "${format.nameOf(report, LocalDate.of(2026, 12, 24))}.${format.ending}", made)
        client.sendFile(connection, info, file, format.mime) { _, _ -> }
        client.finish(connection, info, 1)
        waitFor { model.activity.value is Activity.Done }
        assertArrayEquals(made, Files.readAllBytes(inbox.resolve("Expense report 2026-12-24.xlsx")))
        val arrived = model.received.value.single()
        assertEquals(format.mime, arrived.mime)
        assertFalse("nothing for the editor", com.scancade.scanner.desktop.edit.Opening.isEditable(arrived.path))
    }

    @Test
    fun thePicturesOfAScanArriveTogetherInTheirFolder() = runBlocking<Unit> {
        val info = scanQr()
        val client = TransferClient()
        val connection = client.connect(info)
        val pictures = (1..3).map { MadeUpScans.write(phone, "Café plan_$it.jpg", MadeUpScans.pageJpeg(it)) }
        for (file in pictures) client.sendFile(connection, info, file, "image/jpeg", "Café plan") { _, _ -> }
        client.finish(connection, info, 3)
        waitFor { model.activity.value is Activity.Done }
        val own = inbox.resolve("Café plan")
        assertEquals("Café plan", entriesOf(model.received.value).single().title(inbox))
        assertEquals(listOf(own), (model.activity.value as Activity.Done).files.map { it.path.parent }.distinct())
        for (file in pictures) assertArrayEquals(file.name, file.readBytes(), Files.readAllBytes(own.resolve(file.name)))

        // Deleting them one by one takes the folder along with the last.
        for (left in 2 downTo 0) {
            model.delete(model.received.value.first(), onError = { throw AssertionError(it) })
            waitFor { model.received.value.size == left }
            assertEquals(left > 0, Files.exists(own))
        }
        assertTrue(Files.isDirectory(inbox))
    }

    @Test
    fun theCodeOnScreenReadsBackAsThePairing() {
        val status = model.status.value as Status.Ready
        val image = ScreenRender.render {
            ScancadeTheme {
                ReceiveScreen(status, Activity.Waiting, emptyList(), model.prefs.value, ReceiveActions(), LocalDateTime.of(2026, 12, 21, 12, 0), startShowing = true)
            }
        }
        val text = ScreenRender.readQr(image)
        assertEquals(status.payload, text)
        assertNotNull(PairingInfo.fromJson(text))
    }

    @Test
    fun anOldCodeIsRefusedAfterANewOne() = runBlocking<Unit> {
        val old = scanQr()
        model.newCode()
        val error = runCatching { TransferClient().connect(old) }.exceptionOrNull()
        assertTrue("$error", error is TransferException && error.message!!.contains("did not accept"))
        // The new code works.
        TransferClient().connect(scanQr())
    }

    @Test
    fun cancellingOnThePhoneLeavesNoHalfFile() = runBlocking<Unit> {
        val info = scanQr()
        val client = TransferClient()
        val connection = client.connect(info)
        val big = MadeUpScans.write(phone, "Big scan.pdf", ByteArray(30 * TransferCrypto.CHUNK_SIZE))
        var sentSoFar = 0L
        val sending = launch(Dispatchers.IO) {
            client.sendFile(connection, info, big, "application/pdf") { sent, _ ->
                sentSoFar = sent
                Thread.sleep(30)
            }
        }
        while (sentSoFar == 0L) delay(10)
        withTimeout(3_000) { sending.cancelAndJoin() }

        waitFor { model.activity.value is Activity.Failed }
        val reason = (model.activity.value as Activity.Failed).reason
        assertTrue(reason, reason.contains("stopped sending") && reason.contains("Big scan.pdf"))
        waitFor { Files.list(inbox).use { it.count() } == 0L }
        assertTrue(model.received.value.isEmpty())

        // "OK" goes back to waiting, and the next send works.
        model.dismiss()
        assertEquals(Activity.Waiting, model.activity.value)
        val small = MadeUpScans.write(phone, "Small.pdf", MadeUpScans.pdf("Small"))
        client.sendFile(client.connect(info), info, small, "application/pdf") { _, _ -> }
        assertArrayEquals(small.readBytes(), Files.readAllBytes(inbox.resolve("Small.pdf")))
    }

    @Test
    fun aRememberedPhoneSkipsTheCodeAfterARestart() = runBlocking<Unit> {
        model.setRemember(true)
        val info = scanQr()
        assertTrue(TransferClient().connect(info).trusted)

        // Close and reopen the app: same code, same port.
        model.stop()
        model = newModel()
        model.start()
        assertEquals(info.port, model.port)
        val again = TransferClient().connect(info)
        assertTrue(again.trusted)
        val file = MadeUpScans.write(phone, "After restart.pdf", MadeUpScans.pdf("After restart"))
        TransferClient().sendFile(again, info, file, "application/pdf") { _, _ -> }
        assertArrayEquals(file.readBytes(), Files.readAllBytes(inbox.resolve("After restart.pdf")))

        // Turning it off locks that phone out.
        model.setRemember(false)
        val error = runCatching { TransferClient().connect(info) }.exceptionOrNull()
        assertTrue("$error", error is TransferException)
        assertFalse(store.load().prefs.remember)
        assertEquals(null, store.load().token)
    }

    @Test
    fun aNewNameReachesThePhone() = runBlocking<Unit> {
        model.setName("Office PC")
        assertEquals("Office PC", scanQr().name)
        assertEquals("Office PC", TransferClient().connect(scanQr()).name)
        assertEquals("Office PC", store.load().prefs.name)
    }

    private fun waitFor(ms: Long = 10_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out; activity: ${model.activity.value}")
            Thread.sleep(20)
        }
    }
}
