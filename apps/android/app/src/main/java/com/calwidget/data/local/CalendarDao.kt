package com.calwidget.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CalendarDao {
    @Query("SELECT * FROM calendars WHERE deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    fun observeActiveCalendars(): Flow<List<CalendarEntity>>

    @Query("SELECT * FROM calendars WHERE deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getActiveCalendarsSnapshot(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE deletedAt IS NULL AND userId != 'local' ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getSyncedActiveCalendarsSnapshot(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CalendarEntity?

    @Query("SELECT MAX(updatedAt) FROM calendars WHERE userId != 'local'")
    suspend fun getLastUpdatedAt(): String?

    @Query("DELETE FROM calendars WHERE userId = 'local'")
    suspend fun deleteLocalPlaceholders()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CalendarEntity)

    @Transaction
    suspend fun mergeDeltaLww(remoteList: List<CalendarEntity>) {
        for (remote in remoteList) {
            val local = getById(remote.id)
            val remoteMillis = parseIsoMillis(remote.updatedAt)
            val localMillis = local?.let { parseIsoMillis(it.updatedAt) } ?: Long.MIN_VALUE
            if (local == null || remoteMillis > localMillis) {
                upsert(remote)
            }
        }
    }

    @Query("DELETE FROM calendars")
    suspend fun clearAll()

    private fun parseIsoMillis(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
}
