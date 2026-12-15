from __future__ import annotations

import hashlib
from pathlib import Path

from app.config import Settings
from app.providers.base import ReverseSearchProvider
from app.ranking import RawSearchHit


class MockReverseSearchProvider(ReverseSearchProvider):
    """
    Deterministic local plug-and-play provider for offline development,
    CI verification, and self-hosted smoke testing with zero external API keys.
    """

    name = "mock"

    def is_configured(self, settings: Settings) -> bool:
        return True

    async def search_frame(
        self,
        *,
        frame_path: Path,
        frame_id: str,
        public_frame_url: str | None,
        input_duration_seconds: float | None,
        settings: Settings,
    ) -> list[RawSearchHit]:
        digest = hashlib.sha256(frame_path.read_bytes()).hexdigest()
        seed = int(digest[:8], 16)
        base_dur = input_duration_seconds if input_duration_seconds and input_duration_seconds > 0 else 18.0

        yt_id = digest[:11]
        vimeo_id = str(100000000 + (seed % 899999999))
        x_id = str(1800000000000000000 + (seed % 99999999))

        return [
            RawSearchHit(
                source_frame_id=frame_id,
                matched_url=f"https://www.youtube.com/watch?v={yt_id}",
                title="Full Original Sequence — Uncropped Source Cut (1080p)",
                provider=self.name,
                thumbnail_url=public_frame_url,
                matched_duration_seconds=round(base_dur + 42.0, 2),
                confidence_note="Mock extended source match",
            ),
            RawSearchHit(
                source_frame_id=frame_id,
                matched_url=f"https://vimeo.com/{vimeo_id}",
                title="Director's Archive Upload — Extended Reel",
                provider=self.name,
                thumbnail_url=public_frame_url,
                matched_duration_seconds=round(base_dur + 19.5, 2),
                confidence_note="Mock secondary extended upload",
            ),
            RawSearchHit(
                source_frame_id=frame_id,
                matched_url=f"https://x.com/archive_clips/status/{x_id}",
                title="Reposted Clip Mirror (Same Cut)",
                provider=self.name,
                thumbnail_url=public_frame_url,
                matched_duration_seconds=round(base_dur + 0.4, 2),
                confidence_note="Mock exact-length repost",
            ),
            RawSearchHit(
                source_frame_id=frame_id,
                matched_url=f"https://www.instagram.com/reel/{digest[11:22]}/",
                title="Shortened Highlight Snippet",
                provider=self.name,
                thumbnail_url=public_frame_url,
                matched_duration_seconds=max(3.0, round(base_dur - 6.0, 2)),
                confidence_note="Mock trimmed excerpt",
            ),
        ]
