package com.calwidget.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DayHighlightDao {
    @Query("SELECT * FROM calendar_day_highlights WHERE deletedAt IS NULL")
    fun observeActiveHighlights(): Flow<List<DayHighlightEntity>>

    @Query("SELECT * FROM calendar_day_highlights WHERE deletedAt IS NULL")
    suspend fun getActiveHighlightsSnapshot(): List<DayHighlightEntity>

    @Query("SELECT * FROM calendar_day_highlights WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DayHighlightEntity?

    @Query("SELECT * FROM calendar_day_highlights WHERE calendarId = :calendarId AND dateKey = :dateKey LIMIT 1")
    suspend fun getByCalendarAndDate(calendarId: String, dateKey: String): DayHighlightEntity?

    @Query("SELECT MAX(updatedAt) FROM calendar_day_highlights WHERE updatedBy IS NULL OR updatedBy != 'local'")
    suspend fun getLastUpdatedAt(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DayHighlightEntity)

    @Transaction
    suspend fun mergeDeltaLww(remoteList: List<DayHighlightEntity>) {
        for (remote in remoteList) {
            val local = getById(remote.id) ?: getByCalendarAndDate(remote.calendarId, remote.dateKey)
            val remoteMillis = parseIsoMillis(remote.updatedAt)
            val localMillis = local?.let { parseIsoMillis(it.updatedAt) } ?: Long.MIN_VALUE
            if (local == null || remoteMillis > localMillis) {
                upsert(remote)
            }
        }
    }

    @Query("DELETE FROM calendar_day_highlights")
    suspend fun clearAll()

    private fun parseIsoMillis(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
}
