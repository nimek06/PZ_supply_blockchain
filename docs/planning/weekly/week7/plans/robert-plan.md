# Robert — tydzień 7

**Cel:** scenariusze awarii i konkurencji w symulatorze oraz wykonanie i udokumentowanie pełnej lokalnej macierzy odbioru (`testing.md` punkty 1–16).
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.4.
Wejście: [Twój tydzień 6](../../week6/plans/robert-plan.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-10 [Plan:7.1] T020/T027: dodać scenariusze i testy awarii oraz konkurencji w `simulator/`: dwie stacje równolegle (osobne klucze/certyfikaty), 10 ponowień identycznego żądania (to samo `commandId`, jeden event), wygasły/odwołany certyfikat oraz niedostępne Kubo/RPC i restart backendu między krokami.
- [ ] W7-11 [Plan:7.1] T027: przeprowadzić pełną macierz odbioru lokalnego (punkty 1–16 z `docs/guides/testing.md`) na realnym Anvil/Kubo/PostgreSQL i w przeglądarce: dwa klucze, wznowienie, restart workera (z Mikołajem), reorg (z Adamem), awaria Kubo i podstawienie złego raportu w paszporcie (z Kubą), bez ręcznej edycji DB.
- [ ] W7-12 [Plan:8.1] T030: zapisać faktyczne wyniki całej macierzy w `docs/guides/testing.md`, zaktualizować instrukcję uruchomienia/resetu w `docs/guides/development.md` oraz utworzyć `docs/planning/weekly/week7/week7-summary.md` z jawną listą ewentualnych luk przed próbą demo w tygodniu 8.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-10: dwie równoległe stacje i scenariusz 10x retry | powtarzalne testy konkurencji |
| Wtorek | W7-10: certyfikaty (`revokeStation`/expired) i awarie Kubo/RPC | pokryte przypadki negatywne |
| Środa | W7-11: odbiór restartów workera i konkurencji z Mikołajem | udokumentowany odzysk |
| Czwartek | W7-11: odbiór reorgu z Adamem i paszportu/awarii z Kubą | pełna macierz 1–16 |
| Piątek | W7-12: aktualizacja `testing.md`, `development.md` i `week7-summary.md` | zamknięty odbiór lokalny |

## Pliki i granice odpowiedzialności

`simulator/scenarios/`, `simulator/tests/`, `simulator/src/supply_chain_simulator/`,
`docs/guides/testing.md`, `docs/guides/development.md` oraz przyszłe
`docs/planning/weekly/week7/week7-summary.md`.
Używaj realnych usług, nie edytuj ręcznie statusów w bazie i nie wpisuj
nieprzeprowadzonych testów jako zaliczonych.

## Zależności i odbiór

W7-10 bazuje na W6-10; W7-11 wymaga W7-01 i W7-04..W7-10; W7-12 zbiera faktyczne
wyniki W7-03 i W7-11. Przegląd: Adam i Mikołaj dla chain/backend, Kuba dla UI i instrukcji.

Odbiór: wszystkie punkty 1–16 z `docs/guides/testing.md` mają zapisany wynik
(albo jawną blokadę), `pytest` przechodzi, a zespół ma jednoznaczną listę
ewentualnych poprawek przed próbą demo w tygodniu 8.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-001..014; mapowanie w planie wspólnym.

**Poza zakresem:** dodatkowe demo kontraktu Amoy (`T029` w tygodniu 8) i nowy runner.
