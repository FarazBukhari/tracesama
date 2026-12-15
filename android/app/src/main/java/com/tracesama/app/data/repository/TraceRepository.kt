package com.tracesama.app.data.repository

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.tracesama.app.data.local.SettingsDataStore
import com.tracesama.app.data.local.TraceHistoryDao
import com.tracesama.app.data.local.TraceHistoryEntity
import com.tracesama.app.data.local.UserSettings
import com.tracesama.app.data.remote.DynamicBaseUrlHolder
import com.tracesama.app.data.remote.EgressCheckDto
import com.tracesama.app.data.remote.ExtractUrlRequestDto
import com.tracesama.app.data.remote.HealthDto
import com.tracesama.app.data.remote.JobResponseDto
import com.tracesama.app.data.remote.SearchJobRequestDto
import com.tracesama.app.data.remote.TraceApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class TraceRepository(
    private val api: TraceApiService,
    private val baseUrlHolder: DynamicBaseUrlHolder,
    private val historyDao: TraceHistoryDao,
    private val settingsStore: SettingsDataStore,
) {
    val settingsFlow: Flow<UserSettings> = settingsStore.settingsFlow
    val historyFlow: Flow<List<TraceHistoryEntity>> = historyDao.observeRecent()

    fun syncBaseUrl(rawUrl: String) {
        baseUrlHolder.update(rawUrl)
    }

    fun resolveMediaUrl(relativeOrAbsolute: String): String =
        baseUrlHolder.resolveAbsolute(relativeOrAbsolute)

    suspend fun saveBaseUrl(url: String) {
        val normalized = DynamicBaseUrlHolder.normalizeBaseUrl(url).trimEnd('/')
        baseUrlHolder.update(normalized)
        settingsStore.updateBaseUrl(normalized)
    }

    suspend fun saveExtractionDefaults(
        mode: String,
        intervalSeconds: Double,
        sceneThreshold: Double,
        maxFrames: Int,
    ) {
        settingsStore.updateExtractionDefaults(mode, intervalSeconds, sceneThreshold, maxFrames)
    }

    suspend fun saveSearchProvider(provider: String) {
        settingsStore.updateSearchProvider(provider)
    }

    suspend fun saveReduceMotion(enabled: Boolean) {
        settingsStore.updateReduceMotion(enabled)
    }

    suspend fun fetchHealth(): HealthDto = api.getHealth()

    suspend fun checkEgress(): EgressCheckDto = api.checkEgress()

    suspend fun extractFromUrl(request: ExtractUrlRequestDto): JobResponseDto {
        val job = api.extractFromUrl(request)
        recordHistory(job)
        return job
    }

    suspend fun extractFromLocalUri(
        contentResolver: ContentResolver,
        uri: Uri,
        mode: String,
        intervalSeconds: Double,
        sceneThreshold: Double,
        maxFrames: Int,
    ): JobResponseDto = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(contentResolver, uri) ?: "clip.mp4"
        val mime = contentResolver.getType(uri) ?: "video/mp4"
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not read selected video file from device storage.")

        val filePart = MultipartBody.Part.createFormData(
            name = "file",
            filename = displayName,
            body = bytes.toRequestBody(mime.toMediaTypeOrNull()),
        )
        val textPlain = "text/plain".toMediaTypeOrNull()
        val job = api.extractFromFile(
            file = filePart,
            mode = mode.toRequestBody(textPlain),
            intervalSeconds = intervalSeconds.toString().toRequestBody(textPlain),
            sceneThreshold = sceneThreshold.toString().toRequestBody(textPlain),
            maxFrames = maxFrames.toString().toRequestBody(textPlain),
            phashThreshold = "8".toRequestBody(textPlain),
            dhashThreshold = "10".toRequestBody(textPlain),
        )
        recordHistory(job)
        job
    }

    suspend fun fetchJob(jobId: String): JobResponseDto {
        val job = api.getJob(jobId)
        recordHistory(job)
        return job
    }

    suspend fun searchJob(
        jobId: String,
        frameIds: List<String>,
        provider: String,
    ): JobResponseDto {
        val job = api.searchJob(
            jobId = jobId,
            body = SearchJobRequestDto(
                frameIds = frameIds,
                provider = provider,
                probeDurations = true,
            ),
        )
        recordHistory(job)
        return job
    }

    suspend fun deleteHistoryItem(jobId: String) {
        historyDao.deleteById(jobId)
    }

    suspend fun clearHistory() {
        historyDao.clearAll()
    }

    private suspend fun recordHistory(job: JobResponseDto) {
        val title = job.sourceTitle?.takeIf { it.isNotBlank() }
            ?: job.inputFilename?.takeIf { it.isNotBlank() }
            ?: job.sourceUrl?.take(64)
            ?: "Trace ${job.id.takeLast(6)}"
        val sourceLabel = job.sourcePlatform ?: if (job.sourceType == "upload") "Local File" else "Video URL"
        val extendedCount = job.matches.count { it.isExtendedCut }

        historyDao.upsert(
            TraceHistoryEntity(
                jobId = job.id,
                title = title,
                sourceLabel = sourceLabel,
                sourceUrl = job.sourceUrl,
                status = job.status,
                inputDurationSeconds = job.inputDurationSeconds,
                dedupedFrameCount = job.dedupedFrameCount,
                matchCount = job.matches.size,
                extendedCutCount = extendedCount,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        )
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return null
    }
}
