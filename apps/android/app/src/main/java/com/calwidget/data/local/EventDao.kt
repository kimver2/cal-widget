package com.calwidget.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE deletedAt IS NULL ORDER BY startAt ASC")
    fun observeActiveEvents(): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE deletedAt IS NULL ORDER BY startAt ASC LIMIT :limit")
    suspend fun getActiveEventsSnapshot(limit: Int = 20): List<EventEntity>

    @Query("SELECT * FROM events WHERE deletedAt IS NULL AND isCompleted = 0 ORDER BY startAt ASC")
    suspend fun getActiveIncompleteEvents(): List<EventEntity>

    @Query("SELECT * FROM events WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): EventEntity?

    @Query("SELECT * FROM events WHERE userId = 'local' AND deletedAt IS NULL")
    suspend fun getLocalDraftEvents(): List<EventEntity>

    @Query("SELECT MAX(updatedAt) FROM events WHERE userId != 'local'")
    suspend fun getLastUpdatedAt(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EventEntity)

    @Query("DELETE FROM events")
    suspend fun clearAll()

    @Transaction
    suspend fun mergeDeltaLww(remoteList: List<EventEntity>) {
        for (remote in remoteList) {
            val local = getById(remote.id)
            val remoteMillis = parseIsoMillis(remote.updatedAt)
            val localMillis = local?.let { parseIsoMillis(it.updatedAt) } ?: Long.MIN_VALUE
            if (local == null || remoteMillis > localMillis ||
                (remoteMillis == localMillis && remote.version > local.version)
            ) {
                upsert(remote)
            }
        }
    }

    private fun parseIsoMillis(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
}
