# Robert — tydzień 7

**Cel:** scenariusze awarii/konkurencji, 1-komendowe **Live Tamper Demo**, modele Python pod `DEC-18` oraz odbiór bazowej macierzy odporności `0..3`.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.4.
Wejście: [Twój tydzień 6](../../week6/plans/robert-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-10 [Plan:7.1] T020/T027: dodać scenariusze awarii i konkurencji w `simulator/` (2 stacje równolegle, 10× retry, wygasły/odwołany certyfikat, awaria Kubo/RPC, restart backendu) oraz **1-komendowy skrypt Live Tamper Demo** (`simulator/scripts/demo-tamper.sh`) podmieniający pole w raporcie i weryfikujący alarm `HASH MISMATCH` w przeglądarce.
- [ ] W7-11 [Plan:8.2] T037: zaktualizować modele, generatory, klienta i walidator w `simulator/` pod pełny `DEC-18` (po `W7-06`): dowolny `productType`, `dppMetadata` (ESPR + Battery Passport LMT), `profileDeliveryV1` (z opcjonalnymi `lat`/`lng`), `componentBatchIds`, `link_components`, `recall` oraz `shared/fixtures/` (zachowując wszystkie testy `0..3`).
- [ ] W7-12 [Plan:7.1/8.1] T027/T030: przeprowadzić odbiór bazowej macierzy odporności `0..3` (restart z Mikołajem, reorg z Adamem, awaria Kubo i Live Tamper z Kubą), zapisać wyniki cząstkowe w `docs/guides/testing.md` oraz utworzyć `docs/planning/weekly/week7/week7-summary.md`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-10: dwie równoległe stacje i scenariusz 10× retry | powtarzalne testy konkurencji |
| Wtorek | W7-10: certyfikaty, awarie Kubo/RPC + skrypt `demo-tamper.sh` | działające Live Tamper Demo |
| Środa | W7-11: modele Python `DEC-18` (`dppMetadata`, `profileDeliveryV1`, `recall`) | spójne modele z OpenAPI |
| Czwartek | W7-11: generatory przystanków (`lat`/`lng`), fixture'y i `pytest` | gotowy symulator na tydzień 8 |
| Piątek | W7-12: odbiór bazowy `0..3` z zespołem, `testing.md` i `week7-summary.md` | zamknięty odbiór tygodnia 7 |

## Pliki i granice odpowiedzialności

`simulator/src/supply_chain_simulator/`, `simulator/scenarios/`, `simulator/scripts/`,
`simulator/tests/`, `shared/fixtures/`, `docs/guides/testing.md` oraz przyszłe
`docs/planning/weekly/week7/week7-summary.md`.
Używaj realnych usług; nie edytuj ręcznie statusów w bazie.

## Zależności i odbiór

W7-11 wymaga W7-06 (OpenAPI Mikołaja) i odblokowuje scenariusze tygodnia 8 (`W8-10`/`W8-11`).
Przegląd: Adam i Mikołaj dla chain/backend, Kuba dla UI i Live Tamper Demo.
Odbiór: awarie, konkurencja, reorg i `demo-tamper.sh` są zweryfikowane na realnym stosie,
modele `DEC-18` przechodzą `pytest`, a wyniki zapisano w `week7-summary.md`.
Wymagania: REQ-001..014.

**Poza zakresem:** scenariusz pełnego drzewa e-bike + Instant Recall demo (tydzień 8), Amoy (`T029` w tygodniu 9).
