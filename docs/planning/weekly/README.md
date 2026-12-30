# Plany tygodniowe

Każdy tydzień ma osobny folder:

- `weekN-plan.md`: plan tygodnia i zadania zespołu.
- `weekN-summary.md`: podsumowanie wykonanej pracy.
- `plans/`: indywidualne plany osób (gdy istnieją).
- `notes/`: notatki techniczne, pomiary i raporty powstałe w danym tygodniu.

**Aktualny zakres:** [wariant 1 / DEC-17](../../decisions/local-blockchain-scope.md),
2026-11-11. Pełny system Anvil/Kubo; Amoy tylko jako dodatkowy skrypt dema.
Plany i notatki tygodni 1–2 są historyczne: ich zapisy o Pinacie, pełnej
integracji Amoy i terminie startu frontendu nie nadpisują bieżących planów.
Podsumowania zachowują faktycznie wykonane prace, nie są przepisywane pod nowy zakres.

| Tydzień | Plan | Podsumowanie | Plany osób | Notatki |
|---|---|---|---|---|
| 1 | [week1-plan.md](week1/week1-plan.md) | [week1-summary.md](week1/week1-summary.md) | [Adam](week1/plans/adam-plan.md), [Kuba](week1/plans/kuba-plan.md), [Mikołaj](week1/plans/mikolaj-plan.md), [Robert](week1/plans/robert-plan.md) | [Amoy (Adam)](week1/notes/adam-amoy-notes.md), [IPFS (Kuba)](week1/notes/kuba-ipfs-notes.md) |
| 2 | [week2-plan.md](week2/week2-plan.md) | [week2-summary.md](week2/week2-summary.md) | — | [gas (Adam)](week2/notes/adam-gas-report.md), [indexer (Adam)](week2/notes/adam-indexer-notes.md) |
| 3 | [week3-plan.md](week3/week3-plan.md) | [week3-summary.md](week3/week3-summary.md) | [Adam](week3/plans/adam-plan.md), [Mikołaj](week3/plans/mikolaj-plan.md), [Kuba](week3/plans/kuba-plan.md), [Robert](week3/plans/robert-plan.md) | [indexer handoff (Adam)](week3/notes/adam-indexer-handoff.md) |
| 4 | [week4-plan.md](week4/week4-plan.md) | [week4-summary.md](week4/week4-summary.md) | [Adam](week4/plans/adam-plan.md), [Mikołaj](week4/plans/mikolaj-plan.md), [Kuba](week4/plans/kuba-plan.md), [Robert](week4/plans/robert-plan.md) | relayer, worker, indexer i pierwszy etap E2E |
| 5 | [week5-plan.md](week5/week5-plan.md) | [week5-summary.md](week5/week5-summary.md) (częściowe) | [Adam](week5/plans/adam-plan.md), [Mikołaj](week5/plans/mikolaj-plan.md), [Kuba](week5/plans/kuba-plan.md), [Robert](week5/plans/robert-plan.md) | [demo-runbook.md](week5/demo-runbook.md); pokaz w GUI etapów 0–1 |
| 6 | [week6-plan.md](week6/week6-plan.md) | po odbiorze | [Adam](week6/plans/adam-plan.md), [Mikołaj](week6/plans/mikolaj-plan.md), [Kuba](week6/plans/kuba-plan.md), [Robert](week6/plans/robert-plan.md) | połączone dawne tygodnie 6 i 7: dwa klucze, pełny paszport z weryfikacją raportu, wznowienie |
| 7 | [week7-plan.md](week7/week7-plan.md) | [week7-summary.md](week7/week7-summary.md) (częściowe) | [Adam](week7/plans/adam-plan.md), [Mikołaj](week7/plans/mikolaj-plan.md), [Kuba](week7/plans/kuba-plan.md), [Robert](week7/plans/robert-plan.md) | [demo-tamper-runbook.md](week7/demo-tamper-runbook.md); połączone dawne tygodnie 8 i 9: odporność na restart/awarie, konkurencja, reorg, CI i pełny odbiór lokalny |
| 8 | [week8-plan.md](week8/week8-plan.md) | [week8-summary.md](week8/week8-summary.md) (częściowe) | [Adam](week8/plans/adam-plan.md), [Mikołaj](week8/plans/mikolaj-plan.md), [Kuba](week8/plans/kuba-plan.md), [Robert](week8/plans/robert-plan.md) | rozszerzenie DEC-18: etap 4 `DELIVERY` (Chiny → Port UE → Polska → Sklep) i genealogia komponentów e-bike ↔ bateria; pełny łańcuch i Instant Recall zweryfikowane na żywo |

Po połączeniu tygodni 6+7 oraz 8+9 (pierwotnego harmonogramu) i dodaniu tygodnia 8
(DEC-18) dalsze etapy układają się następująco: próba lokalnego demo i dodatkowe
demo Amoy (`T029`) to tydzień 9, bufor poprawek 10, demonstracja i dokumentacja
końcowa (`T030`) 11; tydzień 12 pozostaje rezerwą terminową bez nowego zakresu.

Ogólny harmonogram: [plan.md](../plan.md); podział ról: [team-split.md](../team-split.md).
