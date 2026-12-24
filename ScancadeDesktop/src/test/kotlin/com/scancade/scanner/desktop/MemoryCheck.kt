package com.scancade.scanner.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.scancade.scanner.desktop.ui.ScancadeApp
import com.scancade.scanner.desktop.windows.WindowsRecognition
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * `gradlew memoryCheck`: opens the real window (127.0.0.1 only, temporary folders), and says how much memory
 * and processor time Scancade takes while it waits, while made-up photos of 12 million pixels are edited and
 * saved, and after that (with 0 photos, only while it waits). "Memory" is the number Task Manager shows. The clicks go straight to the window: the
 * mouse on the screen doesn't move.
 */
fun main(args: Array<String>) {
    val photos = (args.firstOrNull()?.toIntOrNull() ?: 4)
    val home = Files.createTempDirectory("scancade-memory-home")
    val inbox = Files.createTempDirectory("scancade-memory-inbox")
    val folder = Files.createDirectories(File(System.getProperty("java.io.tmpdir"), "scancade-memory-photos").toPath())
    val pictures = (1..photos).map { n ->
        folder.resolve("Sample photo $n.jpg").also { if (!Files.exists(it)) makePhoto(n, it) }
    }
    SettingsStore(home.resolve("settings.properties")).save(Prefs("MEMORY-PC", inbox, remember = false, pictures = folder, picturesByName = true), null, null)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val model = ReceiverModel(
        SettingsStore(home.resolve("settings.properties")), HistoryStore(home.resolve("history.json")), scope, loopbackOnly = true,
        recycle = { Files.deleteIfExists(it) },
    )
    model.start()
    var window: java.awt.Frame? = null
    var opened = false
    thread(isDaemon = true, name = "memory-check") {
        val ok = runCatching {
            while (window?.isShowing != true) Thread.sleep(50)
            drive(window!!, inbox, photos) { opened }
        }.onFailure { println("MEMORY CHECK FAILED: $it") }.isSuccess
        listOf(home, inbox).forEach { it.toFile().deleteRecursively() }
        exitProcess(if (ok) 0 else 1)
    }
    application {
        Window(onCloseRequest = ::exitApplication, state = rememberWindowState(width = 1080.dp, height = 780.dp), title = "Scancade memory check") {
            this@Window.window.minimumSize = Dimension(900, 640)
            window = this@Window.window
            LaunchedEffect(Unit) { Memory.freeSoon(deep = true) } // As in Main.kt.
            ScancadeApp(model, this@Window.window, newWorkFolder = { opened = true; home.resolve("editing").resolve("one") }, reader = { WindowsRecognition.text })
        }
    }
}

/** Kept in the temporary folder, so that from the second run on only Scancade itself is measured. */
private fun makePhoto(n: Int, file: Path) {
    Files.write(file, MadeUpPhotos.pageOnTable(seed = n, width = 4000, height = 3000, degrees = 3.0 + n).jpeg())
}

private fun drive(window: java.awt.Frame, inbox: Path, photos: Int, opened: () -> Boolean) {
    val meter = Meter()
    // The same size as the test pictures of the screens, so places on them can be clicked.
    SwingUtilities.invokeAndWait {
        val i = window.insets
        window.setSize(1080 + i.left + i.right, 780 + i.top + i.bottom)
    }
    Thread.sleep(6_000)
    meter.phase("just started")
    Thread.sleep(8_000)
    meter.phase("waiting for the phone")
    if (photos == 0) return

    click(window, 192, 449) // Import pictures
    Thread.sleep(3_000)
    shot(window, "import")
    meter.phase("choosing pictures")
    // The first of the photos that lie side by side, then those after it.
    for (n in 0 until minOf(photos, 5)) {
        click(window, 320 + n * 159, 215)
        Thread.sleep(450)
    }
    shot(window, "chosen")
    click(window, 980, 718) // Open
    Thread.sleep(7_000)
    shot(window, "opened")
    check(opened()) { "the pictures weren't opened: has a button moved?" }
    meter.phase("$photos photos opened")
    // Each of the other pages, then a filter on it.
    val thumbs = listOf(366, 536, 700)
    for (n in 2..minOf(photos, 4)) {
        click(window, 86, thumbs[n - 2])
        Thread.sleep(1_500)
        click(window, 765, 450) // B&W
        Thread.sleep(1_000)
    }
    meter.phase("every page edited")
    click(window, 1018, 30) // Save
    Thread.sleep(2_500)
    shot(window, "save")
    meter.phase("looking at the preview")
    click(window, 942, 720)
    val end = System.currentTimeMillis() + 20_000
    while (!saved(inbox)) {
        check(System.currentTimeMillis() < end) { "nothing was saved" }
        Thread.sleep(50)
    }
    meter.phase("saved as a PDF")
    Thread.sleep(8_000)
    meter.phase("back to waiting")
    Thread.sleep(8_000)
    meter.phase("a little later")
}

private fun saved(inbox: Path) = inbox.toFile().list().orEmpty().any { it.endsWith(".pdf") }

