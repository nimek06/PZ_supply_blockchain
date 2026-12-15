# Podsumowanie prac — tydzień 7 (częściowe)

Stan na 2026-12-14. **Dokument częściowy**: obejmuje zadania Osoby 4 (W7-10..W7-12) i
stan wejścia zespołu widoczny w kodzie. Nieprzeprowadzonych kroków nie oznaczamy jako
zaliczonych. Plan: [week7-plan](../week7-plan.md); role: [team-split](../../team-split.md).

## Wejście (2026-12-14)

Gałąź `robert/week7` = `origin/main` = `bbfb383`. Repozytorium jest **dalej niż wynikało
z planu tygodnia 7** — część pracy zespołu weszła już do `main`:

- PR #24 (Mikołaj, tydzień 6): QA approvals, worker dwóch podpisów, reguła zastępowania.
- PR #25 (Adam, `adam-week7`): **W7-01/W7-02/W7-03** — `SupplyChain.sol` z pełnym DEC-18
  (+228 l.), `shared/abi/SupplyChain.abi.json` (+465 l.), CI, testy indexera.
- PR #26 (Adam, `adam-week8`): backend read-side DEC-18 (`GET .../components`, `/used-in`,
  `/recall-status`, `/impact`), migracja `V11`, indexer.
- PR #27 (Kuba, `kuba/week7-8`): **W7-07/W7-08** — frontend `TamperPanel.tsx`,
  `TamperSummary.tsx`, `DeliveryRoute.tsx`, `DppCard.tsx`, `Genealogy.tsx`,
  `RecallBanner.tsx`, `ReportIntegrity.tsx`.

**Czego brakuje (potwierdzone w plikach):** `shared/schemas/openapi.yaml` i
`shared/schemas/telemetry.schema.json` **bez DEC-18** (StageId max 3, brak
`profileDeliveryV1`); brak gałęzi `mikolaj/week7` → **W7-04/W7-05/W7-06 Mikołaja nie są
zrobione**; `CreateBatchRequest` to pusty `record`; brak `POST /components` i
`POST /recall` (W8).

## Osoba 4 — W7-10, W7-11, W7-12

**W7-10 (T020/T027: scenariusze awarii/konkurencji + `demo-tamper.sh`).** ZAKOŃCZONE
(2026-12-14, kod + skrypty; dowód E2E na żywo wymaga realnego stosu).

- `runner.py`: parametr `submit_repeats` i metoda `_submit` — dla każdego **dodatniego**
  kroku wysyła ten sam podpisany raport `N` razy **identycznymi bajtami** i wymaga jednego
  `commandId` (idempotencja po digescie, brak nonce). Inny `commandId` to `RunnerError`;
  krok negatywny nie jest ponawiany. `cli.py`: flaga `--repeat-submit N` (+ walidacja,
  wypis w `--dry-run`).
- Scenariusze: `ebike-certificate-invalid.yaml` (krok negatywny `403 CERTIFICATE_INVALID`
  — wygasły/niezaufany fixture), `ebike-certificate-revoked.yaml` (po `revokeStation` →
  `403`), `ebike-idempotent-retry.yaml` (retry z `--repeat-submit 10`).
- Skrypty: `run-concurrency.sh` (10× retry = 1 efekt + dwie partie/dwie stacje równolegle
  przez jeden relayer, brak kolizji nonce), `run-resilience.sh` (RPC down → `stale`/`503`,
  Kubo down → brak potwierdzenia, restart backendu → historia niezmieniona),
  `demo-tamper.sh` (**Live Tamper Demo** — lokalna bramka tamper zwraca podmieniony raport
  dla jednego CID; skrypt liczy oba hashe JCS+Keccak).
- Testy: `pytest` = **455 passed, 1 skipped** (było 448+1; +7). Smoke `--dry-run`
  wszystkich 3 skryptów na świeżym kluczu/certyfikacie — OK (poprawny `batchId`,
  plan kroków i retry).
- **Przebieg na żywo 2026-12-14** (Anvil 31337 + Kubo + PostgreSQL, backend z
  workerem/relayerem i indexerem, harness `backend/scripts/local-e2e/`):
  - `run-concurrency.sh` **PASS**: 10× retry = 1 wpis historii (`nextStage=1`); dwie
    partie/dwie stacje równolegle → oba `nextStage=1`, **różne `txHash`** (brak kolizji nonce).
  - `run-resilience.sh` **PASS**: Kubo wstrzymane → etap się nie potwierdza; restart
    backendu → historia niezmieniona.
