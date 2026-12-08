# Plan tygodnia 7 — odporność, odbiór bazowy `0..3` i fundamenty `DEC-18`

**Data planu:** 2026-12-08. **Status:** plan do wykonania, nie raport wyników.
Podstawa: [plan projektu](../../plan.md), [podział zadań](../../team-split.md),
[plan tygodnia 6](../week6/week6-plan.md),
[plan tygodnia 8](../week8/week8-plan.md),
[DEC-18](../../../decisions/decisions.md),
[schemat e-bike od śrubki do sklepu + EU DPP](../../../project/ebike-dpp-scenario.md),
[macierz testów](../../../guides/testing.md) i
[wariant 1 / DEC-17](../../../decisions/local-blockchain-scope.md).

**Zrównoważenie pracy między tygodniami 7 i 8.** Aby obciążenie zespołu było równe
w obu tygodniach i aby w poniedziałek tygodnia 8 nikt nie czekał na ABI ani OpenAPI,
tydzień 7 łączy **odporność systemu i odbiór bazowy (`0..3` + Live Tamper Demo)**
z **fundamentami `DEC-18`** (rozszerzenie kontraktu + ABI u Adama, OpenAPI + profil
`DELIVERY` u Mikołaja, widok Tamper Detection + a11y u Kuby, scenariusze awarii +
modele Python `DEC-18` u Roberta). Pełna implementacja workera, indexera, EU DPP,
mapy trasy, rekurencyjnej genealogii i **Instant Recall** wchodzi równolegle w
[tygodniu 8](../week8/week8-plan.md).

## Plany osobiste

- [Adam — macierz reorgów, kontrakt `DEC-18` (etap 4 + komponenty + recall) i CI](plans/adam-plan.md)
- [Mikołaj — odporność workera/konkurencja/auth oraz OpenAPI i schematy `DEC-18`](plans/mikolaj-plan.md)
- [Kuba — prezentacja awarii w UI, widok Live Tamper Detection, E2E `0..3` i a11y](plans/kuba-plan.md)
- [Robert — scenariusze awarii/konkurencji, Live Tamper Demo, modele `DEC-18` i odbiór bazowy](plans/robert-plan.md)

Plany osobiste rozwijają ten sam podział W7-01..W7-12. Przy zmianie zakresu
aktualizujemy plan wspólny i plan właściwej osoby.

## 1. Cel i granice

**Cel:**
1. Udowodnić odporność bazowego systemu `0..3` na Anvil/Kubo/PostgreSQL (restart
   workera, awarie Kubo/RPC, równoległe stacje, płytki i głęboki reorg, macierz
   auth/uprawnień oraz **Live Tamper Demo** wykrywające podmianę raportu).
2. Dostarczyć zamrożone kontrakty techniczne `DEC-18` (nowe `SupplyChain.sol` +
   `SupplyChain.abi.json`, `openapi.yaml` + `telemetry.schema.json` + `schema.gen.ts`,
   modele Python), aby cały zespół mógł w tygodniu 8 równolegle wdrożyć logistykę,
   genealogię od śrubki do e-bike'a, EU DPP, mapę trasy i Instant Recall.

### Scenariusz odbioru — obowiązkowy

1. **Restart workera między krokami:** zatrzymanie backendu po pinowaniu CID, po
   zapisie `StageApproval` i po zapisie podpisanej transakcji przed/po send kończy
   się dokładnie jednym wykonaniem z tym samym `txHash`/CID.
2. **Awarie i konkurencja:** zatrzymane Kubo/RPC daje jawny błąd (`503` / `FAILED` /
   `stale=true`, bez pozornego sukcesu); dwie stacje równolegle i 10× retry nie
   powodują kolizji nonce ani duplikatów.
3. **Reorg (`evm_snapshot`/`evm_revert`):** płytki i głęboki reorg (w tym etap 2 i
   `StageRejected`) poprawnie cofa projekcje i zwraca `400 CURSOR_STALE`.
4. **Auth i uprawnienia:** wygasły token, logout, idle timeout, replay SIWE, cudzy
   `commandId`, brak ról i odebranie roli QA dają spójne `401`/`403`.
