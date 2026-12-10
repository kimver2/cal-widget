package com.calwidget.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        CalendarEntity::class,
        EventEntity::class,
        DayHighlightEntity::class,
        BabyProfileEntity::class,
        BabyLogEntity::class,
    ],
    version = 5,
    exportSchema = false
)
@TypeConverters(CalTypeConverters::class)
abstract class CalDatabase : RoomDatabase() {
    abstract fun calendarDao(): CalendarDao
    abstract fun eventDao(): EventDao
    abstract fun dayHighlightDao(): DayHighlightDao
    abstract fun babyProfileDao(): BabyProfileDao
    abstract fun babyLogDao(): BabyLogDao

    companion object {
        @Volatile
        private var INSTANCE: CalDatabase? = null

        fun getInstance(context: Context): CalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CalDatabase::class.java,
                    "cal_widget.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
