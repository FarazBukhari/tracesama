from __future__ import annotations

import asyncio
import time
from dataclasses import dataclass
from typing import Awaitable, Callable, TypeVar

import httpx

from app.config import Settings, mask_proxy_url
from app.models import EgressCheckResponse, EgressStatus, utc_now_iso

T = TypeVar("T")


class ProxyResolutionError(RuntimeError):
    """Raised when no configured outbound proxy can complete a request."""

    def __init__(self, message: str, attempted_proxies: list[str] | None = None) -> None:
        super().__init__(message)
        self.attempted_proxies = attempted_proxies or []


@dataclass(frozen=True)
class ProxyAttemptResult:
    proxy_url: str | None
    fallback_used: bool
    value: object


def build_httpx_client(
    proxy_url: str | None,
    timeout_seconds: float = 12.0,
    headers: dict[str, str] | None = None,
) -> httpx.AsyncClient:
    """Create an AsyncClient with trust_env=False so proxy routing is strictly explicit."""
    default_headers = {
        "User-Agent": "TraceSama/0.1 (Deterministic Media Utility)",
    }
    if headers:
        default_headers.update(headers)
    return httpx.AsyncClient(
        proxy=proxy_url,
        timeout=httpx.Timeout(timeout_seconds),
        follow_redirects=True,
        trust_env=False,
        headers=default_headers,
    )


async def execute_via_proxy_chain(
    settings: Settings,
    operation: Callable[[httpx.AsyncClient, str | None], Awaitable[T]],
    *,
    headers: dict[str, str] | None = None,
) -> tuple[T, str | None, bool]:
    """
    Execute an outbound HTTP operation through OUTBOUND_PROXY_URL first, then
    each entry in FALLBACK_PROXY_URLS. Falls back to direct only if no proxy is
    configured or settings.allow_direct_fallback is explicitly enabled.

    Returns: (result, active_proxy_url, fallback_used)
    """
    candidates = settings.proxy_candidates()
    if not candidates:
        async with build_httpx_client(
            None, timeout_seconds=settings.proxy_timeout_seconds, headers=headers
        ) as client:
            result = await operation(client, None)
            return result, None, False

    last_exc: Exception | None = None
    attempted: list[str] = []

    for index, proxy_url in enumerate(candidates):
        attempted.append(mask_proxy_url(proxy_url) or proxy_url)
        try:
            async with build_httpx_client(
                proxy_url,
                timeout_seconds=settings.proxy_timeout_seconds,
                headers=headers,
            ) as client:
                result = await operation(client, proxy_url)
                return result, proxy_url, index > 0
        except (httpx.ProxyError, httpx.ConnectError, httpx.ConnectTimeout, httpx.ReadTimeout) as exc:
            last_exc = exc
            continue

    if settings.allow_direct_fallback:
        async with build_httpx_client(
            None, timeout_seconds=settings.proxy_timeout_seconds, headers=headers
        ) as client:
            result = await operation(client, None)
            return result, None, True

    raise ProxyResolutionError(
        f"All configured outbound proxies failed ({', '.join(attempted)}): {last_exc}",
        attempted_proxies=attempted,
    )


async def _fetch_public_ip(client: httpx.AsyncClient, urls: list[str]) -> str:
    last_error: Exception | None = None
    for url in urls:
        try:
            resp = await client.get(url)
            resp.raise_for_status()
            content_type = resp.headers.get("content-type", "")
            if "json" in content_type or resp.text.strip().startswith("{"):
                payload = resp.json()
                ip = str(payload.get("ip", "")).strip()
            else:
                ip = resp.text.strip().splitlines()[0].strip()
            if ip:
                return ip
        except Exception as exc:
            last_error = exc
            continue
    raise RuntimeError(f"Unable to resolve public IP: {last_error}")


async def check_egress(
    settings: Settings,
    *,
    client_factory: Callable[[str | None, float], httpx.AsyncClient] | None = None,
) -> EgressCheckResponse:
    """
    Compare direct server egress IP against the active outbound proxy IP
    (Tailscale exit node or configured fallback proxy).
    """
    factory = client_factory or (
        lambda proxy, timeout: build_httpx_client(proxy, timeout_seconds=timeout)
    )
    urls = settings.parsed_egress_check_urls
    candidates = settings.proxy_candidates()
    masked_configured = [mask_proxy_url(p) or p for p in candidates]
    checked_at = utc_now_iso()

    async def probe_direct() -> tuple[str | None, str | None]:
        try:
            async with factory(None, settings.proxy_timeout_seconds) as client:
                return await _fetch_public_ip(client, urls), None
        except Exception as exc:
            return None, str(exc)

    async def probe_proxies() -> tuple[str | None, str | None, bool, int | None, str | None]:
        if not candidates:
            return None, None, False, None, None
        last_err: str | None = None
        for idx, proxy_url in enumerate(candidates):
            started = time.perf_counter()
            try:
                async with factory(proxy_url, settings.proxy_timeout_seconds) as client:
                    ip = await _fetch_public_ip(client, urls)
                    elapsed_ms = int((time.perf_counter() - started) * 1000)
                    return ip, proxy_url, idx > 0, elapsed_ms, None
            except Exception as exc:
                last_err = str(exc)
                continue
        return None, None, False, None, last_err

    (direct_ip, direct_err), (proxied_ip, active_proxy, fallback_used, latency_ms, proxy_err) = (
        await asyncio.gather(probe_direct(), probe_proxies())
    )

    if not candidates:
        return EgressCheckResponse(
            status=EgressStatus.UNCONFIGURED,
            is_tailscale_egress_active=False,
            direct_ip=direct_ip,
            proxied_ip=None,
            active_proxy_url=None,
            configured_proxies=[],
            fallback_used=False,
            latency_ms=None,
            checked_at=checked_at,
            message="No OUTBOUND_PROXY_URL configured. Traffic exits directly from this server.",
            error=direct_err,
        )

    if proxied_ip is None:
        return EgressCheckResponse(
            status=EgressStatus.PROXY_UNREACHABLE,
            is_tailscale_egress_active=False,
            direct_ip=direct_ip,
            proxied_ip=None,
            active_proxy_url=None,
            configured_proxies=masked_configured,
            fallback_used=False,
            latency_ms=None,
            checked_at=checked_at,
            message="Outbound proxy is unreachable. Check that tailscale-proxy is running with an active exit node.",
            error=proxy_err,
        )

    masked_active = mask_proxy_url(active_proxy)
    if direct_ip is not None and proxied_ip == direct_ip:
        return EgressCheckResponse(
            status=EgressStatus.SAME_IP_WARNING,
            is_tailscale_egress_active=False,
            direct_ip=direct_ip,
            proxied_ip=proxied_ip,
            active_proxy_url=masked_active,
            configured_proxies=masked_configured,
            fallback_used=fallback_used,
            latency_ms=latency_ms,
            checked_at=checked_at,
            message="Proxy responded, but egress IP matches server direct IP. Verify Tailscale --exit-node is approved and active.",
            error=None,
        )

    return EgressCheckResponse(
        status=EgressStatus.PROTECTED,
        is_tailscale_egress_active=True,
        direct_ip=direct_ip,
        proxied_ip=proxied_ip,
        active_proxy_url=masked_active,
        configured_proxies=masked_configured,
        fallback_used=fallback_used,
        latency_ms=latency_ms,
        checked_at=checked_at,
        message=(
            "Tailscale egress active via fallback proxy."
            if fallback_used
            else "Tailscale egress active. Outbound fetches are exiting through a different IP than the server."
        ),
        error=None,
    )
