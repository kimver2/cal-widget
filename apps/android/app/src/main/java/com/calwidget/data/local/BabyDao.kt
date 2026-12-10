package com.calwidget.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BabyProfileDao {
    @Query("SELECT * FROM baby_profiles WHERE deletedAt IS NULL ORDER BY createdAt ASC")
    fun observeActiveProfiles(): Flow<List<BabyProfileEntity>>

    @Query("SELECT * FROM baby_profiles WHERE deletedAt IS NULL ORDER BY createdAt ASC")
    suspend fun getActiveProfilesSnapshot(): List<BabyProfileEntity>

    @Query("SELECT * FROM baby_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): BabyProfileEntity?

    @Query("SELECT MAX(updatedAt) FROM baby_profiles WHERE createdBy IS NULL OR createdBy != 'local'")
    suspend fun getLastUpdatedAt(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BabyProfileEntity)

    @Transaction
    suspend fun mergeDeltaLww(remoteList: List<BabyProfileEntity>) {
        for (remote in remoteList) {
            val local = getById(remote.id)
            val remoteMillis = parseIsoMillis(remote.updatedAt)
            val localMillis = local?.let { parseIsoMillis(it.updatedAt) } ?: Long.MIN_VALUE
            if (local == null || remoteMillis > localMillis) {
                upsert(remote)
            }
        }
    }

    @Query("DELETE FROM baby_profiles")
    suspend fun clearAll()

    @Query("DELETE FROM baby_profiles WHERE createdBy = 'local'")
    suspend fun deleteLocalPlaceholders()

    private fun parseIsoMillis(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
}

@Dao
interface BabyLogDao {
    @Query("SELECT * FROM baby_logs WHERE deletedAt IS NULL ORDER BY startedAt DESC")
    fun observeActiveLogs(): Flow<List<BabyLogEntity>>

    @Query("SELECT * FROM baby_logs WHERE deletedAt IS NULL ORDER BY startedAt DESC LIMIT :limit")
    suspend fun getActiveLogsSnapshot(limit: Int = 60): List<BabyLogEntity>

    @Query("SELECT * FROM baby_logs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): BabyLogEntity?

    @Query("SELECT MAX(updatedAt) FROM baby_logs WHERE recordedBy != 'local'")
    suspend fun getLastUpdatedAt(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BabyLogEntity)

    @Transaction
    suspend fun mergeDeltaLww(remoteList: List<BabyLogEntity>) {
        for (remote in remoteList) {
            val local = getById(remote.id)
            val remoteMillis = parseIsoMillis(remote.updatedAt)
            val localMillis = local?.let { parseIsoMillis(it.updatedAt) } ?: Long.MIN_VALUE
            if (local == null || remoteMillis > localMillis) {
                upsert(remote)
            }
        }
    }

    @Query("DELETE FROM baby_logs")
    suspend fun clearAll()

    private fun parseIsoMillis(iso: String): Long =
        runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)
}