5. **Live Tamper Demo:** 1-komendowy skrypt podmienia wartość w raporcie, a paszport
   w przeglądarce natychmiast pokazuje czerwony alarm `HASH MISMATCH` z porównaniem
   hashu z blockchaina i hashu z podmienionego JSON.
6. **Gotowe fundamenty `DEC-18`:** `SupplyChain.sol` (etap 4 `DELIVERY`, `IN_TRANSIT`,
   `linkBatchComponents`, `dppMetadataHash`, `BatchRecalled`) przechodzi `forge test`,
   ABI i `openapi.yaml` są opublikowane, a `schema.gen.ts` i modele Python zsynchronizowane.

Pracujemy wyłącznie na Anvil/Kubo/PostgreSQL. Bez Amoy (`T029` w tygodniu 9) i Pinaty.

## 2. Wejście i uzgodnienia

- Wejście z [tygodnia 6](../week6/week6-plan.md): pełna partia `0..3` z dwoma
  podpisami na etapie 2, `blockTimestamp` (`V9`), weryfikacja integralności w
  paszporcie i reguła zastępowania (`T026`).
- **Uzgodnienie środowe (Adam + Mikołaj + Kuba + Robert):** zamrożenie sygnatur
  `SupplyChain.sol` (`W7-02`) i schematów `openapi.yaml` / `telemetry.schema.json`
  (`W7-06`), w tym opcjonalnych pól `lat`/`lng` w `profileDeliveryV1` pod mapę
  trasy oraz zdarzenia `BatchRecalled` pod Instant Recall.
- Nie zmieniamy istniejących migracji `V1`–`V9` (migracja `V10` wchodzi w tyg. 8).

## 3. Kroki i zadania

Ścieżki względem repozytorium. W7-xx to przyrosty zadań Txxx.

### P7.1 — Adam: macierz reorgów, kontrakt `DEC-18` (+ ABI) i CI

**Wymagania:** REQ-001, REQ-002, REQ-004, REQ-005, REQ-008, REQ-012, REQ-013, REQ-014.
**Przegląd:** Mikołaj dla kontraktu/Javy/SQL, Robert dla scenariuszy i CI.

- [ ] W7-01 [P] [Plan:7.1] T019/T027: rozbudować macierz testów reorgu (`ChainEventIndexerAnvilIT`, `ChainEventStoreIT`, `ChainEventIndexerTest`): płytki reorg pojedynczego etapu, reorg etapu 2 z dwoma podpisami (`qaOperator`), reorg `StageRejected`, głęboki reorg poza okno kotwic (reskan od `deploymentBlock`) oraz `400 CURSOR_STALE` i powrót na alternatywną gałąź.
- [ ] W7-02 [P] [Plan:3.1/8.2] T012/T034: rozszerzyć `contracts/src/SupplyChain.sol`, `contracts/test/` i `contracts/script/deploy-local.sh` o pełny zakres `DEC-18` + fuzz/invariant: `STAGE_COUNT = 5` (`stageId = 4` `DELIVERY`, `stageMask = 31`), uniwersalne `TransitCheckpointRecorded` (`IN_TRANSIT` międzyfabryczne i na etapie 4), finalne `DELIVERED`, elastyczny `productType`, opcjonalne `dppMetadataHash`/`dppIpfsCid`, przyrostowe `linkBatchComponents(batchId, componentBatchIds)` (≤ 50/tx, bez limitu łącznego) oraz **`recallBatch(batchId, reasonHash, reasonCid)`** (`BatchRecalled`, Instant Recall). Wyeksportować `shared/abi/SupplyChain.abi.json`; zielone `forge fmt --check`, `forge build`, `forge test -vv`.
- [ ] W7-03 [Plan:8.1] T028: domknąć i zweryfikować workflow CI w `.github/workflows/ci.yml` (zgodnie z `infrastructure/ci/README.md`): spójność wszystkich 4 jobów (`contracts`, `backend`, `frontend`, `simulator`) bez zależności od publicznego Amoy/Pinaty.

### P7.2 — Mikołaj: odporność workera/konkurencja/auth i schematy `DEC-18`

