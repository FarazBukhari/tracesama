from __future__ import annotations

from pathlib import Path

import httpx

from app.config import Settings
from app.network import ProxyResolutionError, execute_via_proxy_chain
from app.providers.base import ProviderError, ReverseSearchProvider, parse_duration_string
from app.ranking import RawSearchHit


class SerpApiLensProvider(ReverseSearchProvider):
    """
    Reverse-image search adapter using SerpApi's Google Lens endpoint.
    Requires SERPAPI_API_KEY and a publicly reachable PUBLIC_BASE_URL so
    SerpApi can fetch the extracted keyframe image URL.
    """

    name = "serpapi_lens"
    endpoint = "https://serpapi.com/search.json"

    def is_configured(self, settings: Settings) -> bool:
        return bool(settings.serpapi_api_key.strip())

    async def search_frame(
        self,
        *,
        frame_path: Path,
        frame_id: str,
        public_frame_url: str | None,
        input_duration_seconds: float | None,
        settings: Settings,
    ) -> list[RawSearchHit]:
        if not public_frame_url:
            raise ProviderError(
                code="PUBLIC_URL_REQUIRED",
                message="SerpApi Google Lens requires PUBLIC_BASE_URL to serve frame images.",
                hint="Set PUBLIC_BASE_URL in .env or switch to 'bing_visual' (direct binary upload).",
                retryable=False,
            )

        params = {
            "engine": "google_lens",
            "url": public_frame_url,
            "api_key": settings.serpapi_api_key.strip(),
        }

        async def _call(client: httpx.AsyncClient, _proxy: str | None) -> dict:
            resp = await client.get(self.endpoint, params=params)
            if resp.status_code == 429:
                raise ProviderError(
                    code="PROVIDER_RATE_LIMITED",
                    message="SerpApi quota or rate limit exceeded (HTTP 429).",
                    hint="Wait before retrying or switch to another reverse-search provider.",
                    retryable=True,
                )
            if resp.status_code in (401, 403):
                raise ProviderError(
                    code="PROVIDER_AUTH_FAILED",
                    message="SerpApi rejected the configured API key.",
                    hint="Check SERPAPI_API_KEY in your backend .env file.",
                    retryable=False,
                )
            resp.raise_for_status()
            return resp.json()

        try:
            payload, _, _ = await execute_via_proxy_chain(settings, _call)
        except ProxyResolutionError as exc:
            raise ProviderError(
                code="PROXY_UNREACHABLE",
                message=str(exc),
                hint="Verify Tailscale exit node proxy on 127.0.0.1:1056.",
                retryable=True,
            ) from exc

        hits: list[RawSearchHit] = []
        candidates = []
        if isinstance(payload.get("visual_matches"), list):
            candidates.extend(payload["visual_matches"])
        if isinstance(payload.get("video_results"), list):
            candidates.extend(payload["video_results"])

        for item in candidates[:12]:
            if not isinstance(item, dict):
                continue
            link = str(item.get("link") or item.get("source_link") or "").strip()
            if not link:
                continue
            title = str(item.get("title") or item.get("source") or link).strip()
            thumb = item.get("thumbnail")
            duration = parse_duration_string(
                item.get("duration") or item.get("video_duration")
            )
            source_name = str(item.get("source") or "").strip()
            hits.append(
                RawSearchHit(
                    source_frame_id=frame_id,
                    matched_url=link,
                    title=title,
                    provider=self.name,
                    thumbnail_url=str(thumb) if isinstance(thumb, str) else None,
                    matched_duration_seconds=duration,
                    confidence_note=f"Google Lens via {source_name}" if source_name else "Google Lens match",
                )
            )
        return hits
