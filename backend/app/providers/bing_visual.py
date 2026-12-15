from __future__ import annotations

from pathlib import Path

import httpx

from app.config import Settings
from app.network import ProxyResolutionError, execute_via_proxy_chain
from app.providers.base import ProviderError, ReverseSearchProvider, parse_duration_string
from app.ranking import RawSearchHit


class BingVisualSearchProvider(ReverseSearchProvider):
    """
    Reverse-image search adapter using Bing Visual Search API v7.
    Uploads keyframe JPEG bytes directly (no public URL required), routed
    through the configured Tailscale/fallback outbound proxy.
    """

    name = "bing_visual"

    def is_configured(self, settings: Settings) -> bool:
        return bool(settings.bing_visual_search_key.strip())

    async def search_frame(
        self,
        *,
        frame_path: Path,
        frame_id: str,
        public_frame_url: str | None,
        input_duration_seconds: float | None,
        settings: Settings,
    ) -> list[RawSearchHit]:
        image_bytes = frame_path.read_bytes()
        headers = {
            "Ocp-Apim-Subscription-Key": settings.bing_visual_search_key.strip(),
        }

        async def _call(client: httpx.AsyncClient, _proxy: str | None) -> dict:
            files = {"image": (frame_path.name, image_bytes, "image/jpeg")}
            resp = await client.post(
                settings.bing_visual_search_endpoint,
                files=files,
            )
            if resp.status_code == 429:
                raise ProviderError(
                    code="PROVIDER_RATE_LIMITED",
                    message="Bing Visual Search rate limit exceeded (HTTP 429).",
                    hint="Pause briefly before retrying or reduce selected keyframes.",
                    retryable=True,
                )
            if resp.status_code in (401, 403):
                raise ProviderError(
                    code="PROVIDER_AUTH_FAILED",
                    message="Bing Visual Search rejected the configured subscription key.",
                    hint="Verify BING_VISUAL_SEARCH_KEY in .env.",
                    retryable=False,
                )
            resp.raise_for_status()
            return resp.json()

        try:
            payload, _, _ = await execute_via_proxy_chain(
                settings, _call, headers=headers
            )
        except ProxyResolutionError as exc:
            raise ProviderError(
                code="PROXY_UNREACHABLE",
                message=str(exc),
                hint="Verify Tailscale exit node proxy on 127.0.0.1:1056.",
                retryable=True,
            ) from exc

        hits: list[RawSearchHit] = []
        tags = payload.get("tags")
        if not isinstance(tags, list):
            return hits

        for tag in tags:
            actions = tag.get("actions") if isinstance(tag, dict) else None
            if not isinstance(actions, list):
                continue
            for action in actions:
                if not isinstance(action, dict):
                    continue
                action_type = str(action.get("actionType") or "")
                if action_type not in ("PagesIncluding", "VisualSearch", "VideoResults"):
                    continue
                data = action.get("data")
                values = data.get("value") if isinstance(data, dict) else None
                if not isinstance(values, list):
                    continue
                for item in values[:10]:
                    if not isinstance(item, dict):
                        continue
                    url = str(
                        item.get("hostPageUrl")
                        or item.get("contentUrl")
                        or item.get("webSearchUrl")
                        or ""
                    ).strip()
                    if not url:
                        continue
                    title = str(item.get("name") or url).strip()
                    thumb = item.get("thumbnailUrl")
                    duration = parse_duration_string(item.get("duration"))
                    hits.append(
                        RawSearchHit(
                            source_frame_id=frame_id,
                            matched_url=url,
                            title=title,
                            provider=self.name,
                            thumbnail_url=str(thumb) if isinstance(thumb, str) else None,
                            matched_duration_seconds=duration,
                            confidence_note=f"Bing {action_type}",
                        )
                    )
        return hits
