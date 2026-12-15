package com.tracesama.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.traceSettingsStore by preferencesDataStore(name = "tracesama_settings")

data class UserSettings(
    val baseUrl: String = "http://sama-server:8000",
    val extractionMode: String = "scene",
    val intervalSeconds: Double = 2.0,
    val sceneThreshold: Double = 0.35,
    val maxFrames: Int = 12,
    val searchProvider: String = "auto",
    val reduceMotionOverride: Boolean = false,
)

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val BaseUrl = stringPreferencesKey("base_url")
        val ExtractionMode = stringPreferencesKey("extraction_mode")
        val IntervalSeconds = doublePreferencesKey("interval_seconds")
        val SceneThreshold = doublePreferencesKey("scene_threshold")
        val MaxFrames = intPreferencesKey("max_frames")
        val SearchProvider = stringPreferencesKey("search_provider")
        val ReduceMotionOverride = booleanPreferencesKey("reduce_motion_override")
    }

    val settingsFlow: Flow<UserSettings> = context.traceSettingsStore.data.map { prefs ->
        UserSettings(
            baseUrl = prefs[Keys.BaseUrl] ?: "http://sama-server:8000",
            extractionMode = prefs[Keys.ExtractionMode] ?: "scene",
            intervalSeconds = prefs[Keys.IntervalSeconds] ?: 2.0,
            sceneThreshold = prefs[Keys.SceneThreshold] ?: 0.35,
            maxFrames = prefs[Keys.MaxFrames] ?: 12,
            searchProvider = prefs[Keys.SearchProvider] ?: "auto",
            reduceMotionOverride = prefs[Keys.ReduceMotionOverride] ?: false,
        )
    }

    suspend fun updateBaseUrl(url: String) {
        context.traceSettingsStore.edit { it[Keys.BaseUrl] = url.trim() }
    }

    suspend fun updateExtractionDefaults(
        mode: String,
        intervalSeconds: Double,
        sceneThreshold: Double,
        maxFrames: Int,
    ) {
        context.traceSettingsStore.edit {
            it[Keys.ExtractionMode] = mode
            it[Keys.IntervalSeconds] = intervalSeconds
            it[Keys.SceneThreshold] = sceneThreshold
            it[Keys.MaxFrames] = maxFrames
        }
    }

    suspend fun updateSearchProvider(provider: String) {
        context.traceSettingsStore.edit { it[Keys.SearchProvider] = provider }
    }

    suspend fun updateReduceMotion(enabled: Boolean) {
        context.traceSettingsStore.edit { it[Keys.ReduceMotionOverride] = enabled }
    }
}
