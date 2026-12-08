# Mikołaj — tydzień 8

**Cel:** wdrożenie usług i workera relayera dla pełnego `DEC-18`: tworzenie partii z EU DPP i komponentami, przyrostowe `linkBatchComponents`, wielokrotne checkpointy transportu i **Instant Recall** (`POST /recall`).
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.2.
Wejście: [Twój tydzień 7](../../week7/plans/mikolaj-plan.md) (gotowe OpenAPI z `W7-06`) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-04 [Plan:8.2] T035: rozszerzyć `CreateBatchService`, `CreateBatchCallEncoder` i `RelayerWorker` o `productType`, pinowanie opcjonalnego `dppMetadata` (JCS) w Kubo i `componentBatchIds`, oraz dodać `LinkComponentsService` / `LinkComponentsCallEncoder` dla `POST /api/v1/batches/{batchId}/components` (walidacja istnienia, blokada po `completed=true`, ochrona przed cyklami DAG `A → B → A`, paczkowanie ≤ 50/tx, idempotencja).
- [ ] W8-05 [Plan:8.2] T035: rozszerzyć `SubmitStageService`, enkodery i `RelayerWorker` o wielokrotne checkpointy transportu (`IN_TRANSIT` — międzyfabryczne w trakcie `0..3` i na etapie 4 przed finalnym `DELIVERED`): kolejne zgłoszenie po `IN_TRANSIT` dozwolone, po `DELIVERED` zwraca `409`, pinowanie raportów `profileDeliveryV1` w Kubo.
- [ ] W8-06 [Plan:8.2] T035: zaimplementować **Instant Recall w backendzie** (`RecallBatchService`, `RecallBatchCallEncoder` dla `POST /api/v1/batches/{batchId}/recall` — role `OPERATOR_ROLE`/`QA_INSPECTOR_ROLE`, pinowanie raportu powodu w Kubo, wysyłka przez `RelayerWorker`) oraz testy jednostkowe i `*IT` (w tym `FlywayMigrationIT` dla `V1..V10`).

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-04: `CreateBatch` (EU DPP + komponenty) i `POST /components` (DAG) | tworzenie i dopinanie dowolnych części |
| Wtorek | W8-05: `SubmitStage` i worker dla `IN_TRANSIT` i `DELIVERED` | wieloprzystankowa wysyłka on-chain |
| Środa | W8-06: `POST /recall` w backendzie i `RelayerWorker` | działająca akcja serwisowa |
| Czwartek | W8-06: testy `*IT` dla całego `DEC-18` + `FlywayMigrationIT` `V1..V10` | pełne pokrycie backendu |
| Piątek | przegląd API Adama i odbiór E2E z Kubą i Robertem | działający pion od śrubki do sklepu |

## Pliki i granice odpowiedzialności

`CreateBatchService.java`, `LinkComponentsService.java`, `RecallBatchService.java`,
`SubmitStageService.java`, `RelayerWorker.java`, enkodery w `infrastructure/blockchain/`,
persistence poleceń oraz testy w `backend/src/test/`.
Migrację `V10` uzgodnić z Adamem w poniedziałek; nie modyfikować `V1`–`V9`.

## Zależności i odbiór

Bazuje na ABI z `W7-02`, OpenAPI z `W7-06` i `V10` z `W8-01`.
Odbiór: `POST /batches` (z `dppMetadata` i komponentami), `POST /components` (z ochroną
DAG), wielokrotne `IN_TRANSIT`/`DELIVERED` i `POST /recall` przechodzą przez Kubo i
relayera na Anvilu; `FlywayMigrationIT` `V1..V10` zielone.
Wymagania: REQ-002/003/004/006/007/009/012.

**Poza zakresem:** indexer, UI, Amoy i Pinata.
