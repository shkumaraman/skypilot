package com.example.schedules

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class ScheduleRepository(
    private val context: Context,
    private val dao: ScheduleDao,
    val alarmScheduler: ScheduleAlarmScheduler
) {
    val schedules: Flow<List<ScheduleWithItems>> = dao.observeAllWithItems()

    suspend fun getScheduleWithItems(id: Long): ScheduleWithItems? =
        dao.getByIdWithItems(id)

    suspend fun saveSchedule(
        schedule: ScheduleEntity,
        items: List<QueueItemEntity>
    ): Long = withContext(Dispatchers.IO) {
        val oldImages = if (schedule.id != 0L) {
            dao.getImageFilenamesForSchedule(schedule.id).toSet()
        } else {
            emptySet()
        }
        val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
            baseTriggerMillis = schedule.triggerTimeMillis,
            repeatType = schedule.repeatType,
            repeatDaysMask = schedule.repeatDaysMask
        ) ?: schedule.triggerTimeMillis
        val normalizedSchedule = schedule.copy(
            triggerTimeMillis = nextTrigger,
            isRepeating = schedule.repeatType != RepeatType.ONCE
        )
        val savedId = dao.saveScheduleWithItems(
            schedule = normalizedSchedule,
            items = if (normalizedSchedule.mode == ScheduleMode.MEDIA_QUEUE) items else emptyList()
        )
        val newImages = if (normalizedSchedule.mode == ScheduleMode.MEDIA_QUEUE) {
            items.filter { it.type == QueueItemType.IMAGE }.map { it.content }.toSet()
        } else {
            emptySet()
        }
        val removedImages = oldImages - newImages
        if (removedImages.isNotEmpty()) {
            val allStillReferenced = dao.getAllReferencedImageFilenames().toSet()
            ScheduleMediaStore.deleteFilesQuietly(context, removedImages - allStillReferenced)
        }
        val persisted = normalizedSchedule.copy(id = savedId)
        if (persisted.isEnabled) {
            alarmScheduler.schedule(persisted)
        } else {
            alarmScheduler.cancel(savedId)
        }
        savedId
    }

    suspend fun setEnabled(schedule: ScheduleEntity, enabled: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val targetTrigger = if (enabled) {
                ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = schedule.triggerTimeMillis,
                    repeatType = schedule.repeatType,
                    repeatDaysMask = schedule.repeatDaysMask
                ) ?: return@withContext false
            } else {
                schedule.triggerTimeMillis
            }
            dao.updateScheduleState(schedule.id, enabled, targetTrigger)
            val updated = schedule.copy(isEnabled = enabled, triggerTimeMillis = targetTrigger)
            if (enabled) {
                alarmScheduler.schedule(updated)
            } else {
                alarmScheduler.cancel(schedule.id)
            }
            true
        }

    suspend fun deleteSchedule(scheduleId: Long) = withContext(Dispatchers.IO) {
        alarmScheduler.cancel(scheduleId)
        val images = dao.getImageFilenamesForSchedule(scheduleId).toSet()
        dao.deleteScheduleById(scheduleId)
        if (images.isNotEmpty()) {
            val remaining = dao.getAllReferencedImageFilenames().toSet()
            ScheduleMediaStore.deleteFilesQuietly(context, images - remaining)
        }
    }

    suspend fun advanceOrDisableAfterFire(scheduleId: Long) = withContext(Dispatchers.IO) {
        val loaded = dao.getByIdWithItems(scheduleId)?.schedule ?: return@withContext
        if (!loaded.isEnabled) return@withContext
        if (loaded.repeatType == RepeatType.ONCE) {
            dao.updateScheduleState(loaded.id, enabled = false, triggerTimeMillis = loaded.triggerTimeMillis)
            alarmScheduler.cancel(loaded.id)
        } else {
            val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
                baseTriggerMillis = loaded.triggerTimeMillis,
                repeatType = loaded.repeatType,
                repeatDaysMask = loaded.repeatDaysMask,
                nowMillis = System.currentTimeMillis() + 60_000L
            )
            if (nextTrigger != null) {
                dao.updateScheduleState(loaded.id, enabled = true, triggerTimeMillis = nextTrigger)
                alarmScheduler.schedule(loaded.copy(triggerTimeMillis = nextTrigger))
            } else {
                dao.updateScheduleState(loaded.id, enabled = false, triggerTimeMillis = loaded.triggerTimeMillis)
                alarmScheduler.cancel(loaded.id)
            }
        }
    }

    suspend fun rescheduleAllEnabled() = withContext(Dispatchers.IO) {
        val enabledList = dao.getEnabledSchedules()
        val now = System.currentTimeMillis()
        for (schedule in enabledList) {
            val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
                baseTriggerMillis = schedule.triggerTimeMillis,
                repeatType = schedule.repeatType,
                repeatDaysMask = schedule.repeatDaysMask,
                nowMillis = now
            )
            if (nextTrigger != null) {
                if (nextTrigger != schedule.triggerTimeMillis) {
                    dao.updateScheduleState(schedule.id, enabled = true, triggerTimeMillis = nextTrigger)
                }
                alarmScheduler.schedule(schedule.copy(triggerTimeMillis = nextTrigger))
            } else {
                dao.updateScheduleState(schedule.id, enabled = false, triggerTimeMillis = schedule.triggerTimeMillis)
                alarmScheduler.cancel(schedule.id)
            }
        }
    }
}
