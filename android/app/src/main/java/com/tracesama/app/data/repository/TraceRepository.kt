package com.tracesama.app.data.repository

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
import com.tracesama.app.data.remote.SearchMatchDto
import com.tracesama.app.data.remote.TraceApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

data class SavedMediaResult(
    val displayName: String,
    val folderLabel: String,
)

class TraceRepository(
    private val api: TraceApiService,
    private val httpClient: OkHttpClient,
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
        isImage: Boolean,
        mode: String,
        intervalSeconds: Double,
        sceneThreshold: Double,
        maxFrames: Int,
        autoSearch: Boolean,
        provider: String,
    ): JobResponseDto = withContext(Dispatchers.IO) {
        val fallbackName = if (isImage) "image.jpg" else "clip.mp4"
        val fallbackMime = if (isImage) "image/jpeg" else "video/mp4"
        val displayName = queryDisplayName(contentResolver, uri) ?: fallbackName
        val mime = contentResolver.getType(uri) ?: fallbackMime
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not read selected file from device storage.")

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
            autoSearch = autoSearch.toString().toRequestBody(textPlain),
            provider = provider.toRequestBody(textPlain),
        )
        recordHistory(job)
        job
    }

    suspend fun downloadMatchToDevice(
        context: Context,
        jobId: String,
        match: SearchMatchDto,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        val url = resolveMediaUrl("/jobs/$jobId/matches/${match.id}/download")
        val request = Request.Builder().url(url).get().build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string()?.take(220).orEmpty()
                error("Download failed (HTTP ${response.code}): ${errBody.ifBlank { "Source unavailable or blocked." }}")
            }
            val body = response.body ?: error("Empty download response from backend.")
            val mime = (response.header("Content-Type") ?: "video/mp4").substringBefore(";").trim()
            val isImage = mime.startsWith("image/")
            val ext = when {
                mime == "image/png" -> ".png"
                mime == "image/webp" -> ".webp"
                isImage -> ".jpg"
                mime == "video/webm" -> ".webm"
                else -> ".mp4"
            }
            val safeBase = match.title
                .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                .trim('_')
                .take(40)
                .ifBlank { match.id }
            val filename = "TraceSama_${safeBase}_${System.currentTimeMillis() % 10000}$ext"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val collection = if (isImage) {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                }
                val relativeDir = if (isImage) {
                    "${Environment.DIRECTORY_PICTURES}/TraceSama"
                } else {
                    "${Environment.DIRECTORY_MOVIES}/TraceSama"
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val destUri = resolver.insert(collection, values)
                    ?: error("Could not create MediaStore entry on device.")
                try {
                    resolver.openOutputStream(destUri)?.use { out ->
                        body.byteStream().copyTo(out)
                    } ?: error("Could not write downloaded file to MediaStore.")
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(destUri, values, null, null)
                } catch (t: Throwable) {
                    resolver.delete(destUri, null, null)
                    throw t
                }
                SavedMediaResult(
                    displayName = filename,
                    folderLabel = if (isImage) "Pictures/TraceSama" else "Movies/TraceSama",
                )
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: context.filesDir
                val target = File(dir, filename)
                target.outputStream().use { out ->
                    body.byteStream().copyTo(out)
                }
                SavedMediaResult(
                    displayName = filename,
                    folderLabel = "Downloads",
                )
            }
        }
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
        val sourceLabel = job.sourcePlatform ?: when (job.sourceType) {
            "image" -> "Local Image"
            "upload" -> "Local File"
            else -> "Video URL"
        }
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
