package com.example.schedules

import androidx.room.Embedded
import androidx.room.Relation
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

enum class ScheduleMode {
    PROMPT,
    MEDIA_QUEUE
}

enum class QueueItemType {
    IMAGE,
    MESSAGE
}

enum class RepeatType {
    ONCE,
    DAILY,
    CUSTOM_DAYS
}

data class ScheduleWithItems(
    @Embedded val schedule: ScheduleEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "scheduleId"
    )
    val rawItems: List<QueueItemEntity> = emptyList()
) {
    val items: List<QueueItemEntity>
        get() = rawItems.sortedBy { it.orderIndex }
}

data class QueueDraftItem(
    val localKey: Long,
    val type: QueueItemType,
    val content: String,
    val repeatCount: Int = 1,
    val isNewlyCopiedFile: Boolean = false,
    val scheduledTimeMillis: Long? = null,
    val isCompleted: Boolean = false
)

object ScheduleTimeUtils {
    /**
     * Bit indices map 0 = Monday .. 6 = Sunday.
     */
    val DAY_SHORT_LABELS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val DAY_TINY_LABELS = listOf("M", "T", "W", "T", "F", "S", "S")
    const val ALL_DAYS_MASK = 0b1111111

    fun calendarDayToBitIndex(calendarDayOfWeek: Int): Int {
        return when (calendarDayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
    }

    fun isDaySelected(mask: Int, dayBitIndex: Int): Boolean {
        if (dayBitIndex !in 0..6) return false
        return (mask and (1 shl dayBitIndex)) != 0
    }

    fun toggleDay(mask: Int, dayBitIndex: Int): Int {
        if (dayBitIndex !in 0..6) return mask
        return mask xor (1 shl dayBitIndex)
    }

    fun formatDaysMask(mask: Int): String {
        val cleaned = mask and ALL_DAYS_MASK
        if (cleaned == 0) return "Custom"
        if (cleaned == ALL_DAYS_MASK) return "Every day"
        return DAY_SHORT_LABELS.filterIndexed { index, _ -> isDaySelected(cleaned, index) }
            .joinToString(", ")
    }

    fun formatRepeatSummary(repeatType: RepeatType, repeatDaysMask: Int): String {
        return when (repeatType) {
            RepeatType.ONCE -> "Once"
            RepeatType.DAILY -> "Daily"
            RepeatType.CUSTOM_DAYS -> formatDaysMask(repeatDaysMask)
        }
    }

    fun buildTriggerMillis(year: Int, monthZeroBased: Int, dayOfMonth: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /**
     * Computes the next valid trigger time strictly after [nowMillis].
     * Returns null when a one-time schedule is already in the past or a custom mask is empty.
     */
    fun computeNextTriggerMillis(
        baseTriggerMillis: Long,
        repeatType: RepeatType,
        repeatDaysMask: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        val baseCal = Calendar.getInstance().apply {
            timeInMillis = baseTriggerMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return when (repeatType) {
            RepeatType.ONCE -> {
                if (baseCal.timeInMillis > nowMillis) baseCal.timeInMillis else null
            }
            RepeatType.DAILY -> {
                val candidate = Calendar.getInstance().apply {
                    timeInMillis = baseCal.timeInMillis
                }
                while (candidate.timeInMillis <= nowMillis) {
                    candidate.add(Calendar.DAY_OF_YEAR, 1)
                }
                candidate.timeInMillis
            }
            RepeatType.CUSTOM_DAYS -> {
                val mask = repeatDaysMask and ALL_DAYS_MASK
                if (mask == 0) return null
                val candidate = Calendar.getInstance().apply {
                    timeInMillis = baseCal.timeInMillis
                }
                for (offset in 0..7) {
                    val bit = calendarDayToBitIndex(candidate.get(Calendar.DAY_OF_WEEK))
                    if (isDaySelected(mask, bit) && candidate.timeInMillis > nowMillis) {
                        return candidate.timeInMillis
                    }
                    candidate.add(Calendar.DAY_OF_YEAR, 1)
                }
                null
            }
        }
    }

    fun formatDateTime(millis: Long): String {
        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        return fmt.format(Date(millis))
    }

    fun formatDate(year: Int, monthZeroBased: Int, dayOfMonth: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
        }
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(cal.time)
    }

    fun formatTime(hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(cal.time)
    }

    fun defaultFutureDateTime(nowMillis: Long = System.currentTimeMillis()): Calendar {
        return Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.MINUTE, 15)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    /**
     * Suggests a staggered time on the EXACT same calendar date as [baseMillis]
     * (never rolls over midnight into the next day).
     */
    fun suggestSameDateItemTimeMillis(baseMillis: Long, hourOffset: Int = 1): Long {
        val baseCal = Calendar.getInstance().apply {
            timeInMillis = baseMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val year = baseCal.get(Calendar.YEAR)
        val month = baseCal.get(Calendar.MONTH)
        val day = baseCal.get(Calendar.DAY_OF_MONTH)
        val targetHour = baseCal.get(Calendar.HOUR_OF_DAY) + hourOffset
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            if (targetHour > 23) {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
            } else {
                set(Calendar.HOUR_OF_DAY, targetHour.coerceAtLeast(0))
                set(Calendar.MINUTE, baseCal.get(Calendar.MINUTE))
            }
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

sealed class ScheduleValidationError {
    data object BlankTitle : ScheduleValidationError()
    data object PastTriggerTime : ScheduleValidationError()
    data object PastItemTime : ScheduleValidationError()
    data object EmptyCustomDays : ScheduleValidationError()
    data object BlankPrompt : ScheduleValidationError()
    data object EmptyQueue : ScheduleValidationError()
    data object BlankMessageItem : ScheduleValidationError()
}

object ScheduleValidator {
    fun validate(
        title: String,
        triggerTimeMillis: Long,
        repeatType: RepeatType,
        repeatDaysMask: Int,
        mode: ScheduleMode,
        promptText: String,
        queueItems: List<QueueDraftItem>,
        nowMillis: Long = System.currentTimeMillis()
    ): ScheduleValidationError? {
        if (title.isBlank()) return ScheduleValidationError.BlankTitle
        if (repeatType == RepeatType.CUSTOM_DAYS && (repeatDaysMask and ScheduleTimeUtils.ALL_DAYS_MASK) == 0) {
            return ScheduleValidationError.EmptyCustomDays
        }
        when (mode) {
            ScheduleMode.PROMPT -> {
                val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
                    baseTriggerMillis = triggerTimeMillis,
                    repeatType = repeatType,
                    repeatDaysMask = repeatDaysMask,
                    nowMillis = nowMillis
                )
                if (nextTrigger == null) return ScheduleValidationError.PastTriggerTime
                if (promptText.isBlank()) return ScheduleValidationError.BlankPrompt
            }
            ScheduleMode.MEDIA_QUEUE -> {
                if (queueItems.isEmpty()) return ScheduleValidationError.EmptyQueue
                if (queueItems.any { it.type == QueueItemType.MESSAGE && it.content.isBlank() }) {
                    return ScheduleValidationError.BlankMessageItem
                }
                val pendingItems = if (repeatType == RepeatType.ONCE) {
                    queueItems.filterNot { it.isCompleted }
                } else {
                    queueItems
                }
                val hasUnscheduled = pendingItems.any { it.scheduledTimeMillis == null }
                if (hasUnscheduled) {
                    val nextTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
                        baseTriggerMillis = triggerTimeMillis,
                        repeatType = repeatType,
                        repeatDaysMask = repeatDaysMask,
                        nowMillis = nowMillis
                    )
                    if (nextTrigger == null) return ScheduleValidationError.PastTriggerTime
                }
                for (item in pendingItems) {
                    val itemTime = item.scheduledTimeMillis ?: continue
                    val nextItemTrigger = ScheduleTimeUtils.computeNextTriggerMillis(
                        baseTriggerMillis = itemTime,
                        repeatType = repeatType,
                        repeatDaysMask = repeatDaysMask,
                        nowMillis = nowMillis
                    )
                    if (nextItemTrigger == null) return ScheduleValidationError.PastItemTime
                }
            }
        }
        return null
    }

    fun expandQueueSequence(items: List<QueueItemEntity>): List<QueueItemEntity> {
        val sorted = items.sortedBy { it.orderIndex }
        val expanded = mutableListOf<QueueItemEntity>()
        for (item in sorted) {
            val count = item.repeatCount.coerceAtLeast(1)
            repeat(count) {
                expanded.add(item)
            }
        }
        return expanded
    }
}
