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
        val oldItemIds = if (schedule.id != 0L) {
            dao.getQueueItemIdsForSchedule(schedule.id)
        } else {
            emptyList()
        }
        if (schedule.id != 0L) {
            alarmScheduler.cancelAllForSchedule(schedule.id, oldItemIds)
        }

        val now = System.currentTimeMillis()
        val isRepeating = schedule.repeatType != RepeatType.ONCE
        val normalizedItems = if (schedule.mode == ScheduleMode.MEDIA_QUEUE) {
            items.map { item ->
                val resetItem = if (isRepeating) item.copy(isCompleted = false) else item
                val itemTime = resetItem.scheduledTimeMillis ?: return@map resetItem
                if (!isRepeating && resetItem.isCompleted) return@map resetItem
                val nextItem = ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = itemTime,
                    repeatType = schedule.repeatType,
                    repeatDaysMask = schedule.repeatDaysMask,
                    nowMillis = now
                ) ?: itemTime
                resetItem.copy(scheduledTimeMillis = nextItem)
            }
        } else {
            emptyList()
        }
        val pendingItems = if (isRepeating) normalizedItems else normalizedItems.filterNot { it.isCompleted }
        val hasUnscheduled = schedule.mode == ScheduleMode.PROMPT ||
            pendingItems.any { it.scheduledTimeMillis == null }
        val nextTrigger = if (hasUnscheduled) {
            ScheduleTimeUtils.computeNextTriggerMillis(
                baseTriggerMillis = schedule.triggerTimeMillis,
                repeatType = schedule.repeatType,
                repeatDaysMask = schedule.repeatDaysMask,
                nowMillis = now
            ) ?: schedule.triggerTimeMillis
        } else {
            schedule.triggerTimeMillis
        }
        val normalizedSchedule = schedule.copy(
            triggerTimeMillis = nextTrigger,
            isRepeating = isRepeating
        )
        val savedId = dao.saveScheduleWithItems(
            schedule = normalizedSchedule,
            items = normalizedItems
        )
        val newImages = normalizedItems
            .filter { it.type == QueueItemType.IMAGE }
            .map { it.content }
            .toSet()
        val removedImages = oldImages - newImages
        if (removedImages.isNotEmpty()) {
            val allStillReferenced = dao.getAllReferencedImageFilenames().toSet()
            ScheduleMediaStore.deleteFilesQuietly(context, removedImages - allStillReferenced)
        }
        val persisted = normalizedSchedule.copy(id = savedId)
        val persistedItems = dao.getQueueItemsForSchedule(savedId)
        if (persisted.isEnabled) {
            armTaskAlarms(persisted, persistedItems, now)
        } else {
            alarmScheduler.cancelAllForSchedule(savedId, persistedItems.map { it.id })
        }
        savedId
    }

    suspend fun markQueueItemCompleted(scheduleId: Long, itemId: Long) =
        withContext(Dispatchers.IO) {
            val loaded = dao.getByIdWithItems(scheduleId) ?: return@withContext
            if (loaded.schedule.repeatType != RepeatType.ONCE) return@withContext
            dao.updateQueueItemCompleted(itemId, true)
        }

    suspend fun setEnabled(schedule: ScheduleEntity, enabled: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val items = dao.getQueueItemsForSchedule(schedule.id)
            if (!enabled) {
                dao.updateScheduleState(schedule.id, enabled = false, triggerTimeMillis = schedule.triggerTimeMillis)
                alarmScheduler.cancelAllForSchedule(schedule.id, items.map { it.id })
                return@withContext true
            }

            val pendingItems = if (schedule.repeatType == RepeatType.ONCE) {
                items.filterNot { it.isCompleted }
            } else {
                items
            }
            val hasUnscheduled = schedule.mode == ScheduleMode.PROMPT ||
                pendingItems.any { it.scheduledTimeMillis == null }
            val nextMain = if (hasUnscheduled) {
                ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = schedule.triggerTimeMillis,
                    repeatType = schedule.repeatType,
                    repeatDaysMask = schedule.repeatDaysMask,
                    nowMillis = now
                )
            } else {
                null
            }
            val updatedItems = pendingItems.mapNotNull { item ->
                val raw = item.scheduledTimeMillis ?: return@mapNotNull null
                val next = ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = raw,
                    repeatType = schedule.repeatType,
                    repeatDaysMask = schedule.repeatDaysMask,
                    nowMillis = now
                ) ?: return@mapNotNull null
                if (next != raw) {
                    dao.updateQueueItemScheduledTime(item.id, next)
                }
                item.copy(scheduledTimeMillis = next)
            }
            if (nextMain == null && updatedItems.isEmpty()) {
                return@withContext false
            }
            val targetTrigger = nextMain ?: schedule.triggerTimeMillis
            dao.updateScheduleState(schedule.id, enabled = true, triggerTimeMillis = targetTrigger)
            val updated = schedule.copy(isEnabled = true, triggerTimeMillis = targetTrigger)
            alarmScheduler.cancelAllForSchedule(schedule.id, items.map { it.id })
            if (nextMain != null) {
                alarmScheduler.schedule(updated.copy(triggerTimeMillis = nextMain))
            }
            for (item in updatedItems) {
                alarmScheduler.scheduleItem(updated, item)
            }
            true
        }

    suspend fun deleteSchedule(scheduleId: Long) = withContext(Dispatchers.IO) {
        val oldItemIds = dao.getQueueItemIdsForSchedule(scheduleId)
        alarmScheduler.cancelAllForSchedule(scheduleId, oldItemIds)
        val images = dao.getImageFilenamesForSchedule(scheduleId).toSet()
        dao.deleteScheduleById(scheduleId)
        if (images.isNotEmpty()) {
            val remaining = dao.getAllReferencedImageFilenames().toSet()
            ScheduleMediaStore.deleteFilesQuietly(context, images - remaining)
        }
    }

    suspend fun advanceOrDisableAfterFire(scheduleId: Long, itemId: Long = -1L) =
        withContext(Dispatchers.IO) {
            val loaded = dao.getByIdWithItems(scheduleId) ?: return@withContext
            val schedule = loaded.schedule
            val items = loaded.items
            if (!schedule.isEnabled) return@withContext
            val futureThreshold = System.currentTimeMillis() + 60_000L
            val now = System.currentTimeMillis()

            if (itemId > 0L) {
                val firedItem = items.firstOrNull { it.id == itemId }
                if (schedule.repeatType != RepeatType.ONCE && firedItem?.scheduledTimeMillis != null) {
                    val nextItem = ScheduleTimeUtils.computeNextTriggerMillis(
                        baseTriggerMillis = firedItem.scheduledTimeMillis,
                        repeatType = schedule.repeatType,
                        repeatDaysMask = schedule.repeatDaysMask,
                        nowMillis = futureThreshold
                    )
                    if (nextItem != null) {
                        dao.updateQueueItemScheduledTime(firedItem.id, nextItem)
                        alarmScheduler.scheduleItem(schedule, firedItem.copy(scheduledTimeMillis = nextItem))
                    } else {
                        alarmScheduler.cancelItem(schedule.id, firedItem.id)
                    }
                } else {
                    alarmScheduler.cancelItem(schedule.id, itemId)
                }
                if (schedule.repeatType == RepeatType.ONCE) {
                    val remainingPending = items.filter { it.id != itemId && !it.isCompleted }
                    val hasPendingMain = (schedule.mode == ScheduleMode.PROMPT ||
                        remainingPending.any { it.scheduledTimeMillis == null }) &&
                        schedule.triggerTimeMillis > now + 1_000L
                    val nextOtherItemTime = remainingPending
                        .mapNotNull { it.scheduledTimeMillis }
                        .filter { it > now + 1_000L }
                        .minOrNull()
                    if (!hasPendingMain && nextOtherItemTime == null) {
                        dao.updateScheduleState(schedule.id, enabled = false, triggerTimeMillis = schedule.triggerTimeMillis)
                    }
                }
                return@withContext
            }

            if (schedule.repeatType == RepeatType.ONCE) {
                alarmScheduler.cancel(schedule.id)
                val hasPendingItem = items
                    .filterNot { it.isCompleted }
                    .any { (it.scheduledTimeMillis ?: 0L) > now + 1_000L }
                if (!hasPendingItem) {
                    dao.updateScheduleState(schedule.id, enabled = false, triggerTimeMillis = schedule.triggerTimeMillis)
                }
            } else {
                val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = schedule.triggerTimeMillis,
                    repeatType = schedule.repeatType,
                    repeatDaysMask = schedule.repeatDaysMask,
                    nowMillis = futureThreshold
                )
                if (nextTrigger != null) {
                    dao.updateScheduleState(schedule.id, enabled = true, triggerTimeMillis = nextTrigger)
                    alarmScheduler.schedule(schedule.copy(triggerTimeMillis = nextTrigger))
                } else {
                    alarmScheduler.cancel(schedule.id)
                    val hasPendingItem = items.any { it.scheduledTimeMillis != null }
                    if (!hasPendingItem) {
                        dao.updateScheduleState(schedule.id, enabled = false, triggerTimeMillis = schedule.triggerTimeMillis)
                    }
                }
            }
        }

    suspend fun rescheduleAllEnabled() = withContext(Dispatchers.IO) {
        val enabledList = dao.getEnabledSchedules()
        val now = System.currentTimeMillis()
        for (schedule in enabledList) {
            val items = dao.getQueueItemsForSchedule(schedule.id)
            val armed = armTaskAlarms(schedule, items, now)
            if (!armed) {
                dao.updateScheduleState(schedule.id, enabled = false, triggerTimeMillis = schedule.triggerTimeMillis)
                alarmScheduler.cancelAllForSchedule(schedule.id, items.map { it.id })
            }
        }
    }

    private suspend fun armTaskAlarms(
        schedule: ScheduleEntity,
        items: List<QueueItemEntity>,
        now: Long
    ): Boolean {
        var armedAny = false
        val pendingItems = if (schedule.repeatType == RepeatType.ONCE) {
            items.filterNot { it.isCompleted }
        } else {
            items
        }
        val hasUnscheduled = schedule.mode == ScheduleMode.PROMPT ||
            pendingItems.any { it.scheduledTimeMillis == null }
        if (hasUnscheduled) {
            val nextMain = ScheduleTimeUtils.computeNextTriggerMillis(
                baseTriggerMillis = schedule.triggerTimeMillis,
                repeatType = schedule.repeatType,
                repeatDaysMask = schedule.repeatDaysMask,
                nowMillis = now
            )
            if (nextMain != null) {
                if (nextMain != schedule.triggerTimeMillis) {
                    dao.updateScheduleState(schedule.id, enabled = true, triggerTimeMillis = nextMain)
                }
                if (alarmScheduler.schedule(schedule.copy(triggerTimeMillis = nextMain))) {
                    armedAny = true
                }
            }
        } else {
            alarmScheduler.cancel(schedule.id)
        }

        if (schedule.mode == ScheduleMode.MEDIA_QUEUE) {
            for (item in pendingItems) {
                val rawTime = item.scheduledTimeMillis ?: continue
                val nextItem = ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = rawTime,
                    repeatType = schedule.repeatType,
                    repeatDaysMask = schedule.repeatDaysMask,
                    nowMillis = now
                )
                if (nextItem != null) {
                    if (nextItem != rawTime) {
                        dao.updateQueueItemScheduledTime(item.id, nextItem)
                    }
                    if (alarmScheduler.scheduleItem(schedule, item.copy(scheduledTimeMillis = nextItem))) {
                        armedAny = true
                    }
                } else {
                    alarmScheduler.cancelItem(schedule.id, item.id)
                }
            }
        }
        return armedAny
    }
}
