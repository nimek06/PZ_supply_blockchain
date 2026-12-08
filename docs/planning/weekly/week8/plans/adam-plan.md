# Adam — tydzień 8

**Cel:** rozszerzenie kontraktu `SupplyChain.sol`, ABI, migracji `V10`, indexera i paginowanego publicznego API o etap 4 (`DELIVERY`), transport międzyfabryczny (`IN_TRANSIT`) oraz on-chain wielopoziomowe powiązania **dowolnej liczby części/komponentów** (`componentBatchIds` + przyrostowe `linkBatchComponents`, np. e-bike → bateria → śrubki).
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.1.
Wejście: [Twój tydzień 7](../../week7/plans/adam-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-01 [Plan:8.2] T034: rozszerzyć `contracts/src/SupplyChain.sol`, `contracts/test/SupplyChain.t.sol` i `contracts/script/deploy-local.sh`: `STAGE_COUNT = 5` (etap 4 `DELIVERY`, `stageMask = 31`), uniwersalne checkpointy transportu (`IN_TRANSIT` → `TransitCheckpointRecorded`, dozwolone dla każdej nieukończonej partii — między fabrykami między etapami produkcji oraz na etapie 4 bez zamknięcia partii; finalne `DELIVERED` na etapie 4 → `StageCompleted`, `completed = true`), elastyczny kod `productType` (`^[A-Z0-9_-]{2,32}$`) oraz on-chain powiązania **dowolnej liczby komponentów** (`componentBatchIds` w `createBatch` + przyrostowe `linkBatchComponents(batchId, componentBatchIds)` dla `!completed`, limit paczki na 1 tx np. ≤ 50 dla bezpieczeństwa gazu, bez twardego limitu łącznego; `BatchComponentLinked`, walidacja istnienia komponentu, brak pętli na siebie i duplikatów). Wyeksportować nowe `shared/abi/SupplyChain.abi.json` i zaktualizować testy Foundry (w tym fuzz/invariant i wielopaczkowe dopinanie części).
- [ ] W8-02 [Plan:8.2] T034/T024: dodać migrację `V10` (uzgodnioną z Mikołajem) i rozszerzyć `ChainEventIndexer`, `JdbcChainEventStore`, `JdbcBatchHistoryRepository`: indeksowanie `TransitCheckpointRecorded`, `BatchComponentLinked` i `productType`, tabela `batch_components` (DAG wiele-do-wielu) oraz `stage_projections` (`stage_id` `0..4`, `outcome = IN_TRANSIT | COMPLETED | REJECTED`), a także pełny atomowy `rewind` po reorgu.
- [ ] W8-03 [Plan:8.2] T034/T024: rozszerzyć publiczne `GET /api/v1/batches/{batchId}`, `GET /api/v1/batch-numbers/{batchNumber}` i `GET /api/v1/batches/{batchId}/history` o `productType`, liczniki (`componentCount`, `usedInCount`) oraz checkpointy `IN_TRANSIT`/`DELIVERY` z `blockTimestamp`, a także dodać **paginowane** endpointy `GET /api/v1/batches/{batchId}/components` i `GET /api/v1/batches/{batchId}/used-in` (z opcjonalnym filtrem `productType`); testy jednostkowe i `*IT` (prywatność, kolejność przystanków, paginacja wielu części, reorg).

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-01: projekt kontraktu (etap 4 + komponenty) z Mikołajem | uzgodnione sygnatury i zdarzenia |
| Wtorek | W8-01: implementacja Solidity, testy Foundry, eksport ABI i `deploy-local.sh` | nowe ABI dla całego zespołu |
| Środa | W8-02: migracja `V10`, indexer i `rewind` dla checkpointów/komponentów | atomowe projekcje w PostgreSQL |
| Czwartek | W8-03: paginowane API `/components`, `/used-in`, historia dostawy i testy | kontrakt gotowy dla GUI Kuby |
| Piątek | przegląd workera Mikołaja, odbiór z Robertem i Kubą | pełna ścieżka e-bike → bateria → śrubki |

## Pliki i granice odpowiedzialności

`contracts/src/SupplyChain.sol`, `contracts/test/`, `contracts/script/deploy-local.sh`,
`shared/abi/SupplyChain.abi.json`, `backend/src/main/resources/db/migration/V10__*.sql`,
`ChainEventIndexer.java`, `infrastructure/persistence/`, `BatchQueryService.java`,
`BatchController.java` oraz testy indexera/API.
Zmianę ABI ogłosić zespołowi natychmiast po eksporcie; migrację `V10` uzgodnić
z Mikołajem (nie zmieniać `V1`–`V9`). Nie pisz workera ani UI.

## Zależności i odbiór

W8-01 odblokowuje cały tydzień 8 (Mikołaja W8-05/W8-06 i Roberta W8-11); W8-03
odblokowuje Kubę (W8-08/W8-09). Przegląd: Mikołaj dla kontraktu/Javy/SQL, Robert
dla deployu i reorgu.

Odbiór: `forge fmt --check` i `forge test -vv` zielone, wielokrotne przystanki
`IN_TRANSIT` i końcowe `DELIVERED` zapisują się w kolejności z `blockTimestamp`,
powiązanie e-bike → bateria działa w API bez wycieku danych prywatnych, a `rewind`
cofa cofnięty checkpoint.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-001/002/004/005/008/010/012/013; mapowanie w planie wspólnym.

**Poza zakresem:** demo kontraktu Amoy (`T029` w tygodniu 9), worker i UI.
