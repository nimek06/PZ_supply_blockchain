# Adam — tydzień 5

**Cel:** kanoniczna historia etapów dostępna w GUI oraz poprawny lokalny deploy.
**Status:** wykonanie i odbiór techniczny modułu zakończone; przegląd zespołowy oraz odbiór pokazu GUI z Kubą i Robertem pozostają do potwierdzenia.
Plan nadrzędny: [tydzień 5](../week5-plan.md), sekcja P5.1.
Wejście: [Twój tydzień 4](../../week4/plans/adam-plan.md) i
[podsumowanie W4](../../week4/week4-summary.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [x] W5-01 [Plan:4.1] T019: sprawdzić na rzeczywistych `StageCompleted` etapów 0 i 1 kolejność, deduplikację, projekcje i korelację poleceń. W rozszerzeniu sprawdzić `StageRejected`: `CONFIRMED`/`outcome=REJECTED` bez przesunięcia etapu.
- [x] W5-02 [Plan:6.1] T024 (część przyspieszona): dodać publiczny `GET /api/v1/batches/{batchId}/history` według OpenAPI: kanoniczne etapy dla właściwego deploymentu/partii, kolejność bloku/transakcji/logu, wymagane pola, freshness i paginacja z obsługą nieaktualnego kursora po reorgu. Nie ujawniać prywatnych danych. Przetestować pustą i wielostronicową historię, odrzucenia, nieznaną partię oraz usunięcie cofniętego zdarzenia.
- [x] W5-03 [Plan:3.1/4.1] T013/T019: poprawić lokalny deploy, aby testowy operator otrzymał `OPERATOR_ROLE`; zachować rozdział ról i powtarzalność. Z Mikołajem uzgodnić włączenie workera, z Robertem odbiór harnessu.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W5-03 i przegląd poprawki signera | role i odblokowanie transakcji |
| Wtorek | W5-02: odczyt historii i uzgodnienie DTO z Kubą | kontrakt dla GUI |
| Środa | W5-01/W5-02: eventy, paginacja i testy | dwa rzeczywiste wpisy |
| Czwartek | W5-02: reorg i historia z Robertem | brak cofniętego wpisu |
| Piątek | przegląd ról, historii i pokazu | wyniki oraz przekazanie |

## Pliki i granice odpowiedzialności

`backend/src/main/java/pl/pz/supplyblockchain/infrastructure/blockchain/ChainEventIndexer.java`,
`backend/src/main/java/pl/pz/supplyblockchain/infrastructure/persistence/`,
porty, `application/`, `api/`, testy indexera i `contracts/script/deploy-local.sh`.
Wykorzystaj `chain_events`/`stage_projections` i `shared/schemas/openapi.yaml`;
DTO i nowe migracje uzgodnij z Mikołajem, użycie API z Kubą. Nie pisz
drugiego workera ani API QA.

## Zależności i odbiór

W5-01/W5-02 można przygotować na transakcjach skryptowych; odbiór pokazu
wymaga W5-04/W5-05 i scenariusza Roberta W5-10.
Przegląd: Mikołaj dla Javy/SQL, Robert dla reorgu.

Odbiór: API historii zwraca dwa prawdziwe etapy we właściwej kolejności,
strony są stabilne, cofnięty event znika; `nextStage=2` i deploy nadaje
właściwe role. Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-001/002/005/006/008/012; mapowanie w planie wspólnym.

**Poza zakresem:** indexer Amoy, pełna weryfikacja raportu w paszporcie i panel QA.

## Postęp implementacji

- **W5-01:** poprawiono odtwarzanie projekcji w `JdbcChainEventStore.rewind` (odczyt pozycji bloku/transakcji/logu z kolumn `chain_events`) oraz normalizację adresu zerowego `qaOperator` do `null` w `ChainEventIndexer`. Test integracyjny `ChainEventStoreIT` na PostgreSQL 16 potwierdza `StageCompleted` dla etapów 0 i 1 (`nextStage=2`), deduplikację, `StageRejected` (`CONFIRMED`/`REJECTED` bez przesunięcia etapu) oraz częściowy i pełny rollback.
- **W5-02:** dodano publiczny `GET /api/v1/batches/{batchId}/history` (`BatchController`, `BatchQueryService`, `JdbcBatchHistoryRepository`, `ErrorCode.CURSOR_STALE` → `400`). Odpowiedź przechodzi walidację schematu `HistoryPage` z `shared/schemas/openapi.yaml`; pokryto pustą i wielostronicową historię, `REJECTED`, izolację deploymentu, nieznaną partię (`404`) oraz znikanie cofniętych zdarzeń i `400 CURSOR_STALE` po `rewind`.
- **W5-03:** `contracts/script/deploy-local.sh` nadaje `OPERATOR_ROLE` dla `LOCAL_OPERATOR_ADDRESS` (domyślnie Anvil #3), odbiera `OPERATOR_ROLE` adminowi i zachowuje idempotencję (zweryfikowano dwukrotnym uruchomieniem na Anvilu 31337). `backend/scripts/local-e2e/start-backend.sh` przekazuje konfigurację workera (`RELAYER_WORKER_ENABLED`, `RELAYER_PRIVATE_KEY` dla `chainId=31337`) oraz `KUBO_API_URL`.
- **Testy:** `./mvnw -o verify` z bazą PostgreSQL 16 `supplychain_test` — 355 testów jednostkowych PASS, 59 testów integracyjnych PASS (0 błędów). Formalny przegląd zespołowy i pełny odbiór pokazu GUI (W5-11) pozostają otwarte.
