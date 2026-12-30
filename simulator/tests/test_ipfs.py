"""Testy przypinania dokumentu powodu w Kubo (DEC-18, tryb recall)."""

from __future__ import annotations

import httpx
import pytest
from supply_chain_simulator.ipfs import IpfsError, pin_bytes

KUBO_URL = "http://127.0.0.1:5001"


def _client(handler) -> httpx.Client:
    return httpx.Client(transport=httpx.MockTransport(handler))


def test_pin_bytes_returns_cid_and_sends_pin_flag() -> None:
    seen: dict = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["path"] = request.url.path
        seen["pin"] = request.url.params.get("pin")
        seen["method"] = request.method
        return httpx.Response(200, text='{"Name":"reason.json","Hash":"bafkreitest","Size":"3"}\n')

    cid = pin_bytes(KUBO_URL, b"{}", client=_client(handler))
    assert cid == "bafkreitest"
    assert seen == {"path": "/api/v0/add", "pin": "true", "method": "POST"}


def test_pin_bytes_parses_last_json_line() -> None:
    def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, text='{"Name":"a","Hash":"cid-a"}\n{"Name":"b","Hash":"cid-b"}\n')

    assert pin_bytes(KUBO_URL, b"{}", client=_client(handler)) == "cid-b"


def test_pin_bytes_raises_on_http_error() -> None:
    def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(500, text="boom")

    with pytest.raises(IpfsError):
        pin_bytes(KUBO_URL, b"{}", client=_client(handler))


def test_pin_bytes_raises_when_no_cid() -> None:
    def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, text='{"Name":"a"}')

    with pytest.raises(IpfsError):
        pin_bytes(KUBO_URL, b"{}", client=_client(handler))
