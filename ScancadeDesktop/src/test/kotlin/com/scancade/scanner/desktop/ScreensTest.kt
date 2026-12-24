package com.scancade.scanner.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.ui.AppIcon
import com.scancade.scanner.desktop.ui.Confirm
import com.scancade.scanner.desktop.ui.ConfirmDialog
import com.scancade.scanner.desktop.ui.NewsDialog
import com.scancade.scanner.desktop.ui.Notice
import com.scancade.scanner.desktop.ui.NoticeBar
import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.ui.PropertiesDialog
import com.scancade.scanner.desktop.ui.ReceiveActions
import com.scancade.scanner.desktop.ui.ReceiveScreen
import com.scancade.scanner.desktop.ui.SettingsActions
import com.scancade.scanner.desktop.ui.SettingsPanel
import com.scancade.scanner.desktop.ui.SettingsScreen
import com.scancade.scanner.desktop.ui.UpdateActions
import com.scancade.scanner.desktop.ui.UpdateNotice
import com.scancade.scanner.desktop.ui.UpdateSettings
import com.scancade.scanner.desktop.ui.UpdatingScreen
import com.scancade.scanner.update.DownloadState
import com.scancade.scanner.desktop.ui.VERSION
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.theme.ScancadeTheme
import com.scancade.scanner.update.News
import com.scancade.scanner.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalDateTime
import java.time.ZoneId
import javax.imageio.ImageIO

/**
 * Draws every screen and state of the app into build/screens/, at Windows' 150% and 100% scaling,
 * so the look can be checked against the phone app. All names and files are made up.
 */
class ScreensTest {

    private val folder: Path = Paths.get("C:\\Users\\Sample\\Downloads\\Scancade")
    private val prefs = Prefs("SAMPLE-PC", folder, remember = false)
    private val pairing = Pairing.random()
    private val ready = Status.Ready(pairing.qrPayload("SAMPLE-PC", listOf("192.168.1.20"), 48613), listOf("192.168.1.20"), 48613)
    private val now = LocalDateTime.of(2026, 12, 21, 20, 15)

    private val files = listOf(
        file("Receipt - Sample Store - 21 Dec 2026.pdf", 184_320, "application/pdf", now.minusMinutes(11), DocCategory.RECEIPT),
        file("Sample letter - page 2.jpg", 1_420_000, "image/jpeg", now.minusHours(26), DocCategory.LETTER),
        file("Sample letter - page 1.jpg", 1_385_000, "image/jpeg", now.minusHours(26).minusMinutes(1), DocCategory.LETTER),
        file("Study notes.txt", 4_200, "text/plain", now.minusDays(3), DocCategory.NOTES),
    )

    private fun file(name: String, size: Long, mime: String, at: LocalDateTime, type: DocCategory? = null) =
        ReceivedFile(name, folder.resolve(name), size, mime, "Sample Phone", at.atZone(ZoneId.systemDefault()).toInstant(), type = type)

    private fun receive(
        name: String,
        status: Status = ready,
        activity: Activity = Activity.Waiting,
        received: List<ReceivedFile> = emptyList(),
        prefs: Prefs = this.prefs,
        missing: Set<String> = emptySet(),
        confirm: Confirm? = null,
        notice: Notice? = null,
        showing: Boolean = false,
    ) = shoot(name) {
        ReceiveScreen(status, activity, received, prefs, ReceiveActions(), now, exists = { it.fileName.toString() !in missing }, startShowing = showing)
        confirm?.let { ConfirmDialog(it, received.size, recycle = true, onConfirm = {}, onCancel = {}) }
        notice?.let { NoticeBar(it) }
    }

    private fun shoot(name: String, content: @Composable () -> Unit): BufferedImage {
        val big = ScreenRender.render(1.5f) { ScancadeTheme(content) }
        ScreenRender.save(big, "$name@150")
        val small = ScreenRender.render(1f) { ScancadeTheme(content) }
        ScreenRender.save(small, "$name@100")
        assertTrue("$name is drawn", colours(big) > 8)
        return big
    }

