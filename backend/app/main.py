from __future__ import annotations

import uuid
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import BackgroundTasks, FastAPI, HTTPException, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from starlette.datastructures import UploadFile as StarletteUploadFile

from app.config import Settings, get_settings, mask_proxy_url
from app.db import JobStore
from app.media import MediaPipelineError, check_binary_available
from app.models import (
    EgressCheckResponse,
    ExtractionMode,
    ExtractUrlRequest,
    HealthResponse,
    JobResponse,
    JobSummaryResponse,
    SearchJobRequest,
    SourceType,
)
from app.network import check_egress
from app.providers.base import ProviderRegistry
from app.ranking import detect_platform
from app.services.jobs import JobRunner, build_default_provider_registry


def create_app(
    *,
    settings: Settings | None = None,
    provider_registry: ProviderRegistry | None = None,
) -> FastAPI:
    active_settings = settings or get_settings()
    active_settings.ensure_directories()
    store = JobStore(active_settings.resolved_sqlite_path)
    registry = provider_registry or build_default_provider_registry()
    runner = JobRunner(store=store, settings=active_settings, registry=registry)

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        active_settings.ensure_directories()
        yield

    app = FastAPI(
        title="TraceSama API",
        version=active_settings.app_version,
        description="Deterministic self-hosted video keyframe extraction and reverse-lookup API.",
        lifespan=lifespan,
    )

    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    app.state.settings = active_settings
    app.state.store = store
    app.state.runner = runner
    app.state.registry = registry

    @app.get("/health", response_model=HealthResponse)
    async def health() -> HealthResponse:
        proxies = active_settings.proxy_candidates()
        return HealthResponse(
            status="ok",
            app_name=active_settings.app_name,
            version=active_settings.app_version,
            ffmpeg_available=check_binary_available("ffmpeg"),
            ffprobe_available=check_binary_available("ffprobe"),
            yt_dlp_available=check_binary_available("yt-dlp"),
            cookies_txt_present=active_settings.cookies_file_exists(),
            outbound_proxy_configured=bool(proxies),
            active_proxy_preview=mask_proxy_url(proxies[0]) if proxies else None,
            available_providers=registry.available_names(active_settings),
            default_provider=active_settings.default_search_provider,
        )

    @app.get("/network/egress-check", response_model=EgressCheckResponse)
    async def network_egress_check() -> EgressCheckResponse:
        return await check_egress(active_settings)

    @app.get("/jobs", response_model=list[JobSummaryResponse])
    async def list_jobs(limit: int = 30) -> list[JobSummaryResponse]:
        safe_limit = max(1, min(limit, 100))
        return store.list_jobs(limit=safe_limit)

    @app.post("/jobs/extract", response_model=JobResponse, status_code=202)
    async def create_extract_job(
        request: Request,
        background_tasks: BackgroundTasks,
    ) -> JobResponse:
        content_type = request.headers.get("content-type", "").lower()
        job_id = f"job_{uuid.uuid4().hex[:12]}"

        if "multipart/form-data" in content_type:
            form = await request.form()
            raw_url = str(form.get("url") or "").strip() or None
            upload = form.get("file")

            mode_raw = str(form.get("mode") or ExtractionMode.SCENE.value).lower()
            try:
                mode = ExtractionMode(mode_raw)
            except ValueError as exc:
                raise HTTPException(
                    status_code=422, detail=f"Invalid extraction mode '{mode_raw}'."
                ) from exc

            interval_seconds = float(
                form.get("interval_seconds") or active_settings.default_interval_seconds
            )
            scene_threshold = float(
                form.get("scene_threshold") or active_settings.default_scene_threshold
            )
            max_frames = int(form.get("max_frames") or active_settings.default_max_frames)
            phash_threshold = int(
                form.get("phash_threshold") or active_settings.default_phash_distance
            )
            dhash_threshold = int(
                form.get("dhash_threshold") or active_settings.default_dhash_distance
            )

            if isinstance(upload, StarletteUploadFile) and upload.filename:
                safe_name = Path(upload.filename).name
                work_dir = runner.job_dir(job_id)
                ext = Path(safe_name).suffix.lower() or ".mp4"
                upload_mime = (upload.content_type or "").lower()
                is_image = upload_mime.startswith("image/") or ext in {
                    ".jpg",
                    ".jpeg",
                    ".png",
                    ".webp",
                    ".bmp",
                    ".heic",
                }
                auto_search = str(form.get("auto_search") or "false").lower() in {
                    "1",
                    "true",
                    "yes",
                }
                requested_provider = str(
                    form.get("provider") or active_settings.default_search_provider
                )
                saved_path = work_dir / f"upload{ext}"

                max_bytes = active_settings.max_upload_mb * 1024 * 1024
                written = 0
                with saved_path.open("wb") as out_fp:
                    while True:
                        chunk = await upload.read(1024 * 1024)
                        if not chunk:
                            break
                        written += len(chunk)
                        if written > max_bytes:
                            out_fp.close()
                            saved_path.unlink(missing_ok=True)
                            raise HTTPException(
                                status_code=413,
                                detail=f"Upload exceeds limit of {active_settings.max_upload_mb} MB.",
                            )
                        out_fp.write(chunk)

                if is_image:
                    job = store.create_job(
                        job_id=job_id,
                        source_type=SourceType.IMAGE,
                        source_url=None,
                        source_platform="Local Image",
                        input_filename=safe_name,
                        extraction_mode=mode,
                        interval_seconds=interval_seconds,
                        scene_threshold=scene_threshold,
                        max_frames=1,
                        phash_threshold=phash_threshold,
                        dhash_threshold=dhash_threshold,
                    )
                    background_tasks.add_task(
                        runner.run_image_job,
                        job_id,
                        local_image_path=saved_path,
                        auto_search=auto_search,
                        requested_provider=requested_provider,
                    )
                    return job

                job = store.create_job(
                    job_id=job_id,
                    source_type=SourceType.UPLOAD,
                    source_url=None,
                    source_platform="Local File",
                    input_filename=safe_name,
                    extraction_mode=mode,
                    interval_seconds=interval_seconds,
                    scene_threshold=scene_threshold,
                    max_frames=max_frames,
                    phash_threshold=phash_threshold,
                    dhash_threshold=dhash_threshold,
                )
                background_tasks.add_task(
                    runner.run_extract_job,
                    job_id,
                    local_video_path=saved_path,
                    mode=mode,
                    interval_seconds=interval_seconds,
                    scene_threshold=scene_threshold,
                    max_frames=max_frames,
                    phash_threshold=phash_threshold,
                    dhash_threshold=dhash_threshold,
                )
                return job

            if raw_url:
                req = ExtractUrlRequest(
                    url=raw_url,
                    mode=mode,
                    interval_seconds=interval_seconds,
                    scene_threshold=scene_threshold,
                    max_frames=max_frames,
                    phash_threshold=phash_threshold,
                    dhash_threshold=dhash_threshold,
                )
            else:
                raise HTTPException(
                    status_code=422,
                    detail="Provide either a video 'url' or a multipart 'file' upload.",
                )
        else:
            try:
                body = await request.json()
                req = ExtractUrlRequest.model_validate(body)
            except Exception as exc:
                raise HTTPException(
                    status_code=422,
                    detail=f"Invalid extraction payload: {exc}",
                ) from exc

        platform = detect_platform(req.url)
        job = store.create_job(
            job_id=job_id,
            source_type=SourceType.URL,
            source_url=req.url,
            source_platform=platform,
            input_filename=None,
            extraction_mode=req.mode,
            interval_seconds=req.interval_seconds,
            scene_threshold=req.scene_threshold,
            max_frames=req.max_frames,
            phash_threshold=req.phash_threshold,
            dhash_threshold=req.dhash_threshold,
        )
        background_tasks.add_task(
            runner.run_extract_job,
            job_id,
            source_url=req.url,
            mode=req.mode,
            interval_seconds=req.interval_seconds,
            scene_threshold=req.scene_threshold,
            max_frames=req.max_frames,
            phash_threshold=req.phash_threshold,
            dhash_threshold=req.dhash_threshold,
        )
        return job

    @app.get("/jobs/{job_id}", response_model=JobResponse)
    async def get_job(job_id: str) -> JobResponse:
        job = store.get_job(job_id)
        if job is None:
            raise HTTPException(status_code=404, detail=f"Job '{job_id}' not found.")
        return job

    @app.get("/jobs/{job_id}/frames/{frame_id}")
    async def get_frame_image(job_id: str, frame_id: str) -> FileResponse:
        frame_path = store.get_frame_file_path(job_id, frame_id)
        if frame_path is None or not frame_path.is_file():
            raise HTTPException(status_code=404, detail="Keyframe image not found.")
        return FileResponse(frame_path, media_type="image/jpeg")

    @app.get("/jobs/{job_id}/matches/{match_id}/download")
    async def download_match(job_id: str, match_id: str) -> FileResponse:
        try:
            file_path, filename, media_type = await runner.download_match_media(
                job_id, match_id
            )
        except MediaPipelineError as exc:
            status = 404 if exc.code == "MATCH_NOT_FOUND" else 502
            raise HTTPException(
                status_code=status,
                detail={"code": exc.code, "message": exc.message, "hint": exc.hint},
            ) from exc
        return FileResponse(
            file_path,
            media_type=media_type,
            filename=filename,
        )

    @app.post("/jobs/{job_id}/search", response_model=JobResponse, status_code=202)
    async def search_job_frames(
        job_id: str,
        payload: SearchJobRequest,
        background_tasks: BackgroundTasks,
    ) -> JobResponse:
        job = store.get_job(job_id)
        if job is None:
            raise HTTPException(status_code=404, detail=f"Job '{job_id}' not found.")
        if not job.frames:
            raise HTTPException(
                status_code=409,
                detail="Job has no extracted keyframes ready to search.",
            )

        provider_name = (
            payload.provider
            if payload.provider and payload.provider != "auto"
            else active_settings.default_search_provider
        )
        background_tasks.add_task(
            runner.run_search_job,
            job_id,
            frame_ids=payload.frame_ids,
            requested_provider=provider_name,
            probe_durations=payload.probe_durations,
        )
        refreshed = store.get_job(job_id)
        assert refreshed is not None
        return refreshed

    return app


app = create_app()
