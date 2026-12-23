package com.scancade.scanner.desktop

import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.transfer.TransferClient
import com.scancade.scanner.transfer.TransferCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * `gradlew liveCheck`: opens the real Scancade window, listening on 127.0.0.1 only (so Windows
 * doesn't ask about the firewall), with settings and received files in temporary folders.
 * It then reads the QR code off the screen, sends made-up scans with the phone's own code and
 * saves a screenshot of the window at each step to build/live. Only the window is photographed.
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/live").apply { mkdirs() }
    val home = Files.createTempDirectory("scancade-live-home")
    val inbox = Files.createTempDirectory("scancade-live-inbox")
    SettingsStore(home.resolve("settings.properties")).save(Prefs("LIVE-CHECK-PC", inbox, remember = false), null, null)
    System.setProperty("scancade.home", home.toString())
    System.setProperty("scancade.loopbackOnly", "true")
    System.setProperty("scancade.deleteForGood", "true")

    thread(isDaemon = true, name = "live-check") {
        val ok = runCatching { drive(out, inbox.toFile(), home.toFile()) }
            .onFailure { println("LIVE CHECK FAILED: $it"); it.printStackTrace() }
            .isSuccess
        inbox.toFile().deleteRecursively()
        home.toFile().deleteRecursively()
        println(if (ok) "LIVE CHECK OK" else "LIVE CHECK FAILED")
        exitProcess(if (ok) 0 else 1)
    }
    main()
}

private fun drive(out: File, inbox: File, home: File) = runBlocking {
    val window = waitFor("the window") { Window.getWindows().firstOrNull { it is Frame && it.isShowing } }
    SwingUtilities.invokeAndWait {
        window.isAlwaysOnTop = true // so the screenshot shows this window, not whatever is in front
        window.toFront()
    }
    delay(2_500)

    // 1. What the phone's camera sees, once the code is shown: a click where it is hidden.
    val scale = window.graphicsConfiguration.defaultTransform.scaleX
    click(window, Spot((190 * scale).toInt(), (230 * scale).toInt()))
    delay(500)
    val waiting = shoot(window, out, "1-waiting")
    val payload = ScreenRender.readQr(waiting)
    val info = PairingInfo.fromJson(payload) ?: error("the phone can't read the code on screen: $payload")
    println("QR read from the screen: hosts=${info.hosts} port=${info.port} name=${info.name}")

    // 2. The phone says hello.
    val client = TransferClient()
    val connection = client.connect(info)
    delay(700)
    shoot(window, out, "2-connected")

    // 3. A made-up multi-page PDF, sent slowly enough to see the progress bar.
    val phone = Files.createTempDirectory("scancade-live-phone").toFile()
    val pdf = MadeUpScans.write(phone, "Sample report - 21 Dec 2026.pdf", MadeUpScans.pdf("Made-up report") + Random(1).nextBytes(6 * TransferCrypto.CHUNK_SIZE))
    var shot = false
    client.sendFile(connection, info, pdf, "application/pdf") { sent, total ->
        Thread.sleep(250)
        if (!shot && sent >= total / 2) {
            shot = true
            Thread.sleep(300)
            shoot(window, out, "3-receiving")
        }
    }
    client.sendFile(connection, info, MadeUpScans.write(phone, "Sample letter - page 1.jpg", MadeUpScans.pageJpeg(1)), "image/jpeg") { _, _ -> }
    client.sendFile(connection, info, MadeUpScans.write(phone, "Sample letter - page 2.jpg", MadeUpScans.pageJpeg(2)), "image/jpeg") { _, _ -> }
    client.finish(connection, info, 3)
    delay(1_000)
    for (name in listOf("Sample report - 21 Dec 2026.pdf", "Sample letter - page 1.jpg", "Sample letter - page 2.jpg")) {
        check(File(inbox, name).readBytes().contentEquals(File(phone, name).readBytes())) { "$name arrived changed" }
    }

    // Delete with the mouse: the red bin on the newest file (page 2), then Delete in the question.
    val history = File(home, "history.json")
    click(window, coralBin(shoot(window, out, "4-done")))
    delay(900)
    val asked = shoot(window, out, "4a-delete-confirm")
    click(window, coralButton(asked))
    waitFor("page 2 to be deleted", 10_000) { if (File(inbox, "Sample letter - page 2.jpg").exists()) null else true }
    waitFor("page 2 to leave the history", 10_000) { history.readText().takeIf { !it.contains("Sample letter - page 2.jpg") } }
    check(File(inbox, "Sample letter - page 1.jpg").exists() && File(inbox, "Sample report - 21 Dec 2026.pdf").exists()) { "other files were deleted" }
    robot.mouseMove(window.x + 20, window.y + window.height / 2) // off the buttons, so no tooltip shows
    delay(600)
    shoot(window, out, "4b-deleted")

    // 4. The phone gives up halfway.
    val big = MadeUpScans.write(phone, "Cancelled scan.pdf", ByteArray(20 * TransferCrypto.CHUNK_SIZE))
    val second = client.connect(info)
    var sent = 0L
    val sending = launch(Dispatchers.IO) { client.sendFile(second, info, big, "application/pdf") { s, _ -> sent = s; Thread.sleep(80) } }
    while (sent < 4L * TransferCrypto.CHUNK_SIZE) delay(20)
    sending.cancelAndJoin()
    delay(1_000)
    shoot(window, out, "5-failed")
    check(!File(inbox, "Cancelled scan.pdf").exists()) { "a half file was kept" }
    check(inbox.listFiles()!!.none { it.name.endsWith(".part") }) { "a temporary file was left behind" }
    phone.deleteRecursively()

    // 5. A file deleted in Explorer leaves the history by itself (and from the saved history).
    check(history.readText().contains("Sample letter - page 1.jpg")) { "the history wasn't saved" }
    File(inbox, "Sample letter - page 1.jpg").delete()
    waitFor("the deleted file to leave the history", 10_000) {
        history.readText().takeIf { !it.contains("Sample letter - page 1.jpg") }
    }
    check(history.readText().contains("Sample report")) { "other files left the history" }
    delay(500)
    shoot(window, out, "6-deleted-in-folder")
}

