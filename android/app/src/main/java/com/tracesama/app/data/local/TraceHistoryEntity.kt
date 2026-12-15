package com.tracesama.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trace_history")
data class TraceHistoryEntity(
    @PrimaryKey val jobId: String,
    val title: String,
    val sourceLabel: String,
    val sourceUrl: String?,
    val status: String,
    val inputDurationSeconds: Double?,
    val dedupedFrameCount: Int,
    val matchCount: Int,
    val extendedCutCount: Int,
    val updatedAtEpochMs: Long,
)
