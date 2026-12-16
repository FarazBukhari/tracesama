package com.tracesama.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ExtractUrlRequestDto(
    val url: String,
    val mode: String = "scene",
    @SerialName("interval_seconds") val intervalSeconds: Double = 2.0,
    @SerialName("scene_threshold") val sceneThreshold: Double = 0.35,
    @SerialName("max_frames") val maxFrames: Int = 12,
    @SerialName("phash_threshold") val phashThreshold: Int = 8,
    @SerialName("dhash_threshold") val dhashThreshold: Int = 10,
)

@Serializable
data class SearchJobRequestDto(
    @SerialName("frame_ids") val frameIds: List<String>,
    val provider: String = "auto",
    @SerialName("probe_durations") val probeDurations: Boolean = true,
)

@Serializable
data class KeyframeDto(
    val id: String,
    @SerialName("job_id") val jobId: String,
    @SerialName("frame_index") val frameIndex: Int,
    @SerialName("timestamp_seconds") val timestampSeconds: Double,
    val phash: String,
    val dhash: String,
    @SerialName("min_hamming_distance") val minHammingDistance: Int? = null,
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("image_url") val imageUrl: String,
    val selected: Boolean = true,
)

@Serializable
data class SearchMatchDto(
    val id: String,
    @SerialName("job_id") val jobId: String,
    @SerialName("source_frame_id") val sourceFrameId: String,
    @SerialName("matched_url") val matchedUrl: String,
    val platform: String,
    val domain: String,
    val title: String,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    @SerialName("input_duration_seconds") val inputDurationSeconds: Double? = null,
    @SerialName("matched_duration_seconds") val matchedDurationSeconds: Double? = null,
    @SerialName("duration_delta_seconds") val durationDeltaSeconds: Double? = null,
    val classification: String = "unknown",
    @SerialName("is_extended_cut") val isExtendedCut: Boolean = false,
    val provider: String,
    @SerialName("confidence_note") val confidenceNote: String? = null,
    @SerialName("rank_score") val rankScore: Double = 0.0,
    @SerialName("is_playable") val isPlayable: Boolean? = null,
    @SerialName("visual_hamming_distance") val visualHammingDistance: Int? = null,
    @SerialName("is_verified_visual") val isVerifiedVisual: Boolean = false,
)

@Serializable
data class JobErrorDto(
    val code: String,
    val message: String,
    val hint: String? = null,
    val retryable: Boolean = false,
)

@Serializable
data class JobResponseDto(
    val id: String,
    val status: String,
    @SerialName("stage_label") val stageLabel: String,
    val progress: Float = 0f,
    @SerialName("source_type") val sourceType: String,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("source_platform") val sourcePlatform: String? = null,
    @SerialName("source_title") val sourceTitle: String? = null,
    @SerialName("input_filename") val inputFilename: String? = null,
    @SerialName("input_duration_seconds") val inputDurationSeconds: Double? = null,
    @SerialName("extraction_mode") val extractionMode: String,
    @SerialName("interval_seconds") val intervalSeconds: Double,
    @SerialName("scene_threshold") val sceneThreshold: Double,
    @SerialName("max_frames") val maxFrames: Int,
    @SerialName("raw_frame_count") val rawFrameCount: Int = 0,
    @SerialName("deduped_frame_count") val dedupedFrameCount: Int = 0,
    @SerialName("proxy_used") val proxyUsed: String? = null,
    @SerialName("provider_used") val providerUsed: String? = null,
    val error: JobErrorDto? = null,
    val frames: List<KeyframeDto> = emptyList(),
    val matches: List<SearchMatchDto> = emptyList(),
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class EgressCheckDto(
    val status: String,
    @SerialName("is_tailscale_egress_active") val isTailscaleEgressActive: Boolean,
    @SerialName("direct_ip") val directIp: String? = null,
    @SerialName("proxied_ip") val proxiedIp: String? = null,
    @SerialName("active_proxy_url") val activeProxyUrl: String? = null,
    @SerialName("configured_proxies") val configuredProxies: List<String> = emptyList(),
    @SerialName("fallback_used") val fallbackUsed: Boolean = false,
    @SerialName("latency_ms") val latencyMs: Int? = null,
    @SerialName("checked_at") val checkedAt: String,
    val message: String,
    val error: String? = null,
)

@Serializable
data class HealthDto(
    val status: String,
    @SerialName("app_name") val appName: String,
    val version: String,
    @SerialName("ffmpeg_available") val ffmpegAvailable: Boolean,
    @SerialName("ffprobe_available") val ffprobeAvailable: Boolean,
    @SerialName("yt_dlp_available") val ytDlpAvailable: Boolean,
    @SerialName("cookies_txt_present") val cookiesTxtPresent: Boolean,
    @SerialName("outbound_proxy_configured") val outboundProxyConfigured: Boolean,
    @SerialName("active_proxy_preview") val activeProxyPreview: String? = null,
    @SerialName("available_providers") val availableProviders: List<String> = emptyList(),
    @SerialName("default_provider") val defaultProvider: String = "auto",
)
