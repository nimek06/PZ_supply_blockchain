# Adam — tydzień 7

**Cel:** pełna macierz testów reorgu, domknięcie testów kontraktu (fuzz/role/deadline) oraz zielone CI bez zależności od Amoy i Pinaty.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.1.
Wejście: [Twój tydzień 6](../../week6/plans/adam-plan.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-01 [Plan:7.1] T019/T027: rozbudować macierz reorgów (`evm_snapshot`/`evm_revert` na Anvilu) i poprawki reguł indexera: płytki reorg pojedynczego etapu, reorg etapu 2 z dwoma podpisami (`qaOperator`), reorg `StageRejected`, głęboki reorg poza okno kotwic (reskan od `deploymentBlock`), `400 CURSOR_STALE` oraz powrót na alternatywną gałąź bez fałszywych potwierdzeń.
- [ ] W7-02 [Plan:3.1/7.1] T012/T027: domknąć testy odbioru kontraktu w `contracts/test/`: fuzz i invariant dla kolejności etapów, ról (`OPERATOR_ROLE`, `QA_INSPECTOR_ROLE`, `RELAYER_ROLE`), rejestracji/odwołania/wygaśnięcia stacji oraz granic `deadline`/`maxDeadlineWindow`; potwierdzić `forge fmt --check`, `forge build` i `forge test -vv`.
- [ ] W7-03 [Plan:8.1] T028: domknąć i zweryfikować `.github/workflows/ci.yml`: wszystkie joby (`contracts`, `backend`, `frontend`, `simulator`) zielone bez publicznego Amoy/Pinaty; dodać lub jawnie udokumentować bramkę testów integracyjnych `*IT` (PostgreSQL/Anvil) zgodnie z `infrastructure/ci/README.md`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-01: reorg etapu 2 (`qaOperator`) i `StageRejected` | potwierdzony selektywny rollback |
| Wtorek | W7-01: głęboki reorg poza okno kotwic i poprawki reguł | kompletna macierz reorgów |
| Środa | W7-02: fuzz/invariant ról, stacji i granic deadline | zielony `forge test` i `forge fmt` |
| Czwartek | W7-03: przegląd i domknięcie `.github/workflows/ci.yml` | pełne CI bez Amoy/Pinaty |
| Piątek | reorg z Robertem (W7-11), przegląd migracji/auth Mikołaja | zamknięty odbiór P7.1 |

## Pliki i granice odpowiedzialności

`backend/src/main/java/pl/pz/supplyblockchain/infrastructure/blockchain/ChainEventIndexer.java`,
`infrastructure/persistence/`, testy indexera i historii w `backend/src/test/`,
`contracts/test/` oraz `.github/workflows/ci.yml` i `infrastructure/ci/README.md`.
Ewentualną nową migrację uzgodnij z Mikołajem (nie zmieniać `V1`–`V9`); nie pisz
drugiego workera ani testów E2E UI.

## Zależności i odbiór

W7-01 bazuje na W6-01..W6-03 (a pełny reorg etapu 2 z workerem na W6-04/W6-05).
W7-02 jest niezależne; W7-03 wymaga zielonych testów wszystkich modułów.
Przegląd: Mikołaj dla Javy/SQL, Robert dla scenariuszy reorgu i CI.

Odbiór: płytki i głęboki reorg nie zostawiają cofniętego wpisu w projekcji ani
historii, `CURSOR_STALE` działa spójnie, wszystkie testy fuzz/invariant kontraktu
przechodzą, a CI działa powtarzalnie bez publicznego RPC.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-001/004/005/008/012/013/014; mapowanie w planie wspólnym.

**Poza zakresem:** dodatkowe demo kontraktu Amoy (`T029` w tygodniu 8), Pinata, worker i UI.