**Wymagania:** REQ-002, REQ-003, REQ-004, REQ-005, REQ-006, REQ-007, REQ-012, REQ-013, REQ-014.
**Przegląd:** Adam dla kontraktu/transakcji, Kuba dla OpenAPI, Robert dla schematów.

- [ ] W7-04 [P] [Plan:4.1/7.1] T017/T018/T027: dodać testy i poprawki odporności `RelayerWorker` i `RelayerTransactionSender` na restart (po zapisie CID, po `StageApproval`, po zapisie signed tx przed/po `eth_sendRawTransaction` — bez duplikacji) oraz awarie Kubo/RPC (backoff, limit retry, jawny `FAILED`).
- [ ] W7-05 [Plan:7.1] T011/T014/T027: dodać testy konkurencji (dwie stacje równolegle, brak kolizji nonce, `FOR UPDATE SKIP LOCKED`), migracji Flyway `V1..V9` (`FlywayMigrationIT`) oraz pełnej macierzy auth/uprawnień (`401`/`403`, wygasły token, logout, idle timeout 30 min, replay SIWE, cudzy `commandId`, odebranie roli QA).
- [ ] W7-06 [Plan:8.2] T035: zaktualizować `shared/schemas/openapi.yaml` (oraz `telemetry.schema.json` / `eip712.json` z Robertem) pod pełny `DEC-18` + Instant Recall: `CreateBatchRequest` (`productType` `^[A-Z0-9_-]{2,32}$`, `componentBatchIds`, opcjonalne `dppMetadata`), `POST /batches/{batchId}/components`, `POST /batches/{batchId}/recall`, paginowane `GET /batches/{batchId}/components` i `/used-in`, `GET /batches/{batchId}/recall-status` i `/impact`, `StageId` `0..4`, `DELIVERY`, `IN_TRANSIT`, oraz profil `profileDeliveryV1` (z opcjonalnymi `lat`/`lng` pod mapę) w `ebike-v1.json` i `ProfileValidator`.

### P7.3 — Kuba: stany awarii w UI, widok Live Tamper Detection, E2E `0..3` i a11y

**Wymagania:** REQ-003, REQ-007, REQ-008, REQ-009, REQ-010, REQ-012, REQ-014.
**Przegląd:** Robert dla UX/E2E, Mikołaj dla kontraktu błędów i OpenAPI.

- [ ] W7-07 [P] [Plan:5.1/7.1] T022/T023/T027: dopracować i przetestować prezentację awarii w UI: `503 DEPENDENCY_UNAVAILABLE`, błąd sieci, `stale=true`, `FAILED` z `retryAllowedAfter`, `409 STAGE_ALREADY_PENDING`, `410 CANDIDATE_EXPIRED`, `400 CURSOR_STALE` (ponowne wczytanie historii), `401` i zmianę konta/sieci w portfelu — bez pozornego sukcesu.
- [ ] W7-08 [Plan:6.1/7.1] T025/T027: domknąć testy UI/E2E paszportu `0..3` i dodać czytelny panel **Tamper Detection** w `PassportPage.tsx` (wyraźne porównanie hashu z blockchaina vs hashu obliczonego z podmienionego raportu IPFS, trzy stany weryfikacji: zgodny / `HASH MISMATCH` / brak możliwości weryfikacji) + weryfikacja QR/HTTPS na telefonie (lub jawna blokada).
- [ ] W7-09 [Plan:5.1/8.2] T025/T036: przegląd dostępności (klawiatura, focus, `aria-live`, kontrast) i responsywności (mobile/tablet) na widokach `0..3` oraz regeneracja `frontend/src/lib/api/schema.gen.ts` z zaktualizowanego `openapi.yaml` (`W7-06`); zielone `lint`/`test`/`build`.

### P7.4 — Robert: scenariusze awarii, Live Tamper Demo, modele `DEC-18` i odbiór bazowy

**Wymagania:** REQ-001..014.
**Przegląd:** Adam i Mikołaj dla chain/backend, Kuba dla UI i instrukcji.

