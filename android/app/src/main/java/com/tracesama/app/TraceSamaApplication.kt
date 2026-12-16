package com.tracesama.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.tracesama.app.data.local.SettingsDataStore
import com.tracesama.app.data.local.TraceDatabase
import com.tracesama.app.data.remote.DynamicBaseUrlHolder
import com.tracesama.app.data.remote.TraceApiFactory
import com.tracesama.app.data.repository.TraceRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class TraceSamaApplication : Application(), ImageLoaderFactory {
    lateinit var repository: TraceRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val baseUrlHolder = DynamicBaseUrlHolder("http://sama-server:8000")
        val apiHttpClient = TraceApiFactory.createHttpClient(baseUrlHolder)
        val api = TraceApiFactory.create(baseUrlHolder, apiHttpClient)
        val database = TraceDatabase.build(this)
        val settingsStore = SettingsDataStore(this)
        repository = TraceRepository(
            api = api,
            httpClient = apiHttpClient,
            baseUrlHolder = baseUrlHolder,
            historyDao = database.traceHistoryDao(),
            settingsStore = settingsStore,
        )
    }

    override fun newImageLoader(): ImageLoader {
        // Dedicated OkHttpClient without DynamicBaseUrlHolder so both backend frame URLs
        // AND external SerpApi/Bing match thumbnails load reliably over Tailscale/VPN/LTE.
        val imageClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageClient)
            .respectCacheHeaders(false)
            .networkObserverEnabled(false)
            .build()
    }
}
