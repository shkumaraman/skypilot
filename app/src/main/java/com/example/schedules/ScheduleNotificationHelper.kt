package com.example.schedules

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

object ScheduleNotificationHelper {
    const val CHANNEL_ID = "skypilot_schedules"
    const val RUNNER_NOTIFICATION_ID = 5201
    private const val LOCKED_NOTIFICATION_BASE_ID = 5300
    private const val RESULT_NOTIFICATION_BASE_ID = 5500

    const val EXTRA_PENDING_SCHEDULE_ID = "extra_pending_schedule_id"
    const val EXTRA_PENDING_QUEUE_ITEM_ID = "extra_pending_queue_item_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_schedules),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notification_channel_schedules_desc)
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun postLockedFallbackNotification(
        context: Context,
        scheduleId: Long,
        title: String,
        itemId: Long = -1L
    ) {
        ensureChannel(context)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_PENDING_SCHEDULE_ID, scheduleId)
            putExtra(EXTRA_PENDING_QUEUE_ITEM_ID, itemId)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            (LOCKED_NOTIFICATION_BASE_ID + (scheduleId % 100).toInt()),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_skypilot)
            .setContentTitle(context.getString(R.string.notification_schedule_locked_title))
            .setContentText(title.ifBlank { context.getString(R.string.schedules_title) })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(LOCKED_NOTIFICATION_BASE_ID + (scheduleId % 100).toInt(), notification)
        }
    }

    fun cancelLockedNotification(context: Context, scheduleId: Long) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(LOCKED_NOTIFICATION_BASE_ID + (scheduleId % 100).toInt())
        }
    }

    fun buildRunnerNotification(
        context: Context,
        scheduleTitle: String,
        statusText: String
    ): Notification {
        ensureChannel(context)
        val stopIntent = Intent(context, ScheduleRunnerService::class.java).apply {
            action = ScheduleRunnerService.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            RUNNER_NOTIFICATION_ID,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            RUNNER_NOTIFICATION_ID + 1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_skypilot)
            .setContentTitle(
                context.getString(
                    R.string.notification_schedule_running_title,
                    scheduleTitle.ifBlank { context.getString(R.string.schedules_title) }
                )
            )
            .setContentText(statusText)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPendingIntent)
            .addAction(
                R.drawable.ic_notification_skypilot,
                context.getString(R.string.notification_schedule_stop),
                stopPendingIntent
            )
            .build()
    }

    fun postResultNotification(
        context: Context,
        scheduleId: Long,
        title: String,
        detail: String,
        succeeded: Boolean
    ) {
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_skypilot)
            .setContentTitle(
                context.getString(
                    if (succeeded) R.string.notification_schedule_done_title
                    else R.string.notification_schedule_failed_title
                )
            )
            .setContentText("$title · $detail")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(RESULT_NOTIFICATION_BASE_ID + (scheduleId % 100).toInt(), notification)
        }
    }
}