private val robot by lazy { Robot() }

/** A point in a screenshot from [shoot], in the window's own pixels at full resolution. */
private data class Spot(val x: Int, val y: Int)

private fun coral(rgb: Int): Boolean {
    val r = rgb shr 16 and 0xFF
    val g = rgb shr 8 and 0xFF
    val b = rgb and 0xFF
    // Px.Coral is #FF6B86.
    return r > 235 && g in 85..130 && b in 115..150
}

/** The topmost red bin button in the list (below the banner, whose robot has a red pixel or two). */
private fun coralBin(image: BufferedImage): Spot {
    val left = image.width / 3
    val top = (left until image.width).let { xs -> (image.height / 2 until image.height).first { y -> xs.any { coral(image.getRGB(it, y)) } } }
    val band = top until minOf(image.height, top + image.height / 20)
    val points = band.flatMap { y -> (left until image.width).filter { coral(image.getRGB(it, y)) }.map { Spot(it, y) } }
    return Spot(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size)
}

/** The filled red button (Delete) in the question: the tallest stack of rows with a long red stretch. */
private fun coralButton(image: BufferedImage): Spot {
    fun longestRun(y: Int): IntRange {
        var best = IntRange.EMPTY
        var start = -1
        for (x in 0..image.width) {
            val hit = x < image.width && coral(image.getRGB(x, y))
            if (hit && start < 0) start = x
            if (!hit && start >= 0) {
                if (x - start > best.count()) best = start until x
                start = -1
            }
        }
        return best
    }
    val minRun = image.width / 40
    val maxRun = image.width / 4 // the dialog's top and bottom edges are wider than this
    val rows = (0 until image.height).filter { longestRun(it).count() in minRun..maxRun }
    var bestRows = IntRange.EMPTY
    var start = -1
    for (i in rows.indices) {
        if (i == 0 || rows[i] != rows[i - 1] + 1) start = rows[i]
        if (rows[i] - start + 1 > bestRows.count()) bestRows = start..rows[i]
    }
    check(bestRows.count() > 10) { "no red button in the question" }
    val middle = (bestRows.first + bestRows.last) / 2
    val run = longestRun(middle)
    return Spot((run.first + run.last) / 2, middle)
}

/** Clicks a point of the last screenshot, converting from screen pixels to Windows' scaled coordinates. */
private fun click(window: Window, spot: Spot) {
    val b = window.bounds
    val i = window.insets
    val scale = window.graphicsConfiguration.defaultTransform.scaleX
    robot.mouseMove((b.x + i.left + spot.x / scale).toInt(), (b.y + 1 + spot.y / scale).toInt())
    robot.delay(150)
    robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
    robot.delay(60)
    robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
}

/**
 * Only the window itself, at full resolution: its bounds minus the invisible resize borders
 * Windows 11 adds at the sides and bottom, which would show slivers of other windows.
 */
private fun shoot(window: Window, out: File, name: String): BufferedImage {
    val b = window.bounds
    val i = window.insets
    val bounds = Rectangle(b.x + i.left, b.y + 1, b.width - i.left - i.right, b.height - i.bottom - 1)
    val capture = Robot().createMultiResolutionScreenCapture(bounds)
    val image = capture.resolutionVariants.maxBy { it.getWidth(null) }
    val buffered = BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_RGB)
    buffered.createGraphics().apply { drawImage(image, 0, 0, null); dispose() }
    ImageIO.write(buffered, "png", File(out, "$name.png"))
    println("screenshot: $name")
    return buffered
}

private suspend fun <T : Any> waitFor(what: String, ms: Long = 30_000, get: () -> T?): T {
    val end = System.currentTimeMillis() + ms
    while (true) {
        get()?.let { return it }
        if (System.currentTimeMillis() > end) error("timed out waiting for $what")
        delay(100)
    }
}
