package com.example

import com.example.schedules.QueueDraftItem
import com.example.schedules.QueueItemEntity
import com.example.schedules.QueueItemType
import com.example.schedules.RepeatType
import com.example.schedules.ScheduleMode
import com.example.schedules.ScheduleTimeUtils
import com.example.schedules.ScheduleValidationError
import com.example.schedules.ScheduleValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class SchedulesLogicTest {

    @Test
    fun onceScheduleReturnsFutureTimeOrNullWhenPast() {
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 0)
        val future = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 30)
        val past = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 9, 30)

        assertEquals(
            future,
            ScheduleTimeUtils.computeNextTriggerMillis(future, RepeatType.ONCE, 0, now)
        )
        assertNull(
            ScheduleTimeUtils.computeNextTriggerMillis(past, RepeatType.ONCE, 0, now)
        )
    }

    @Test
    fun dailyScheduleRollsForwardToNextFutureOccurrence() {
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 0)
        val pastToday = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 9, 0)

        val next = ScheduleTimeUtils.computeNextTriggerMillis(pastToday, RepeatType.DAILY, 0, now)
        assertNotNull(next)
        val expected = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 11, 9, 0)
        assertEquals(expected, next)
    }

    @Test
    fun customDaysPicksNextSelectedWeekday() {
        // 2026-06-10 is Wednesday (bit 2). Select Friday (bit 4) only.
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 0)
        val base = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 8, 30)
        val fridayOnlyMask = 1 shl 4

        val next = ScheduleTimeUtils.computeNextTriggerMillis(
            baseTriggerMillis = base,
            repeatType = RepeatType.CUSTOM_DAYS,
            repeatDaysMask = fridayOnlyMask,
            nowMillis = now
        )
        assertEquals(
            ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 12, 8, 30),
            next
        )
    }

    @Test
    fun customDaysReturnsNullWhenNoDaysSelected() {
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 0)
        assertNull(
            ScheduleTimeUtils.computeNextTriggerMillis(now + 60_000L, RepeatType.CUSTOM_DAYS, 0, now)
        )
    }

    @Test
    fun expandQueueSequencePreservesOrderAndRepeatsEachItem() {
        val items = listOf(
            QueueItemEntity(id = 2, scheduleId = 1, type = QueueItemType.MESSAGE, content = "Hi", repeatCount = 2, orderIndex = 1),
            QueueItemEntity(id = 1, scheduleId = 1, type = QueueItemType.IMAGE, content = "img_a.jpg", repeatCount = 3, orderIndex = 0)
        )
        val expanded = ScheduleValidator.expandQueueSequence(items)
        assertEquals(5, expanded.size)
        assertEquals("img_a.jpg", expanded[0].content)
        assertEquals("img_a.jpg", expanded[1].content)
        assertEquals("img_a.jpg", expanded[2].content)
        assertEquals("Hi", expanded[3].content)
        assertEquals("Hi", expanded[4].content)
    }

    @Test
    fun validatorRejectsInvalidStatesAndAcceptsValidSchedules() {
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 0)
        val future = now + 30 * 60_000L

        assertEquals(
            ScheduleValidationError.BlankTitle,
            ScheduleValidator.validate("  ", future, RepeatType.ONCE, 0, ScheduleMode.PROMPT, "Run", emptyList(), now)
        )
        assertEquals(
            ScheduleValidationError.EmptyCustomDays,
            ScheduleValidator.validate("Test", future, RepeatType.CUSTOM_DAYS, 0, ScheduleMode.PROMPT, "Run", emptyList(), now)
        )
        assertEquals(
            ScheduleValidationError.PastTriggerTime,
            ScheduleValidator.validate("Test", now - 60_000L, RepeatType.ONCE, 0, ScheduleMode.PROMPT, "Run", emptyList(), now)
        )
        assertEquals(
            ScheduleValidationError.BlankPrompt,
            ScheduleValidator.validate("Test", future, RepeatType.ONCE, 0, ScheduleMode.PROMPT, "", emptyList(), now)
        )
        assertEquals(
            ScheduleValidationError.EmptyQueue,
            ScheduleValidator.validate("Test", future, RepeatType.ONCE, 0, ScheduleMode.MEDIA_QUEUE, "", emptyList(), now)
        )
        assertEquals(
            ScheduleValidationError.BlankMessageItem,
            ScheduleValidator.validate(
                "Test", future, RepeatType.ONCE, 0, ScheduleMode.MEDIA_QUEUE, "",
                listOf(QueueDraftItem(1L, QueueItemType.MESSAGE, "  ", repeatCount = 1)), now
            )
        )
        assertNull(
            ScheduleValidator.validate(
                "Morning queue", future, RepeatType.DAILY, 0, ScheduleMode.MEDIA_QUEUE, "",
                listOf(
                    QueueDraftItem(1L, QueueItemType.IMAGE, "img_1.jpg", repeatCount = 2),
                    QueueDraftItem(2L, QueueItemType.MESSAGE, "Hello!", repeatCount = 1)
                ),
                now
            )
        )
        assertTrue(ScheduleTimeUtils.formatDaysMask(0b0011111).contains("Mon"))
    }

    @Test
    fun validatorHandlesPerItemScheduledTimes() {
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 0)
        val past = now - 10 * 60_000L
        val future1 = now + 60 * 60_000L
        val future2 = now + 120 * 60_000L

        assertEquals(
            ScheduleValidationError.PastItemTime,
            ScheduleValidator.validate(
                title = "Hourly images",
                triggerTimeMillis = future1,
                repeatType = RepeatType.ONCE,
                repeatDaysMask = 0,
                mode = ScheduleMode.MEDIA_QUEUE,
                promptText = "",
                queueItems = listOf(
                    QueueDraftItem(1L, QueueItemType.IMAGE, "img_1.jpg", repeatCount = 1, scheduledTimeMillis = past)
                ),
                nowMillis = now
            )
        )

        assertNull(
            ScheduleValidator.validate(
                title = "Hourly images",
                triggerTimeMillis = past,
                repeatType = RepeatType.ONCE,
                repeatDaysMask = 0,
                mode = ScheduleMode.MEDIA_QUEUE,
                promptText = "",
                queueItems = listOf(
                    QueueDraftItem(1L, QueueItemType.IMAGE, "img_1.jpg", repeatCount = 1, scheduledTimeMillis = future1),
                    QueueDraftItem(2L, QueueItemType.MESSAGE, "Update", repeatCount = 2, scheduledTimeMillis = future2)
                ),
                nowMillis = now
            )
        )
    }

    @Test
    fun suggestSameDateItemTimeMillisKeepsExactDate() {
        val morning = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 9, 30)
        val nextHour = ScheduleTimeUtils.suggestSameDateItemTimeMillis(morning)
        assertEquals(
            ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 10, 30),
            nextHour
        )

        val lateNight = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 23, 30)
        val clamped = ScheduleTimeUtils.suggestSameDateItemTimeMillis(lateNight)
        assertEquals(
            ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 23, 59),
            clamped
        )
    }

    @Test
    fun validatorSkipsCompletedOnceItemsAndAllowsUntitled() {
        val now = ScheduleTimeUtils.buildTriggerMillis(2026, Calendar.JUNE, 10, 12, 0)
        val past = now - 60 * 60_000L
        val future = now + 60 * 60_000L

        assertNull(
            ScheduleValidator.validate(
                title = "Untitled",
                triggerTimeMillis = future,
                repeatType = RepeatType.ONCE,
                repeatDaysMask = 0,
                mode = ScheduleMode.MEDIA_QUEUE,
                promptText = "",
                queueItems = listOf(
                    QueueDraftItem(1L, QueueItemType.IMAGE, "img_1.jpg", repeatCount = 1, scheduledTimeMillis = past, isCompleted = true),
                    QueueDraftItem(2L, QueueItemType.IMAGE, "img_2.jpg", repeatCount = 1, scheduledTimeMillis = future, isCompleted = false)
                ),
                nowMillis = now
            )
        )

        // When all ONCE items are already completed, editing/saving should not fail on old past times
        assertNull(
            ScheduleValidator.validate(
                title = "Untitled",
                triggerTimeMillis = past,
                repeatType = RepeatType.ONCE,
                repeatDaysMask = 0,
                mode = ScheduleMode.MEDIA_QUEUE,
                promptText = "",
                queueItems = listOf(
                    QueueDraftItem(1L, QueueItemType.IMAGE, "img_1.jpg", repeatCount = 1, scheduledTimeMillis = past, isCompleted = true)
                ),
                nowMillis = now
            )
        )
    }
}
