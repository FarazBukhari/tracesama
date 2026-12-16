from __future__ import annotations

from pathlib import Path
from typing import Literal
from urllib.parse import urlsplit, urlunsplit

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Runtime configuration loaded from environment variables or .env."""

    model_config = SettingsConfigDict(
        env_file=("../.env", ".env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "TraceSama"
    app_version: str = "0.1.0"
    host: str = "0.0.0.0"
    port: int = 8000
    public_base_url: str = ""

    # Storage
    data_dir: Path = Field(default=Path("./data"))
    sqlite_path: Path | None = None
    cookies_file: Path = Field(default=Path("./cookies.txt"))

    # Tailscale & Shared Outbound Proxy
    outbound_proxy_url: str = Field(default="http://127.0.0.1:1056")
    fallback_proxy_urls: str = Field(default="")
    allow_direct_fallback: bool = Field(default=False)
    egress_check_urls: str = Field(
        default="https://api.ipify.org?format=json,https://ifconfig.me/ip"
    )
    proxy_timeout_seconds: float = Field(default=12.0, ge=2.0, le=60.0)

    # Media Processing Defaults
    default_interval_seconds: float = Field(default=2.0, ge=0.5, le=60.0)
    default_scene_threshold: float = Field(default=0.35, ge=0.05, le=0.95)
    default_max_frames: int = Field(default=12, ge=1, le=40)
    default_phash_distance: int = Field(default=8, ge=0, le=32)
    default_dhash_distance: int = Field(default=10, ge=0, le=32)
    max_upload_mb: int = Field(default=250, ge=10, le=2048)

    # Pluggable Reverse-Image Search Providers
    default_search_provider: Literal["auto", "serpapi_lens", "bing_visual", "mock"] = "auto"
    serpapi_api_key: str = Field(default="")
    bing_visual_search_key: str = Field(default="")
    bing_visual_search_endpoint: str = Field(
        default="https://api.bing.microsoft.com/v7.0/images/visualsearch"
    )
    probe_matched_durations: bool = Field(default=True)
    max_duration_probes_per_job: int = Field(default=8, ge=0, le=25)

    @property
    def resolved_sqlite_path(self) -> Path:
        if self.sqlite_path is not None:
            return self.sqlite_path
        return self.data_dir / "tracesama.db"

    @property
    def jobs_media_dir(self) -> Path:
        return self.data_dir / "jobs"

    @property
    def parsed_fallback_proxies(self) -> list[str]:
        if not self.fallback_proxy_urls.strip():
            return []
        return [
            entry.strip()
            for entry in self.fallback_proxy_urls.split(",")
            if entry.strip()
        ]

    @property
    def parsed_egress_check_urls(self) -> list[str]:
        return [
            entry.strip()
            for entry in self.egress_check_urls.split(",")
            if entry.strip()
        ]

    def proxy_candidates(self) -> list[str]:
        """Ordered deduplicated list of configured outbound proxy URLs."""
        seen: set[str] = set()
        ordered: list[str] = []
        raw = [self.outbound_proxy_url.strip(), *self.parsed_fallback_proxies]
        for candidate in raw:
            if candidate and candidate not in seen:
                seen.add(candidate)
                ordered.append(candidate)
        return ordered

    def cookies_file_exists(self) -> bool:
        try:
            return self.cookies_file.is_file() and self.cookies_file.stat().st_size > 0
        except OSError:
            return False

    def ensure_directories(self) -> None:
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.jobs_media_dir.mkdir(parents=True, exist_ok=True)


def mask_proxy_url(proxy_url: str | None) -> str | None:
    """Redact credentials from a proxy URL before logging or returning over HTTP."""
    if not proxy_url:
        return None
    parts = urlsplit(proxy_url)
    if parts.username is None and parts.password is None:
        return proxy_url
    host = parts.hostname or ""
    if ":" in host and not host.startswith("["):
        host = f"[{host}]"
    netloc = f"***:***@{host}"
    if parts.port:
        netloc = f"{netloc}:{parts.port}"
    return urlunsplit((parts.scheme, netloc, parts.path, parts.query, parts.fragment))


_settings: Settings | None = None


def get_settings() -> Settings:
    global _settings
    if _settings is None:
        _settings = Settings()
        _settings.ensure_directories()
    return _settings


def set_settings_override(settings: Settings | None) -> None:
    global _settings
    _settings = settings
    if _settings is not None:
        _settings.ensure_directories()
