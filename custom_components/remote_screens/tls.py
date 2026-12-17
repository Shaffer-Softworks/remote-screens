"""The add-on's TLS ports and the certificate the integration pins, learned from Supervisor discovery."""

from __future__ import annotations

import aiohttp
from collections.abc import Mapping
from dataclasses import dataclass
from typing import Any

from .const import CONF_CERT_SHA256, CONF_INTERCOM_TLS_PORT, CONF_TLS_PORT

SHA256_HEX_LENGTH = 64


@dataclass(frozen=True)
class AddOnTls:
    """Where the add-on serves TLS, and the SHA-256 of its self-signed certificate (lowercase hex)."""

    port: int
    intercom_port: int
    cert_sha256: str

    @property
    def ssl(self) -> aiohttp.Fingerprint:
        """Trust exactly this certificate. Its names and issuer are not checked; the hash is the whole check."""
        return aiohttp.Fingerprint(bytes.fromhex(self.cert_sha256))


def tls_from(data: Mapping[str, Any]) -> AddOnTls | None:
    """The TLS details in a config entry's data, or None for an add-on that announced none."""
    port = data.get(CONF_TLS_PORT)
    intercom_port = data.get(CONF_INTERCOM_TLS_PORT)
    cert_sha256 = str(data.get(CONF_CERT_SHA256) or "").lower()
    if not port or not intercom_port or len(cert_sha256) != SHA256_HEX_LENGTH:
        return None
    try:
        bytes.fromhex(cert_sha256)
    except ValueError:
        return None
    return AddOnTls(port=int(port), intercom_port=int(intercom_port), cert_sha256=cert_sha256)
