"""Shared-secret gate for the FormaCraft orchestrator HTTP API.

When FORMACRAFT_ORCHESTRATOR_SECRET is set, every request must present matching
X-FormaCraft-Secret. When the client is not loopback, a secret is always required
(even if unset — reject with a clear error so operators cannot accidentally expose
an unauthenticated LLM proxy on the LAN/WAN).

Requests that carry ``X-Forwarded-For`` / ``Forwarded`` are never treated as
loopback (the TCP peer may be a local reverse proxy). Set the shared secret
before exposing the orchestrator behind Nginx/Caddy.
"""

from __future__ import annotations

import ipaddress
import os
import secrets
from typing import Callable

from starlette.middleware.base import BaseHTTPMiddleware
from starlette.requests import Request
from starlette.responses import JSONResponse, Response


HEADER_NAME = "X-FormaCraft-Secret"
ENV_SECRET = "FORMACRAFT_ORCHESTRATOR_SECRET"


def configured_secret() -> str | None:
    raw = (os.getenv(ENV_SECRET) or "").strip()
    return raw or None


def _has_forwarded_client_hint(request: Request) -> bool:
    """True when a reverse proxy advertised an upstream client (untrusted as loopback)."""
    if (request.headers.get("x-forwarded-for") or "").strip():
        return True
    forwarded = (request.headers.get("forwarded") or "").strip().lower()
    return "for=" in forwarded


def _client_is_loopback(request: Request) -> bool:
    # Proxied traffic must not inherit loopback trust from the proxy's TCP peer.
    if _has_forwarded_client_hint(request):
        return False
    host = request.client.host if request.client else None
    if not host:
        # No peer info (some ASGI servers / unit harnesses): treat as local-only.
        return True
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        # Starlette/httpx TestClient reports host "testclient".
        return host.lower() in ("localhost", "localhost.localdomain", "testclient")


def _host_header_is_loopback(request: Request) -> bool:
    """Block DNS rebinding: loopback unauthenticated access requires a loopback Host header."""
    raw = (request.headers.get("host") or "").strip().lower()
    if not raw:
        return True
    # Strip optional :port (handling IPv6 [::1]:8000)
    if raw.startswith("["):
        end = raw.find("]")
        hostname = raw[1:end] if end != -1 else raw
    else:
        hostname = raw.split(":", 1)[0]
    if hostname in ("localhost", "localhost.localdomain", "testserver", "testclient"):
        return True
    try:
        return ipaddress.ip_address(hostname).is_loopback
    except ValueError:
        return False


def _origin_header_allowed(request: Request) -> bool:
    """Block cross-site browser requests (CSRF) to loopback when no shared secret is set.

    Non-browser clients (Minecraft Java HttpClient, curl, TestClient) do not send Origin.
    When Origin IS present, require it to be listed in FORMACRAFT_CORS_ORIGINS.
    """
    origin = (request.headers.get("origin") or "").strip()
    if not origin:
        return True
    allowed = {s.strip().rstrip("/") for s in os.getenv("FORMACRAFT_CORS_ORIGINS", "").split(",") if s.strip()}
    return origin.rstrip("/") in allowed


class OrchestratorAuthMiddleware(BaseHTTPMiddleware):
    async def dispatch(self, request: Request, call_next: Callable) -> Response:
        secret = configured_secret()
        loopback = _client_is_loopback(request)

        if secret is None and loopback:
            if not _host_header_is_loopback(request):
                return JSONResponse(
                    status_code=403,
                    content={"detail": "Rejected non-loopback Host header on unauthenticated loopback orchestrator."},
                )
            if not _origin_header_allowed(request):
                return JSONResponse(
                    status_code=403,
                    content={
                        "detail": (
                            "Cross-origin browser requests to the local orchestrator are blocked. "
                            "Set FORMACRAFT_ORCHESTRATOR_SECRET or allowlist the origin in FORMACRAFT_CORS_ORIGINS."
                        )
                    },
                )
            return await call_next(request)

        if secret is None:
            return JSONResponse(
                status_code=401,
                content={
                    "detail": (
                        "Non-loopback clients require FORMACRAFT_ORCHESTRATOR_SECRET. "
                        "Bind to 127.0.0.1 for local-only use, or set the shared secret."
                    )
                },
            )

        provided = (request.headers.get(HEADER_NAME) or "").strip()
        if not provided or not secrets.compare_digest(provided, secret):
            return JSONResponse(
                status_code=401,
                content={"detail": f"Missing or invalid {HEADER_NAME}"},
            )
        return await call_next(request)
