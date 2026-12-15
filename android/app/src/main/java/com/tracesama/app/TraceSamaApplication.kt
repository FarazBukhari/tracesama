package com.tracesama.app

import android.app.Application
import com.tracesama.app.data.local.SettingsDataStore
import com.tracesama.app.data.local.TraceDatabase
import com.tracesama.app.data.remote.DynamicBaseUrlHolder
import com.tracesama.app.data.remote.TraceApiFactory
import com.tracesama.app.data.repository.TraceRepository

class TraceSamaApplication : Application() {
    lateinit var repository: TraceRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val baseUrlHolder = DynamicBaseUrlHolder("http://sama-server:8000")
        val api = TraceApiFactory.create(baseUrlHolder)
        val database = TraceDatabase.build(this)
        val settingsStore = SettingsDataStore(this)
        repository = TraceRepository(
            api = api,
            baseUrlHolder = baseUrlHolder,
            historyDao = database.traceHistoryDao(),
            settingsStore = settingsStore,
        )
    }
}