private fun shot(window: java.awt.Frame, name: String) {
    System.getProperty("scancade.shot")?.let { shoot(window, File(it, "$name.png")) }
}

/** What the window shows, for finding out why a click missed. Only the window is photographed. */
private fun shoot(window: java.awt.Frame, to: File) {
    SwingUtilities.invokeAndWait { window.isAlwaysOnTop = true; window.toFront() }
    Thread.sleep(500)
    val pane = (window as javax.swing.JFrame).contentPane
    javax.imageio.ImageIO.write(java.awt.Robot().createScreenCapture(java.awt.Rectangle(pane.locationOnScreen, pane.size)), "png", to)
    SwingUtilities.invokeAndWait { window.isAlwaysOnTop = false }
}

/** A click at a place in the window, given to the window itself. */
private fun click(window: java.awt.Frame, x: Int, y: Int) = SwingUtilities.invokeAndWait {
    val pane = (window as javax.swing.JFrame).contentPane
    val target = deepest(pane, x, y)
    val at = SwingUtilities.convertPoint(pane, x, y, target)
    fun send(id: Int, buttons: Int, button: Int) = target.dispatchEvent(
        MouseEvent(target, id, System.currentTimeMillis(), buttons, at.x, at.y, 1, false, button),
    )
    send(MouseEvent.MOUSE_MOVED, 0, MouseEvent.NOBUTTON)
    send(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
    send(MouseEvent.MOUSE_RELEASED, 0, MouseEvent.BUTTON1)
}

private fun deepest(root: Component, x: Int, y: Int): Component {
    var here = root
    var px = x
    var py = y
    while (here is Container) {
        val next = here.components.firstOrNull { it.isVisible && it.bounds.contains(px, py) } ?: break
        px -= next.x
        py -= next.y
        here = next
    }
    return here
}

/** Prints, for the time since the last phase: memory now and at most, and how busy the processor was. */
private class Meter {
    private val system = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    private val heap = ManagementFactory.getMemoryMXBean()
    @Volatile private var most = 0L
    @Volatile private var mostHeap = 0L
    private var since = System.nanoTime()
    private var cpu = system.processCpuTime

    init {
        thread(isDaemon = true, name = "meter") {
            while (true) {
                most = maxOf(most, memory().privateWorking)
                mostHeap = maxOf(mostHeap, heap.heapMemoryUsage.committed)
                Thread.sleep(40)
            }
        }
    }

    fun phase(name: String) {
        val now = System.nanoTime()
        val used = system.processCpuTime
        val m = memory()
        println(
            "%-24s memory %5d MB (at most %5d)   Java heap %4d MB (at most %4d)   committed %5d MB   processor %4d%% of one core over %.0f s".format(
                name, m.privateWorking shr 20, most shr 20, heap.heapMemoryUsage.committed shr 20, mostHeap shr 20, m.committed shr 20,
                100 * (used - cpu) / (now - since), (now - since) / 1e9,
            ),
        )
        most = 0
        mostHeap = 0
        since = now
        cpu = used
    }

    private class Memory(val privateWorking: Long, val committed: Long)

    private fun memory(): Memory {
        val counters = Counters()
        counters.cb = counters.size()
        if (!Kernel.IT.K32GetProcessMemoryInfo(Kernel.IT.GetCurrentProcess(), counters, counters.cb)) return Memory(0, 0)
        return Memory(counters.PrivateWorkingSetSize, counters.PrivateUsage)
    }
}

@Suppress("PropertyName", "FunctionName")
internal interface Kernel : StdCallLibrary {
    fun GetCurrentProcess(): Pointer
    fun K32GetProcessMemoryInfo(process: Pointer, counters: Counters, size: Int): Boolean

    companion object {
        val IT: Kernel = Native.load("kernel32", Kernel::class.java)
    }
}

/** Windows' PROCESS_MEMORY_COUNTERS_EX2. */
@Suppress("PropertyName")
@Structure.FieldOrder(
    "cb", "PageFaultCount", "PeakWorkingSetSize", "WorkingSetSize", "QuotaPeakPagedPoolUsage", "QuotaPagedPoolUsage", "QuotaPeakNonPagedPoolUsage",
    "QuotaNonPagedPoolUsage", "PagefileUsage", "PeakPagefileUsage", "PrivateUsage", "PrivateWorkingSetSize", "SharedCommitUsage",
)
internal class Counters : Structure() {
    @JvmField var cb = 0
    @JvmField var PageFaultCount = 0
    @JvmField var PeakWorkingSetSize = 0L
    @JvmField var WorkingSetSize = 0L
    @JvmField var QuotaPeakPagedPoolUsage = 0L
    @JvmField var QuotaPagedPoolUsage = 0L
    @JvmField var QuotaPeakNonPagedPoolUsage = 0L
    @JvmField var QuotaNonPagedPoolUsage = 0L
    @JvmField var PagefileUsage = 0L
    @JvmField var PeakPagefileUsage = 0L
    @JvmField var PrivateUsage = 0L
    @JvmField var PrivateWorkingSetSize = 0L
    @JvmField var SharedCommitUsage = 0L
}
