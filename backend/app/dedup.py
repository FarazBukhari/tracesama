from __future__ import annotations

from dataclasses import dataclass
from io import BytesIO
from pathlib import Path

import imagehash
from PIL import Image


@dataclass(frozen=True)
class CandidateFrame:
    file_path: Path
    timestamp_seconds: float


@dataclass(frozen=True)
class DeduplicatedFrame:
    frame_index: int
    file_path: Path
    timestamp_seconds: float
    phash: str
    dhash: str
    min_hamming_distance: int | None
    width: int
    height: int


def compute_frame_hashes(image_path: Path) -> tuple[imagehash.ImageHash, imagehash.ImageHash, int, int]:
    """Compute deterministic pHash + dHash and dimensions for a keyframe."""
    with Image.open(image_path) as img:
        rgb = img.convert("RGB")
        width, height = rgb.size
        p_hash = imagehash.phash(rgb)
        d_hash = imagehash.dhash(rgb)
        return p_hash, d_hash, width, height


def compare_image_bytes_to_phashes(
    image_bytes: bytes,
    reference_phashes: list[str],
) -> int | None:
    """
    Compute the minimum pHash Hamming distance between an external candidate image
    (e.g., matched video thumbnail) and the job's input keyframes.
    """
    if not image_bytes or not reference_phashes:
        return None
    try:
        with Image.open(BytesIO(image_bytes)) as img:
            candidate_hash = imagehash.phash(img.convert("RGB"))
    except Exception:
        return None

    min_dist: int | None = None
    for hex_str in reference_phashes:
        try:
            ref_hash = imagehash.hex_to_hash(hex_str)
            dist = int(candidate_hash - ref_hash)
            if min_dist is None or dist < min_dist:
                min_dist = dist
        except Exception:
            continue
    return min_dist


def deduplicate_keyframes(
    candidates: list[CandidateFrame],
    *,
    phash_threshold: int = 8,
    dhash_threshold: int = 10,
    max_frames: int = 12,
) -> tuple[list[DeduplicatedFrame], list[Path]]:
    """
    Filter near-identical keyframes deterministically using both pHash and dHash
    Hamming distances against all previously accepted frames.

    A frame is dropped as a duplicate when BOTH:
      - phash_distance <= phash_threshold
      - dhash_distance <= dhash_threshold

    Returns (kept_frames, dropped_file_paths).
    """
    if max_frames <= 0 or not candidates:
        return [], [c.file_path for c in candidates]

    kept: list[DeduplicatedFrame] = []
    kept_hashes: list[tuple[imagehash.ImageHash, imagehash.ImageHash]] = []
    dropped: list[Path] = []

    ordered = sorted(candidates, key=lambda c: c.timestamp_seconds)

    for candidate in ordered:
        if len(kept) >= max_frames:
            dropped.append(candidate.file_path)
            continue

        p_hash, d_hash, width, height = compute_frame_hashes(candidate.file_path)

        is_duplicate = False
        min_phash_dist: int | None = None

        for prev_p, prev_d in kept_hashes:
            p_dist = int(p_hash - prev_p)
            d_dist = int(d_hash - prev_d)
            if min_phash_dist is None or p_dist < min_phash_dist:
                min_phash_dist = p_dist
            if p_dist <= phash_threshold and d_dist <= dhash_threshold:
                is_duplicate = True
                break

        if is_duplicate:
            dropped.append(candidate.file_path)
            continue

        kept_hashes.append((p_hash, d_hash))
        kept.append(
            DeduplicatedFrame(
                frame_index=len(kept),
                file_path=candidate.file_path,
                timestamp_seconds=round(candidate.timestamp_seconds, 2),
                phash=str(p_hash),
                dhash=str(d_hash),
                min_hamming_distance=min_phash_dist,
                width=width,
                height=height,
            )
        )

    return kept, dropped
