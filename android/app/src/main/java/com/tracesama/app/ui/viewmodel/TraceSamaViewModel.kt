package com.tracesama.app.ui.viewmodel

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tracesama.app.data.local.TraceHistoryEntity
import com.tracesama.app.data.local.UserSettings
import com.tracesama.app.data.remote.EgressCheckDto
import com.tracesama.app.data.remote.ExtractUrlRequestDto
import com.tracesama.app.data.remote.HealthDto
import com.tracesama.app.data.remote.JobErrorDto
import com.tracesama.app.data.remote.JobResponseDto
import com.tracesama.app.data.remote.SearchMatchDto
import com.tracesama.app.data.repository.TraceRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ResultsFilter {
    ALL,
    EXTENDED_ONLY,
    EXACT_ONLY,
}

data class TraceUiState(
    val urlInput: String = "",
    val selectedLocalUri: Uri? = null,
    val selectedLocalFilename: String? = null,
    val selectedLocalIsImage: Boolean = false,
    val extractionMode: String = "scene",
    val intervalSeconds: Float = 2.0f,
    val sceneThreshold: Float = 0.35f,
    val maxFrames: Int = 12,
    val searchProvider: String = "auto",
    val activeJob: JobResponseDto? = null,
    val inspectedFrameId: String? = null,
    val selectedFrameIds: Set<String> = emptySet(),
    val resultsFilter: ResultsFilter = ResultsFilter.ALL,
    val downloadingMatchIds: Set<String> = emptySet(),
    val downloadedMatchIds: Set<String> = emptySet(),
    val downloadNotice: String? = null,
    val isSubmitting: Boolean = false,
    val isCheckingEgress: Boolean = false,
    val isCheckingHealth: Boolean = false,
    val health: HealthDto? = null,
    val egress: EgressCheckDto? = null,
    val transientError: JobErrorDto? = null,
    val navigateToWorkbenchEvent: Long = 0L,
    val navigateToResultsEvent: Long = 0L,
) {
    val isJobRunning: Boolean
        get() = activeJob?.status in setOf("queued", "downloading", "extracting", "deduplicating", "searching")
}

