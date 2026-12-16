from __future__ import annotations

import uuid
from dataclasses import dataclass
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

from app.models import DurationClassification, SearchMatchModel

EXACT_DURATION_TOLERANCE_SECONDS = 2.0

_TRACKING_PARAMS = {
    "utm_source",
    "utm_medium",
    "utm_campaign",
    "utm_term",
    "utm_content",
    "fbclid",
    "igshid",
    "si",
    "feature",
    "s",
    "t",
}

_PLATFORM_MAP = {
    "youtube.com": "YouTube",
    "youtu.be": "YouTube",
    "instagram.com": "Instagram",
    "threads.net": "Threads",
    "threads.com": "Threads",
    "x.com": "X",
    "twitter.com": "X",
    "facebook.com": "Facebook",
    "fb.watch": "Facebook",
    "tiktok.com": "TikTok",
    "vimeo.com": "Vimeo",
    "dailymotion.com": "Dailymotion",
    "reddit.com": "Reddit",
    "bilibili.com": "Bilibili",
}


@dataclass(frozen=True)
class RawSearchHit:
    source_frame_id: str
    matched_url: str
    title: str
    provider: str
    thumbnail_url: str | None = None
    matched_duration_seconds: float | None = None
    confidence_note: str | None = None
    is_playable: bool | None = None
    visual_hamming_distance: int | None = None
    is_verified_visual: bool = False


def canonicalize_url(url: str) -> str:
    """Strip common tracking query parameters for reliable URL deduplication."""
    parts = urlsplit(url.strip())
    scheme = (parts.scheme or "https").lower()
    netloc = parts.netloc.lower()
    if netloc.startswith("www."):
        netloc = netloc[4:]
    cleaned_query = [
        (k, v)
        for k, v in parse_qsl(parts.query, keep_blank_values=False)
        if k.lower() not in _TRACKING_PARAMS
    ]
    path = parts.path.rstrip("/") or "/"
    return urlunsplit((scheme, netloc, path, urlencode(cleaned_query), ""))


def extract_domain(url: str) -> str:
    netloc = urlsplit(url.strip()).netloc.lower()
    if netloc.startswith("www."):
        netloc = netloc[4:]
    if ":" in netloc:
        netloc = netloc.split(":", 1)[0]
    return netloc or "unknown"


def detect_platform(url: str) -> str:
    domain = extract_domain(url)
    for host_suffix, label in _PLATFORM_MAP.items():
        if domain == host_suffix or domain.endswith(f".{host_suffix}"):
            return label
    return domain


def classify_duration_delta(
    input_duration_seconds: float | None,
    matched_duration_seconds: float | None,
    *,
    tolerance_seconds: float = EXACT_DURATION_TOLERANCE_SECONDS,
) -> tuple[float | None, DurationClassification, bool]:
    """
    Compare matched video duration against input clip duration.
    Returns (delta_seconds, classification, is_extended_cut).
    """
    if (
        input_duration_seconds is None
        or matched_duration_seconds is None
        or input_duration_seconds <= 0
        or matched_duration_seconds <= 0
    ):
        return None, DurationClassification.UNKNOWN, False

    delta = round(matched_duration_seconds - input_duration_seconds, 2)
    if delta > tolerance_seconds:
        return delta, DurationClassification.EXTENDED_CUT, True
    if abs(delta) <= tolerance_seconds:
        return delta, DurationClassification.EXACT_MATCH, False
    return delta, DurationClassification.SHORTER_CLIP, False


