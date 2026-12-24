package com.scancade.scanner.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.scancade.scanner.MainActivity
import com.scancade.scanner.ScancadeApp
import com.scancade.scanner.R
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** What the repository needs from the alarm side; tests use a stand-in. */
interface ReminderAlarms {
    fun schedule(reminder: ReminderEntity)

    /** Schedules a reminder only if it isn't waiting already, e.g. after moving to a new phone. */
    fun ensureScheduled(reminder: ReminderEntity)

    fun cancel(reminderId: Long)
}

/** WorkManager keeps scheduled reminders across reboots without needing exact-alarm permission. */
class ReminderScheduler(private val context: Context) : ReminderAlarms {

    override fun schedule(reminder: ReminderEntity) = enqueue(reminder, ExistingWorkPolicy.REPLACE)

    override fun ensureScheduled(reminder: ReminderEntity) = enqueue(reminder, ExistingWorkPolicy.KEEP)

    private fun enqueue(reminder: ReminderEntity, ifExists: ExistingWorkPolicy) {
        val delay = (reminder.triggerAt - System.currentTimeMillis()).coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_ID to reminder.id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(reminder.id), ifExists, request)
    }

    override fun cancel(reminderId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(reminderId))
        // Also take down a notification that is already showing; its document may be gone.
        NotificationManagerCompat.from(context).cancel(reminderId.toInt())
    }

    private fun workName(id: Long) = "reminder_$id"

    companion object {
        /**
         * When to remind about a date found on a document: a month before an expiry
         * (time to renew), three days before a due date. Falls back to closer times
         * if those are already past. Returns null for past dates.
         */
        fun suggestTime(date: DetectedDate, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
            val morning = LocalTime.of(9, 0)
            val candidates: List<LocalDate> = when (date.kind) {
                DateKind.EXPIRY -> listOf(date.date.minusDays(30), date.date.minusDays(7), date.date.minusDays(1), date.date)
                DateKind.DUE, DateKind.CUT_OFF -> listOf(date.date.minusDays(3), date.date.minusDays(1), date.date)
                else -> listOf(date.date)
            }
            return candidates.map { it.atTime(morning) }.firstOrNull { it.isAfter(now) }
        }

        fun toEpochMillis(time: LocalDateTime): Long = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        remind(applicationContext as ScancadeApp, inputData.getLong(KEY_ID, -1))
        return Result.success()
    }

    companion object {
        const val KEY_ID = "reminder_id"

        /** Shows reminder [id], if it is still there, under the name its document has now. */
        suspend fun remind(app: ScancadeApp, id: Long) {
            val dao = app.container.database.dao()
            val reminder = dao.getReminder(id) ?: return
            val title = dao.getDocument(reminder.documentId)?.title ?: reminder.title
            Notifications.showReminder(app, reminder.copy(title = title))
        }
    }
}

object Notifications {
    private const val CHANNEL_ID = "reminders"
    const val EXTRA_DOCUMENT_ID = "document_id"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminder_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.reminder_channel_desc) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** False if the permission was refused, or notifications were turned off in the phone's settings. */
    fun canNotify(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun showReminder(context: Context, reminder: ReminderEntity) {
        if (!canNotify(context)) return
        val open = Intent(context, MainActivity::class.java).apply {
            // Reuses the open app instead of restarting it, which would drop what is on screen.
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_DOCUMENT_ID, reminder.documentId)
        }
        val pending = PendingIntent.getActivity(
            context,
            reminder.id.toInt(),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(reminder.title)
            .setContentText(reminder.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.message))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(reminder.id.toInt(), notification)
        } catch (_: SecurityException) {
            // Permission was revoked between the check and the call.
        }
    }
}
