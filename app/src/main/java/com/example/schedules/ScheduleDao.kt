package com.example.schedules

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDao {
    @Transaction
    @Query("SELECT * FROM schedules ORDER BY isEnabled DESC, triggerTimeMillis ASC")
    fun observeAllWithItems(): Flow<List<ScheduleWithItems>>

    @Transaction
    @Query("SELECT * FROM schedules WHERE id = :id LIMIT 1")
    suspend fun getByIdWithItems(id: Long): ScheduleWithItems?

    @Query("SELECT * FROM schedules WHERE isEnabled = 1 ORDER BY triggerTimeMillis ASC")
    suspend fun getEnabledSchedules(): List<ScheduleEntity>

    @Query("SELECT content FROM queue_items WHERE scheduleId = :scheduleId AND type = 'IMAGE'")
    suspend fun getImageFilenamesForSchedule(scheduleId: Long): List<String>

    @Query("SELECT content FROM queue_items WHERE type = 'IMAGE'")
    suspend fun getAllReferencedImageFilenames(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(schedule: ScheduleEntity): Long

    @Update
    suspend fun updateSchedule(schedule: ScheduleEntity)

    @Query("UPDATE schedules SET isEnabled = :enabled, triggerTimeMillis = :triggerTimeMillis WHERE id = :id")
    suspend fun updateScheduleState(id: Long, enabled: Boolean, triggerTimeMillis: Long)

    @Query("DELETE FROM schedules WHERE id = :id")
    suspend fun deleteScheduleById(id: Long)

    @Query("DELETE FROM queue_items WHERE scheduleId = :scheduleId")
    suspend fun deleteQueueItemsForSchedule(scheduleId: Long)

    @Query("SELECT id FROM queue_items WHERE scheduleId = :scheduleId")
    suspend fun getQueueItemIdsForSchedule(scheduleId: Long): List<Long>

    @Query("SELECT * FROM queue_items WHERE scheduleId = :scheduleId ORDER BY orderIndex ASC")
    suspend fun getQueueItemsForSchedule(scheduleId: Long): List<QueueItemEntity>

    @Query("UPDATE queue_items SET scheduledTimeMillis = :scheduledTimeMillis WHERE id = :itemId")
    suspend fun updateQueueItemScheduledTime(itemId: Long, scheduledTimeMillis: Long?)

    @Query("UPDATE queue_items SET isCompleted = :isCompleted WHERE id = :itemId")
    suspend fun updateQueueItemCompleted(itemId: Long, isCompleted: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueItems(items: List<QueueItemEntity>)

    @Transaction
    suspend fun saveScheduleWithItems(
        schedule: ScheduleEntity,
        items: List<QueueItemEntity>
    ): Long {
        val id = if (schedule.id == 0L) {
            insertSchedule(schedule)
        } else {
            updateSchedule(schedule)
            schedule.id
        }
        deleteQueueItemsForSchedule(id)
        if (items.isNotEmpty()) {
            val reindexed = items.mapIndexed { index, item ->
                item.copy(
                    id = 0L,
                    scheduleId = id,
                    repeatCount = item.repeatCount.coerceIn(1, 99),
                    orderIndex = index
                )
            }
            insertQueueItems(reindexed)
        }
        return id
    }
}
