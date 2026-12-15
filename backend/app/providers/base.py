from __future__ import annotations

import re
from abc import ABC, abstractmethod
from pathlib import Path

from app.config import Settings
from app.ranking import RawSearchHit

_ISO_DURATION_RE = re.compile(
    r"^PT(?:(?P<h>\d+)H)?(?:(?P<m>\d+)M)?(?:(?P<s>\d+(?:\.\d+)?)S)?$",
    re.IGNORECASE,
)


class ProviderError(RuntimeError):
    """Structured error from a reverse-image search provider."""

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


def parse_duration_string(raw: object) -> float | None:
    """Parse numeric seconds, 'MM:SS', 'HH:MM:SS', or ISO-8601 'PT1M32S' durations."""
    if isinstance(raw, (int, float)):
        return round(float(raw), 2) if raw > 0 else None
    if not isinstance(raw, str):
        return None
    text = raw.strip()
    if not text:
        return None
    if text.isdigit():
        val = float(text)
        return val if val > 0 else None

    iso_match = _ISO_DURATION_RE.match(text)
    if iso_match:
        hours = float(iso_match.group("h") or 0)
        minutes = float(iso_match.group("m") or 0)
        seconds = float(iso_match.group("s") or 0)
        total = hours * 3600 + minutes * 60 + seconds
        return round(total, 2) if total > 0 else None

    if ":" in text:
        parts = text.split(":")
        if all(p.replace(".", "", 1).isdigit() for p in parts) and len(parts) in (2, 3):
            nums = [float(p) for p in parts]
            if len(nums) == 2:
                return round(nums[0] * 60 + nums[1], 2)
            return round(nums[0] * 3600 + nums[1] * 60 + nums[2], 2)

    return None


class ReverseSearchProvider(ABC):
    """Pluggable reverse-image search contract."""

    name: str

    @abstractmethod
    def is_configured(self, settings: Settings) -> bool:
        """Return True when required credentials are present."""

    @abstractmethod
    async def search_frame(
        self,
        *,
        frame_path: Path,
        frame_id: str,
        public_frame_url: str | None,
        input_duration_seconds: float | None,
        settings: Settings,
    ) -> list[RawSearchHit]:
        """Run a reverse image lookup for a single deduplicated keyframe."""


class ProviderRegistry:
    """Registry supporting built-in and custom reverse-search adapters."""

    def __init__(self) -> None:
        self._providers: dict[str, ReverseSearchProvider] = {}

    def register(self, provider: ReverseSearchProvider) -> None:
        self._providers[provider.name] = provider

    def available_names(self, settings: Settings) -> list[str]:
        return [
            name
            for name, provider in self._providers.items()
            if provider.is_configured(settings)
        ]

    def resolve(self, requested: str, settings: Settings) -> ReverseSearchProvider:
        target = requested.strip().lower() if requested else "auto"
        if target == "auto":
            for preferred in ("bing_visual", "serpapi_lens", "mock"):
                provider = self._providers.get(preferred)
                if provider and provider.is_configured(settings):
                    return provider
            raise ProviderError(
                code="NO_PROVIDER",
                message="No reverse-image search provider is configured.",
            )

        provider = self._providers.get(target)
        if provider is None:
            raise ProviderError(
                code="UNKNOWN_PROVIDER",
                message=f"Unknown reverse-search provider '{requested}'.",
                hint=f"Available providers: {', '.join(self._providers.keys())}",
            )
        if not provider.is_configured(settings):
            raise ProviderError(
                code="PROVIDER_NOT_CONFIGURED",
                message=f"Provider '{requested}' is missing required API credentials.",
                hint="Set the corresponding API key in .env or select 'mock' for local testing.",
            )
        return provider
