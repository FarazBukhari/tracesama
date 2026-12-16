from __future__ import annotations

import asyncio
import re
import shutil
import uuid
from pathlib import Path

import httpx

from app.config import Settings
from app.db import JobStore
from app.dedup import (
    compare_image_bytes_to_phashes,
    compute_frame_hashes,
    deduplicate_keyframes,
)
from app.media import (
    MediaPipelineError,
    download_video_url,
    extract_candidate_keyframes,
    normalize_uploaded_image,
    probe_local_duration,
    probe_remote_media,
)
from app.models import ExtractionMode, JobErrorModel, JobStatus
from app.network import ProxyResolutionError, execute_via_proxy_chain
from app.providers.base import ProviderError, ProviderRegistry
from app.providers.bing_visual import BingVisualSearchProvider
from app.providers.mock_provider import MockReverseSearchProvider
from app.providers.serpapi_lens import SerpApiLensProvider
from app.ranking import RawSearchHit, rank_and_deduplicate_matches


def build_default_provider_registry() -> ProviderRegistry:
    registry = ProviderRegistry()
    registry.register(BingVisualSearchProvider())
    registry.register(SerpApiLensProvider())
    registry.register(MockReverseSearchProvider())
    return registry


class JobRunner:
    """Executes extraction and reverse-search jobs inside FastAPI BackgroundTasks."""

    def __init__(
        self,
        store: JobStore,
        settings: Settings,
        registry: ProviderRegistry | None = None,
    ) -> None:
        self.store = store
        self.settings = settings
        self.registry = registry or build_default_provider_registry()

    def job_dir(self, job_id: str) -> Path:
        path = self.settings.jobs_media_dir / job_id
        path.mkdir(parents=True, exist_ok=True)
        return path

    async def run_extract_job(
        self,
        job_id: str,
        *,
        source_url: str | None = None,
        local_video_path: Path | None = None,
        mode: ExtractionMode = ExtractionMode.SCENE,
        interval_seconds: float = 2.0,
        scene_threshold: float = 0.35,
        max_frames: int = 12,
        phash_threshold: int = 8,
        dhash_threshold: int = 10,
    ) -> None:
        work_dir = self.job_dir(job_id)
        frames_dir = work_dir / "frames"
        frames_dir.mkdir(parents=True, exist_ok=True)

        try:
            video_path = local_video_path
            duration_seconds: float | None = None
            title: str | None = None

            if source_url:
                self.store.update_job(
                    job_id,
                    status=JobStatus.DOWNLOADING,
                    stage_label="Fetching source video via outbound proxy",
                    progress=0.18,
                )
                downloaded = await asyncio.to_thread(
                    download_video_url, source_url, work_dir, self.settings
                )
                video_path = downloaded.video_path
                duration_seconds = downloaded.duration_seconds
                title = downloaded.title
                self.store.update_job(
                    job_id,
                    source_title=title,
                    proxy_used=downloaded.proxy_used,
                    input_duration_seconds=duration_seconds,
                    progress=0.40,
                )

            if video_path is None or not video_path.is_file():
                raise MediaPipelineError(
                    code="MISSING_VIDEO",
                    message="No video file available for keyframe extraction.",
                    retryable=False,
                )

            if duration_seconds is None:
                duration_seconds = await asyncio.to_thread(
                    probe_local_duration, video_path
                )
                self.store.update_job(
                    job_id,
                    input_duration_seconds=duration_seconds,
                )

            self.store.update_job(
                job_id,
                status=JobStatus.EXTRACTING,
                stage_label=(
                    f"Extracting scene keyframes (threshold {scene_threshold:.2f})"
                    if mode == ExtractionMode.SCENE
                    else f"Extracting keyframes every {interval_seconds:.1f}s"
                ),
                progress=0.58,
            )

            candidates = await asyncio.to_thread(
                extract_candidate_keyframes,
                video_path,
                frames_dir,
                mode=mode,
                interval_seconds=interval_seconds,
                scene_threshold=scene_threshold,
                max_frames=max_frames,
                duration_seconds=duration_seconds,
            )

            if not candidates:
                raise MediaPipelineError(
                    code="NO_FRAMES_EXTRACTED",
                    message="ffmpeg did not extract any keyframes from this video.",
                    hint="Try interval mode with a shorter step or verify the video stream.",
                    retryable=False,
                )

            self.store.update_job(
                job_id,
                status=JobStatus.DEDUPLICATING,
                stage_label=f"Deduplicating {len(candidates)} candidate frames with pHash + dHash",
                raw_frame_count=len(candidates),
                progress=0.82,
            )

            kept, dropped = await asyncio.to_thread(
                deduplicate_keyframes,
                candidates,
                phash_threshold=phash_threshold,
                dhash_threshold=dhash_threshold,
                max_frames=max_frames,
            )

            # Remove dropped duplicate frames from disk to keep temp footprint small
            for dropped_path in dropped:
                dropped_path.unlink(missing_ok=True)

            frame_rows = []
            for item in kept:
                frame_id = f"f_{uuid.uuid4().hex[:10]}"
                final_path = frames_dir / f"{frame_id}.jpg"
                shutil.move(str(item.file_path), str(final_path))
                frame_rows.append(
                    {
                        "id": frame_id,
                        "frame_index": item.frame_index,
                        "timestamp_seconds": item.timestamp_seconds,
                        "phash": item.phash,
                        "dhash": item.dhash,
                        "min_hamming_distance": item.min_hamming_distance,
                        "width": item.width,
                        "height": item.height,
                        "file_path": final_path,
                        "selected": True,
                    }
                )

            self.store.replace_frames(job_id, frame_rows)
            self.store.update_job(
                job_id,
                status=JobStatus.READY,
                stage_label=f"Ready — {len(frame_rows)} unique keyframes kept from {len(candidates)} extracted",
                deduped_frame_count=len(frame_rows),
                progress=1.0,
                error=None,
            )

        except MediaPipelineError as exc:
            self.store.update_job(
                job_id,
                status=JobStatus.FAILED,
                stage_label="Extraction failed",
                progress=1.0,
                error=JobErrorModel(
                    code=exc.code,
                    message=exc.message,
                    hint=exc.hint,
                    retryable=exc.retryable,
                ),
            )
        except Exception as exc:
            self.store.update_job(
                job_id,
                status=JobStatus.FAILED,
                stage_label="Unexpected pipeline error",
                progress=1.0,
                error=JobErrorModel(
                    code="INTERNAL_ERROR",
                    message=str(exc)[:300],
                    hint="Inspect backend container logs for details.",
                    retryable=True,
                ),
            )

    async def run_image_job(
        self,
        job_id: str,
        *,
        local_image_path: Path,
        auto_search: bool = False,
        requested_provider: str = "auto",
    ) -> None:
        """Process a direct image upload into a single hashed keyframe (bypasses ffmpeg)."""
        work_dir = self.job_dir(job_id)
        frames_dir = work_dir / "frames"
        frames_dir.mkdir(parents=True, exist_ok=True)

        try:
            self.store.update_job(
                job_id,
                status=JobStatus.EXTRACTING,
                stage_label="Normalizing image and computing pHash + dHash",
                progress=0.45,
            )
            frame_id = f"f_{uuid.uuid4().hex[:10]}"
            final_path = frames_dir / f"{frame_id}.jpg"
            width, height = await asyncio.to_thread(
                normalize_uploaded_image, local_image_path, final_path
            )
            p_hash, d_hash, _, _ = await asyncio.to_thread(
                compute_frame_hashes, final_path
            )
            self.store.replace_frames(
                job_id,
                [
                    {
                        "id": frame_id,
                        "frame_index": 0,
                        "timestamp_seconds": 0.0,
                        "phash": str(p_hash),
                        "dhash": str(d_hash),
                        "min_hamming_distance": None,
                        "width": width,
                        "height": height,
                        "file_path": final_path,
                        "selected": True,
                    }
                ],
            )
            self.store.update_job(
                job_id,
                status=JobStatus.READY,
                stage_label="Image ready for reverse source lookup",
                raw_frame_count=1,
                deduped_frame_count=1,
                progress=1.0,
                error=None,
            )

            if auto_search:
                await self.run_search_job(
                    job_id,
                    frame_ids=[frame_id],
                    requested_provider=requested_provider,
                    probe_durations=True,
                )
        except MediaPipelineError as exc:
            self.store.update_job(
                job_id,
                status=JobStatus.FAILED,
                stage_label="Image processing failed",
                progress=1.0,
                error=JobErrorModel(
                    code=exc.code,
                    message=exc.message,
                    hint=exc.hint,
                    retryable=exc.retryable,
                ),
            )
        except Exception as exc:
            self.store.update_job(
                job_id,
                status=JobStatus.FAILED,
                stage_label="Unexpected image error",
                progress=1.0,
                error=JobErrorModel(
                    code="INTERNAL_ERROR",
                    message=str(exc)[:300],
                    retryable=True,
                ),
            )

    async def download_match_media(
        self,
        job_id: str,
        match_id: str,
    ) -> tuple[Path, str, str]:
        """
        Download a matched source URL (video via yt-dlp through Tailscale proxy,
        or direct image fallback) and return (local_path, download_filename, media_type).
        """
        match = self.store.get_match(job_id, match_id)
        if match is None:
            raise MediaPipelineError(
                code="MATCH_NOT_FOUND",
                message=f"Match '{match_id}' not found.",
                retryable=False,
            )

        dl_dir = self.job_dir(job_id) / "downloads" / match_id
        dl_dir.mkdir(parents=True, exist_ok=True)
        slug = re.sub(r"[^a-zA-Z0-9_-]+", "_", match.title).strip("_")[:48] or match.id

        # Check cache first so repeat taps are instant
        for cached in sorted(dl_dir.glob("asset.*")):
            if cached.is_file() and cached.stat().st_size > 0:
                ext = cached.suffix.lower()
                mime = {
                    ".mp4": "video/mp4",
                    ".webm": "video/webm",
                    ".mkv": "video/x-matroska",
                    ".png": "image/png",
                    ".webp": "image/webp",
                }.get(ext, "image/jpeg")
                return cached, f"tracesama_{slug}{ext}", mime

        # 1. Try downloading the matched video via yt-dlp routed through outbound proxy
        try:
            downloaded = await asyncio.to_thread(
                download_video_url, match.matched_url, dl_dir, self.settings
            )
            ext = downloaded.video_path.suffix.lower() or ".mp4"
            final_path = dl_dir / f"asset{ext}"
            shutil.move(str(downloaded.video_path), str(final_path))
            mime = "video/mp4" if ext == ".mp4" else "application/octet-stream"
            return final_path, f"tracesama_{slug}{ext}", mime
        except MediaPipelineError as yt_err:
            # If the match is a direct image URL (or non-video page with a thumbnail), fetch image
            candidate_urls = [u for u in (match.matched_url, match.thumbnail_url) if u and u.startswith(("http://", "https://"))]
            for img_url in candidate_urls:
                try:
                    async def _fetch(client: httpx.AsyncClient, _proxy: str | None) -> tuple[bytes, str]:
                        resp = await client.get(img_url)
                        resp.raise_for_status()
                        ctype = resp.headers.get("content-type", "").split(";")[0].strip().lower()
                        return resp.content, ctype

                    data, ctype = await execute_via_proxy_chain(self.settings, _fetch)
                    if ctype.startswith("image/") and len(data) > 512:
                        ext = {
                            "image/png": ".png",
                            "image/webp": ".webp",
                        }.get(ctype, ".jpg")
                        final_path = dl_dir / f"asset{ext}"
                        final_path.write_bytes(data)
                        return final_path, f"tracesama_{slug}{ext}", ctype
                except (ProxyResolutionError, Exception):
                    continue
            raise yt_err

    async def run_search_job(
        self,
        job_id: str,
        *,
        frame_ids: list[str],
        requested_provider: str = "auto",
        probe_durations: bool = True,
    ) -> None:
        job = self.store.get_job(job_id)
        if job is None:
            return

        try:
            provider = self.registry.resolve(requested_provider, self.settings)
            all_records = self.store.get_job_frame_records(job_id)
            if not all_records:
                raise ProviderError(
                    code="NO_FRAMES",
                    message="Extract keyframes before running reverse lookup.",
                )

            selected_ids = set(frame_ids) if frame_ids else {r["id"] for r in all_records if r["selected"]}
            chosen = [r for r in all_records if r["id"] in selected_ids]
            if not chosen:
                chosen = all_records[: min(len(all_records), 4)]
                selected_ids = {r["id"] for r in chosen}

            self.store.set_frame_selection(job_id, list(selected_ids))
            self.store.update_job(
                job_id,
                status=JobStatus.SEARCHING,
                stage_label=f"Searching {len(chosen)} keyframes via {provider.name}",
                provider_used=provider.name,
                progress=0.15,
                error=None,
            )

            public_base = self.settings.public_base_url.rstrip("/")
            raw_hits: list[RawSearchHit] = []

            for idx, frame in enumerate(chosen):
                frame_path = Path(frame["file_path"])
                public_url = (
                    f"{public_base}/jobs/{job_id}/frames/{frame['id']}"
                    if public_base
                    else None
                )
                hits = await provider.search_frame(
                    frame_path=frame_path,
                    frame_id=frame["id"],
                    public_frame_url=public_url,
                    input_duration_seconds=job.input_duration_seconds,
                    settings=self.settings,
                )
                raw_hits.extend(hits)
                pct = 0.15 + 0.55 * ((idx + 1) / max(len(chosen), 1))
                self.store.update_job(
                    job_id,
                    stage_label=f"Searched frame {idx + 1}/{len(chosen)} via {provider.name}",
                    progress=round(pct, 2),
                )

            # Optionally probe liveness, durations, and pHash thumbnail similarity
            should_probe = (
                probe_durations
                and self.settings.probe_matched_durations
                and provider.name != "mock"
                and self.settings.max_duration_probes_per_job > 0
            )
            if should_probe:
                self.store.update_job(
                    job_id,
                    stage_label="Verifying live sources, durations & visual pHash match",
                    progress=0.80,
                )
                ref_phashes = [str(f["phash"]) for f in chosen if f.get("phash")]
                probed_count = 0
                enriched_hits: list[RawSearchHit] = []
                for hit in raw_hits:
                    matched_dur = hit.matched_duration_seconds
                    thumb_url = hit.thumbnail_url
                    is_playable = hit.is_playable
                    visual_dist = hit.visual_hamming_distance
                    is_verified = hit.is_verified_visual

                    if probed_count < self.settings.max_duration_probes_per_job:
                        probed_count += 1
                        probe = await asyncio.to_thread(
                            probe_remote_media, hit.matched_url, self.settings
                        )
                        if probe.is_playable is not None:
                            is_playable = probe.is_playable
                        if matched_dur is None and probe.duration_seconds is not None:
                            matched_dur = probe.duration_seconds
                        if not thumb_url and probe.thumbnail_url:
                            thumb_url = probe.thumbnail_url

                        # Deterministic pHash verification against the matched thumbnail
                        if thumb_url and thumb_url.startswith(("http://", "https://")):
                            try:
                                async def _get_thumb(client: httpx.AsyncClient, _p: str | None) -> bytes:
                                    r = await client.get(thumb_url)
                                    r.raise_for_status()
                                    return r.content

                                thumb_bytes, _, _ = await execute_via_proxy_chain(
                                    self.settings, _get_thumb
                                )
                                dist = await asyncio.to_thread(
                                    compare_image_bytes_to_phashes, thumb_bytes, ref_phashes
                                )
                                if dist is not None:
                                    visual_dist = dist
                                    is_verified = dist <= 14
                            except Exception:
                                pass

                    enriched_hits.append(
                        RawSearchHit(
                            source_frame_id=hit.source_frame_id,
                            matched_url=hit.matched_url,
                            title=hit.title,
                            provider=hit.provider,
                            thumbnail_url=thumb_url,
                            matched_duration_seconds=matched_dur,
                            confidence_note=hit.confidence_note,
                            is_playable=is_playable,
                            visual_hamming_distance=visual_dist,
                            is_verified_visual=is_verified,
                        )
                    )
                raw_hits = enriched_hits

            ranked = rank_and_deduplicate_matches(
                job_id=job_id,
                input_duration_seconds=job.input_duration_seconds,
                raw_hits=raw_hits,
            )
            self.store.replace_matches(job_id, ranked)

            extended_count = sum(1 for m in ranked if m.is_extended_cut)
            stage_msg = (
                f"Found {len(ranked)} matches ({extended_count} potential extended cuts)"
                if extended_count > 0
                else f"Found {len(ranked)} matches"
            )
            self.store.update_job(
                job_id,
                status=JobStatus.COMPLETED,
                stage_label=stage_msg,
                progress=1.0,
                error=None,
            )

        except ProviderError as exc:
            self.store.update_job(
                job_id,
                status=JobStatus.FAILED,
                stage_label="Reverse lookup failed",
                progress=1.0,
                error=JobErrorModel(
                    code=exc.code,
                    message=exc.message,
                    hint=exc.hint,
                    retryable=exc.retryable,
                ),
            )
        except Exception as exc:
            self.store.update_job(
                job_id,
                status=JobStatus.FAILED,
                stage_label="Reverse lookup error",
                progress=1.0,
                error=JobErrorModel(
                    code="SEARCH_ERROR",
                    message=str(exc)[:300],
                    retryable=True,
                ),
            )
