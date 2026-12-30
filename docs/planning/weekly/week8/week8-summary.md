# Podsumowanie tygodnia 8 — pełny łańcuch od śrubki do sklepu (DEC-18)

**Status:** częściowe domknięcie tygodnia 8 (stan 2026-12-30). Zakres Osoby 4
(W8-10/W8-11/W8-12) **zrealizowany i zweryfikowany na żywo**; pozycje zależne od
przeglądarki/urządzenia i od pozostałych osób są jawnie otwarte.
Plan: [week8-plan.md](week8-plan.md), [robert-plan.md](plans/robert-plan.md).

## 1. Co zostało zrobione (Osoba 4)

| Zadanie | Status | Dowód |
|---|---|---|
| W8-10 scenariusz + `demo-full-supply-chain.sh` | **ZROBIONE** | przebieg live: 6 partii `B-2026-0001..0006`, transfer `CN→PL`, 4 przystanki, genealogia |
| W8-11 `demo-recall-and-tamper.sh` (Instant Recall + Live Tamper) | **ZROBIONE** | recall `B-2026-0002` → `/impact` = Bateria + E-Bike; tamper etapu 4 → `HASH MISMATCH` |
| W8-12 odbiór E2E, `testing.md`, runbook, `week8-summary.md` | **CZĘŚCIOWO** | `testing.md` (sekcja tygodnia 8 + punkty 1–16), ten dokument; punkt 16 (urządzenie/HTTPS) otwarty |

**Kod symulatora (nowe/zmienione):** `scenario.py` (model `SupplyChainScenario`),
`supply_chain.py` (`SupplyChainRunner`), `ipfs.py` (`pin_bytes`), `client.py`
(odczyty DEC-18 + `DeliveryReport` w `StageSubmission`), `models.py`
(`DeliveryReport.stageId` 0..4), `telemetry.py` (`generate_delivery_report(stage_id=)`),
`cli.py` (`--supply-chain-scenario`, `--recall-batch`). Scenariusz
`scenarios/ebike-full-genealogy-delivery.yaml`; skrypty
`scripts/demo-full-supply-chain.sh`, `scripts/demo-recall-and-tamper.sh`; poprawka
`scripts/demo-tamper.sh` (raporty dostawy: pole liczbowe/tekstowe/bool).

**Testy:** `cd simulator && .venv/bin/python -m pytest` = **501 passed, 1 skipped**
(było 477+1; +24). Nowe pliki `test_supply_chain.py`, `test_ipfs.py`; rozszerzone
`test_client.py`, `test_cli_scenario.py`, `test_delivery.py`.

## 2. Przebieg na żywo (2026-12-30)

Harness `backend/scripts/local-e2e/`: Anvil 31337 + Kubo + PostgreSQL, backend z
workerem/relayerem i indexerem, migracje `V1–V12`. Stacja z certyfikatem etapów
**0..4** (stageMask 31) — skrypt demo wystawia go sam, bo `prepare-station.sh`
harnessu rejestruje maskę 15 (etapy 0..3).

- **`demo-full-supply-chain.sh` — PASS.** `SCREWS`/`CELLS`/`FRAME`/`MOTOR` → etapy
  0..3 (QA na etapie 2) + dostawa; `BATTERY` (`B-2026-0005`, komponenty
  `SCREWS`+`CELLS`) z transferem międzyfabrycznym `IN_TRANSIT` (etap 1) i sekcją
  EU Battery Passport LMT; `EBIKE` (`B-2026-0006`, komponenty `BATTERY`+`FRAME`+
  `MOTOR` + przyrostowo dopięte `SCREWS`) z 4 przystankami `Shenzhen → Rotterdam →
  Poznań → Warszawa`. `/components` e-bike'a = `BATTERY`,`FRAME`,`MOTOR`,`SCREWS`;
  `/used-in` baterii = `EBIKE`.
- **`demo-recall-and-tamper.sh` — PASS.** Recall `B-2026-0002` → `CONFIRMED`;
  `/impact` ogniw = `B-2026-0005` (depth 1) + `B-2026-0006` (depth 2);
  `/recall-status` e-bike'a: `anyComponentRecalled=true`.
- **`demo-tamper.sh --stage 4` — PASS.** Hash on-chain `0x22aab8d9…` ≠ hash
  podmienionego raportu `0x4c019e56…`; bramka tamper serwuje podmieniony raport.

## 3. Stan pozostałych zadań tygodnia 8 (nie moje, w `main`)

W `main = fe5ee68` (merge PR #28, 2026-12-30) są już: write-side DEC-18 backendu
(`POST /batches` z `productType`/`componentBatchIds`/`dppMetadata`,
`POST .../components`, `POST .../recall`, worker dla checkpointów i recallu,
migracja `V12`), read-side (`/components`, `/used-in`, `/recall-status`, `/impact`)
oraz GUI paszportu (karty EU DPP/LMT, mapa trasy SVG, rekurencyjna genealogia,
baner Recall) — czyli W8-01..W8-09. **Uwaga:** Memory Bank z 2026-12-15 opisywał
write-side jako brakujące; to już nieaktualne.

## 4. Otwarte pozycje

1. **Punkt 16 odbioru** (panel na telefonie/tablecie przez HTTPS) — wymaga
   urządzenia/przeglądarki; do potwierdzenia wspólnie z Kubą.
2. **Odbiór wizualny GUI** (mapa, karty DPP/LMT, breadcrumbs, baner Recall,
   Live Tamper w przeglądarce) — kod jest w `main`; wspólne klikanie z Kubą.
3. **`prepare-station.sh` harnessu** rejestruje stację z maską 15 (etapy 0..3);
   pełny łańcuch wymaga maski 31. Skrypt demo nadpisuje to sam (nie edytuje
   harnessu) — warto rozważyć stałą zmianę w harnessie (REQ-013).
4. **Reorg checkpointów/komponentów/recallu** — po stronie backendu (Adam);
   macierz reorgów z tygodnia 7 rozszerzyć w tygodniu 9.

## 5. Pliki i commity

Nowe: `simulator/scenarios/ebike-full-genealogy-delivery.yaml`,
`simulator/scripts/demo-full-supply-chain.sh`,
`simulator/scripts/demo-recall-and-tamper.sh`,
`simulator/src/supply_chain_simulator/supply_chain.py`,
`simulator/src/supply_chain_simulator/ipfs.py`,
`simulator/tests/test_supply_chain.py`, `simulator/tests/test_ipfs.py`,
`docs/planning/weekly/week8/week8-summary.md`.
Zmienione: `client.py`, `models.py`, `scenario.py`, `telemetry.py`, `cli.py`,
`tests/test_client.py`, `tests/test_cli_scenario.py`, `tests/test_delivery.py`,
`scripts/demo-tamper.sh`, README modułu/scenariuszy/skryptów,
`docs/guides/testing.md`.

Kolejny krok (tydzień 9): próba generalna demo + dodatkowe demo kontraktu Amoy
(`T029`); tydzień 10 to bufor poprawek, tydzień 11 — demonstracja i dokumentacja
końcowa (`T030`).
