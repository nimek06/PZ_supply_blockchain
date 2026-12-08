# Adam — tydzień 7

**Cel:** pełna macierz reorgów, rozszerzenie kontraktu `SupplyChain.sol` o `DEC-18` + Instant Recall (z eksportem ABI dla całego zespołu) oraz zielone CI.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.1.
Wejście: [Twój tydzień 6](../../week6/plans/adam-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-01 [Plan:7.1] T019/T027: rozbudować macierz reorgów (`evm_snapshot`/`evm_revert` na Anvilu): płytki reorg pojedynczego etapu, reorg etapu 2 z dwoma podpisami (`qaOperator`), reorg `StageRejected`, głęboki reorg poza okno kotwic (reskan od `deploymentBlock`), `400 CURSOR_STALE` i powrót na alternatywną gałąź.
- [ ] W7-02 [Plan:3.1/8.2] T012/T034: rozszerzyć `contracts/src/SupplyChain.sol`, `contracts/test/` i `contracts/script/deploy-local.sh` o `DEC-18` + Instant Recall oraz testy fuzz/invariant: `STAGE_COUNT = 5` (`DELIVERY`, `stageMask = 31`), uniwersalne `TransitCheckpointRecorded` (`IN_TRANSIT` międzyfabryczne i na etapie 4), finalne `DELIVERED`, elastyczny `productType`, opcjonalne `dppMetadataHash`/`dppIpfsCid`, przyrostowe `linkBatchComponents(batchId, componentBatchIds)` (≤ 50/tx, bez limitu łącznego) i `recallBatch(batchId, reasonHash, reasonCid)` (`BatchRecalled`). Wyeksportować `shared/abi/SupplyChain.abi.json`; zielone `forge fmt --check`, `forge build`, `forge test -vv`.
- [ ] W7-03 [Plan:8.1] T028: domknąć i zweryfikować `.github/workflows/ci.yml`: wszystkie 4 joby (`contracts`, `backend`, `frontend`, `simulator`) zielone bez publicznego Amoy/Pinaty.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-01: reorg etapu 2 (`qaOperator`) i `StageRejected` | potwierdzony selektywny rollback |
| Wtorek | W7-01: głęboki reorg; start W7-02 (uzgodnienie sygnatur z Mikołajem) | kompletna macierz reorgów + projekt ABI |
| Środa | W7-02: implementacja `DELIVERY`, `linkBatchComponents`, `dppMetadataHash`, `BatchRecalled` | zaktualizowany kontrakt |
| Czwartek | W7-02: testy Foundry (fuzz/invariant), eksport ABI i `deploy-local.sh` | zamrożone ABI na tydzień 8 |
| Piątek | W7-03: domknięcie CI i odbiór reorgu z Robertem (W7-12) | zamknięty odbiór P7.1 |

## Pliki i granice odpowiedzialności

`contracts/src/SupplyChain.sol`, `contracts/test/`, `contracts/script/deploy-local.sh`,
`shared/abi/SupplyChain.abi.json`, `ChainEventIndexer.java`, `infrastructure/persistence/`,
testy reorgu w `backend/src/test/` oraz `.github/workflows/ci.yml`.
Nie zmieniać `V1`–`V9` (migracja `V10` w tygodniu 8); zmianę ABI ogłosić zespołowi
natychmiast po eksporcie.

## Zależności i odbiór

W7-02 odblokowuje cały tydzień 8 (Mikołaja W8-04..W8-06 i Adama W8-01..W8-03).
Przegląd: Mikołaj dla kontraktu/Javy, Robert dla scenariuszy reorgu i CI.
Odbiór: reorgi działają atomowo, `forge test -vv` (w tym fuzz/invariant i `DEC-18`)
przechodzi w 100%, nowe ABI jest wyeksportowane, a CI zielone.
Wymagania: REQ-001/002/004/005/008/012/013/014.

**Poza zakresem:** migracja `V10`/indexer `DEC-18` (tydzień 8), demo Amoy (`T029` w tygodniu 9), worker i UI.
