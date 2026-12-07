# Mikołaj — tydzień 6

**Cel:** pełna kontrola dwóch kluczy w backendzie i workerze oraz reguła zastępowania dla wznowienia.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 6](../week6-plan.md), sekcja P6.2.
Wejście: [Twój tydzień 5](../../week5/plans/mikolaj-plan.md) i
[podsumowanie W5](../../week5/week5-summary.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W6-04 [Plan:5.1] T021: zaimplementować `POST /api/v1/qa/candidates/{commandId}/approval` według OpenAPI. Zweryfikować EIP-712 `StageApproval` (domena, batchId, stageId, reportHash, approvalDeadline), zgodność adresu z sesją, aktualną `QA_INSPECTOR_ROLE` z łańcucha, adres inny niż stacja i deadline w dozwolonym oknie. Zapisać w `qa_approvals`; `WAITING_FOR_QA → READY_TO_SUBMIT`. Odpowiedzi: idempotentne `200`, `409 APPROVAL_CONFLICT`/`NOT_WAITING_FOR_QA`, `410 CANDIDATE_EXPIRED`, `403`; bez ujawniania podpisów. Testy: poprawny, zły podpis/deadline, brak roli, adres stacji, drugi operator, wygasły kandydat.
- [ ] W6-05 [Plan:4.1/5.1] T018: worker wysyła `completeStage` z podpisem stacji i `StageApproval`; preflight (rola QA, deadline, kolejność), brak rezerwacji nonce w `WAITING_FOR_QA`, `FAILED` z powodem po deadline bez approval. Restart po zapisie approval i po zapisie signed tx nie wysyła drugiej operacji; sukces dopiero po kanonicznym zdarzeniu indexera; etap 3 bez approval.
- [ ] W6-06 [Plan:7.1] T026: [reguła zastępowania](../../../../rules/corrections.md): ten sam digest → to samo `commandId`; aktywne → `409 STAGE_ALREADY_PENDING` z `retryAllowedAfter`; `CONFIRMED/ACCEPTED` → `409`; `CONFIRMED/REJECTED` → od razu nowe zgłoszenie; `FAILED` → po deadline w potwierdzonym bloku (czas z W6-01) i bez nierozstrzygniętych prób. Nic nie nadpisywać: stare polecenie, approval i próby zostają. Testy każdej gałęzi i wyścigu dwóch zgłoszeń.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W6-04: kontrakt API i weryfikacja podpisu; migracja z Adamem | endpoint na fixture'ach Kuby |
| Wtorek | W6-04: role, konflikty, wygaśnięcie, statusy | pełne odpowiedzi OpenAPI |
| Środa | W6-05: worker po approval, preflight, restart | `completeStage` z dwoma podpisami |
| Czwartek | W6-06: reguła zastępowania i testy macierzy | wznowienie bez edycji podpisu |
| Piątek | przegląd z Adamem/Kubą/Robertem; stabilizacja | działający etap 2 i wznowienie |

## Pliki i granice odpowiedzialności

`backend/src/main/java/pl/pz/supplyblockchain/api/QaCandidateController.java`,
`application/qa/`, `SubmitStageService.java`, `infrastructure/queue/RelayerWorker.java`,
`infrastructure/blockchain/`, persistence (`qa_approvals`, commands, attempts) i
`shared/schemas/openapi.yaml`. Migracje uzgodnij z Adamem, DTO z Kubą.
Nie dodawaj fee-bump ani unieważniania podpisów. Nie wysyłaj nowej
operacji po nieznanym wyniku RPC. Klucz operatora QA nigdy nie trafia do backendu.

## Zależności i odbiór

W6-05 wymaga W6-04; W6-06 korzysta z czasu bloku z W6-01. Kuba i Robert
testują na prawdziwym API po W6-04. Przegląd: Adam dla transakcji i persistence,
Kuba dla kontraktu API, Robert dla scenariuszy.

Odbiór: approval z innym adresem niż stacja i aktualną rolą QA doprowadza do
`completeStage`, potwierdzenia indexera i `nextStage=3`; brak approval kończy się
`FAILED` po deadline; wznowienie działa zgodnie z macierzą; nie ma podwójnej
wysyłki po restarcie. Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-004/005/006/009/012/013/014.

**Poza zakresem:** UI podpisu, odczyt publiczny, fee-bump, Pinata, Amoy, pełna macierz restartów i awarii Kubo/RPC (tydzień 7).
