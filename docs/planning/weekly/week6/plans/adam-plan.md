# Adam — tydzień 6

**Cel:** kompletny, kanoniczny odczyt publiczny dla paszportu (z czasem bloku) oraz dowód zachowania indexera przy wygaśnięciu i ponownym zgłoszeniu.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 6](../week6-plan.md), sekcja P6.1.
Wejście: [Twój tydzień 5](../../week5/plans/adam-plan.md) i
[podsumowanie W5](../../week5/week5-summary.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W6-01 [Plan:6.1] T024 (pozostała część): dodać `blockTimestamp` do zdarzeń kanonicznych i projekcji etapów oraz do odpowiedzi `GET /api/v1/batches/{batchId}/history`. Zachować kolejność bloku/transakcji/logu, kursor i reorg. Nowa migracja uzgodniona z Mikołajem; istniejących nie przepisywać. Przetestować poprawny czas, odtworzenie po `rewind` i stabilne strony.
- [ ] W6-02 [Plan:6.1] T024 (domknięcie): uzupełnić odczyt dla paszportu o wpisy `COMPLETED` i `REJECTED` (także wielokrotne próby tego samego etapu), adres stacji i `qaOperator`, podsumowanie partii (ukończona po etapie 3) i wyszukiwanie po numerze. Zwracać wyłącznie dane kanoniczne, bez commands, certyfikatów, podpisów, approvali i kandydatów QA. Testy prywatności, kolejności, pustej i wielostronicowej historii oraz izolacji deploymentu.
- [ ] W6-03 [Plan:7.1] T026/T019: sprawdzić wygaśnięcie: podpis po `deadline` rewertuje w kontrakcie i na Anvilu (`evm_setNextBlockTimestamp`), a indexer nie tworzy ukończenia dla nieudanej próby. Potwierdzić poprawną historię po ponownym zgłoszeniu etapu (po `StageRejected` albo wygaśnięciu) i że `rewind` cofa tylko cofnięty zapis.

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
