# Robert — tydzień 6

**Cel:** symulator, testy i odbiór dowodzące kontroli dwóch kluczy, paszportu i wznowienia.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 6](../week6-plan.md), sekcja P6.4.
Wejście: [Twój tydzień 5](../../week5/plans/robert-plan.md) i
[podsumowanie W5](../../week5/week5-summary.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W6-10 [Plan:4.1/7.1] T020/T026: dodać komendę `approve` (podpis `StageApproval` kluczem QA i `POST approval`), scenariusz pełnej partii `0..3` z dwoma kluczami oraz negatywne: brak approval do deadline, adres QA równy stacji, brak roli QA, dwóch operatorów, `qaPassed=false`. Dodać `resume`: ponowne zgłoszenie etapu z nowym raportem i podpisem po `FAILED`/`REJECTED` według reguły zastępowania. Zachować walidację pełnych scenariuszy; `--dry-run` i accept-only nie są dowodem E2E.
- [ ] W6-11 [Plan:7.1] T027 (start): testy dwóch podpisów i wznowienia w `backend/src/test/`, `simulator/tests/`, `frontend/tests/`, `contracts/test/` z autorami modułów: brak podpisu, zły operator, konflikt approval, wygasły kandydat, wznowienie po deadline, `REJECTED` → nowy raport, reorg zdarzenia etapu 2 (snapshot/revert Anvila z Adamem). Wyniki w `docs/guides/testing.md`. Restart workera, awarie Kubo/RPC i konkurencja zostają na tydzień 7.
- [ ] W6-12 [Plan:8.1] T030 (przygotowanie): najpierw domknąć odbiór w przeglądarce z W5-11, jeśli jest otwarty; potem scenariusz z [planu tygodnia 6](../week6-plan.md) w przeglądarce na Anvil/Kubo/PostgreSQL z symulatorem i portfelem QA, bez ręcznych zmian DB i `cast` zamiast workera. Zaktualizować runbook (etap 2, konta QA, `approve`/`resume`, zatrzymanie, ostrzeżenia przed resetem, faktycznie sprawdzone platformy). Po odbiorze utworzyć `docs/planning/weekly/week6/week6-summary.md`; niewykonane testy zostają jawnie otwarte.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W6-10: `approve` i scenariusz `0..3` | pełna partia z dwoma kluczami |
| Wtorek | W6-10: scenariusze negatywne | brak podpisu, zły adres, brak roli |
| Środa | W6-10/W6-11: `resume`, testy dwóch podpisów | wznowienie i konflikty |
| Czwartek | W6-11: testy, reorg etapu 2 z Adamem | dowody lub blokady |
| Piątek | W6-12: odbiór w przeglądarce, runbook, raport | powtarzalna prezentacja |

## Pliki i granice odpowiedzialności

`simulator/src/supply_chain_simulator/` (`cli.py`, `client.py`, `runner.py`, `scenario.py`),
`simulator/scenarios/`, `simulator/scripts/`, `simulator/tests/`, testy w pozostałych
modułach tylko we współpracy z autorami, `docs/guides/testing.md`, `docs/guides/development.md`,
runbook i przyszłe `docs/planning/weekly/week6/week6-summary.md`.
Używaj realnych usług, nie pisz drugiego workera/indexera i nie zmieniaj ręcznie
statusów w DB. Diagnozy przekazuj właścicielom bez sekretów; klucze tylko publiczne
konta Anvila. Przed resetem Anvila lub bazy sprawdź, czy nie usuwa potrzebnych danych.

## Zależności i odbiór

`approve` wymaga W6-04, `resume` W6-06, reorg etapu 2 W6-03.
Odbiór wymaga W6-02..W6-09. Przegląd: Adam i Mikołaj dla chain/API,
Kuba dla UI i instrukcji.

Odbiór: partia `0..3` ukończona z dwoma podpisami, negatywne przypadki zwracają
oczekiwane kody, wznowienie działa po deadline, paszport pokazuje wyniki weryfikacji,
a wyniki i luki są w `testing.md` oraz podsumowaniu. Kontrole według
[testing](../../../../guides/testing.md).
Wymagania: REQ-004..008/011..014.

**Poza zakresem:** restart workera, awarie Kubo/RPC, konkurencja i pełna macierz reorg (tydzień 7), dodatkowe demo Amoy (tydzień 9).
