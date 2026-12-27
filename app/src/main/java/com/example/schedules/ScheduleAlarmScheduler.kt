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

        val manager = alarmManager ?: return false
        val pendingIntent = buildPendingIntent(schedule.id)
        return try {
            if (canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    nextTrigger,
                    pendingIntent
                )
            } else {
                // Graceful fallback when user has not granted exact alarm privilege yet
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    nextTrigger,
                    pendingIntent
                )
            }
            true
        } catch (_: SecurityException) {
            runCatching {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    nextTrigger,
                    pendingIntent
                )
            }.isSuccess
        }
    }

    fun cancel(scheduleId: Long) {
        val manager = alarmManager ?: return
        val pendingIntent = buildPendingIntent(scheduleId)
        runCatching { manager.cancel(pendingIntent) }
        pendingIntent.cancel()
    }

    private fun buildPendingIntent(scheduleId: Long): PendingIntent {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_SCHEDULE
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
            data = Uri.parse("skypilot://schedule/$scheduleId")
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            context,
            scheduleId.toInt(),
            intent,
            flags
        )
    }

    companion object {
        const val ACTION_TRIGGER_SCHEDULE = "com.example.schedules.ACTION_TRIGGER_SCHEDULE"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
    }
}