- [ ] W7-10 [P] [Plan:7.1] T020/T027: dodać scenariusze awarii/konkurencji w `simulator/` (2 stacje równolegle, 10× retry, wygasły/odwołany certyfikat, awaria Kubo/RPC, restart backendu) oraz **1-komendowy skrypt Live Tamper Demo** (`simulator/scripts/demo-tamper.sh`) podmieniający pole w raporcie i weryfikujący alarm `HASH MISMATCH` w przeglądarce.
- [ ] W7-11 [Plan:8.2] T037: zaktualizować modele, generatory i walidator w `simulator/` pod `DEC-18` (po `W7-06`): dowolny `productType`, `dppMetadata` (ESPR + Battery Passport LMT), `profileDeliveryV1` (z `lat`/`lng`), `componentBatchIds`, `link_components`, `recall` oraz `shared/fixtures/` (zachowując wszystkie testy `0..3`).
- [ ] W7-12 [Plan:7.1/8.1] T027/T030: wykonać odbiór bazowej macierzy odporności `0..3` (restart, konkurencja, reorg z Adamem, awaria Kubo i Live Tamper z Kubą), zapisać wyniki cząstkowe w `docs/guides/testing.md` oraz utworzyć `docs/planning/weekly/week7/week7-summary.md`.

## 4. Podział na dni

| Dzień | Adam | Mikołaj | Kuba | Robert |
|---|---|---|---|---|
| Poniedziałek | W7-01: reorg etapu 2 i `StageRejected` | W7-04: restart po CID/approval/signed tx | W7-07: stany `503`/`stale`/`CURSOR_STALE` | W7-10: konkurencja 2 stacji i 10× retry |
| Wtorek | W7-01: głęboki reorg; start W7-02 (`SupplyChain.sol`) | W7-04/W7-05: awarie Kubo/RPC i konkurencja nonce | W7-07/W7-08: `401`/portfel + panel Tamper Detection | W7-10: certyfikaty, awarie + skrypt `demo-tamper.sh` |
| Środa | W7-02: `DELIVERY`, `linkBatchComponents`, `BatchRecalled` | W7-05/W7-06: macierz auth + uzgodnienie OpenAPI `DEC-18` | W7-08: testy E2E paszportu i 3 stany weryfikacji | W7-11: modele `DEC-18` (`dppMetadata`, `DELIVERY`, `lat`/`lng`) |
| Czwartek | W7-02: fuzz/invariant, eksport ABI i `deploy-local.sh` | W7-06: finalizacja `openapi.yaml`, `profileDeliveryV1` | W7-09: a11y, mobile + `npm run gen:api` (`schema.gen.ts`) | W7-11: generatory/fixture'y + `pytest` |
| Piątek | W7-03: weryfikacja CI + reorg z Robertem | przegląd ABI/SQL + restarty z Robertem | przegląd Tamper Demo z Robertem + `build` | W7-12: odbiór bazowy `0..3` i `week7-summary.md` |

## 5. Zależności i granice plików

| Zadanie | Bezpośrednie zależności |
|---|---|
| W7-01 | W6-01..W6-05 |
| W7-02 | T012, W6-03; publikuje nowe `shared/abi/SupplyChain.abi.json` dla tygodnia 8 |
| W7-03 | `.github/workflows/ci.yml` i zielone testy modułów |
| W7-04, W7-05 | W6-01, W6-04..W6-06 |
| W7-06 | uzgodnienie z W7-02; publikuje `openapi.yaml` i `telemetry.schema.json` dla tygodnia 8 |
| W7-07, W7-08 | W6-06..W6-09 |
| W7-09 | W7-06 (dla `schema.gen.ts`), W7-07, W7-08 |
| W7-10 | W6-10 |
| W7-11 | W7-06 |
| W7-12 | W7-01, W7-04, W7-05, W7-07, W7-08, W7-10 |

## 6. Kryteria odbioru

1. Restart backendu po CID/approval/signed tx nie gubi ani nie duplikuje operacji;
   dwie równoległe stacje i 10× retry nie powodują kolizji nonce; awaria Kubo/RPC
   jest jawna w API i UI.
