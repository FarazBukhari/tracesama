package com.tracesama.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TraceHistoryDao {
    @Query("SELECT * FROM trace_history ORDER BY updatedAtEpochMs DESC LIMIT 40")
    fun observeRecent(): Flow<List<TraceHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TraceHistoryEntity)

    @Query("DELETE FROM trace_history WHERE jobId = :jobId")
    suspend fun deleteById(jobId: String)

    @Query("DELETE FROM trace_history")
    suspend fun clearAll()
}
