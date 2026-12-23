package com.scancade.scanner.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scancade.scanner.MainActivity
import com.scancade.scanner.Pictures
import com.scancade.scanner.TestApp
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class NotificationsTest {

    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private val reminder = ReminderEntity(id = 7, documentId = 42, title = "City Power Co.", message = "Due 5 Jan 2027", triggerAt = 0)

    @Test
    fun showsTheReminderAndOpensItsDocument() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(Notifications.canNotify(app))
        Notifications.showReminder(app, reminder)
        val notification = shown.single()
        assertEquals("City Power Co.", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Due 5 Jan 2027", notification.extras.getString(Notification.EXTRA_TEXT))
        val opens = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, opens.component!!.className)
        assertEquals(42L, opens.getLongExtra(Notifications.EXTRA_DOCUMENT_ID, -1))
    }

    @Test
    fun usesTheNameTheDocumentHasNow() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val repository = app.container.repository
        val page = ScannedPage(Uri.fromFile(Pictures.page(app.container.files.newCameraFile(), 300, 400)), PageFilter.ORIGINAL)
        val document = repository.createFromScan(listOf(page))
        assertTrue(repository.addReminder(document, "Scan 1", "Due 5 Jan 2099", System.currentTimeMillis() + 60_000))
        repository.rename(document, "Electric bill")
        ReminderWorker.remind(app, app.alarms.set.keys.single())
        assertEquals("Electric bill", shown.single().extras.getString(Notification.EXTRA_TITLE))
        // One that was deleted meanwhile shows nothing.
        ReminderWorker.remind(app, 12345)
        assertEquals(1, shown.size)
    }

    @Test
    fun staysQuietWithoutPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(Notifications.canNotify(app))
        Notifications.showReminder(app, reminder)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun picksAUsefulMoment() {
        val now = LocalDateTime.of(2026, 12, 19, 12, 0)
        fun time(kind: DateKind, day: LocalDate) = ReminderScheduler.suggestTime(DetectedDate(day, kind, ""), now)
        assertEquals(LocalDateTime.of(2027, 1, 2, 9, 0), time(DateKind.DUE, LocalDate.of(2027, 1, 5)))
        assertEquals("three days before has passed", LocalDateTime.of(2026, 12, 20, 9, 0), time(DateKind.DUE, LocalDate.of(2026, 12, 21)))
        assertEquals(LocalDateTime.of(2027, 5, 2, 9, 0), time(DateKind.EXPIRY, LocalDate.of(2027, 6, 1)))
        assertNull(time(DateKind.DUE, LocalDate.of(2026, 12, 18)))
    }
}
