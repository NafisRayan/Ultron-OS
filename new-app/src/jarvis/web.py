"""Fetching pages that a model or a web page chose: public addresses only."""

from __future__ import annotations

import ipaddress
import socket
from typing import Any
from urllib.parse import urljoin, urlsplit

import httpx

UA = "Mozilla/5.0 (compatible; LocalAssistant/0.1; personal desktop app)"
NAT64 = ipaddress.ip_network("64:ff9b::/96")


class Blocked(ValueError):
    pass


def is_private(address: str) -> bool:
    try:
        ip = ipaddress.ip_address(address.split("%")[0])
    except ValueError:
        return True  # unreadable: refuse
    if isinstance(ip, ipaddress.IPv6Address):
        inner = [ip.ipv4_mapped, ip.sixtofour, *(ip.teredo or ())]
        if ip in NAT64 or int(ip) >> 32 == 0:
            inner.append(ipaddress.IPv4Address(int(ip) & 0xFFFFFFFF))
        if any(v4 is not None and is_private(str(v4)) for v4 in inner):
            return True
        if any(v4 is not None for v4 in inner):
            return False
    return not ip.is_global or ip.is_multicast


def check_public(url: str) -> str:
    parts = urlsplit(url)
    if parts.scheme not in ("http", "https"):
        raise Blocked(f"blocked address type: {parts.scheme or 'none'}")
    host = (parts.hostname or "").rstrip(".")
    if not host or host == "localhost" or host.endswith((".localhost", ".internal")):
        raise Blocked(f"blocked internal host: {host}")
    try:
        found = [str(i[4][0]) for i in socket.getaddrinfo(host, None)]
    except (socket.gaierror, UnicodeError):
        found = []  # the request itself reports an unknown host
    if any(is_private(a) for a in found):
        raise Blocked(f"blocked internal host: {host}")
    return url


def fetch(
    url: str,
    *,
    method: str = "GET",
    json: Any = None,
    headers: dict[str, str] | None = None,
    timeout: float = 15,
    max_bytes: int = 2_000_000,
    strict_size: bool = False,
) -> httpx.Response:
    """GET/POST with every redirect checked again and the body size capped.

    Over the cap the body is cut, or with `strict_size` the call fails (a cut
    image or video would be stored as a broken file).
    """
    sent = {"User-Agent": UA, **(headers or {})}
    with httpx.Client(timeout=timeout, follow_redirects=False) as client:
        for _ in range(6):
            check_public(url)
            with client.stream(method, url, json=json, headers=sent) as r:
                # The name may have resolved differently for the real connection.
                stream = r.extensions.get("network_stream")
                peer = stream.get_extra_info("server_addr") if stream else None
                if peer and is_private(str(peer[0])):
                    raise Blocked("blocked internal host")
                if r.is_redirect:
                    target = urljoin(url, r.headers["location"])
                    if urlsplit(target).netloc != urlsplit(url).netloc:
                        sent = {
                            k: v
                            for k, v in sent.items()
                            if k.lower() not in ("authorization", "cookie")
                        }
                    if r.status_code in (301, 302, 303):
                        method, json = "GET", None
                    url = target
                    continue
                body = bytearray()
                for piece in r.iter_bytes():
                    body += piece
                    if len(body) > max_bytes:
                        if strict_size:
                            raise ValueError(f"download is over {max_bytes} bytes")
                        del body[max_bytes:]
                        break
                kept = {
                    k: v
                    for k, v in r.headers.items()
                    if k
                    not in ("content-encoding", "content-length", "transfer-encoding")
                }
                return httpx.Response(
                    r.status_code, headers=kept, content=bytes(body), request=r.request
                )
    raise ValueError("too many redirects")
