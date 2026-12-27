package com.example.schedules

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val triggerTimeMillis: Long,
    val mode: ScheduleMode,
    val promptText: String = "",
    val isEnabled: Boolean = true,
    val isRepeating: Boolean = false,
    val repeatType: RepeatType = RepeatType.ONCE,
    val repeatDaysMask: Int = 0,
    val targetAppPackage: String = "",
    val targetAppLabel: String = "",
    val destinationInstruction: String = ""
)

@Entity(
    tableName = "queue_items",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("scheduleId")]
)
data class QueueItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val scheduleId: Long,
    val type: QueueItemType,
    val content: String,
    val repeatCount: Int = 1,
    val orderIndex: Int = 0,
    val scheduledTimeMillis: Long? = null,
    val isCompleted: Boolean = false
)
