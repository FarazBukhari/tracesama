from __future__ import annotations

import httpx
import pytest

from app.config import Settings, mask_proxy_url
from app.models import EgressStatus
from app.network import ProxyResolutionError, check_egress, execute_via_proxy_chain


def test_proxy_candidates_order_and_masking() -> None:
    settings = Settings(
        outbound_proxy_url="http://127.0.0.1:1056",
        fallback_proxy_urls="socks5h://127.0.0.1:1055, http://user:secret@proxy.local:8080, http://127.0.0.1:1056",
    )
    assert settings.proxy_candidates() == [
        "http://127.0.0.1:1056",
        "socks5h://127.0.0.1:1055",
        "http://user:secret@proxy.local:8080",
    ]
    assert mask_proxy_url("http://user:secret@proxy.local:8080") == "http://***:***@proxy.local:8080"
    assert mask_proxy_url("http://127.0.0.1:1056") == "http://127.0.0.1:1056"


@pytest.mark.asyncio
async def test_egress_check_reports_protected_when_ips_differ() -> None:
    settings = Settings(
        outbound_proxy_url="http://127.0.0.1:1056",
        fallback_proxy_urls="",
    )

    def mock_client_factory(proxy_url: str | None, timeout: float) -> httpx.AsyncClient:
        def handler(request: httpx.Request) -> httpx.Response:
            ip = "203.0.113.42" if proxy_url == "http://127.0.0.1:1056" else "198.51.100.10"
            return httpx.Response(200, json={"ip": ip})

        return httpx.AsyncClient(transport=httpx.MockTransport(handler))

    result = await check_egress(settings, client_factory=mock_client_factory)
    assert result.status == EgressStatus.PROTECTED
    assert result.is_tailscale_egress_active is True
    assert result.direct_ip == "198.51.100.10"
    assert result.proxied_ip == "203.0.113.42"
    assert result.fallback_used is False


@pytest.mark.asyncio
async def test_egress_check_uses_fallback_proxy_when_primary_fails() -> None:
    settings = Settings(
        outbound_proxy_url="http://127.0.0.1:1056",
        fallback_proxy_urls="http://backup.proxy:3128",
    )

    def mock_client_factory(proxy_url: str | None, timeout: float) -> httpx.AsyncClient:
        def handler(request: httpx.Request) -> httpx.Response:
            if proxy_url == "http://127.0.0.1:1056":
                raise httpx.ConnectError("Connection refused", request=request)
            if proxy_url == "http://backup.proxy:3128":
                return httpx.Response(200, json={"ip": "203.0.113.99"})
            return httpx.Response(200, json={"ip": "198.51.100.10"})

        return httpx.AsyncClient(transport=httpx.MockTransport(handler))

    result = await check_egress(settings, client_factory=mock_client_factory)
    assert result.status == EgressStatus.PROTECTED
    assert result.is_tailscale_egress_active is True
    assert result.fallback_used is True
    assert result.active_proxy_url == "http://backup.proxy:3128"


@pytest.mark.asyncio
async def test_egress_check_warns_when_proxy_ip_equals_direct_ip() -> None:
    settings = Settings(outbound_proxy_url="http://127.0.0.1:1056")

    def mock_client_factory(proxy_url: str | None, timeout: float) -> httpx.AsyncClient:
        def handler(request: httpx.Request) -> httpx.Response:
            return httpx.Response(200, json={"ip": "198.51.100.10"})

        return httpx.AsyncClient(transport=httpx.MockTransport(handler))

    result = await check_egress(settings, client_factory=mock_client_factory)
    assert result.status == EgressStatus.SAME_IP_WARNING
    assert result.is_tailscale_egress_active is False


@pytest.mark.asyncio
async def test_execute_via_proxy_chain_raises_when_all_proxies_fail(monkeypatch: pytest.MonkeyPatch) -> None:
    settings = Settings(
        outbound_proxy_url="http://127.0.0.1:1056",
        fallback_proxy_urls="http://127.0.0.1:1057",
        allow_direct_fallback=False,
    )

    def failing_client(proxy_url: str | None, timeout_seconds: float = 12.0, headers=None) -> httpx.AsyncClient:
        def handler(request: httpx.Request) -> httpx.Response:
            raise httpx.ProxyError(f"Proxy {proxy_url} down", request=request)

        return httpx.AsyncClient(transport=httpx.MockTransport(handler))

    monkeypatch.setattr("app.network.build_httpx_client", failing_client)

    async def op(client: httpx.AsyncClient, _proxy: str | None) -> str:
        resp = await client.get("https://example.com")
        return resp.text

    with pytest.raises(ProxyResolutionError) as exc_info:
        await execute_via_proxy_chain(settings, op)
    assert len(exc_info.value.attempted_proxies) == 2
