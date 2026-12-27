package com.example.schedules

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class ScheduleTypeConverters {
    @TypeConverter
    fun fromScheduleMode(mode: ScheduleMode): String = mode.name

    @TypeConverter
    fun toScheduleMode(raw: String): ScheduleMode =
        runCatching { ScheduleMode.valueOf(raw) }.getOrDefault(ScheduleMode.PROMPT)

    @TypeConverter
    fun fromQueueItemType(type: QueueItemType): String = type.name

    @TypeConverter
    fun toQueueItemType(raw: String): QueueItemType =
        runCatching { QueueItemType.valueOf(raw) }.getOrDefault(QueueItemType.MESSAGE)

    @TypeConverter
    fun fromRepeatType(type: RepeatType): String = type.name

    @TypeConverter
    fun toRepeatType(raw: String): RepeatType =
        runCatching { RepeatType.valueOf(raw) }.getOrDefault(RepeatType.ONCE)
}

@Database(
    entities = [ScheduleEntity::class, QueueItemEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(ScheduleTypeConverters::class)
abstract class SkyPilotDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        private const val DB_NAME = "skypilot_schedules.db"

        @Volatile
        private var instance: SkyPilotDatabase? = null

        fun getInstance(context: Context): SkyPilotDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SkyPilotDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
