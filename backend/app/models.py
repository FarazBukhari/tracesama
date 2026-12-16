from __future__ import annotations

from datetime import datetime, timezone
from enum import Enum
from typing import Any

from pydantic import BaseModel, Field


class ExtractionMode(str, Enum):
    INTERVAL = "interval"
    SCENE = "scene"


class JobStatus(str, Enum):
    QUEUED = "queued"
    DOWNLOADING = "downloading"
    EXTRACTING = "extracting"
    DEDUPLICATING = "deduplicating"
    READY = "ready"
    SEARCHING = "searching"
    COMPLETED = "completed"
    FAILED = "failed"


class SourceType(str, Enum):
    URL = "url"
    UPLOAD = "upload"
    IMAGE = "image"


class DurationClassification(str, Enum):
    EXTENDED_CUT = "extended_cut"
    EXACT_MATCH = "exact_match"
    SHORTER_CLIP = "shorter_clip"
    UNKNOWN = "unknown"


class EgressStatus(str, Enum):
    PROTECTED = "protected"
    SAME_IP_WARNING = "same_ip_warning"
    PROXY_UNREACHABLE = "proxy_unreachable"
    UNCONFIGURED = "unconfigured"


class ExtractUrlRequest(BaseModel):
    url: str = Field(..., min_length=5, max_length=2048)
    mode: ExtractionMode = ExtractionMode.SCENE
    interval_seconds: float = Field(default=2.0, ge=0.5, le=60.0)
    scene_threshold: float = Field(default=0.35, ge=0.05, le=0.95)
    max_frames: int = Field(default=12, ge=1, le=40)
    phash_threshold: int = Field(default=8, ge=0, le=32)
    dhash_threshold: int = Field(default=10, ge=0, le=32)


class SearchJobRequest(BaseModel):
    frame_ids: list[str] = Field(default_factory=list)
    provider: str = Field(default="auto")
    probe_durations: bool = Field(default=True)


class KeyframeModel(BaseModel):
    id: str
    job_id: str
    frame_index: int
    timestamp_seconds: float
    phash: str
    dhash: str
    min_hamming_distance: int | None = None
    width: int = 0
    height: int = 0
    image_url: str
    selected: bool = True


class SearchMatchModel(BaseModel):
    id: str
    job_id: str
    source_frame_id: str
    matched_url: str
    platform: str
    domain: str
    title: str
    thumbnail_url: str | None = None
    input_duration_seconds: float | None = None
    matched_duration_seconds: float | None = None
    duration_delta_seconds: float | None = None
    classification: DurationClassification = DurationClassification.UNKNOWN
    is_extended_cut: bool = False
    provider: str
    confidence_note: str | None = None
    rank_score: float = 0.0
    is_playable: bool | None = None
    visual_hamming_distance: int | None = None
    is_verified_visual: bool = False


class JobErrorModel(BaseModel):
    code: str
    message: str
    hint: str | None = None
    retryable: bool = False


class JobResponse(BaseModel):
    id: str
    status: JobStatus
    stage_label: str
    progress: float = Field(default=0.0, ge=0.0, le=1.0)
    source_type: SourceType
    source_url: str | None = None
    source_platform: str | None = None
    source_title: str | None = None
    input_filename: str | None = None
    input_duration_seconds: float | None = None
    extraction_mode: ExtractionMode
    interval_seconds: float
    scene_threshold: float
    max_frames: int
    raw_frame_count: int = 0
    deduped_frame_count: int = 0
    proxy_used: str | None = None
    provider_used: str | None = None
    error: JobErrorModel | None = None
    frames: list[KeyframeModel] = Field(default_factory=list)
    matches: list[SearchMatchModel] = Field(default_factory=list)
    created_at: str
    updated_at: str


class JobSummaryResponse(BaseModel):
    id: str
    status: JobStatus
    stage_label: str
    source_type: SourceType
    source_url: str | None = None
    source_platform: str | None = None
    source_title: str | None = None
    input_duration_seconds: float | None = None
    deduped_frame_count: int = 0
    match_count: int = 0
    extended_cut_count: int = 0
    created_at: str
    updated_at: str


class EgressCheckResponse(BaseModel):
    status: EgressStatus
    is_tailscale_egress_active: bool
    direct_ip: str | None = None
    proxied_ip: str | None = None
    active_proxy_url: str | None = None
    configured_proxies: list[str] = Field(default_factory=list)
    fallback_used: bool = False
    latency_ms: int | None = None
    checked_at: str
    message: str
    error: str | None = None


class HealthResponse(BaseModel):
    status: str = "ok"
    app_name: str
    version: str
    ffmpeg_available: bool
    ffprobe_available: bool
    yt_dlp_available: bool
    cookies_txt_present: bool
    outbound_proxy_configured: bool
    active_proxy_preview: str | None = None
    available_providers: list[str]
    default_provider: str
    timestamp: str = Field(
        default_factory=lambda: datetime.now(timezone.utc).isoformat()
    )


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def safe_json_dict(raw: Any) -> dict[str, Any]:
    return raw if isinstance(raw, dict) else {}
