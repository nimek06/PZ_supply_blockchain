# Testy symulatora

**Język:** Python, pytest.

Plan: `test_models.py`, `test_signing.py`, `test_client.py`, `test_runner.py`.
Użyj fixture'ów testowych dla zegara, seeda i testowego signera.
Mock/stub klienta HTTP ma sprawdzać body, status, timeout i liczbę żądań.

**Stan 2026-12-07:** gotowe `test_cli.py`, `test_models.py`, `test_canonical.py`,
`test_signing.py`, `test_signature_vector.py`, `test_negative_fixtures.py`,
`test_certificate.py`, `test_certificate_fixture.py`, `test_certificate_negatives.py`,
`test_identity.py`, `test_profiles.py`, `test_telemetry.py`, `test_scenario.py`,
`test_config.py`, `test_chain.py`, `test_runner.py`, `test_cli_scenario.py`,
`test_client.py` i `test_approval.py`
(klient/approval na transporcie `httpx.MockTransport` - bez sieci i bez prawdziwego snu).
Klient: pola odpowiedzi (`type`, `status`, `statusUrl`, `failureCode`) wobec
`shared/schemas/openapi.yaml`, login SIWE (`create_challenge`/`create_session`),
`create_batch` (wymaga tokenu i `Idempotency-Key`), `get_batch_projection` oraz
`get_qa_candidate`/`submit_qa_approval`.
Runner: tryb oczekiwania na `nextStage` (w tym `404` przed potwierdzeniem partii,
timeout i zakończoną partię), `completed` ostatniego etapu oraz kroki negatywne
(`httpStatus` + `errorCode`). Dwa klucze (tydzień 6): krok `approve` (lista podejść
`primary`/`secondary`), odrzucenie z oczekiwanym kodem, brak klucza operatora,
konflikt dwóch operatorów i `action: resume` (nowy raport po `REJECTED`).

Kanoniczne uruchomienie lokalne (stos + kontrakty + backend + stacja + scenariusz)
opisuje `backend/scripts/running-local-e2e.md`; te testy pozostają jednostkowe
(bez Dockera i bez sieci).

Sprawdź strict validation, jednostki, kanoniczny hash oraz wspólny wektor
z shared/fixtures. Zmiana podpisanej treści musi być wykrywalna.
Retry ma zachować podpis i raport (brak nonce); błędny podpis/QA nie ma nieskończonego retry.
Runner nie przechodzi do następnego etapu po samym `202`.
Sprawdź zgodność certyfikatu z signerem i rejestrem stacji, wygaśnięcie, odwołanie i nieznanego
wystawcę. W integracji kontroli drugi klucz należy do operatora zmiany;
klucz relayera ani ponowny podpis stacji nie zastępują tego dowodu.

Osoba 4 koordynuje także testy całego systemu opisane w
[testing](../../docs/testing.md), nie tylko testy Python.

Testy nie wymagają sieci ani prawdziwych tokenów. Osobny test integracyjny
może używać jawnie skonfigurowanego lokalnego API/Anvil.
Po instalacji w venv: `python -m pytest`.
