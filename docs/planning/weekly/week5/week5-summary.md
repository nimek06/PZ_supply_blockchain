# Podsumowanie prac — tydzień 5 (częściowe)

Stan na 2026-11-30. **Dokument częściowy**: obejmuje zadania Osoby 4 (W5-10..W5-12) i
stan wejścia zespołu widoczny w kodzie. **Odbiór techniczny pionu (bez GUI) wykonany**;
**odbiór w przeglądarce (W5-11) jeszcze nieprzeprowadzony** — w `main` brakuje widoku
tworzenia partii i historii z frontendu (Kuba, W5-07..W5-09). Nieprzeprowadzonych kroków
nie oznaczamy jako zaliczonych. Plan: [week5-plan](../week5-plan.md); role:
[team-split](../../team-split.md).

## Wejście (2026-11-30)

`main` = `c136a0e` po PR #17 i #18:

- PR #17 (Mikołaj): **W5-04** sender EIP-1559 typu `0x02`, **W5-05** worker dla
  `CREATE_BATCH` i etapów 0-1, **W5-06** lista/szczegóły kandydatów QA.
- PR #18 (Adam): **W5-01** indexer i projekcje (dedup, kolejność), **W5-02**
  `GET /api/v1/batches/{batchId}/history`, **W5-03** `OPERATOR_ROLE` w lokalnym deployu.
- Harness `backend/scripts/local-e2e/` domyślnie włącza worker/relayer i indexer
  (`start-backend.sh`, `common.sh`).

## Osoba 4 — W5-10, W5-11, W5-12

**W5-10 (T020: osobne kroki etapów 0 i 1 na `--batch-number`).** ZAKOŃCZONE.

- `scenario.py`: pole `startStage` (`0..3`, domyślnie `0`). Walidator liczy kroki
  dodatnie kolejno **od `startStage`** — pełne scenariusze (`startStage=0`) zachowują
  wymóg startu od etapu 0, więc walidacja nie została osłabiona. `startStage>0` pozwala
  opisać pojedynczy krok dla partii utworzonej wcześniej.
- `runner.py`: `_require_batch_at_stage` — dla `startStage>0` **przed** zgłoszeniem
  sprawdzana jest publiczna projekcja (`nextStage == stageId`), z obsługą `404`
  (indexer nie widzi jeszcze partii), `stale` i zakończonej partii. Zły stan kończy
  `RunnerError`, zamiast wysyłać zgłoszenie, które backend i tak odrzuci.
- Scenariusze `ebike-stage-0.yaml` (`→ nextStage=1`), `ebike-stage-1.yaml`
  (`→ nextStage=2`); istniejące scenariusze bez zmian.
- Skrypt `simulator/scripts/run-stage.sh --stage 0|1 --batch-number B-RRRR-NNNN`
  (nie tworzy partii, `--dry-run`, health backendu + `chain-id`). Sekcje w
  `scenarios/README.md`, `scripts/README.md` i `docs/guides/development.md`.
- Skrypt pokazowy `simulator/scripts/demo-local.sh`: **cały pokaz w konsoli jedną
  komendą** (stos → kontrakt/role → backend → stacja → partia → etapy 0 i 1 → historia),
  bez parametrów; przetestowany od zera (partia `B-2026-0001`, `nextStage=2`).
- Testy: `pytest` = **412 passed, 1 skipped** (było 399+1; +13: `test_scenario.py`,
  `test_runner.py`, `test_cli_scenario.py`). Smoke: `run-stage.sh --dry-run` dla etapów
  0 i 1 ze świeżym kluczem/certyfikatem — OK (poprawny `batchId`, certyfikat ważny).

**W5-11 (odbiór pokazu).** CZĘŚCIOWO (2026-11-30) — **pion przez workera potwierdzony na
realnym stosie** (Anvil 31337 + Kubo + PostgreSQL), **bez GUI**:

| Sprawdzenie | Wynik |
|---|---|
| `setup-stack` + `deploy-contracts` + `start-backend` (worker+indexer) + `prepare-station` | OK; kontrakt `0x5FbDB2315678afecb367f032d93F642f64180aa3` |
| `create-batch.sh` (operator Anvil #3, SIWE + `Idempotency-Key`) | partia `B-2026-0001` (`0x79709e74…582f1`), projekcja `nextStage=0` |
| `run-stage.sh --stage 0` | `status=ACCEPTED`, projekcja `nextStage=1` |
| `run-stage.sh --stage 1` | `status=ACCEPTED`, projekcja `nextStage=2` |
| projekcja po | `nextStage=2`, `stale=false`, `lastIndexedBlock=7` |
| `GET /batches/{id}/history` | dwa wpisy `COMPLETED`: etap 0 (blok 6) i etap 1 (blok 7), z `reportHash`, `cid`, `txHash`, `confirmations`, `confirmed=true` |
| CID → Keccak == `reportHash` | etap 0: `0x37e84ece…a3b90`; etap 1: `0x64cc2d46…9bbf6` — zgodne |

`outcome=None` jest oczekiwane: runner czyta publiczną projekcję (bez tokenu), nie prywatny
`GET /commands`. Weryfikacja etapu 1 przez `run-stage.sh` potwierdziła też precheck stanu
(`nextStage=1` przed zgłoszeniem).

**Jeszcze otwarte w W5-11:** przebieg w przeglądarce (numer partii z GUI, odświeżenie
widoku po każdym etapie, dwa wpisy w UI), co wymaga frontendu Kuby. Instrukcja:
[demo-runbook](demo-runbook.md).

**W5-12 (instrukcja i raport).** W TOKU — powstał [demo-runbook](demo-runbook.md) i ten
dokument. Finalne wypełnienie wyników GUI po domknięciu W5-11.

## Ustalenia i przekazanie

1. **Zależność krytyczna pokazu:** frontend Kuby (W5-07..W5-09). Bez niego W5-11 nie da
   się przeprowadzić w przeglądarce.
2. **Luka w harnessie:** `run-e2e.sh` nadal woła `run-simulator.sh` ze stałym numerem
   partii (`ebike-happy-path`) i nie tworzy partii; przy włączonym workerze zgłoszenie
   dla nieutworzonej partii skończy się `FAILED`. Pokaz używa kroków ręcznych +
   `run-stage.sh`; docelowo warto dopisać `create-batch` + `run-stage.sh` do harnessu
   (do uzgodnienia z Adamem/Mikołajem — cudze pliki).
3. **Certyfikat „na żywo”** musi mieć aktualne `issuedAt` (`prepare-station.sh` domyślnie
   teraz); statyczne fixture'y są „z przyszłości” i backend je odrzuca.
4. Rozszerzenie QA (`WAITING_FOR_QA` etapu 2, `StageRejected`) i awarie/reorg pozostają
   do wykonania po podstawowym pokazie (tydzień 6: pełny `POST approval`).
