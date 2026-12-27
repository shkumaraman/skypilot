package com.example.schedules

import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.example.R
import com.example.SkyPilotApp
import com.example.accessibility.SkyPilotAccessibilityService
import com.example.device.DeviceControlHelper
import com.example.model.AgentPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScheduleRunnerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var runnerJob: Job? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopExecutionAndSelf()
            return START_NOT_STICKY
        }

        val scheduleId = intent?.getLongExtra(ScheduleAlarmScheduler.EXTRA_SCHEDULE_ID, -1L) ?: -1L
        val targetItemId = intent?.getLongExtra(ScheduleAlarmScheduler.EXTRA_QUEUE_ITEM_ID, -1L) ?: -1L
        val initialNotification = ScheduleNotificationHelper.buildRunnerNotification(
            context = this,
            scheduleTitle = getString(R.string.schedules_title),
            statusText = getString(R.string.notification_schedule_running_default)
        )
        startForegroundCompat(initialNotification)

        if (scheduleId <= 0L) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        ScheduleNotificationHelper.cancelLockedNotification(this, scheduleId)
        runnerJob?.cancel()
        runnerJob = serviceScope.launch {
            executeSchedule(scheduleId, targetItemId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseCpuWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun executeSchedule(scheduleId: Long, targetItemId: Long = -1L) {
        val app = applicationContext as SkyPilotApp
        acquireCpuWakeLock()
        var scheduleTitle = getString(R.string.schedules_title)
        try {
            val loaded = app.scheduleRepository.getScheduleWithItems(scheduleId)
            if (loaded == null) {
                ScheduleNotificationHelper.postResultNotification(
                    this,
                    scheduleId,
                    scheduleTitle,
                    "Task not found",
                    succeeded = false
                )
                return
            }
            val schedule = loaded.schedule
            scheduleTitle = schedule.title

            updateNotification(scheduleTitle, getString(R.string.notification_schedule_running_default))

            if (!app.configState.value.isReadyToRun()) {
                ScheduleNotificationHelper.postResultNotification(
                    this,
                    scheduleId,
                    scheduleTitle,
                    "Verify your API endpoint in the API tab first.",
                    succeeded = false
                )
                return
            }
            if (SkyPilotAccessibilityService.instance == null) {
                ScheduleNotificationHelper.postResultNotification(
                    this,
                    scheduleId,
                    scheduleTitle,
                    "Enable Accessibility Service in Setup first.",
                    succeeded = false
                )
                return
            }

            if (!ensureUnlockedOrSwipeLocal(scheduleId, scheduleTitle)) {
                return
            }

            when (schedule.mode) {
                ScheduleMode.PROMPT -> executePromptMode(app, schedule)
                ScheduleMode.MEDIA_QUEUE -> {
                    val isOnce = schedule.repeatType == RepeatType.ONCE
                    val itemsToRun = if (targetItemId > 0L) {
                        loaded.items.filter { it.id == targetItemId && (!isOnce || !it.isCompleted) }
                    } else {
                        loaded.items.filter { it.scheduledTimeMillis == null && (!isOnce || !it.isCompleted) }
                    }
                    if (itemsToRun.isEmpty()) return
                    executeMediaQueueMode(app, schedule, itemsToRun)
                }
            }
        } catch (_: CancellationException) {
            app.agentController.stop(hideOrb = false, reason = "Task cancelled")
        } catch (e: Exception) {
            ScheduleNotificationHelper.postResultNotification(
                this,
                scheduleId,
                scheduleTitle,
                e.message ?: "Unexpected error",
                succeeded = false
            )
        } finally {
            releaseCpuWakeLock()
            stopForegroundCompat()
            stopSelf()
        }
    }

    /**
     * - If screen lock is None (not locked): proceeds immediately.
     * - If screen lock is Swipe (locked but NOT secure): performs one local upward swipe (0 AI tokens).
     * - If still locked or secure (PIN/Pattern/Password/Biometric): posts the fallback notification.
     */
    private suspend fun ensureUnlockedOrSwipeLocal(scheduleId: Long, title: String): Boolean {
        val keyguard = getSystemService(KeyguardManager::class.java) ?: return true
        if (!keyguard.isKeyguardLocked) return true
        if (keyguard.isKeyguardSecure) {
            ScheduleNotificationHelper.postLockedFallbackNotification(this, scheduleId, title)
            return false
        }
        val service = SkyPilotAccessibilityService.instance
        if (service != null) {
            val (w, h) = service.getScreenSize()
            val startX = w / 2
            val startY = (h * 0.80f).toInt()
            val endY = (h * 0.22f).toInt()
            service.swipe(startX, startY, startX, endY, skipKeyboardGuard = true)
            delay(650L)
        }
        if (keyguard.isKeyguardLocked) {
            ScheduleNotificationHelper.postLockedFallbackNotification(this, scheduleId, title)
            return false
        }
        return true
    }

    private suspend fun executePromptMode(app: SkyPilotApp, schedule: ScheduleEntity) {
        val targetPkg = schedule.targetAppPackage.trim()
        if (targetPkg.isNotEmpty()) {
            updateNotification(schedule.title, "Opening ${schedule.targetAppLabel.ifBlank { targetPkg }}…")
            val opened = SkyPilotAccessibilityService.instance?.openApp(targetPkg)
                ?: DeviceControlHelper.launchPackage(this, targetPkg)
            if (opened) {
                delay(1200L)
            }
        }
        updateNotification(schedule.title, "Running prompt…")
        val result = app.agentController.runGoalAndAwait(
            goal = schedule.promptText,
            unattended = true
        )
        when (result) {
            is AgentPhase.Completed -> {
                ScheduleNotificationHelper.postResultNotification(
                    this,
                    schedule.id,
                    schedule.title,
                    result.summary.ifBlank { "Done" },
                    succeeded = true
                )
            }
            is AgentPhase.Error -> {
                ScheduleNotificationHelper.postResultNotification(
                    this,
                    schedule.id,
                    schedule.title,
                    result.message,
                    succeeded = false
                )
            }
            else -> Unit
        }
    }

    private suspend fun executeMediaQueueMode(
        app: SkyPilotApp,
        schedule: ScheduleEntity,
        items: List<QueueItemEntity>
    ) {
        val sequence = ScheduleValidator.expandQueueSequence(items)
        if (sequence.isEmpty()) {
            ScheduleNotificationHelper.postResultNotification(
                this,
                schedule.id,
                schedule.title,
                "Queue is empty",
                succeeded = false
            )
            return
        }

        val targetPkg = schedule.targetAppPackage.trim()
        val destination = schedule.destinationInstruction.trim()

        if (targetPkg.isNotEmpty()) {
            updateNotification(schedule.title, "Opening ${schedule.targetAppLabel.ifBlank { targetPkg }}…")
            val opened = SkyPilotAccessibilityService.instance?.openApp(targetPkg)
                ?: DeviceControlHelper.launchPackage(this, targetPkg)
            if (opened) {
                delay(1200L)
            }
        }

        var completedCount = 0
        val succeededByItemId = mutableMapOf<Long, Int>()
        val targetRepeatsByItemId = items.associate { it.id to it.repeatCount.coerceAtLeast(1) }
        for ((idx, item) in sequence.withIndex()) {
            val stepLabel = "${idx + 1}/${sequence.size}"
            when (item.type) {
                QueueItemType.IMAGE -> {
                    updateNotification(schedule.title, "Sending $stepLabel: Image")
                    val grantPkg = targetPkg.ifBlank {
                        SkyPilotAccessibilityService.instance?.captureScreenState()?.first.orEmpty()
                    }
                    // Just-in-time clipboard URI copy on Main thread — NEVER pre-populated at save time
                    val uri = withContext(Dispatchers.Main) {
                        ScheduleMediaStore.copyImageUriToClipboard(
                            context = this@ScheduleRunnerService,
                            storedNameOrPath = item.content,
                            targetPackage = grantPkg
                        )
                    }
                    if (uri == null) {
                        ScheduleNotificationHelper.postResultNotification(
                            this,
                            schedule.id,
                            schedule.title,
                            "Image missing at item $stepLabel",
                            succeeded = false
                        )
                        return
                    }
                    val goal = buildImageGoal(schedule.targetAppLabel, destination, idx == 0)
                    val result = app.agentController.runGoalAndAwait(goal, unattended = true)
                    if (result is AgentPhase.Error) {
                        ScheduleNotificationHelper.postResultNotification(
                            this,
                            schedule.id,
                            schedule.title,
                            "Stopped at $stepLabel: ${result.message}",
                            succeeded = false
                        )
                        return
                    }
                    if (result is AgentPhase.Idle) return
                    completedCount += 1
                    val doneForItem = (succeededByItemId[item.id] ?: 0) + 1
                    succeededByItemId[item.id] = doneForItem
                    if (doneForItem >= (targetRepeatsByItemId[item.id] ?: 1)) {
                        app.scheduleRepository.markQueueItemCompleted(schedule.id, item.id)
                    }
                }

                QueueItemType.MESSAGE -> {
                    updateNotification(schedule.title, "Sending $stepLabel: Message")
                    val goal = buildMessageGoal(
                        text = item.content,
                        targetAppLabel = schedule.targetAppLabel,
                        destination = destination,
                        isFirstItem = idx == 0
                    )
                    val result = app.agentController.runGoalAndAwait(goal, unattended = true)
                    if (result is AgentPhase.Error) {
                        ScheduleNotificationHelper.postResultNotification(
                            this,
                            schedule.id,
                            schedule.title,
                            "Stopped at $stepLabel: ${result.message}",
                            succeeded = false
                        )
                        return
                    }
                    if (result is AgentPhase.Idle) return
                    completedCount += 1
                    val doneForItem = (succeededByItemId[item.id] ?: 0) + 1
                    succeededByItemId[item.id] = doneForItem
                    if (doneForItem >= (targetRepeatsByItemId[item.id] ?: 1)) {
                        app.scheduleRepository.markQueueItemCompleted(schedule.id, item.id)
                    }
                }
            }
        }

        ScheduleNotificationHelper.postResultNotification(
            this,
            schedule.id,
            schedule.title,
            "Completed $completedCount/${sequence.size} queued item(s)",
            succeeded = true
        )
    }

    private fun buildImageGoal(
        targetAppLabel: String,
        destination: String,
        isFirstItem: Boolean
    ): String {
        val destPart = if (isFirstItem && destination.isNotBlank()) {
            "First go to destination: $destination. "
        } else {
            ""
        }
        val appPart = if (targetAppLabel.isNotBlank()) " in $targetAppLabel" else " in the current app"
        return "${destPart}Paste the image currently in the clipboard into the message/input area$appPart and tap Send to send it. Do not ask for confirmation; call done once sent."
    }

    private fun buildMessageGoal(
        text: String,
        targetAppLabel: String,
        destination: String,
        isFirstItem: Boolean
    ): String {
        val destPart = if (isFirstItem && destination.isNotBlank()) {
            "First go to destination: $destination. "
        } else {
            ""
        }
        val appPart = if (targetAppLabel.isNotBlank()) " in $targetAppLabel" else " in the current app"
        return "${destPart}Enter this exact message text into the message/input box$appPart and tap Send: \"$text\". Do not ask for confirmation; call done once sent."
    }

    private fun updateNotification(title: String, status: String) {
        val notif = ScheduleNotificationHelper.buildRunnerNotification(this, title, status)
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(ScheduleNotificationHelper.RUNNER_NOTIFICATION_ID, notif)
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ScheduleNotificationHelper.RUNNER_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(ScheduleNotificationHelper.RUNNER_NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private fun stopExecutionAndSelf() {
        val app = applicationContext as? SkyPilotApp
        app?.agentController?.stop(hideOrb = false, reason = "Task stopped by user")
        runnerJob?.cancel()
        runnerJob = null
        releaseCpuWakeLock()
        stopForegroundCompat()
        stopSelf()
    }

    private fun acquireCpuWakeLock() {
        val pm = getSystemService(PowerManager::class.java) ?: return
        if (cpuWakeLock?.isHeld == true) return
        cpuWakeLock = runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SkyPilot:ScheduleRunner").apply {
                setReferenceCounted(false)
                acquire(MAX_RUNNER_WAKELOCK_MS)
            }
        }.getOrNull()
    }

    private fun releaseCpuWakeLock() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release()
        }
        cpuWakeLock = null
    }

    companion object {
        const val ACTION_STOP = "com.example.schedules.ACTION_STOP_RUNNER"
        private const val MAX_RUNNER_WAKELOCK_MS = 10 * 60 * 1000L

        fun start(context: Context, scheduleId: Long, itemId: Long = -1L) {
            val intent = Intent(context, ScheduleRunnerService::class.java).apply {
                putExtra(ScheduleAlarmScheduler.EXTRA_SCHEDULE_ID, scheduleId)
                putExtra(ScheduleAlarmScheduler.EXTRA_QUEUE_ITEM_ID, itemId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
