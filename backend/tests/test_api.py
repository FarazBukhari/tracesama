from __future__ import annotations

import shutil
import subprocess
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import create_app


def _generate_test_video(path: Path) -> Path:
    """Create a real 4-second synthetic MP4 with distinct scene changes via ffmpeg."""
    cmd = [
        "ffmpeg",
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-f",
        "lavfi",
        "-i",
        "color=c=0x111111:s=320x240:d=2",
        "-f",
        "lavfi",
        "-i",
        "testsrc2=s=320x240:d=2",
        "-filter_complex",
        "[0:v][1:v]concat=n=2:v=1:a=0[v]",
        "-map",
        "[v]",
        "-c:v",
        "libx264",
        "-pix_fmt",
        "yuv420p",
        str(path),
    ]
    subprocess.run(cmd, check=True, timeout=30)
    return path


def test_health_endpoint(tmp_path: Path) -> None:
    settings = Settings(
        data_dir=tmp_path / "data",
        outbound_proxy_url="http://127.0.0.1:1056",
        default_search_provider="mock",
    )
    app = create_app(settings=settings)
    with TestClient(app) as client:
        resp = client.get("/health")
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "ok"
        assert body["yt_dlp_available"] is True
        assert body["outbound_proxy_configured"] is True
        assert "mock" in body["available_providers"]


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
def test_upload_extract_and_mock_reverse_search_flow(tmp_path: Path) -> None:
    video_path = _generate_test_video(tmp_path / "sample.mp4")
    settings = Settings(
        data_dir=tmp_path / "data",
        outbound_proxy_url="",
        default_search_provider="mock",
        probe_matched_durations=False,
    )
    app = create_app(settings=settings)

    with TestClient(app) as client:
        with video_path.open("rb") as fp:
            extract_resp = client.post(
                "/jobs/extract",
                files={"file": ("sample.mp4", fp, "video/mp4")},
                data={"mode": "interval", "interval_seconds": "1.0", "max_frames": "6"},
            )
        assert extract_resp.status_code == 202
        job_id = extract_resp.json()["id"]

        # TestClient runs FastAPI BackgroundTasks synchronously before returning response
        job_resp = client.get(f"/jobs/{job_id}")
        assert job_resp.status_code == 200
        job = job_resp.json()
        assert job["status"] == "ready"
        assert job["deduped_frame_count"] >= 2
        assert job["input_duration_seconds"] is not None
        assert job["input_duration_seconds"] >= 3.5

        first_frame = job["frames"][0]
        img_resp = client.get(first_frame["image_url"])
        assert img_resp.status_code == 200
        assert img_resp.headers["content-type"] == "image/jpeg"

        search_resp = client.post(
            f"/jobs/{job_id}/search",
            json={"frame_ids": [first_frame["id"]], "provider": "mock"},
        )
        assert search_resp.status_code == 202

        done_job = client.get(f"/jobs/{job_id}").json()
        assert done_job["status"] == "completed"
        assert len(done_job["matches"]) >= 3
        # Top result must be an extended cut (matched_duration > input_duration)
        assert done_job["matches"][0]["is_extended_cut"] is True
        assert done_job["matches"][0]["duration_delta_seconds"] > 0


def test_direct_image_upload_auto_search_and_download(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    from PIL import Image, ImageDraw
    from app.media import DownloadedMedia

    img_path = tmp_path / "shot.png"
    img = Image.new("RGB", (240, 180), color=(20, 30, 40))
    draw = ImageDraw.Draw(img)
    draw.rectangle([30, 30, 210, 150], fill=(245, 158, 11))
    img.save(img_path, format="PNG")

    settings = Settings(
        data_dir=tmp_path / "data",
        outbound_proxy_url="",
        default_search_provider="mock",
        probe_matched_durations=False,
    )
    app = create_app(settings=settings)

    with TestClient(app) as client:
        with img_path.open("rb") as fp:
            resp = client.post(
                "/jobs/extract",
                files={"file": ("shot.png", fp, "image/png")},
                data={"auto_search": "true", "provider": "mock"},
            )
        assert resp.status_code == 202
        job_id = resp.json()["id"]

        job = client.get(f"/jobs/{job_id}").json()
        assert job["source_type"] == "image"
        assert job["status"] == "completed"
        assert job["deduped_frame_count"] == 1
        assert len(job["matches"]) >= 3

        match_id = job["matches"][0]["id"]

        # Stub yt-dlp download so we test the full /download streaming & caching endpoint offline
        def fake_download(url: str, target_dir: Path, _settings: Settings) -> DownloadedMedia:
            out = target_dir / "source.mp4"
            out.write_bytes(b"\x00\x00\x00\x18ftypmp42fakevideo")
            return DownloadedMedia(
                video_path=out,
                title="Stub Video",
                duration_seconds=42.0,
                proxy_used=None,
            )

        monkeypatch.setattr("app.services.jobs.download_video_url", fake_download)
        dl_resp = client.get(f"/jobs/{job_id}/matches/{match_id}/download")
        assert dl_resp.status_code == 200
        assert dl_resp.headers["content-type"] == "video/mp4"
        assert b"ftypmp42" in dl_resp.content