class TraceSamaViewModel(
    private val repository: TraceRepository,
) : ViewModel() {

    val settings: StateFlow<UserSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserSettings(),
    )

    val history: StateFlow<List<TraceHistoryEntity>> = repository.historyFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val _uiState = MutableStateFlow(TraceUiState())
    val uiState: StateFlow<TraceUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var hasLoadedInitialDefaults = false

    init {
        viewModelScope.launch {
            repository.settingsFlow.collect { prefs ->
                repository.syncBaseUrl(prefs.baseUrl)
                if (!hasLoadedInitialDefaults) {
                    hasLoadedInitialDefaults = true
                    _uiState.update {
                        it.copy(
                            extractionMode = prefs.extractionMode,
                            intervalSeconds = prefs.intervalSeconds.toFloat(),
                            sceneThreshold = prefs.sceneThreshold.toFloat(),
                            maxFrames = prefs.maxFrames,
                            searchProvider = prefs.searchProvider,
                        )
                    }
                    refreshDiagnostics()
                }
            }
        }
    }

    fun resolveMediaUrl(pathOrUrl: String): String = repository.resolveMediaUrl(pathOrUrl)

    fun onSharedUrlReceived(sharedText: String) {
        val extractedUrl = Regex("https?://\\S+").find(sharedText)?.value ?: sharedText.trim()
        _uiState.update {
            it.copy(
                urlInput = extractedUrl,
                selectedLocalUri = null,
                selectedLocalFilename = null,
                transientError = null,
            )
        }
    }

    fun updateUrlInput(value: String) {
        _uiState.update {
            it.copy(
                urlInput = value,
                selectedLocalUri = if (value.isNotBlank()) null else it.selectedLocalUri,
                selectedLocalFilename = if (value.isNotBlank()) null else it.selectedLocalFilename,
                transientError = null,
            )
        }
    }

    fun selectLocalMedia(uri: Uri?, displayName: String?, isImage: Boolean) {
        _uiState.update {
            it.copy(
                selectedLocalUri = uri,
                selectedLocalFilename = displayName,
                selectedLocalIsImage = uri != null && isImage,
                urlInput = if (uri != null) "" else it.urlInput,
                transientError = null,
            )
        }
    }

    fun selectLocalVideo(uri: Uri?, displayName: String?) =
        selectLocalMedia(uri, displayName, isImage = false)

    fun setExtractionMode(mode: String) {
        _uiState.update { it.copy(extractionMode = mode) }
    }

    fun setIntervalSeconds(seconds: Float) {
        _uiState.update { it.copy(intervalSeconds = seconds) }
    }

    fun setSceneThreshold(threshold: Float) {
        _uiState.update { it.copy(sceneThreshold = threshold) }
    }

    fun setMaxFrames(count: Int) {
        _uiState.update { it.copy(maxFrames = count.coerceIn(2, 30)) }
    }

    fun setSearchProvider(provider: String) {
        _uiState.update { it.copy(searchProvider = provider) }
        viewModelScope.launch { repository.saveSearchProvider(provider) }
    }

    fun setResultsFilter(filter: ResultsFilter) {
        _uiState.update { it.copy(resultsFilter = filter) }
    }

    fun inspectFrame(frameId: String) {
        _uiState.update { it.copy(inspectedFrameId = frameId) }
    }

    fun toggleFrameSelection(frameId: String) {
        _uiState.update { state ->
            val updated = state.selectedFrameIds.toMutableSet()
            if (!updated.add(frameId)) {
                updated.remove(frameId)
            }
            state.copy(selectedFrameIds = updated)
        }
    }

    fun selectAllFrames() {
        val ids = _uiState.value.activeJob?.frames?.map { it.id }?.toSet().orEmpty()
        _uiState.update { it.copy(selectedFrameIds = ids) }
    }

    fun selectTopFrames(limit: Int = 4) {
        val ids = _uiState.value.activeJob?.frames?.take(limit)?.map { it.id }?.toSet().orEmpty()
        _uiState.update { it.copy(selectedFrameIds = ids) }
    }

    fun clearSelectedFrames() {
        _uiState.update { it.copy(selectedFrameIds = emptySet()) }
    }

    fun dismissError() {
        _uiState.update { it.copy(transientError = null) }
    }

    fun startExtraction(contentResolver: ContentResolver) {
        val state = _uiState.value
        val url = state.urlInput.trim()
        val localUri = state.selectedLocalUri

        if (url.isBlank() && localUri == null) {
            _uiState.update {
                it.copy(
                    transientError = JobErrorDto(
                        code = "INPUT_REQUIRED",
                        message = "Paste a video URL or choose a local video file first.",
                        hint = "Supports Instagram, Threads, X, YouTube, Facebook, or device videos.",
                        retryable = false,
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, transientError = null) }
            repository.saveExtractionDefaults(
                mode = state.extractionMode,
                intervalSeconds = state.intervalSeconds.toDouble(),
                sceneThreshold = state.sceneThreshold.toDouble(),
                maxFrames = state.maxFrames,
            )

            try {
                val created = if (localUri != null) {
                    repository.extractFromLocalUri(
                        contentResolver = contentResolver,
                        uri = localUri,
                        isImage = state.selectedLocalIsImage,
                        mode = state.extractionMode,
                        intervalSeconds = state.intervalSeconds.toDouble(),
                        sceneThreshold = state.sceneThreshold.toDouble(),
                        maxFrames = state.maxFrames,
                        autoSearch = state.selectedLocalIsImage,
                        provider = state.searchProvider,
                    )
                } else {
                    repository.extractFromUrl(
                        ExtractUrlRequestDto(
                            url = url,
                            mode = state.extractionMode,
                            intervalSeconds = state.intervalSeconds.toDouble(),
                            sceneThreshold = state.sceneThreshold.toDouble(),
                            maxFrames = state.maxFrames,
                        )
                    )
                }
                applyJobSnapshot(created)
                _uiState.update { it.copy(isSubmitting = false) }
                val isDirectImageSearch = localUri != null && state.selectedLocalIsImage
                beginPolling(
                    jobId = created.id,
                    navigateOnReady = !isDirectImageSearch,
                    navigateOnComplete = isDirectImageSearch,
                )
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        transientError = mapNetworkThrowable(t),
                    )
                }
            }
        }
    }

    fun downloadMatch(context: Context, match: SearchMatchDto) {
        val jobId = _uiState.value.activeJob?.id ?: return
        if (match.id in _uiState.value.downloadingMatchIds) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadingMatchIds = it.downloadingMatchIds + match.id,
                    downloadNotice = null,
                    transientError = null,
                )
            }
            try {
                val saved = repository.downloadMatchToDevice(context, jobId, match)
                _uiState.update {
                    it.copy(
                        downloadingMatchIds = it.downloadingMatchIds - match.id,
                        downloadedMatchIds = it.downloadedMatchIds + match.id,
                        downloadNotice = "Saved ${saved.displayName} to ${saved.folderLabel}",
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        downloadingMatchIds = it.downloadingMatchIds - match.id,
                        transientError = JobErrorDto(
                            code = "DOWNLOAD_FAILED",
                            message = t.localizedMessage ?: "Failed to download matched source.",
                            hint = "Check that the matched URL is live (not mock) and that Tailscale egress / cookies.txt are active.",
                            retryable = false,
                        ),
                    )
                }
            }
        }
    }

    fun triggerReverseSearch() {
        val state = _uiState.value
        val job = state.activeJob ?: return
        val selected = state.selectedFrameIds.ifEmpty {
            job.frames.take(4).map { it.id }.toSet()
        }
        if (selected.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, transientError = null) }
            try {
                val updated = repository.searchJob(
                    jobId = job.id,
                    frameIds = selected.toList(),
                    provider = state.searchProvider,
                )
                applyJobSnapshot(updated)
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        navigateToResultsEvent = System.currentTimeMillis(),
                    )
                }
                beginPolling(job.id, navigateOnReady = false, navigateOnComplete = true)
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        transientError = mapNetworkThrowable(t),
                    )
                }
            }
        }
    }

    fun loadHistoryJob(jobId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, transientError = null) }
            try {
                val loaded = repository.fetchJob(jobId)
                applyJobSnapshot(loaded)
                _uiState.update { state ->
                    state.copy(
                        isSubmitting = false,
                        navigateToResultsEvent = if (loaded.matches.isNotEmpty()) System.currentTimeMillis() else state.navigateToResultsEvent,
                        navigateToWorkbenchEvent = if (loaded.matches.isEmpty() && loaded.frames.isNotEmpty()) System.currentTimeMillis() else state.navigateToWorkbenchEvent,
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        transientError = mapNetworkThrowable(t),
                    )
                }
            }
        }
    }

    fun saveBaseUrl(url: String) {
        viewModelScope.launch {
            repository.saveBaseUrl(url)
            refreshDiagnostics()
        }
    }

    fun setReduceMotion(enabled: Boolean) {
        viewModelScope.launch { repository.saveReduceMotion(enabled) }
    }

    fun deleteHistoryItem(jobId: String) {
        viewModelScope.launch { repository.deleteHistoryItem(jobId) }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearHistory() }
    }

    fun refreshDiagnostics() {
        refreshHealth()
        runEgressCheck()
    }

    fun refreshHealth() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingHealth = true) }
            try {
                val health = repository.fetchHealth()
                _uiState.update { it.copy(isCheckingHealth = false, health = health) }
            } catch (_: Throwable) {
                _uiState.update { it.copy(isCheckingHealth = false, health = null) }
            }
        }
    }

    fun runEgressCheck() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingEgress = true) }
            try {
                val egress = repository.checkEgress()
                _uiState.update { it.copy(isCheckingEgress = false, egress = egress) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isCheckingEgress = false,
                        egress = EgressCheckDto(
                            status = "proxy_unreachable",
                            isTailscaleEgressActive = false,
                            checkedAt = "",
                            message = "Cannot reach TraceSama backend to run egress check.",
                            error = t.localizedMessage,
                        ),
                    )
                }
            }
        }
    }

    private fun beginPolling(
        jobId: String,
        navigateOnReady: Boolean,
        navigateOnComplete: Boolean,
    ) {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            var attempts = 0
            while (attempts < 180) {
                attempts++
                try {
                    val snapshot = repository.fetchJob(jobId)
                    applyJobSnapshot(snapshot)

                    when (snapshot.status) {
                        "ready" -> {
                            if (navigateOnReady) {
                                _uiState.update {
                                    it.copy(navigateToWorkbenchEvent = System.currentTimeMillis())
                                }
                            }
                            return@launch
                        }
                        "completed" -> {
                            if (navigateOnComplete) {
                                _uiState.update {
                                    it.copy(navigateToResultsEvent = System.currentTimeMillis())
                                }
                            }
                            return@launch
                        }
                        "failed" -> return@launch
                    }
                } catch (t: Throwable) {
                    _uiState.update { it.copy(transientError = mapNetworkThrowable(t)) }
                    return@launch
                }
                delay(900L)
            }
        }
    }

    private fun applyJobSnapshot(job: JobResponseDto) {
        _uiState.update { current ->
            val isNewJob = current.activeJob?.id != job.id
            val nextInspected = when {
                isNewJob -> job.frames.firstOrNull()?.id
                current.inspectedFrameId != null && job.frames.any { it.id == current.inspectedFrameId } ->
                    current.inspectedFrameId
                else -> job.frames.firstOrNull()?.id
            }
            val nextSelected = when {
                isNewJob || current.selectedFrameIds.isEmpty() ->
                    job.frames.filter { it.selected }.map { it.id }.toSet()
                else -> current.selectedFrameIds.intersect(job.frames.map { it.id }.toSet())
            }
            current.copy(
                activeJob = job,
                inspectedFrameId = nextInspected,
                selectedFrameIds = nextSelected,
                transientError = job.error ?: current.transientError,
            )
        }
    }

    private fun mapNetworkThrowable(t: Throwable): JobErrorDto {
        val raw = t.localizedMessage ?: "Network request failed."
        return JobErrorDto(
            code = "NETWORK_ERROR",
            message = "Could not communicate with the TraceSama backend.",
            hint = "Verify backend Base URL in Settings (e.g. http://sama-server:8000) and Tailscale connection. ($raw)",
            retryable = true,
        )
    }

    class Factory(private val repository: TraceRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TraceSamaViewModel(repository) as T
    }
}
