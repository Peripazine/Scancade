package com.scancade.scanner

import android.app.Application
import android.content.Context
import com.scancade.scanner.data.DocumentRepository
import com.scancade.scanner.data.FileStore
import com.scancade.scanner.data.ScancadeDatabase
import com.scancade.scanner.data.Settings
import com.scancade.scanner.export.Exporter
import com.scancade.scanner.export.PhoneDownloads
import com.scancade.scanner.export.ReportMaker
import com.scancade.scanner.idphoto.AndroidFaces
import com.scancade.scanner.idphoto.FaceFinder
import com.scancade.scanner.idphoto.SheetMaker
import com.scancade.scanner.ocr.OcrEngine
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.reminders.Notifications
import com.scancade.scanner.reminders.ReminderAlarms
import com.scancade.scanner.reminders.ReminderScheduler
import com.scancade.scanner.sign.MarkShelf
import com.scancade.scanner.smart.WordList
import com.scancade.scanner.transfer.TransferClient
import com.scancade.scanner.ui.capture.CameraOpener
import com.scancade.scanner.ui.capture.PhoneCamera
import com.scancade.scanner.update.UpdateDownload
import com.scancade.scanner.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.InputStream
import java.lang.ref.SoftReference
import java.time.LocalTime
import java.security.PublicKey
import kotlin.concurrent.thread

open class ScancadeApp : Application() {
    lateinit var container: AppContainer
        protected set

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        Notifications.createChannel(this)
        container.repository.resume()
        thread(name = "scancade-tidy") { container.updateDownload.tidy() }
    }

    protected open fun createContainer() = AppContainer(this)
}

/** The words Smart naming knows, and that cut words are completed with. They are let go of when the phone runs short of memory, and read again when needed. */
private class Words(private val context: Context) {
    private var kept = SoftReference<WordList>(null)

    @Synchronized
    fun get(): WordList = kept.get() ?: context.assets.open("words.txt").use(WordList::read).also { kept = SoftReference(it) }
}

/** Simple manual dependency container; swap for Hilt if the app grows. */
class AppContainer(
    context: Context,
    val reader: TextReader = OcrEngine(),
    alarms: ReminderAlarms = ReminderScheduler(context),
    val faces: FaceFinder = AndroidFaces,
    val camera: CameraOpener = PhoneCamera,
    /** Reads which version is the newest. */
    readNewest: () -> String = Updates::fetchNewest,
    openUpdate: (String) -> InputStream = { Updates.open(it).inputStream },
    updateKey: () -> PublicKey = UpdateDownload::releaseKey,
    val downloads: PhoneDownloads = PhoneDownloads(context),
    /** The hour the phone's clock shows. */
    val hourNow: () -> Int = { LocalTime.now().hour },
) {
    val database: ScancadeDatabase = ScancadeDatabase.create(context)
    val files = FileStore(context)
    val settings = Settings(context)
    /** The words Scancade knows. Slow the first time. */
    val words: () -> WordList = Words(context)::get
    val repository = DocumentRepository(database.dao(), files, settings, reader, alarms, words)
    val exporter = Exporter(files, reader)
    val sheetMaker = SheetMaker(files)
    val reportMaker = ReportMaker(files, context.resources)
    val shelf = MarkShelf(File(context.filesDir, "signatures"))
    val transfer = TransferClient()
    val version: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    val updates = Updates(
        "android", version, settings.updates, read = readNewest, key = updateKey,
        ownNews = { context.assets.open("whats-new.txt").bufferedReader().use { it.readText() } },
    )
    val updateDownload = UpdateDownload(
        "android", "Scancade-Android.apk", version, File(context.cacheDir, "updates"),
        CoroutineScope(SupervisorJob() + Dispatchers.IO), readNewest, openUpdate, updateKey,
    )
}
