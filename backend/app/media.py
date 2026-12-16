from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

from app.config import Settings, mask_proxy_url
from app.dedup import CandidateFrame
from app.models import ExtractionMode
from PIL import Image, ImageOps

_SHOWINFO_PTS_RE = re.compile(r"pts_time:([0-9]+(?:\.[0-9]+)?)")


class MediaPipelineError(RuntimeError):
    """Structured error surfaced cleanly to the Android client."""

    def __init__(
        self,
        code: str,
        message: str,
        *,
        hint: str | None = None,
        retryable: bool = False,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.hint = hint
        self.retryable = retryable


@dataclass(frozen=True)
class DownloadedMedia:
    video_path: Path
    title: str | None
    duration_seconds: float | None
    proxy_used: str | None


def resolve_binary(name: str) -> str | None:
    """Resolve an executable in the active Python venv first, then system PATH."""
    venv_candidate = Path(sys.executable).resolve().parent / name
    if venv_candidate.is_file() and os.access(venv_candidate, os.X_OK):
        return str(venv_candidate)
    # Also check non-resolved sys.executable parent (for symlinked venv python binaries)
    raw_venv_candidate = Path(sys.executable).parent / name
    if raw_venv_candidate.is_file() and os.access(raw_venv_candidate, os.X_OK):
        return str(raw_venv_candidate)
    return shutil.which(name)


def check_binary_available(name: str) -> bool:
    return resolve_binary(name) is not None


def classify_ytdlp_error(stderr: str, cookies_present: bool) -> MediaPipelineError:
    lower = stderr.lower()
    if any(
        token in lower
        for token in (
            "login required",
            "sign in to confirm",
            "cookies",
            "private video",
            "authentication",
            "requested content is not available",
            "not available in this format without",
        )
    ):
        hint = (
            "Refresh your backend cookies.txt from a logged-in browser session."
            if cookies_present
            else "Mount a Netscape-format cookies.txt file to enable authenticated platform fetches."
        )
        return MediaPipelineError(
            code="AUTH_REQUIRED",
            message="Platform requires authentication to fetch this video.",
            hint=hint,
            retryable=False,
        )

    if "429" in lower or "too many requests" in lower or "rate-limit" in lower or "rate limit" in lower:
        return MediaPipelineError(
            code="RATE_LIMITED",
            message="Platform rate-limited the fetch request (HTTP 429).",
            hint="Verify Tailscale residential egress in Settings > Egress Check, then retry after a short pause.",
            retryable=True,
        )

    if "403" in lower or "forbidden" in lower or "blocked" in lower or "captcha" in lower:
        return MediaPipelineError(
            code="PLATFORM_BLOCKED",
            message="Platform blocked this egress IP or client request.",
            hint="Confirm traffic is exiting via your residential Tailscale exit node and check cookies.txt.",
            retryable=True,
        )

    if any(
        token in lower
        for token in (
            "proxyerror",
            "cannot connect to proxy",
            "connection refused",
            "socks",
            "timed out",
            "unable to connect to proxy",
        )
    ):
        return MediaPipelineError(
            code="PROXY_UNREACHABLE",
            message="Unable to reach the configured outbound proxy.",
            hint="Ensure tailscale-proxy is running on 127.0.0.1:1056 (or verify FALLBACK_PROXY_URLS).",
            retryable=True,
        )

    if "unsupported url" in lower:
        return MediaPipelineError(
            code="UNSUPPORTED_URL",
            message="This URL is not supported by yt-dlp.",
            hint="Paste a direct video link from Instagram, Threads, X, YouTube, or Facebook, or upload a local file.",
            retryable=False,
        )

    snippet = stderr.strip().splitlines()[-1] if stderr.strip() else "yt-dlp failed."
    return MediaPipelineError(
        code="DOWNLOAD_FAILED",
        message=f"Could not download video: {snippet[:240]}",
        hint="Check URL visibility, Tailscale egress status, or try uploading the clip directly.",
        retryable=True,
    )


def _ytdlp_js_runtime_args() -> list[str]:
    """Pass an available JS runtime (deno/node/bun) so yt-dlp 2026+ extracts full YouTube formats."""
    for runtime in ("deno", "node", "bun"):
        found = resolve_binary(runtime)
        if found:
            return ["--js-runtimes", f"{runtime}:{found}"]
    return []


def _is_youtube_url(url: str) -> bool:
    lower = url.lower()
    return "youtube.com" in lower or "youtu.be" in lower


def download_video_url(
    url: str,
    target_dir: Path,
    settings: Settings,
) -> DownloadedMedia:
    """
    Download a social video via yt-dlp routed strictly through the configured
    Tailscale/fallback proxy chain and optional cookies.txt.
    """
    ytdlp_bin = resolve_binary("yt-dlp")
    if not ytdlp_bin:
        raise MediaPipelineError(
            code="MISSING_DEPENDENCY",
            message="yt-dlp is not installed on the backend server.",
            hint="Install yt-dlp in the backend environment or use the provided Dockerfile.",
            retryable=False,
        )

    target_dir.mkdir(parents=True, exist_ok=True)
    proxies = settings.proxy_candidates()
    attempts: list[str | None] = list(proxies) if proxies else [None]
    if proxies and settings.allow_direct_fallback:
        attempts.append(None)

    last_error: MediaPipelineError | None = None
    cookies_present = settings.cookies_file_exists()
    js_args = _ytdlp_js_runtime_args()
    # On YouTube, try unauthenticated first (avoids cookie-gated web format drops) and
    # fall back to cookies only if YouTube asks for sign-in/age verification.
    cookie_modes = (
        [False, True]
        if (cookies_present and _is_youtube_url(url))
        else ([True, False] if cookies_present else [False])
    )

    for proxy_url in attempts:
        for use_cookies in cookie_modes:
            output_template = str(target_dir / "source.%(ext)s")
            cmd = [
                ytdlp_bin,
                "--no-playlist",
                "--no-warnings",
                "--print-json",
                "--max-filesize",
                f"{settings.max_upload_mb}M",
                *js_args,
                "-f",
                "bv*[height<=1080][ext=mp4]+ba[ext=m4a]/b[height<=1080][ext=mp4]/bv*+ba/b",
                "--merge-output-format",
                "mp4",
                "-o",
                output_template,
            ]
            if proxy_url:
                cmd.extend(["--proxy", proxy_url])
            if use_cookies:
                cmd.extend(["--cookies", str(settings.cookies_file)])
            cmd.append(url)

            try:
                proc = subprocess.run(
                    cmd,
                    capture_output=True,
                    text=True,
                    timeout=120,
                    check=False,
                )
            except subprocess.TimeoutExpired:
                last_error = MediaPipelineError(
                    code="DOWNLOAD_TIMEOUT",
                    message="Video download timed out after 120 seconds.",
                    hint="Check your Tailscale exit node connection speed or upload the clip locally.",
                    retryable=True,
                )
                break

            if proc.returncode != 0:
                err = classify_ytdlp_error(proc.stderr, cookies_present)
                last_error = err
                if err.code == "PROXY_UNREACHABLE":
                    break
                # Retry alternate cookie mode on format-unavailable or auth-required
                if len(cookie_modes) > 1 and use_cookies == cookie_modes[0] and (
                    err.code == "AUTH_REQUIRED"
                    or "requested format is not available" in proc.stderr.lower()
                ):
                    continue
                raise err

            metadata: dict[str, object] = {}
            for line in reversed(proc.stdout.splitlines()):
                line = line.strip()
                if line.startswith("{") and line.endswith("}"):
                    try:
                        metadata = json.loads(line)
                        break
                    except json.JSONDecodeError:
                        pass

            video_files = sorted(
                [p for p in target_dir.glob("source.*") if p.is_file() and p.suffix != ".part"],
                key=lambda p: p.stat().st_mtime,
                reverse=True,
            )
            if not video_files:
                raise MediaPipelineError(
                    code="DOWNLOAD_EMPTY",
                    message="yt-dlp finished without writing a video file.",
                    retryable=True,
                )

            duration = metadata.get("duration")
            parsed_duration = float(duration) if isinstance(duration, (int, float)) else None
            title = metadata.get("title")
            parsed_title = str(title).strip() if isinstance(title, str) and title.strip() else None

            return DownloadedMedia(
                video_path=video_files[0],
                title=parsed_title,
                duration_seconds=parsed_duration,
                proxy_used=mask_proxy_url(proxy_url),
            )

    assert last_error is not None
    raise last_error


def probe_local_duration(video_path: Path) -> float | None:
    """Probe exact video duration in seconds using ffprobe."""
    ffprobe_bin = resolve_binary("ffprobe")
    if not ffprobe_bin:
        return None
    cmd = [
        ffprobe_bin,
        "-v",
        "error",
        "-show_entries",
        "format=duration",
        "-of",
        "default=noprint_wrappers=1:nokey=1",
        str(video_path),
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=20, check=False)
    if proc.returncode != 0:
        return None
    try:
        val = float(proc.stdout.strip())
        return round(val, 2) if val > 0 else None
    except ValueError:
        return None


@dataclass(frozen=True)
class RemoteMediaProbe:
    is_playable: bool | None
    duration_seconds: float | None
    thumbnail_url: str | None


def probe_remote_media(url: str, settings: Settings) -> RemoteMediaProbe:
    """
    Lightweight metadata-only probe via yt-dlp --dump-json routed through
    the active outbound proxy so matched URLs can be checked for availability,
    exact duration, and thumbnail URL for perceptual verification.
    """
    ytdlp_bin = resolve_binary("yt-dlp")
    if not ytdlp_bin:
        return RemoteMediaProbe(None, None, None)

    proxies = settings.proxy_candidates()
    attempts: list[str | None] = list(proxies) if proxies else [None]
    if proxies and settings.allow_direct_fallback:
        attempts.append(None)

    js_args = _ytdlp_js_runtime_args()
    cookies_present = settings.cookies_file_exists()
    use_cookies = cookies_present and not _is_youtube_url(url)

    for proxy_url in attempts:
        cmd = [
            ytdlp_bin,
            "--no-playlist",
            "--no-warnings",
            "--skip-download",
            "--dump-json",
            "--socket-timeout",
            "8",
            *js_args,
        ]
        if proxy_url:
            cmd.extend(["--proxy", proxy_url])
        if use_cookies:
            cmd.extend(["--cookies", str(settings.cookies_file)])
        cmd.append(url)
        try:
            proc = subprocess.run(cmd, capture_output=True, text=True, timeout=15, check=False)
        except subprocess.TimeoutExpired:
            continue

        if proc.returncode == 0 and proc.stdout.strip():
            try:
                data = json.loads(proc.stdout.strip().splitlines()[0])
                dur = data.get("duration")
                parsed_dur = round(float(dur), 2) if isinstance(dur, (int, float)) and dur > 0 else None
                thumb = data.get("thumbnail")
                parsed_thumb = str(thumb).strip() if isinstance(thumb, str) and thumb.strip() else None
                return RemoteMediaProbe(True, parsed_dur, parsed_thumb)
            except (json.JSONDecodeError, ValueError):
                return RemoteMediaProbe(True, None, None)

        lower_err = proc.stderr.lower()
        if "proxy" in lower_err or "connection refused" in lower_err:
            continue
        if any(
            marker in lower_err
            for marker in (
                "video unavailable",
                "this video is not available",
                "private video",
                "has been removed",
                "http error 404",
            )
        ):
            return RemoteMediaProbe(False, None, None)
        return RemoteMediaProbe(None, None, None)
    return RemoteMediaProbe(None, None, None)


def probe_remote_duration(url: str, settings: Settings) -> float | None:
    return probe_remote_media(url, settings).duration_seconds


def normalize_uploaded_image(source_path: Path, output_jpeg_path: Path, max_dim: int = 1280) -> tuple[int, int]:
    """Orient and normalize an uploaded image into a clean RGB JPEG keyframe."""
    output_jpeg_path.parent.mkdir(parents=True, exist_ok=True)
    try:
        with Image.open(source_path) as raw:
            oriented = ImageOps.exif_transpose(raw).convert("RGB")
            oriented.thumbnail((max_dim, max_dim), Image.Resampling.LANCZOS)
            oriented.save(output_jpeg_path, format="JPEG", quality=92, optimize=True)
            return oriented.size
    except Exception as exc:
        raise MediaPipelineError(
            code="INVALID_IMAGE",
            message="Could not decode the uploaded image.",
            hint="Upload a valid JPG, PNG, or WebP image.",
            retryable=False,
        ) from exc


def _run_ffmpeg_extract(
    video_path: Path,
    frames_dir: Path,
    vf_filter: str,
    max_candidates: int,
) -> list[CandidateFrame]:
    for existing in frames_dir.glob("cand_*.jpg"):
        existing.unlink(missing_ok=True)

    ffmpeg_bin = resolve_binary("ffmpeg") or "ffmpeg"
    output_pattern = str(frames_dir / "cand_%04d.jpg")
    cmd = [
        ffmpeg_bin,
        "-hide_banner",
        "-loglevel",
        "info",
        "-i",
        str(video_path),
        "-vf",
        f"{vf_filter},showinfo",
        "-fps_mode",
        "vfr",
        "-frames:v",
        str(max_candidates),
        "-q:v",
        "3",
        output_pattern,
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=120, check=False)
    if proc.returncode != 0:
        raise MediaPipelineError(
            code="FFMPEG_FAILED",
            message="ffmpeg could not extract keyframes from this video.",
            hint="Verify the uploaded file is a valid MP4/MOV/MKV/WEBM video.",
            retryable=False,
        )

    timestamps = [float(match.group(1)) for match in _SHOWINFO_PTS_RE.finditer(proc.stderr)]
    files = sorted(frames_dir.glob("cand_*.jpg"))
    candidates: list[CandidateFrame] = []
    for idx, file_path in enumerate(files):
        ts = timestamps[idx] if idx < len(timestamps) else float(idx)
        candidates.append(CandidateFrame(file_path=file_path, timestamp_seconds=round(ts, 2)))
    return candidates


def extract_candidate_keyframes(
    video_path: Path,
    frames_dir: Path,
    *,
    mode: ExtractionMode,
    interval_seconds: float,
    scene_threshold: float,
    max_frames: int,
    duration_seconds: float | None = None,
) -> list[CandidateFrame]:
    """
    Extract candidate keyframes deterministically via ffmpeg using either:
      - Fixed interval in seconds (`fps=1/interval`)
      - Scene-change threshold (`select='eq(n,0)+gt(scene,threshold)'`)
    Pulls a candidate pool up to 3x max_frames (capped at 60) so perceptual
    deduplication still yields up to max_frames distinct keyframes.
    """
    if not check_binary_available("ffmpeg"):
        raise MediaPipelineError(
            code="MISSING_DEPENDENCY",
            message="ffmpeg is not installed on the backend server.",
            hint="Install ffmpeg or run TraceSama via Docker Compose.",
            retryable=False,
        )

    frames_dir.mkdir(parents=True, exist_ok=True)
    candidate_cap = min(max(max_frames * 3, max_frames + 4), 60)

    if mode == ExtractionMode.SCENE:
        vf = f"select='eq(n,0)+gt(scene,{scene_threshold:.3f})',scale='min(960,iw)':-2"
        candidates = _run_ffmpeg_extract(video_path, frames_dir, vf, candidate_cap)
        # Fallback if a video has minimal hard cuts so the user still gets frames
        if len(candidates) >= 2:
            return candidates
        fallback_interval = (
            max(1.0, round(duration_seconds / max(max_frames, 1), 2))
            if duration_seconds and duration_seconds > 2.0
            else max(interval_seconds, 1.0)
        )
        vf = f"fps=1/{fallback_interval:.3f},scale='min(960,iw)':-2"
        return _run_ffmpeg_extract(video_path, frames_dir, vf, candidate_cap)

    vf = f"fps=1/{interval_seconds:.3f},scale='min(960,iw)':-2"
    return _run_ffmpeg_extract(video_path, frames_dir, vf, candidate_cap)
