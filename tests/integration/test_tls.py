"""The add-on's TLS details from discovery, and the pinned client they make."""

from __future__ import annotations

import aiohttp

from custom_components.remote_screens.api import RemoteScreensClient
from custom_components.remote_screens.tls import tls_from

TLS = {"tls_port": 8101, "intercom_tls_port": 8767, "cert_sha256": "AB" * 32}


def test_an_older_add_on_without_tls_stays_on_http() -> None:
    assert tls_from({"host": "127.0.0.1", "port": 8100}) is None
    assert tls_from({**TLS, "cert_sha256": "not hex" * 9}) is None
    assert tls_from({**TLS, "cert_sha256": "ab"}) is None


async def test_the_client_uses_https_pinned_to_the_add_on_certificate() -> None:
    tls = tls_from(TLS)
    assert tls is not None and tls.cert_sha256 == "ab" * 32

    async with aiohttp.ClientSession() as session:
        client = RemoteScreensClient(session, "127.0.0.1", 8100, "key", tls)

    assert client._base == "https://127.0.0.1:8101/integration"
    assert isinstance(client._ssl, aiohttp.Fingerprint)
    assert client._ssl.fingerprint == bytes.fromhex("ab" * 32)
