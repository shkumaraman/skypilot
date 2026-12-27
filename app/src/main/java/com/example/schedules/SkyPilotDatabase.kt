package com.example.schedules

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 2,
    exportSchema = false
)
@TypeConverters(ScheduleTypeConverters::class)
abstract class SkyPilotDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        private const val DB_NAME = "skypilot_schedules.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE queue_items ADD COLUMN scheduledTimeMillis INTEGER")
            }
        }

        @Volatile
        private var instance: SkyPilotDatabase? = null

        fun getInstance(context: Context): SkyPilotDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SkyPilotDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
