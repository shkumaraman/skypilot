package com.example.schedules

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.SkyPilotApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScheduleAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra(ScheduleAlarmScheduler.EXTRA_SCHEDULE_ID, -1L)
        if (scheduleId <= 0L) return

        val powerManager = context.getSystemService(PowerManager::class.java)
        @Suppress("DEPRECATION")
        val wakeFlags = PowerManager.FULL_WAKE_LOCK or
            PowerManager.ACQUIRE_CAUSES_WAKEUP or
            PowerManager.ON_AFTER_RELEASE
        val wakeLock = runCatching {
            powerManager?.newWakeLock(wakeFlags, "SkyPilot:ScheduleWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()

        val keyguardManager = context.getSystemService(KeyguardManager::class.java)
        val isSecureLocked = keyguardManager?.isKeyguardLocked == true && keyguardManager.isKeyguardSecure

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? SkyPilotApp
                val loaded = app?.scheduleRepository?.getScheduleWithItems(scheduleId)
                val title = loaded?.schedule?.title.orEmpty()

                // Re-arm repeating schedules or disable one-time schedules right away
                app?.scheduleRepository?.advanceOrDisableAfterFire(scheduleId)

                if (loaded == null || !loaded.schedule.isEnabled) {
                    return@launch
                }

                if (isSecureLocked) {
                    ScheduleNotificationHelper.postLockedFallbackNotification(
                        context = context,
                        scheduleId = scheduleId,
                        title = title
                    )
                } else {
                    runCatching {
                        ScheduleRunnerService.start(context, scheduleId)
                    }.onFailure {
                        ScheduleNotificationHelper.postLockedFallbackNotification(
                            context = context,
                            scheduleId = scheduleId,
                            title = title
                        )
                    }
                }
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val WAKE_LOCK_TIMEOUT_MS = 25_000L
    }
}