2. Płytki i głęboki reorg (`evm_snapshot`/`evm_revert`) cofa niekanoniczne zdarzenia
   i zwraca `400 CURSOR_STALE`; macierz auth (`401`/`403`) i migracje `V1..V9` przechodzą.
3. Skrypt `demo-tamper.sh` podmienia wartość w raporcie, a `PassportPage.tsx`
   wyświetla wyraźny alert `HASH MISMATCH` z porównaniem hashy.
4. Kontrakt `SupplyChain.sol` z pełnym `DEC-18` (`STAGE_COUNT = 5`, `IN_TRANSIT`,
   `linkBatchComponents`, `dppMetadataHash`, `BatchRecalled`) przechodzi `forge test -vv`
   i `forge fmt --check`, a `SupplyChain.abi.json`, `openapi.yaml`, `schema.gen.ts`
   oraz modele Python są opublikowane i zsynchronizowane.
5. Wszystkie 4 joby CI (`.github/workflows/ci.yml`) są zielone, a wyniki odbioru
   zapisano w `docs/planning/weekly/week7/week7-summary.md`.

## 7. Requirement Mapping

| REQ ID | Zadania | Dowód lub dalszy odbiór |
|---|---|---|
| REQ-001 | W7-02, W7-03 | rozszerzony kontrakt, `stageMask=31`, zielone CI |
| REQ-002 | W7-02, W7-05, W7-06 | idempotencja pod obciążeniem + kontrakt tworzenia z komponentami/DPP |
| REQ-003 | W7-06, W7-08, W7-10 | `profileDeliveryV1` + Live Tamper Demo (`HASH MISMATCH`) |
| REQ-004 | W7-02, W7-05, W7-10 | fuzz deadline/podpisów, brak replay, certyfikaty |
| REQ-005 | W7-01, W7-02, W7-04 | kolejność etapów `0..4`, reorg etapu 2, brak przejścia bez approval |
| REQ-006 | W7-04, W7-05, W7-10 | trwałe próby, jeden writer/nonce, brak duplikatów po restarcie |
| REQ-007 | W7-04, W7-08, W7-10 | awaria Kubo + porównanie hashu IPFS w paszporcie |
| REQ-008 | W7-01, W7-07 | macierz reorgów, `CURSOR_STALE`, `stale` |
| REQ-009 | W7-05, W7-07, W7-09 | auth/role, czytelne błędy, a11y i responsywność |
| REQ-010 | W7-08, W7-09 | paszport bez portfela, Tamper Detection, QR/mobile |
| REQ-011 | W7-10, W7-11 | scenariusze awarii/konkurencji + modele `DEC-18` |
| REQ-012 | W7-01, W7-04..W7-07, W7-12 | restart, awarie, auth, reorg i raport `week7-summary.md` |
| REQ-013 | W7-02, W7-10 | wygaśnięcie/odwołanie stacji i `stageMask = 31` |
| REQ-014 | W7-01, W7-02, W7-05 | odebranie roli QA i reorg etapu 2 nie omijają dwóch kluczy |

## 8. Ryzyka, cięcia zakresu i przekazanie do tygodnia 8

Ścieżka krytyczna tygodnia 7: kontrakt + ABI (`W7-02`) i OpenAPI + schematy (`W7-06`)
muszą zostać zamrożone najpóźniej w czwartek, aby w tygodniu 8 cały zespół mógł
równolegle wdrożyć `V10`/indexer, workera, UI (mapa + EU DPP + genealogia + recall)
i symulator. Jeśli czasu zabraknie, tniemy w tej kolejności:
1. kosmetyczne poprawki a11y/mobile (`W7-09`) — do bufora w tygodniu 10;
2. test QR/HTTPS na fizycznym telefonie (`W7-08`) — odnotować jawnie w `week7-summary.md`;
3. głębsze warianty równoległych awarii (`W7-10`) — przenieść do regresji w tygodniu 10.

Do [tygodnia 8](../week8/week8-plan.md) przekazujemy odporny system bazowy `0..3`
z działającym Live Tamper Demo oraz zamrożone ABI/OpenAPI/modele `DEC-18`.
