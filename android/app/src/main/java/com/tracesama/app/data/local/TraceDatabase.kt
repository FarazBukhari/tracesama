package com.tracesama.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [TraceHistoryEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class TraceDatabase : RoomDatabase() {
    abstract fun traceHistoryDao(): TraceHistoryDao

    companion object {
        fun build(context: Context): TraceDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TraceDatabase::class.java,
                "tracesama_local.db",
            ).build()
    }
}
