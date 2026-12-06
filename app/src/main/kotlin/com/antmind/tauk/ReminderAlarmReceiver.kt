package com.antmind.tauk

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val database = ColonyDatabase(context)
            val reminders = database.getScheduledReminders(100)
            database.close()
            reminders.filter { it.triggerAt > System.currentTimeMillis() }.forEach {
                schedule(context, it.id, it.title, it.triggerAt)
            }
            return
        }

        val id = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Colony reminder"
        if (id <= 0L) return

        val database = ColonyDatabase(context)
        val stillScheduled = database.getScheduledReminders(100).any { it.id == id }
        if (!stillScheduled) {
            database.close()
            return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Colony reminders", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val openApp = PendingIntent.getActivity(
            context, id.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("ANTMIND reminder")
            .setContentText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title — check your colony when ready."))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id.toInt(), notification)
        } catch (_: SecurityException) {
            // Android 13+ may block notifications until the user grants permission.
        } finally {
            database.markReminderFired(id)
            database.close()
        }
    }

    companion object {
        const val CHANNEL_ID = "antmind_colony_reminders"
        const val ACTION_FIRE = "com.antmind.tauk.ACTION_REMINDER"
        const val EXTRA_ID = "reminder_id"
        const val EXTRA_TITLE = "reminder_title"

        fun schedule(context: Context, id: Long, title: String, triggerAt: Long) {
            val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
                action = ACTION_FIRE
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TITLE, title)
            }
            val pending = PendingIntent.getBroadcast(
                context, id.toInt(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }

        fun cancel(context: Context, id: Long) {
            val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
                action = ACTION_FIRE
            }
            val pending = PendingIntent.getBroadcast(
                context, id.toInt(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.cancel(pending)
            pending.cancel()
        }
    }
}