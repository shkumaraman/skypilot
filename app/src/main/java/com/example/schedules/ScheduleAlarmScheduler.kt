package com.example.schedules

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

class ScheduleAlarmScheduler(private val context: Context) {

    private val alarmManager: AlarmManager?
        get() = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun schedule(schedule: ScheduleEntity): Boolean {
        if (!schedule.isEnabled) {
            cancel(schedule.id)
            return false
        }
        val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
            baseTriggerMillis = schedule.triggerTimeMillis,
            repeatType = schedule.repeatType,
            repeatDaysMask = schedule.repeatDaysMask
        ) ?: return false
        return scheduleAt(schedule.id, itemId = -1L, triggerAtMillis = nextTrigger)
    }

    fun scheduleItem(schedule: ScheduleEntity, item: QueueItemEntity): Boolean {
        if (!schedule.isEnabled || item.id <= 0L) {
            cancelItem(schedule.id, item.id)
            return false
        }
        val baseTime = item.scheduledTimeMillis ?: return false
        val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
            baseTriggerMillis = baseTime,
            repeatType = schedule.repeatType,
            repeatDaysMask = schedule.repeatDaysMask
        ) ?: return false
        return scheduleAt(schedule.id, itemId = item.id, triggerAtMillis = nextTrigger)
    }

    private fun scheduleAt(scheduleId: Long, itemId: Long, triggerAtMillis: Long): Boolean {
        val manager = alarmManager ?: return false
        val pendingIntent = buildPendingIntent(scheduleId, itemId)
        return try {
            if (canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                // Graceful fallback when user has not granted exact alarm privilege yet
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
            true
        } catch (_: SecurityException) {
            runCatching {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }.isSuccess
        }
    }

    fun cancel(scheduleId: Long) {
        cancelTarget(scheduleId, itemId = -1L)
    }

    fun cancelItem(scheduleId: Long, itemId: Long) {
        if (itemId <= 0L) return
        cancelTarget(scheduleId, itemId)
    }

    fun cancelAllForSchedule(scheduleId: Long, itemIds: List<Long>) {
        cancel(scheduleId)
        for (itemId in itemIds) {
            cancelItem(scheduleId, itemId)
        }
    }

    private fun cancelTarget(scheduleId: Long, itemId: Long) {
        val manager = alarmManager ?: return
        val pendingIntent = buildPendingIntent(scheduleId, itemId)
        runCatching { manager.cancel(pendingIntent) }
        pendingIntent.cancel()
    }

    private fun buildPendingIntent(scheduleId: Long, itemId: Long): PendingIntent {
        val isItem = itemId > 0L
        val uriString = if (isItem) {
            "skypilot://schedule/$scheduleId/item/$itemId"
        } else {
            "skypilot://schedule/$scheduleId"
        }
        val requestCode = if (isItem) {
            ("item:$scheduleId:$itemId".hashCode() and 0x3FFFFFFF) or 0x40000000
        } else {
            scheduleId.toInt()
        }
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULE
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
            putExtra(EXTRA_QUEUE_ITEM_ID, if (isItem) itemId else -1L)
            data = Uri.parse(uriString)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            flags
        )
    }

    companion object {
        const val ACTION_TRIGGER_SCHEDULE = "com.example.schedules.ACTION_TRIGGER_SCHEDULE"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        const val EXTRA_QUEUE_ITEM_ID = "extra_queue_item_id"
    }
}
