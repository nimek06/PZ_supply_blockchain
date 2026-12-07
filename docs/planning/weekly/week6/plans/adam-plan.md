# Adam — tydzień 6

**Cel:** kompletny, kanoniczny odczyt publiczny dla paszportu (z czasem bloku) oraz dowód zachowania indexera przy wygaśnięciu i ponownym zgłoszeniu.
**Status:** wykonanie i odbiór techniczny modułu zakończone; przegląd zespołowy oraz wspólny odbiór paszportu/GUI z zespołem pozostają do potwierdzenia.
Plan nadrzędny: [tydzień 6](../week6-plan.md), sekcja P6.1.
Wejście: [Twój tydzień 5](../../week5/plans/adam-plan.md) i
[podsumowanie W5](../../week5/week5-summary.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [x] W6-01 [Plan:6.1] T024 (pozostała część): dodać `blockTimestamp` do zdarzeń kanonicznych i projekcji etapów oraz do odpowiedzi `GET /api/v1/batches/{batchId}/history`. Zachować kolejność bloku/transakcji/logu, kursor i reorg. Nowa migracja uzgodniona z Mikołajem; istniejących nie przepisywać. Przetestować poprawny czas, odtworzenie po `rewind` i stabilne strony.
- [x] W6-02 [Plan:6.1] T024 (domknięcie): uzupełnić odczyt dla paszportu o wpisy `COMPLETED` i `REJECTED` (także wielokrotne próby tego samego etapu), adres stacji i `qaOperator`, podsumowanie partii (ukończona po etapie 3) i wyszukiwanie po numerze. Zwracać wyłącznie dane kanoniczne, bez commands, certyfikatów, podpisów, approvali i kandydatów QA. Testy prywatności, kolejności, pustej i wielostronicowej historii oraz izolacji deploymentu.
- [x] W6-03 [Plan:7.1] T026/T019: sprawdzić wygaśnięcie: podpis po `deadline` rewertuje w kontrakcie i na Anvilu (`evm_setNextBlockTimestamp`), a indexer nie tworzy ukończenia dla nieudanej próby. Potwierdzić poprawną historię po ponownym zgłoszeniu etapu (po `StageRejected` albo wygaśnięciu) i że `rewind` cofa tylko cofnięty zapis.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W6-01: migracja `blockTimestamp` z Mikołajem | uzgodniony schemat i numer migracji |
| Wtorek | W6-01/W6-02: czas i DTO paszportu | OpenAPI dla Kuby |
| Środa | W6-02: prywatność, kolejność i testy | publiczny odczyt bez danych wewnętrznych |
| Czwartek | W6-03: wygaśnięcie, ponowne zgłoszenie, `rewind` | dowód poprawnej projekcji |
| Piątek | przegląd approval/worker z Mikołajem; reorg etapu 2 z Robertem | wyniki i przekazanie |

## Pliki i granice odpowiedzialności

`backend/src/main/java/pl/pz/supplyblockchain/infrastructure/blockchain/ChainEventIndexer.java`,
`infrastructure/persistence/` (w tym migracje w `backend/src/main/resources/db/migration/`),
`application/BatchQueryService.java`, `api/BatchController.java`, testy indexera,
`contracts/test/` dla wygaśnięcia i `shared/schemas/openapi.yaml` (część historii).
Numer migracji i właściciela zapisu uzgodnij z Mikołajem, DTO z Kubą.
Nie pisz drugiego workera ani endpointów approval.

## Zależności i odbiór

W6-01 przed W6-06 (Mikołaj korzysta z czasu bloku) i W6-09 (Kuba pokazuje czas).
W6-02 wymaga W6-01; odbiór na rzeczywistych danych wymaga approval i workera
(W6-04/W6-05). W6-03 z ponownym zgłoszeniem wymaga W6-06.
Przegląd: Mikołaj dla Javy/SQL, Robert dla scenariuszy i reorgu.

Odbiór: historia zwraca czas bloku i wszystkie wpisy partii `0..3` w kolejności,
odrzucenia i późniejsze ukończenie są poprawne, brak pól prywatnych,
wygasły podpis nie tworzy ukończenia, a cofnięty zapis znika.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-005/006/008/010/012/014; mapowanie w planie wspólnym.

**Poza zakresem:** `POST approval`, worker, UI, restart i pełna macierz reorg (tydzień 7), indexer Amoy.

## Postęp implementacji

- **W6-01:** dodano migrację `V9__chain_event_block_timestamp.sql` (`block_timestamp` w `chain_events` i `stage_projections`, `scanned_block_timestamp` w `indexer_checkpoints`, `transaction_index` oraz klucz główny `(chain_id, contract_address, block_hash, log_index)` w `stage_projections`). `ChainEventIndexer` odczytuje `timestamp` kanonicznych bloków, `JdbcChainEventStore` zapisuje i odtwarza `block_timestamp` także po `rewind`, a `GET /api/v1/batches/{batchId}/history` oraz `shared/schemas/openapi.yaml` (i wygenerowany `frontend/src/lib/api/schema.gen.ts`) zawierają `blockTimestamp`.
- **W6-02:** `JdbcBatchHistoryRepository` czyta bezpośrednio z kanonicznych `stage_projections` w kolejności `(block_number, transaction_index, log_index)` bez dotykania `commands`, `station_certificates`, `qa_approvals`, kandydatów `WAITING_FOR_QA` ani podpisów. Pokryto pełną partię `0..3` (`completed=true`, `nextStage=null` przy odczycie po `batchId` i `batchNumber`), wielokrotne odrzucenia tego samego etapu (także z identycznym `reportHash` i różnym `deadline`), `qaOperator` dla ukończonego etapu 2, brak wycieku pól prywatnych i izolację deploymentu.
- **W6-03:** w `contracts/test/SupplyChain.t.sol` dodano test `DeadlineExpired`/`ApprovalExpired` po `vm.warp` i ponownego zgłoszenia po odrzuceniu oraz wygaśnięciu do ukończenia partii `0..3`. W `ChainEventIndexerAnvilIT` zweryfikowano na żywym Anvilu 31337 i PostgreSQL 16: revert transakcji po `evm_setNextBlockTimestamp` bez utworzenia ukończenia w projekcjach, poprawne ponowne zgłoszenie i pełną historię `0..3` z dwoma kluczami na etapie 2 oraz selektywny `rewind` po `evm_revert` cofający wyłącznie cofnięty etap.
- **Testy:** `forge fmt --check` + `forge test -vv` — 66/66 PASS; `./mvnw -o verify` (z żywym Anvilem 31337, PostgreSQL 16 `supplychain_test` i Kubo) — 358/358 testów jednostkowych PASS i 61/61 testów integracyjnych PASS (0 pominiętych, 0 błędów); frontend (`npm run gen:api`, `lint`, `vitest --run`, `build`) — 18/18 plików testowych PASS. Przegląd zespołowy oraz wspólny odbiór GUI (W6-12) pozostają otwarte.
