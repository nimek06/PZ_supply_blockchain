# Panel operatora zmiany - kontrola QA

**Język:** TypeScript/TSX; Wagmi/Viem.

Według PDF zamknięcie kontroli wymaga klucza stacji i klucza operatora zmiany.
QA_INSPECTOR_ROLE to nazwa techniczna uprawnienia tego operatora, trzeciego zatwierdzającego nie ma.
Approval to podpis EIP-712 `StageApproval(batchId, stageId, reportHash, deadline)` portfelem operatora,
bez transakcji i gazu. Relayer dołącza go do `completeStage`.

- `QaPage.tsx` podpina portfel z wagmi, `QaWorkspace.tsx` dostaje portfel jako interfejs (`approvalWallet.ts`), dzięki temu testy podstawiają własny
- `QaCandidateList.tsx` i `QaCandidateDetails.tsx` czytają kolejkę z chronionego API (`qaQueries.ts`), nie z historii
- `approvalRules.ts` to warunki przed podpisem jako czyste funkcje, nowy warunek dopisuje się do `RULES`
- `useStageApproval.ts` podpisuje, sprawdza adres podpisującego i wysyła; podpis zostaje w pamięci do ponownego wysłania
- `ApprovalProgress.tsx` czeka na potwierdzenie przez publiczną projekcję partii, bo status polecenia widzi tylko stacja
- `qaDemoData.ts` to kolejka demo: poprawny raport, zmieniony raport, po terminie, zatwierdzony przez innego operatora

Samo połączenie portfela ani widoczny przycisk nie daje roli w kontrakcie, backend i kontrakt sprawdzają wszystko jeszcze raz.
Szczegóły: [przepływ kontroli](../../../../docs/architecture/flows.md).