- **Ustalenia z przebiegu live (dwie poprawki skryptów + jedna luka):**
  1. Po utworzeniu partii trzeba **poczekać na projekcję** (`nextStage=0`) przed
     zgłoszeniem etapu — inaczej worker kończy polecenie `FAILED BATCH_NOT_FOUND`
     (poprawione: `wait_for_batch` w obu skryptach).
  2. Awarię RPC/magazynu symulujemy przez `docker compose pause/unpause` (zachowuje stan
     łańcucha); `stop/start` **resetuje** Anvil (bez trwałego stanu) i kasuje projekcje.
  3. **Luka (backend, W7-04/W7-05):** przy wstrzymanym RPC `GET /batch-numbers/{n}` zwraca
     `200` **bez** `stale=true` — pozorny sukces; `run-resilience.sh` raportuje to jako
     jawne ostrzeżenie (nie blokuje przebiegu).

**W7-11 (T037: modele/generatory/walidator Python pod DEC-18).** ZABLOKOWANE — wymaga
W7-06 (Mikołaj: OpenAPI + `telemetry.schema.json` + `profileDeliveryV1`). Decyzja Roberta:
czekamy na W7-06 (nie rozjeżdżamy modeli z OpenAPI).

**W7-12 (T027/T030: odbiór bazowej macierzy `0..3` + `testing.md` + `week7-summary.md`).**
CZĘŚCIOWO.

| Element odbioru | Status |
|---|---|
| Reorg (`evm_snapshot`/`evm_revert`, etap 2, `StageRejected`, głęboki) — Adam | kontrakt/indexer w `main` (PR #25/#26); odbiór wspólny do potwierdzenia |
| Live Tamper (`HASH MISMATCH`) — Kuba | `TamperPanel.tsx` w `main`; `demo-tamper.sh` gotowe do przebiegu |
| Konkurencja 2 stacji + 10× retry — Robert | **PASS live 2026-12-14** (`run-concurrency.sh`) |
| Awaria Kubo + restart backendu — Robert | **PASS live 2026-12-14** (`run-resilience.sh`); luka RPC→`stale` do naprawy (W7-04/W7-05) |
| Restart workera, awarie Kubo/RPC, macierz auth — Mikołaj | **brak** (W7-04/W7-05) |
| `docs/guides/testing.md` „Wyniki tygodnia 7” | sekcja utworzona, jawnie otwarte pozycje |
| `week7-summary.md` | ten dokument |

## Otwarte pozycje (do domknięcia po odblokowaniu)

1. **W7-06** (OpenAPI + `telemetry.schema.json` + `profileDeliveryV1`) → odblokowuje W7-11
   i regenerację `frontend/src/lib/api/schema.gen.ts` (Kuba W7-09).
2. **W7-04/W7-05** (restart workera, konkurencja nonce, macierz auth, migracje `V1..V9`) →
   domyka macierz odporności W7-12.
3. **W8-04..W8-06** (`POST /components`, `POST /recall`, worker DEC-18) → pełny pion DEC-18
   w symulatorze na żywo.
4. Przebieg na żywo `run-concurrency.sh`, `run-resilience.sh` i `demo-tamper.sh` oraz
   wpisanie wyników do `docs/guides/testing.md`.
5. Mechanizm tamper (`demo-tamper.sh`) — potwierdzić z Kubą sposób wskazania frontendu na
   bramkę tamper (adresowanie CID).

## Kryteria odbioru tygodnia 7 (wg `week7-plan.md`, sekcja 6) — stan

| # | Kryterium | Stan |
|---|---|---|
| 1 | Restart po CID/approval/signed tx bez duplikatów; konkurencja/retry bez kolizji nonce; awaria Kubo/RPC jawna | scenariusze/skrypty gotowe (W7-10); restart i auth po stronie Mikołaja (W7-04/W7-05) otwarte |
| 2 | Reorg płytki/głęboki + `CURSOR_STALE`; macierz auth `401`/`403`; migracje `V1..V9` | reorg w `main` (Adam); auth/migracje otwarte (Mikołaj) |
| 3 | `demo-tamper.sh` + `HASH MISMATCH` w `PassportPage.tsx` | skrypt gotowy; panel Kuby w `main`; przebieg wspólny do wykonania |
| 4 | Kontrakt DEC-18 + ABI + OpenAPI + `schema.gen.ts` + modele Python zsynchronizowane | kontrakt/ABI gotowe (Adam); **OpenAPI/`schema.gen.ts`/modele Python otwarte** (W7-06/W7-11) |
| 5 | 4 joby CI zielone; wyniki w `week7-summary.md` | CI po stronie Adama (W7-03); ten dokument częściowy |
