# Mikołaj — tydzień 8

**Cel:** OpenAPI, profil `DELIVERY`, tworzenie i przyrostowe dopinanie **dowolnej liczby części/komponentów** (z dowolnym kodem `productType` i ochroną przed cyklami DAG) oraz obsługa wielokrotnych checkpointów transportu w backendzie i workerze.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.2.
Wejście: [Twój tydzień 7](../../week7/plans/mikolaj-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-04 [Plan:8.2] T035: zaktualizować `shared/schemas/openapi.yaml` (oraz `telemetry.schema.json`/`eip712.json` z Robertem): `CreateBatchRequest` (dowolny zwalidowany kod `productType` `^[A-Z0-9_-]{2,32}$` np. `EBIKE`, `BATTERY`, `FRAME`, `SCREWS` + `componentBatchIds`), nowy endpoint `POST /api/v1/batches/{batchId}/components` (`OPERATOR_ROLE`, idempotentny), paginowane `GET /batches/{batchId}/components` i `/used-in`, `BatchResponse` (`productType`, `componentCount`, `usedInCount`), `StageId` `0..4`, `StageCode` z `DELIVERY`, `HistoryEntry.outcome` z `IN_TRANSIT`, profil `DELIVERY` w `ebike-v1.json` i `ProfileValidator`.
- [ ] W8-05 [Plan:8.2] T035: rozszerzyć `CreateBatchService`, `CreateBatchCallEncoder` i `RelayerWorker` o `productType` i `componentBatchIds` oraz dodać `LinkComponentsService` / `LinkComponentsCallEncoder` dla `POST /batches/{batchId}/components` (walidacja istnienia partii komponentów, odrzucenie po `completed=true`, ochrona przed cyklami DAG `A → B → A`, paczkowanie do limitu tx, zachowanie idempotencji po `Idempotency-Key` i `request_hash`).
- [ ] W8-06 [Plan:8.2] T035: rozszerzyć `SubmitStageService`, enkoder wywołań i `RelayerWorker` o wielokrotne checkpointy transportu (`IN_TRANSIT` — zarówno międzyfabryczne między etapami `0..3`, jak i na etapie 4 `DELIVERY` przed finalnym `DELIVERED`): kolejne zgłoszenie po potwierdzonym `IN_TRANSIT` jest dozwolone i nie blokuje kolejnego etapu produkcji, po `DELIVERED` zwraca `409 STAGE_ALREADY_COMPLETED`; pinowanie raportu lokalizacji w Kubo i wysyłka właściwej transakcji on-chain. Testy jednostkowe i `*IT`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-04: OpenAPI, profil `DELIVERY` i uzgodnienie `V10` z Adamem | stabilny kontrakt API |
| Wtorek | W8-05: `CreateBatch` + `POST /components` (paczkowanie + DAG) | tworzenie i dopinanie dowolnej liczby części |
| Środa | W8-06: `SubmitStage` i worker dla checkpointów `IN_TRANSIT`/`DELIVERED` | wieloprzystankowa wysyłka on-chain |
| Czwartek | W8-06: testy kolejności checkpointów, blokady po `DELIVERED` i `*IT` | pełne pokrycie backendu |
| Piątek | przegląd kontraktu/API Adama i odbiór z Kubą/Robertem | działający pion bateria + e-bike |

## Pliki i granice odpowiedzialności

`shared/schemas/openapi.yaml`, `backend/src/main/resources/profiles/`,
`CreateBatchService.java`, `SubmitStageService.java`, `ProfileValidator.java`,
`RelayerWorker.java`, enkodery w `infrastructure/blockchain/`, persistence poleceń
oraz testy w `backend/src/test/`.
Migrację `V10` uzgodnić z Adamem; nie modyfikować `V1`–`V9`; zmianę OpenAPI
zsynchronizować z Kubą i Robertem.

## Zależności i odbiór

W8-05 i W8-06 wymagają nowego ABI z W8-01 i migracji `V10` z W8-02; W8-04 odblokowuje
Kubę (W8-07) i Roberta (W8-10). Przegląd: Adam dla wywołań kontraktu/SQL, Kuba
dla OpenAPI, Robert dla schematów.

Odbiór: `POST /batches` przyjmuje `productType` i `componentBatchIds`, a `POST /stages`
obsługuje serię checkpointów `IN_TRANSIT` zakończoną `DELIVERED` przez Kubo i relayera.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-002/003/004/006/007/009/012; mapowanie w planie wspólnym.

**Poza zakresem:** indexer, UI, Amoy i Pinata.
