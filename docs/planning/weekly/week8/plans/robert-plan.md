# Robert — tydzień 8

**Cel:** pełna symulacja wieloczęściowa i wielopoziomowa (np. śrubki + rama → bateria → e-bike, z dowolną liczbą części), transport międzyfabryczny + wieloprzystankowa trasa dostawy (`Chiny → Port UE → Polska → Sklep`) oraz odbiór w przeglądarce.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.4.
Wejście: [Twój tydzień 7](../../week7/plans/robert-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-10 [Plan:8.2] T037: zaktualizować modele, generatory, klienta i walidator w `simulator/`: dowolny `productType`, `componentBatchIds` przy `create_batch` oraz przyrostowe `link_components`, profil etapu 4 (`DELIVERY`) z serią przystanków (`IN_TRANSIT` × N → `DELIVERED`) i transportem międzyfabrycznym oraz aktualizacja wspólnych fixture'ów/wektora (`shared/fixtures/`), z zachowaniem dotychczasowych testów `0..3`.
- [ ] W8-11 [Plan:8.2] T037: dodać scenariusz i skrypt wieloczęściowy (np. `simulator/scenarios/ebike-full-genealogy-delivery.yaml` i `simulator/scripts/demo-full-supply-chain.sh`): tworzy partię śrubek (`SCREWS`) i ramy (`FRAME`), następnie partię baterii (`BATTERY` powiązaną ze śrubkami) z transferem międzyfabrycznym (`PREPARATION` w Fabryce A → `IN_TRANSIT` → `ASSEMBLY..PACKAGING` w Fabryce B → dostawa do zakładu e-bike), a na koniec partię e-bike'a powiązaną z baterią, ramą i (dopinane przyrostowo) śrubkami, przechodzącą `0..3` (z dwoma kluczami QA) i całą trasę `Fabryka w Chinach → Port w UE → Polska → Sklep`.
- [ ] W8-12 [Plan:8.2] T037/T030: przeprowadzić pełny odbiór w przeglądarce na Anvil/Kubo/PostgreSQL: sprawdzić paszport e-bike'a (produkcja + 4 przystanki trasy + weryfikacja IPFS), przejść rekurencyjnie `E-Bike → Bateria → Śrubki` oraz `E-Bike → Rama`, zweryfikować „Użyta w partiach” na śrubkach; zaktualizować runbook oraz zapisać wyniki w `docs/planning/weekly/week8/week8-summary.md`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-10: schemat raportu `DELIVERY` z Mikołajem i modele Python | spójne modele symulatora |
| Wtorek | W8-10: generator przystanków Chiny → UE → Polska → Sklep i `pytest` | deterministyczne raporty trasy |
| Środa | W8-11: scenariusz wieloczęściowy (śrubki + rama + bateria → e-bike) | kompletny przepływ YAML |
| Czwartek | W8-11: skrypt `demo-full-supply-chain.sh` na realnym stosie | powtarzalna symulacja jedną komendą |
| Piątek | W8-12: odbiór w przeglądarce z Kubą, runbook i `week8-summary.md` | zweryfikowane przejście e-bike → bateria → śrubki |

## Pliki i granice odpowiedzialności

`simulator/src/supply_chain_simulator/`, `simulator/scenarios/`, `simulator/scripts/`,
`simulator/tests/`, `shared/fixtures/`, runbook oraz przyszłe
`docs/planning/weekly/week8/week8-summary.md`.
Nie edytuj ręcznie bazy ani nie zastępuj workera wywołaniami `cast`.

## Zależności i odbiór

W8-10 wymaga W8-04 (OpenAPI/schemat); W8-11 wymaga W8-01..W8-06; W8-12 wymaga
W8-08/W8-09. Przegląd: Adam i Mikołaj dla chain/API, Kuba dla UI i instrukcji.

Odbiór: jednym skryptem można zasymulować wielopoziomowe drzewo części (śrubki,
rama, bateria → e-bike) z transportem międzyfabrycznym i pełną trasą dostawy, a
w przeglądarce wyklikać każdą część ze zweryfikowanym hashem raportów z IPFS;
`pytest` przechodzi w 100%.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-002..008/010/011/014; mapowanie w planie wspólnym.

**Poza zakresem:** Amoy (`T029` w tygodniu 9) i nowy runner.
