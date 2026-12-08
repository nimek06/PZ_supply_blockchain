# Adam — tydzień 8

**Cel:** migracja `V10`, indexer `DEC-18` (transport, komponenty, EU DPP, recall), paginowane publiczne API genealogii oraz **Instant Recall / Impact Analysis** (`WITH RECURSIVE` w PostgreSQL).
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.1.
Wejście: [Twój tydzień 7](../../week7/plans/adam-plan.md) (gotowe ABI z `W7-02`) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-01 [Plan:8.2] T034/T024: dodać migrację `V10` (uzgodnioną z Mikołajem) oraz rozszerzyć `ChainEventIndexer`, `JdbcChainEventStore` i `JdbcBatchHistoryRepository`: indeksowanie `TransitCheckpointRecorded`, `BatchComponentLinked`, `BatchRecalled`, `productType` i `dppMetadataHash`/`dppIpfsCid`; tabele `batch_components` (DAG wiele-do-wielu), `batch_recalls` oraz `stage_projections` (`stage_id 0..4`, `IN_TRANSIT | COMPLETED | REJECTED`); pełny atomowy `rewind` po reorgu.
- [ ] W8-02 [Plan:8.2] T034/T024: rozszerzyć publiczne `GET /api/v1/batches/{batchId}`, `/batch-numbers/{batchNumber}` i `/history` o `productType`, `dppMetadataHash`/`dppIpfsCid`, liczniki (`componentCount`, `usedInCount`), status `recalled` i checkpointy `IN_TRANSIT`/`DELIVERY`; dodać **paginowane** `GET /api/v1/batches/{batchId}/components` i `/used-in` (z filtrem `productType`).
- [ ] W8-03 [Plan:8.2] T034: zaimplementować **Instant Recall / Impact Analysis API** (`GET /api/v1/batches/{batchId}/recall-status` i `GET /api/v1/batches/{batchId}/impact`): rekurencyjne zapytanie SQL (`WITH RECURSIVE` po `batch_components`) wyznaczające propagację akcji serwisowej w górę drzewa (`Ogniwa → Bateria → E-Bike`) wraz z ostatnim przystankiem dostawy; testy jednostkowe i `*IT` (reorg, paginacja, prywatność).

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-01: migracja `V10` (z Mikołajem) i indeksowanie nowych zdarzeń | projekcje `DEC-18` w PostgreSQL |
| Wtorek | W8-01: atomowy `rewind` po reorgu (checkpointy, komponenty, recalle) | pełna odporność indexera |
| Środa | W8-02: paginowane API `/components`, `/used-in` i pola EU DPP | kontrakt gotowy dla GUI Kuby |
| Czwartek | W8-03: Instant Recall SQL (`WITH RECURSIVE`) i testy `*IT` | gotowy silnik akcji serwisowej |
| Piątek | przegląd workera Mikołaja, odbiór z Robertem i Kubą | działająca genealogia + Recall |

## Pliki i granice odpowiedzialności

`backend/src/main/resources/db/migration/V10__*.sql`, `ChainEventIndexer.java`,
`infrastructure/persistence/`, `BatchQueryService.java`, `BatchController.java`
oraz testy indexera/API. Nie zmieniać `V1`–`V9`; nie pisać workera ani UI.

## Zależności i odbiór

Bazuje na nowym ABI z `W7-02` i OpenAPI z `W7-06`; W8-01 (`V10`) odblokowuje Mikołaja
(`W8-04..W8-06`), a W8-02/W8-03 odblokowują integrację GUI Kuby (`W8-08`/`W8-09`).
Odbiór: paginacja komponentów, propagacja `RECALLED` w górę drzewa i atomowy `rewind`
przechodzą testy `*IT` bez wycieku danych prywatnych.
Wymagania: REQ-001/002/008/010/012.

**Poza zakresem:** demo Amoy (`T029` w tygodniu 9), worker i UI.
