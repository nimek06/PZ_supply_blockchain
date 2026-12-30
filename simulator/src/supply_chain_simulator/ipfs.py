"""Przypinanie dokumentów w IPFS (Kubo) - dokument powodu akcji serwisowej (DEC-18).

Symulator jest stacją, ale na potrzeby pokazu Instant Recall przygotowuje dokument
powodu i przypina go w Kubo, żeby backend mógł go pobrać po CID i zweryfikować
hash (`reasonHash = keccak256(JCS(dokument))`). Używamy wyłącznie publicznego API
Kubo (`POST /api/v0/add`); nic nie zapisujemy w repozytorium, a sekretów tu nie ma.
"""

from __future__ import annotations

import json

import httpx

DEFAULT_KUBO_API_URL = "http://127.0.0.1:5001"
DEFAULT_KUBO_TIMEOUT_SECONDS = 10.0


class IpfsError(RuntimeError):
    """Nie udało się przypiąć albo pobrać dokumentu z IPFS."""


def pin_bytes(
    kubo_api_url: str,
    content: bytes,
    *,
    timeout: float = DEFAULT_KUBO_TIMEOUT_SECONDS,
    client: httpx.Client | None = None,
) -> str:
    """Przypina bajty w Kubo i zwraca CID (format zależny od konfiguracji Kubo).

    Kubo odpowiada pojedynczym obiektem JSON na plik (czasem z końcowym `\\n`),
    dlatego bierzemy ostatnią niepustą linię odpowiedzi. `client` służy testom
    (wstrzyknięcie transportu); domyślnie tworzymy własnego klienta HTTP.
    """
    url = kubo_api_url.rstrip("/") + "/api/v0/add"
    owns_client = client is None
    http = client if client is not None else httpx.Client(timeout=timeout)
    try:
        response = http.post(url, params={"pin": "true"}, files={"file": content})
        response.raise_for_status()
        text = response.text
    except httpx.HTTPError as exc:
        raise IpfsError(
            f"nie udało się przypiąć dokumentu w Kubo ({kubo_api_url}): {exc}"
        ) from exc
    finally:
        if owns_client:
            http.close()

    line = next((row for row in reversed(text.splitlines()) if row.strip()), "")
    try:
        data = json.loads(line)
    except ValueError as exc:
        raise IpfsError("odpowiedź Kubo nie jest poprawnym JSON-em") from exc
    cid = data.get("Hash") if isinstance(data, dict) else None
    if not isinstance(cid, str) or not cid:
        raise IpfsError("odpowiedź Kubo nie zawiera CID")
    return cid
