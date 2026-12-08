# Robert — tydzień 8

**Cel:** pełna symulacja prezentacyjna od śrubki do sklepu (`demo-full-supply-chain.sh`), scenariusz **Instant Recall + Live Tamper** (`demo-recall-and-tamper.sh`) oraz pełny odbiór E2E w przeglądarce.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.4.
Wejście: [Twój tydzień 7](../../week7/plans/robert-plan.md) (gotowe modele `DEC-18` z `W7-11`) i [schemat EU DPP](../../../../project/ebike-dpp-scenario.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-10 [Plan:8.2] T037: utworzyć scenariusz i skrypt **`demo-full-supply-chain.sh`** (`simulator/scenarios/ebike-full-genealogy-delivery.yaml`) realizujący [ebike-dpp-scenario.md](../../../../project/ebike-dpp-scenario.md): `SCREWS`, `CELLS`, `FRAME`, `MOTOR` → `BATTERY` (EU Battery Passport LMT + transfer międzyfabryczny `CN → PL`) → `EBIKE` (ESPR + przyrostowo dopięte `SCREWS` + dwa klucze QA + 4 przystanki `Shenzhen → Rotterdam → Poznań → Warszawa` z `lat`/`lng`).
- [ ] W8-11 [Plan:8.2] T037: dodać scenariusz prezentacyjny **`demo-recall-and-tamper.sh`**: wywołuje akcję serwisową (`RECALLED`) na ogniwach `B-2026-0002`, weryfikuje propagację `Ogniwa → Bateria → E-Bike` w `/impact` i paszporcie oraz łączy z pokazem Live Tamper (`HASH MISMATCH`) na raporcie/EU DPP.
- [ ] W8-12 [Plan:8.2] T037/T030: przeprowadzić pełny odbiór E2E w przeglądarce na Anvil/Kubo/PostgreSQL (mapa trasy, EU DPP + LMT, rekurencyjne klikanie `E-Bike → Bateria → Śrubki`, baner Instant Recall, Live Tamper, domknięcie punktów 1–16 w `docs/guides/testing.md`), zaktualizować runbook oraz zapisać `docs/planning/weekly/week8/week8-summary.md`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-10: scenariusz YAML od śrubki do e-bike'a (`ebike-full-genealogy-delivery.yaml`) | kompletny przepływ 6 partii |
| Wtorek | W8-10: skrypt `demo-full-supply-chain.sh` na realnym stosie | powtarzalna symulacja jedną komendą |
| Środa | W8-11: skrypt `demo-recall-and-tamper.sh` (Instant Recall + Live Tamper) | gotowy pokaz „sprzedażowy” |
| Czwartek | W8-11/W8-12: `pytest` i wstępny odbiór mapy, EU DPP i Recallu w GUI | zweryfikowane demo z Kubą |
| Piątek | W8-12: pełny odbiór E2E, `testing.md`, runbook i `week8-summary.md` | zamknięty odbiór tygodnia 8 |

## Pliki i granice odpowiedzialności

`simulator/scenarios/`, `simulator/scripts/`, `simulator/tests/`, `docs/guides/testing.md`,
`docs/guides/development.md`, runbook oraz przyszłe `docs/planning/weekly/week8/week8-summary.md`.
Nie edytuj ręcznie bazy ani nie zastępuj workera wywołaniami `cast`.

## Zależności i odbiór

Bazuje na modelach `DEC-18` z `W7-11` oraz backendzie/GUI z `W8-01..W8-09`.
Odbiór: dwoma skryptami (`demo-full-supply-chain.sh` i `demo-recall-and-tamper.sh`)
można uruchomić pełną prezentację od śrubki do sklepu z mapą, EU DPP, akcją serwisową
i wykryciem fałszerstwa; `pytest` przechodzi w 100%.
Wymagania: REQ-001..014.

**Poza zakresem:** Amoy (`T029` w tygodniu 9) i nowy runner.