def compute_rank_score(
    classification: DurationClassification,
    duration_delta_seconds: float | None,
    matched_frame_hits: int,
    has_thumbnail: bool,
    *,
    is_playable: bool | None = None,
    is_verified_visual: bool = False,
) -> float:
    """
    Deterministic ranking score that prioritizes potential extended versions
    (matched_duration > input_duration), verified visual/playable matches,
    followed by exact matches, unknown durations, and finally shorter clips.
    """
    if classification == DurationClassification.EXTENDED_CUT:
        # Reward clear extensions strongly; cap delta bonus at +600s so multi-hour
        # compilations do not drown out true full-length originals.
        delta_bonus = min(max(duration_delta_seconds or 0.0, 0.0), 600.0) / 10.0
        base = 1000.0 + delta_bonus
    elif classification == DurationClassification.EXACT_MATCH:
        base = 600.0
    elif classification == DurationClassification.UNKNOWN:
        base = 300.0
    else:
        # Shorter clips: prefer those closest to input length
        penalty = min(abs(duration_delta_seconds or 0.0), 300.0) / 10.0
        base = 150.0 - penalty

    multi_frame_bonus = min(max(matched_frame_hits - 1, 0), 5) * 25.0
    thumb_bonus = 5.0 if has_thumbnail else 0.0
    verified_bonus = 120.0 if is_verified_visual else 0.0
    liveness_adjust = 40.0 if is_playable is True else (-500.0 if is_playable is False else 0.0)
    return round(base + multi_frame_bonus + thumb_bonus + verified_bonus + liveness_adjust, 2)


def rank_and_deduplicate_matches(
    *,
    job_id: str,
    input_duration_seconds: float | None,
    raw_hits: list[RawSearchHit],
) -> list[SearchMatchModel]:
    """Deduplicate raw hits by canonical URL, compute duration deltas, and rank."""
    grouped: dict[str, dict[str, object]] = {}

    for hit in raw_hits:
        if not hit.matched_url.strip():
            continue
        canonical = canonicalize_url(hit.matched_url)
        existing = grouped.get(canonical)
        if existing is None:
            grouped[canonical] = {
                "hit": hit,
                "frame_ids": {hit.source_frame_id},
            }
        else:
            frame_ids: set[str] = existing["frame_ids"]  # type: ignore[assignment]
            frame_ids.add(hit.source_frame_id)
            prev_hit: RawSearchHit = existing["hit"]  # type: ignore[assignment]
            # Prefer a hit that has duration or thumbnail metadata populated
            if (
                prev_hit.matched_duration_seconds is None
                and hit.matched_duration_seconds is not None
            ) or (prev_hit.thumbnail_url is None and hit.thumbnail_url is not None):
                existing["hit"] = hit

    ranked: list[SearchMatchModel] = []
    for entry in grouped.values():
        hit = entry["hit"]  # type: ignore[assignment]
        frame_hits = len(entry["frame_ids"])  # type: ignore[arg-type]
        delta, classification, is_extended = classify_duration_delta(
            input_duration_seconds, hit.matched_duration_seconds
        )
        score = compute_rank_score(
            classification=classification,
            duration_delta_seconds=delta,
            matched_frame_hits=frame_hits,
            has_thumbnail=bool(hit.thumbnail_url),
            is_playable=hit.is_playable,
            is_verified_visual=hit.is_verified_visual,
        )
        note = hit.confidence_note
        if frame_hits > 1:
            suffix = f"Matched across {frame_hits} keyframes"
            note = f"{note} · {suffix}" if note else suffix

        ranked.append(
            SearchMatchModel(
                id=f"m_{uuid.uuid4().hex[:10]}",
                job_id=job_id,
                source_frame_id=hit.source_frame_id,
                matched_url=hit.matched_url,
                platform=detect_platform(hit.matched_url),
                domain=extract_domain(hit.matched_url),
                title=hit.title.strip() or extract_domain(hit.matched_url),
                thumbnail_url=hit.thumbnail_url,
                input_duration_seconds=(
                    round(input_duration_seconds, 2)
                    if input_duration_seconds is not None
                    else None
                ),
                matched_duration_seconds=(
                    round(hit.matched_duration_seconds, 2)
                    if hit.matched_duration_seconds is not None
                    else None
                ),
                duration_delta_seconds=delta,
                classification=classification,
                is_extended_cut=is_extended,
                provider=hit.provider,
                confidence_note=note,
                rank_score=score,
                is_playable=hit.is_playable,
                visual_hamming_distance=hit.visual_hamming_distance,
                is_verified_visual=hit.is_verified_visual,
            )
        )

    ranked.sort(
        key=lambda m: (
            -m.rank_score,
            -(m.duration_delta_seconds if m.duration_delta_seconds is not None else -1e9),
            m.matched_url,
        )
    )
    return ranked