    private fun colours(image: BufferedImage): Int {
        val seen = HashSet<Int>()
        for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) seen += image.getRGB(x, y)
        return seen.size
    }

    @Test
    fun waitingForThePhone() {
        val image = receive("1-waiting", showing = true)
        // The phone must be able to read the code as drawn.
        assertNotNull(PairingInfo.fromJson(ScreenRender.readQr(image)))
        val hidden = receive("1-waiting-hidden")
        assertTrue("until it is asked for, nobody can read it", runCatching { ScreenRender.readQr(hidden) }.isFailure)
    }

    @Test
    fun startingUp() = receive("0-starting", status = Status.Starting).let { }

    @Test
    fun phoneConnected() = receive("2-connected", activity = Activity.Connected("Sample Phone")).let { }

    @Test
    fun receivingWithProgress() = receive(
        "3-receiving",
        activity = Activity.Receiving("Sample Phone", 2, "Sample letter - page 2.jpg", 610_000, 1_420_000),
        received = files.drop(2),
    ).let { }

    @Test
    fun done() = receive(
        "4-done",
        activity = Activity.Done("Sample Phone", files.take(3)),
        received = files,
    ).let { }

    @Test
    fun failedWithAPlainReason() = receive(
        "5-failed",
        activity = Activity.Failed(ReceiverModel.explain(com.scancade.scanner.desktop.receive.Problem.CONNECTION_LOST, "Sample letter - page 2.jpg", 1_420_000, folder)),
        received = files.drop(2),
    ).let { }

    @Test
    fun noNetwork() = receive(
        "6-no-network",
        status = Status.Unavailable(
            "This computer isn't connected to a network. Connect it to the same Wi-Fi as your phone; " +
                "the code appears here as soon as it is connected.",
        ),
    ).let { }

    @Test
    fun historyWithOneOnAnUnpluggedDrive() = receive(
        "7-history",
        received = files,
        prefs = prefs.copy(remember = true),
        missing = setOf("Study notes.txt"),
    ).let { }

    @Test
    fun settings() {
        shoot("8-update") {
            ReceiveScreen(ready, Activity.Waiting, emptyList(), prefs, ReceiveActions(), now, notice = { UpdateNotice("0.8.0", UpdateActions()) })
        }
        listOf(
            "8-update-downloading" to DownloadState.Working(23_500_000, 52_334_096),
            "8-update-ready" to DownloadState.Ready("0.9.0"),
            "8-update-failed" to DownloadState.Failed("Windows didn't start the update (Access is denied). Your Scancade is unchanged.", byHand = true),
        ).forEach { (name, getting) ->
            shoot(name) { ReceiveScreen(ready, Activity.Waiting, emptyList(), prefs, ReceiveActions(), now, notice = { UpdateNotice("0.9.0", UpdateActions(), getting) }) }
        }
        val news = News.read(UpdateFile.ownNews())
        shoot("n1-news-after-update") { ReceiveScreen(ready, Activity.Waiting, emptyList(), prefs, ReceiveActions(), now); NewsDialog(news.take(1)) {} }
        shoot("n2-all-news") { SettingsScreen(prefs, VERSION, 0, SettingsActions()); NewsDialog(news) {} }
        // Too plain for the check that something is drawn.
        ScreenRender.save(ScreenRender.render(1f) { ScancadeTheme { UpdatingScreen() } }, "8-updating@100")
        shoot("8-settings-downloading") {
            SettingsPanel(PixelIcons.Sparkle, "Updates") { UpdateSettings(VERSION, UpdateState.Available("0.9.0"), true, UpdateActions(), DownloadState.Working(23_500_000, 52_334_096)) }
        }
        shoot("8-settings-update") {
            SettingsPanel(PixelIcons.Sparkle, "Updates") { UpdateSettings(VERSION, UpdateState.Available("0.8.0"), true, UpdateActions()) }
        }
        shoot("8-settings") { SettingsScreen(prefs, VERSION, 0, SettingsActions()) }
        shoot("9-settings-remembered") { SettingsScreen(prefs.copy(remember = true, name = "Office PC"), VERSION, 4, SettingsActions()) }
    }

    /** In the usual window and in the smallest one, where the name of a file still has to be readable. */
    @Test
    fun properties() {
        val pages = List(3) { PdfPages.Sheet(595.0, 842.0) }
        fun screen(name: String, width: Int, height: Int, content: @Composable () -> Unit) =
            ScreenRender.save(ScreenRender.render(1.5f, width, height, settled = { false }, settleMs = 1_000) { ScancadeTheme(content) }, name)
        val list = @Composable { ReceiveScreen(ready, Activity.Waiting, files, prefs, ReceiveActions(canEdit = { it.mime != "text/plain" }), now, exists = { true }) }
        for ((size, width, height) in listOf(Triple("usual", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP), Triple("smallest", 886, 602))) {
            screen("40-history-$size", width, height) { list() }
            screen("42-type-shown-$size", width, height) {
                ReceiveScreen(ready, Activity.Waiting, files, prefs, ReceiveActions(canEdit = { it.mime != "text/plain" }), now, exists = { true }, typeShown = remember { mutableStateOf(DocCategory.LETTER) })
            }
            screen("42-type-none-$size", width, height) {
                ReceiveScreen(ready, Activity.Waiting, files, prefs, ReceiveActions(), now, exists = { true }, typeShown = remember { mutableStateOf(DocCategory.CONTRACT) })
                ConfirmDialog(Confirm.ClearHistory(DocCategory.LETTER), 2, recycle = true, onConfirm = {}, onCancel = {})
            }
            screen("40-properties-$size", width, height) {
                list()
                PropertiesDialog(files[0], {}, {}, read = { FileDetails(it.size, it.receivedAt, pages = pages) })
            }
        }
        screen("40-properties-gone", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP) { list(); PropertiesDialog(files[1], {}, {}, read = { null }) }
    }

    /** Files that were sent together are one entry; unfolded, each has its own buttons. */
    @Test
    fun filesSentTogether() {
        val letter = (6 downTo 1).map { n ->
            val at = now.minusHours(26).minusSeconds(20L - n)
            ReceivedFile(
                "Sample letter_$n.jpg", folder.resolve("Sample letter").resolve("Sample letter_$n.jpg"), 1_300_000L + 20_000 * n, "image/jpeg", "Sample Phone",
                at.atZone(ZoneId.systemDefault()).toInstant(), batch = "letter", type = DocCategory.LETTER,
            )
        }
        val mixed = listOf(files[3], files[0]).map { it.copy(receivedAt = files[3].receivedAt, batch = "mixed") }
        val all = listOf(files[0]) + letter + mixed
        for ((size, width, height) in listOf(Triple("usual", ScreenRender.WIDTH_DP, ScreenRender.HEIGHT_DP), Triple("smallest", 886, 602))) {
            for ((state, open) in listOf("folded" to emptySet(), "unfolded" to setOf("letter"))) {
                val image = ScreenRender.render(1.5f, width, height, settled = { false }, settleMs = 1_000) {
                    ScancadeTheme {
                        ReceiveScreen(
                            ready, Activity.Waiting, all, prefs, ReceiveActions(canEdit = { it.mime != "text/plain" }), now,
                            exists = { true }, unfolded = remember { mutableStateOf(open) },
                        )
                    }
                }
                ScreenRender.save(image, "41-together-$state-$size")
            }
        }
        receive("41-together-delete", received = all, confirm = Confirm.Delete(letter.reversed()))
    }

    @Test
    fun askingBeforeDeleting() = receive("10-delete-confirm", received = files, confirm = Confirm.Delete(listOf(files[1]))).let { }

    @Test
    fun askingBeforeClearing() = receive("11-clear-confirm", received = files, confirm = Confirm.ClearHistory()).let { }

    @Test
    fun afterDeleting() = receive(
        "12-deleted",
        received = files.drop(1),
        notice = Notice("\"${files[0].name}\" is in the Recycle Bin.", problem = false),
    ).let { }

    @Test
    fun iconsAreTwelveByTwelve() {
        PixelIcons.all.forEach { icon ->
            assertEquals(icon.rows.toString(), 12, icon.width)
            assertEquals(icon.rows.toString(), 12, icon.height)
            assertTrue(icon.rows.all { it.length == 12 })
        }
    }

    /** The .ico for the packaged app, made from the same pixels: build/screens/scancade.ico. */
    @Test
    fun windowsIcon() {
        val dir = System.getProperty("scancade.screens") ?: return
        val sizes = listOf(
            16 to AppIcon.robot().let { it to 16 },
            32 to AppIcon.scale(AppIcon.robot(), 16, 2).let { it to 32 },
            48 to AppIcon.scale(AppIcon.framed(), AppIcon.GRID, 2).let { it to 48 },
            256 to AppIcon.scale(AppIcon.framed(), AppIcon.GRID, 10).let { it to 240 },
        )
        val images = sizes.map { (size, art) ->
            val (pixels, drawn) = art
            val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val offset = (size - drawn) / 2
            image.setRGB(offset, offset, drawn, drawn, pixels, 0, drawn)
            ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray() to size
        }
        val out = ByteArrayOutputStream()
        fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        fun le32(v: Int) { le16(v and 0xFFFF); le16((v ushr 16) and 0xFFFF) }
        le16(0); le16(1); le16(images.size)
        var offset = 6 + 16 * images.size
        for ((png, size) in images) {
            out.write(if (size >= 256) 0 else size); out.write(if (size >= 256) 0 else size)
            out.write(0); out.write(0); le16(1); le16(32); le32(png.size); le32(offset)
            offset += png.size
        }
        images.forEach { out.write(it.first) }
        File(dir, "scancade.ico").writeBytes(out.toByteArray())
        ImageIO.write(ImageIO.read(images.last().first.inputStream()), "png", File(dir, "icon-256.png"))
    }
}
