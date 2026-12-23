package com.scancade.scanner

import android.graphics.Bitmap
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.reminders.ReminderAlarms
import com.scancade.scanner.smart.Box
import com.scancade.scanner.smart.OcrLine
import com.scancade.scanner.smart.OcrWord
import com.scancade.scanner.update.TestRelease
import java.io.ByteArrayInputStream
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The real app, except that tests decide what a page reads as, and no alarms are really set. */
class TestApp : ScancadeApp() {
    val reader = FakeReader()
    val alarms = FakeAlarms()

    /** What GitHub would say the newest version is; null when it can't be reached. */
    @Volatile var newestVersion: String? = null

    /** What its download gives: the real file, unless a test wants something else. */
    @Volatile var updateFile: ByteArray = ByteArray(300_000) { it.toByte() }
    /** Holds the download back until a test lets it go on. */
    @Volatile var updateMayArrive = CountDownLatch(0)

    private val release get() = TestRelease(newestVersion ?: throw UnknownHostException("github.com"), "Scancade-Android.apk", ByteArray(300_000) { it.toByte() })

    override fun createContainer() = AppContainer(
        this, reader, alarms,
        readNewest = { release.answer() },
        openUpdate = {
            updateMayArrive.await(20, TimeUnit.SECONDS)
            ByteArrayInputStream(updateFile)
        },
        updateKey = { TestRelease.keys.public },
    )
}

class FakeReader : TextReader {
    /** Lines of text, from top to bottom, on every page. */
    @Volatile var lines: List<String> = emptyList()
    @Volatile var fails = false
    /** How sure it is of every word. */
    @Volatile var sure = 1f
    /** Quarter turns that bring every page upright. */
    @Volatile var turns = 0

    /** How many photos the app has looked at. It asks for this last, after looking for the page. */
    @Volatile var photosSeen = 0

    override suspend fun quarterTurns(bitmap: Bitmap): Int {
        photosSeen++
        return if (fails) throw IllegalStateException("no text model") else turns
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> {
        if (fails) throw IllegalStateException("no text model")
        val row = bitmap.height / 20f
        return lines.mapIndexed { i, line ->
            var x = row
            OcrLine(line.split(" ").map { word ->
                val box = Box(x, row * (i + 1), x + word.length * row / 2, row * (i + 1.7f))
                x = box.right + row / 2
                OcrWord(word, box, sure)
            })
        }
    }
}

class FakeAlarms : ReminderAlarms {
    val set = mutableMapOf<Long, ReminderEntity>()
    override fun schedule(reminder: ReminderEntity) { set[reminder.id] = reminder }
    override fun ensureScheduled(reminder: ReminderEntity) { set.putIfAbsent(reminder.id, reminder) }
    override fun cancel(reminderId: Long) { set.remove(reminderId) }
}
