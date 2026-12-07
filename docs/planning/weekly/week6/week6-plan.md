# Plan tygodnia 6 — dwa klucze, pełny paszport i wznowienie

**Data planu:** 2026-12-07. **Status:** plan do wykonania, nie raport wyników.
Podstawa: [plan projektu](../../plan.md), [podział zadań](../../team-split.md),
[podsumowanie tygodnia 5](../week5/week5-summary.md),
[reguły dwóch kluczy](../../../rules/quality-approval.md),
[poprawki i wznowienie](../../../rules/corrections.md),
[protokół](../../../architecture/protocol.md) i
[wariant 1 / DEC-17](../../../decisions/local-blockchain-scope.md).

**Połączenie tygodni 6 i 7.** Ten plan obejmuje zakres dawnych tygodni 6
(kontrola dwóch kluczy) i 7 (pełny publiczny paszport, wznowienie). Kolejne
tygodnie są przesunięte o jeden wcześniej: odporność na restart to tydzień 7,
odbiór lokalny 8, próba demo i dodatkowe demo Amoy 9, bufor 10, demonstracja
i dokumentacja 11; tydzień 12 jest rezerwą terminową bez nowego zakresu.
Podwójny zakres mieści się w jednym tygodniu dzięki cięciom z sekcji 8.

## Plany osobiste

- [Adam — historia publiczna, czas bloków i test wygaśnięcia](plans/adam-plan.md)
- [Mikołaj — approval QA, worker po podpisie i reguła zastępowania](plans/mikolaj-plan.md)
- [Kuba — panel QA z podpisem i pełny paszport](plans/kuba-plan.md)
- [Robert — scenariusze dwóch kluczy, wznowienie i odbiór](plans/robert-plan.md)

Plany osobiste rozwijają ten sam podział W6-01..W6-12. Przy zmianie zakresu
aktualizujemy plan wspólny i plan właściwej osoby.

## 1. Cel i granice

**Cel:** pokazać pełną partię `0..3` bez luk w wymaganiach: kontrola jakości
(etap 2) kończy się dopiero po **dwóch niezależnych podpisach** — stacji
i operatora zmiany — a każdy odbiorca partii (bez portfela) widzi paszport
z historią, odrzuceniami i jawnym wynikiem weryfikacji raportu. Nieudany lub
wygasły etap można zgłosić ponownie według reguły zastępowania, bez edycji
bazy i bez zmiany podpisanej treści.

### Scenariusz odbioru — obowiązkowy

1. Operator produkcji tworzy partię w GUI (jak w tygodniu 5); symulator
   zgłasza etapy 0 i 1.
2. Symulator zgłasza etap 2 z `qaPassed=true`. Polecenie czeka w
   `WAITING_FOR_QA`; publiczna historia nie pokazuje kandydata, a etap nie
   przesuwa partii. Bez approval nic nie trafia do łańcucha.
3. Operator QA (inny adres niż stacja) loguje się portfelem, otwiera kandydata,
   widzi raport, CID, hash i deadline, podpisuje `StageApproval`. Backend
   zapisuje approval, worker wysyła `completeStage` z dwoma podpisami,
   indexer potwierdza; `nextStage=3`.
4. Symulator zgłasza etap 3; partia jest ukończona (`nextStage=4`).
5. Publiczny paszport otwarty z QR lub numeru, bez portfela, pokazuje cztery
   wpisy, a dla każdego raportu: **zgodny** (hash z IPFS = hash z łańcucha),
   **niezgodny** albo **brak możliwości weryfikacji** (Kubo/gateway
   niedostępne, zły JSON, timeout). Odświeżenie nie gubi historii.
6. Negatywne ścieżki: brak podpisu operatora (czeka do deadline → `FAILED`),
   operator o adresie stacji lub bez roli QA (`403`), drugi operator przy
   ważnym approval (`409`), `qaPassed=false` (`StageRejected`, bez przesunięcia).
7. Wznowienie: po `FAILED` z minionym deadline ponowne zgłoszenie etapu
   z nowym raportem i nowym podpisem jest przyjęte; przed upływem warunku
   dostajemy `409 STAGE_ALREADY_PENDING` z `retryAllowedAfter`.

Pracujemy na Anvil/Kubo/PostgreSQL. Bez Amoy, Pinaty, fee-bump, nowego
runnera i unieważniania podpisów (DEC-09: wariant C bez nonce stacji).
Podpis `StageApproval` składa tylko portfel operatora; relayer nie ma jego klucza.
Restart workera, awarie Kubo/RPC, konkurencja i macierz reorg to tydzień 7;
w tym tygodniu wykonujemy tylko te przypadki, które są potrzebne do dowodu
dwóch kluczy i wznowienia.

## 2. Wejście i uzgodnienia

- [Podsumowanie W5](../week5/week5-summary.md): pion partia → etapy 0–1 → historia
  działa na realnym stosie bez GUI; odbiór w przeglądarce (W5-11) zależał od
  frontendu Kuby, który wszedł w PR #20. Jeśli odbiór w przeglądarce nie został
  zaliczony, Robert wykonuje go jako pierwszy krok W6-12, zanim zacznie
  odbiór etapu 2.
- Istnieją: chroniona lista i szczegóły kandydatów QA (W5-06), worker z
  `WAITING_FOR_QA`, `StageRejected`, publiczna historia z paginacją,
  `typedData.ts` z typem `StageApproval`, podpis `sign_stage_approval`
  w symulatorze i kontrakt z regułą dwóch kluczy. **Nie istnieje:**
  `POST /api/v1/qa/candidates/{commandId}/approval` (jest tylko w OpenAPI),
  przycisk podpisu w `QaPage.tsx` (jest szkielet), pobieranie raportu z IPFS
  w paszporcie, komendy approval/resume w symulatorze.
- Czas: historia i projekcje nie przechowują czasu zdarzenia. Adam dodaje
  `blockTimestamp` (potrzebny także do reguły zastępowania w W6-06).
  Numer migracji i właściciela zapisu uzgadniają Adam i Mikołaj przed pracą.
- Kuba i Mikołaj uzgadniają `QaApprovalRequest`/`CommandStatus` w
  `shared/schemas/openapi.yaml`; zmiana DTO oznacza aktualizację klienta TS
  i modeli Pythona w tym samym PR.
- CID w paszporcie pozostaje tekstem. Raport pobieramy z bramki tego samego
  origin i traktujemy jako dane, nigdy jako HTML (ryzyko opisane w
  `frontend/README.md`).
- Konta lokalne: stacja Anvil #1, QA Anvil #2, operator produkcji #3.
  Operator QA musi mieć adres różny od stacji (`SAME_STATION_AND_OPERATOR`).

Jeśli wejście nie jest gotowe, właściciel domyka je przed odbiorem zadania
zależnego. Nieprzeprowadzone testy i przeglądy pozostają jawnie otwarte.

## 3. Kroki i zadania

Ścieżki względem repozytorium. W6-xx to przyrosty zadań Txxx.

### P6.1 — Adam: historia publiczna i wygasanie

**Wymagania:** REQ-005, REQ-006, REQ-008, REQ-010, REQ-012, REQ-014.
**Przegląd:** Mikołaj dla Javy/SQL, Robert dla scenariuszy.

- [x] W6-01 [P] [Plan:6.1] T024 (pozostała część): dodać `blockTimestamp` do kanonicznych zdarzeń i projekcji etapów oraz do `GET /api/v1/batches/{batchId}/history` według zmienionego OpenAPI. Zachować kolejność `(blockNumber, transactionIndex, logIndex)`, reorg i kursor; nowa migracja uzgodniona z Mikołajem, istniejących nie przepisywać. Testy: poprawny czas, odtworzenie po `rewind`, brak zmiany kolejności stron. (Zrealizowane na gałęzi `adam-week-6`, migracja `V9`.)
- [x] W6-02 [Plan:6.1] T024 (domknięcie): uzupełnić publiczny odczyt dla paszportu: wpisy `COMPLETED` i `REJECTED` (także wielokrotne odrzucenia i późniejsze ukończenie tego samego etapu), adres stacji i `qaOperator` ukończonego etapu 2, podsumowanie partii (`nextStage`, ukończona po etapie 3), wyszukiwanie po numerze. Wyłącznie dane kanoniczne: żadnych commands, certyfikatów, podpisów, approvali ani kandydatów `WAITING_FOR_QA`. Testy prywatności (brak pól wewnętrznych), kolejności, pustej i wielostronicowej historii oraz izolacji deploymentu. (Zrealizowane na gałęzi `adam-week-6`; wspólny odbiór z UI w W6-12.)
- [x] W6-03 [Plan:7.1] T026/T019: test wygaśnięcia: transakcja z podpisem po `deadline` rewertuje w kontrakcie i na Anvilu (`evm_setNextBlockTimestamp`); indexer nie tworzy projekcji ani ukończenia dla nieudanej próby. Sprawdzić, że ponowne zgłoszenie tego samego etapu po `StageRejected` lub po wygaśnięciu daje kanoniczną, poprawną historię (odrzucenie, potem ukończenie) i że `rewind` cofa tylko cofnięty zapis. (Zrealizowane na gałęzi `adam-week-6` w `SupplyChain.t.sol`, `ChainEventStoreIT` i `ChainEventIndexerAnvilIT`.)

### P6.2 — Mikołaj: approval QA, worker i reguła zastępowania

**Wymagania:** REQ-004, REQ-005, REQ-006, REQ-009, REQ-012, REQ-013, REQ-014.
**Przegląd:** Adam dla transakcji/persistence, Kuba dla kontraktu API, Robert dla scenariuszy.

- [ ] W6-04 [Plan:5.1] T021: zaimplementować `POST /api/v1/qa/candidates/{commandId}/approval` według OpenAPI: weryfikacja EIP-712 `StageApproval` (domena, `batchId`, `stageId`, `reportHash`, `approvalDeadline`), zgodność adresu z sesją, **aktualna** `QA_INSPECTOR_ROLE` z łańcucha, adres inny niż stacja, niewygasły deadline i okno `maxDeadlineWindow`. Zapis w `qa_approvals`; polecenie `WAITING_FOR_QA → READY_TO_SUBMIT`. Idempotentne `200` dla tego samego operatora, `409 APPROVAL_CONFLICT`/`NOT_WAITING_FOR_QA`, `410 CANDIDATE_EXPIRED`, `403` bez ujawniania podpisów. Testy: poprawny approval, zły podpis, zły deadline, brak roli, ten sam adres co stacja, konkurencyjny drugi operator, wygasły kandydat.
- [ ] W6-05 [Plan:4.1/5.1] T018: worker po approval: wysłać `completeStage` z podpisem stacji i `StageApproval`, sprawdzić preflight (rola QA, deadline, kolejność) i nie rezerwować nonce w `WAITING_FOR_QA`. Po upływie deadline bez approval: `FAILED` z jawnym powodem. Restart po zapisie approval i po zapisie signed tx nie może wysłać drugiej operacji; sukces dopiero po kanonicznym zdarzeniu z indexera, a etap 3 działa bez approval.
- [ ] W6-06 [Plan:7.1] T026: zaimplementować [regułę zastępowania](../../../rules/corrections.md): identyczny digest → to samo `commandId`; aktywne polecenie → `409 STAGE_ALREADY_PENDING` z `retryAllowedAfter`; `CONFIRMED/ACCEPTED` → `409`; `CONFIRMED/REJECTED` → nowe zgłoszenie od razu; `FAILED` → dozwolone dopiero, gdy potwierdzony blok ma `timestamp` większy od starego `deadline` i brak nierozstrzygniętych prób (korzysta z W6-01). Stare polecenie, approval i próby zostają do audytu; nie zmieniać podpisów w miejscu ani starej idempotencji. Testy: każda gałąź macierzy, wyścig dwóch zgłoszeń, niepotwierdzony blok.

### P6.3 — Kuba: panel QA z podpisem i pełny paszport

**Wymagania:** REQ-003, REQ-005, REQ-007, REQ-008, REQ-009, REQ-010, REQ-012, REQ-014.
**Przegląd:** Robert dla UX, Mikołaj dla API, Adam dla odczytu historii.

- [ ] W6-07 [P] [Plan:5.1] T023: zaimplementować `QaPage.tsx`: chroniona lista i szczegóły kandydatów (loading, pusto, błąd, stale), raport z CID/hash/deadline, `signTypedData` dla `StageApproval` przez `typedData.ts` i `lib/blockchain/contract.ts`, wywołanie `POST approval` i polling statusu do `CONFIRMED`. Sprawdzać sieć (chain 31337, adres kontraktu), różny adres operatora i stacji, odrzucenie przez portfel, niezgodny adres sesji, wygasły kandydat i `409/410/403`; nie pokazywać podpisów stacji. Testy komponentów z podstawionym portfelem oraz test wektora zgodny z `signatureVector.test.ts`.
- [ ] W6-08 [Plan:6.1] T025: weryfikacja integralności w `PassportPage`: pobrać raport po CID z bramki `/ipfs`, policzyć JCS + Keccak-256 (`reportIntegrity.ts`), porównać z `reportHash` z łańcucha oraz sprawdzić `batchId = keccak256(numer)` i zgodność ze zdarzeniem. Trzy jawne wyniki: **zgodny**, **niezgodny**, **brak możliwości weryfikacji** (timeout, błąd bramki, nie-JSON, zbyt duży raport) — nigdy sukces bez porównania. Raport jako tekst/JSON, bez linku do bramki i bez HTML. Testy: zgodny, zmieniony bajt, timeout, zły JSON, CID v0/v1.
- [ ] W6-09 [Plan:6.1] T025: domknąć paszport: oś czasu z etapami `COMPLETED` i `REJECTED` (także kilka prób), czas bloku z W6-01, stacja i operator QA z W6-02, stany `stale`/pusty/404, kod QR przez `BatchQrCode` i skaner, układ mobilny. Sprawdzić QR i HTTPS na telefonie (jeszcze niesprawdzone w W4-09) i zapisać wynik lub blokadę. W operatorze pokazać `FAILED` z `retryAllowedAfter` i komunikat dla `STAGE_ALREADY_PENDING`.

### P6.4 — Robert: scenariusze, wznowienie i odbiór

**Wymagania:** REQ-004..008, REQ-011..014.
**Przegląd:** Adam i Mikołaj dla chain/API, Kuba dla UI i instrukcji.

- [ ] W6-10 [P] [Plan:4.1/7.1] T020/T026: rozszerzyć symulator: komenda `approve` (podpis `StageApproval` kluczem QA, `POST approval`), scenariusze pełnej partii `0..3` z dwoma kluczami oraz negatywne: brak approval do deadline, ten sam adres co stacja, brak roli QA, dwóch operatorów, `qaPassed=false`. Komenda `resume`: ponowne zgłoszenie etapu z nowym raportem i podpisem po `FAILED`/`REJECTED` według reguły zastępowania (stary podpis nie jest edytowany). Zachować walidację pełnych scenariuszy i `--dry-run`/accept-only jako odrębne tryby, nie dowód E2E.
- [ ] W6-11 [Plan:7.1] T027 (start): dodać testy dwóch podpisów i wznowienia w `backend/src/test/`, `simulator/tests/`, `frontend/tests/` i `contracts/test/` we współpracy z autorami: brak podpisu, zły operator, konflikt approval, wygasły kandydat, wznowienie po deadline, `REJECTED` → nowy raport, reorg zdarzenia z etapu 2 (snapshot/revert Anvila z Adamem). Wyniki w `docs/guides/testing.md`. Restart workera, niedostępne Kubo/RPC i konkurencję zostawić na tydzień 7.
- [ ] W6-12 [Plan:8.1] T030 (przygotowanie): jeśli odbiór w przeglądarce z W5-11 jest otwarty, wykonać go najpierw. Następnie przeprowadzić scenariusz z sekcji 1 w przeglądarce na Anvil/Kubo/PostgreSQL z symulatorem i portfelem QA, bez ręcznych zmian DB i `cast` zamiast workera. Zaktualizować `docs/planning/weekly/week5/demo-runbook.md` albo utworzyć `week6/demo-runbook.md` (kroki z etapem 2, konta QA, komendy `approve`/`resume`, bezpieczne zatrzymanie, ostrzeżenia przed resetem; sprawdzone platformy podać faktycznie). Po odbiorze utworzyć `docs/planning/weekly/week6/week6-summary.md`; nie wpisywać nieprzeprowadzonych testów jako zaliczonych.

## 4. Podział na dni

| Dzień | Adam | Mikołaj | Kuba | Robert |
|---|---|---|---|---|
| Poniedziałek | W6-01: migracja i `blockTimestamp` (uzgodnienie z Mikołajem) | W6-04: kontrakt API approval i weryfikacja podpisu | W6-07: lista, szczegóły i podpis na fixture'ach | W6-10: `approve` i scenariusz `0..3` |
| Wtorek | W6-01/W6-02: czas i DTO paszportu | W6-04: role, wyścig i statusy | W6-07: podpis na API, błędy portfela | W6-10: scenariusze negatywne |
| Środa | W6-02: prywatność i testy | W6-05: worker po approval, preflight | W6-08: pobieranie raportu i hash | W6-10/W6-11: `resume`, testy dwóch podpisów |
| Czwartek | W6-03: wygaśnięcie i reorg | W6-06: reguła zastępowania | W6-08/W6-09: wyniki integralności, oś czasu | W6-11: testy i reorg etapu 2 |
| Piątek | przegląd historii i ról | przegląd approval/worker; stabilizacja | W6-09: QR, mobile, integracja | W6-12: odbiór w przeglądarce, runbook i raport |

## 5. Zależności i granice plików

| Zadanie | Bezpośrednie zależności |
|---|---|
| W6-01 | W5-01/W5-02; migracja uzgodniona z W6-06 |
| W6-02 | W6-01 (czas), W5-02; odbiór rzeczywisty po W6-05 |
| W6-03 | kontrakt T012, W5-01; test ponownego zgłoszenia wymaga W6-06 |
| W6-04 | W5-06, W5-05; OpenAPI uzgodnione z W6-07 |
| W6-05 | W6-04, W5-05 |
| W6-06 | W5-05, W6-01 (czas bloku) |
| W6-07 | W5-06, W6-04 (do odbioru na prawdziwym API), `typedData.ts` |
| W6-08 | W5-09; dane kanoniczne z W6-02 |
| W6-09 | W6-01, W6-02, W6-08; `FAILED/retryAllowedAfter` z W6-06 |
| W6-10 | W5-10; `approve` wymaga W6-04, `resume` W6-06 |
| W6-11 | W6-04..W6-06, W6-07; reorg z W6-03 |
| W6-12 | W6-02..W6-11; braki wpisać jako otwarte |

Adam prowadzi indexer, projekcje i odczyt publiczny; Mikołaj approval, worker
i regułę zastępowania. Kuba prowadzi UI, Robert symulator, testy zespołowe
i odbiór. Nie tworzymy równoległych implementacji tych samych adapterów.
Zmiany DTO/OpenAPI uzgadniają Mikołaj i Kuba; numer migracji — Adam i Mikołaj.

## 6. Kryteria odbioru

1. Pozytywny etap 2 bez approval czeka w `WAITING_FOR_QA`, nie zużywa nonce, nie
   przesuwa partii i nie jest widoczny publicznie; po wygaśnięciu kończy się
   `FAILED` z powodem.
2. Approval operatora z inną tożsamością niż stacja i aktualną rolą QA, podpisany
   w GUI, doprowadza do `completeStage` z dwoma podpisami, potwierdzenia przez
   indexer i `nextStage=3`. Zły adres, brak roli, zły podpis i drugi operator
   są odrzucone odpowiednio `403`/`409`; `410` dla wygasłego kandydata.
3. Partia `0..3` jest ukończona (`nextStage=4`); paszport otwarty bez portfela
   pokazuje wszystkie wpisy z czasem bloku, CID, hashami, stacją i operatorem QA.
4. Każdy raport w paszporcie ma jawny wynik: zgodny, niezgodny lub brak
   możliwości weryfikacji. Zmieniony raport/hash daje „niezgodny”, awaria Kubo
   „brak możliwości weryfikacji”; nic nie daje domyślnego sukcesu.
5. `qaPassed=false` zapisuje `StageRejected` bez przesunięcia partii i jest
   widoczne w paszporcie; ponowne zgłoszenie etapu jest od razu dozwolone.
6. Wznowienie po `FAILED` jest dozwolone wyłącznie po minięciu starego deadline
   w potwierdzonym bloku; wcześniej `409 STAGE_ALREADY_PENDING` z
   `retryAllowedAfter`. Stare polecenie i podpis zostają w audycie.
7. Autorzy uruchamiają testy modułów, build/type-check i `pytest`; wyniki oraz
   przypadki niewykonane zapisane w `docs/guides/testing.md` i podsumowaniu.
   Restart, awarie i pełna macierz reorg to jawnie otwarte zadania tygodnia 7.

## 7. Requirement Mapping

| REQ ID | Zadania | Dowód lub dalszy odbiór |
|---|---|---|
| REQ-003 | W6-08, W6-09 | JCS/hash/CID i `batchId` weryfikowane w paszporcie |
| REQ-004 | W6-04, W6-05, W6-10 | podpisy, deadline i rejestr stacji |
| REQ-005 | W6-03..W6-05, W6-10/W6-12 | kolejność etapów i kontrola dwóch kluczy |
| REQ-006 | W6-03, W6-05, W6-06 | idempotencja, trwałe próby, brak podwójnego wysłania |
| REQ-007 | W6-08, W6-12 | raport z Kubo zgodny z hashem w łańcuchu |
| REQ-008 | W6-01..W6-03, W6-09 | kanoniczna historia, odrzucenia, czas bloku, reorg |
| REQ-009 | W6-04, W6-07 | operator QA podpisuje własnym kluczem |
| REQ-010 | W6-02, W6-08, W6-09 | publiczny paszport, QR, wyniki weryfikacji |
| REQ-011 | W6-10, W6-11 | scenariusze z rzeczywistym potwierdzeniem |
| REQ-012 | W6-03, W6-05, W6-06, W6-11 | odzysk, wygasanie, reorg etapu 2; restart w tyg. 7 |
| REQ-013 | W6-04, W6-05 | role, rejestr stacji, preflight |
| REQ-014 | W6-04..W6-07, W6-10/W6-12 | brak ukończenia kontroli bez drugiego klucza |

## 8. Ryzyka, cięcia zakresu i przekazanie do tygodnia 7

Ścieżka krytyczna: migracja czasu → `POST approval` → worker po approval →
podpis w GUI → indexer → paszport z weryfikacją → odbiór. Reguła zastępowania
(W6-06) jest potrzebna do wznowienia, ale nie blokuje ścieżki dwóch kluczy.

Zakres minimalny odbioru: approval (W6-04/W6-05), podpis w GUI (W6-07),
weryfikacja integralności (W6-08) i test braku drugiego klucza. Jeśli czasu
zabraknie, tniemy w tej kolejności, zawsze jawnie wpisując brak:

1. test QR/HTTPS na telefonie (W6-09) — odnotować jako niesprawdzony;
2. widok `retryAllowedAfter` w operatorze i kilka prób w osi czasu (W6-09);
3. komenda `resume` w symulatorze i część testów W6-11 — przechodzą na tydzień 7;
4. test reorg etapu 2 (W6-11) — przechodzi do macierzy reorg tygodnia 7.

Do tygodnia 7 przekazujemy wyniki, otwarte luki oraz zadania: restart workera
po każdym kroku (po CID, po approval, po wysłaniu), niedostępne Kubo/RPC,
konkurencję i pełną macierz reorg. Dodatkowe demo Amoy (T029) pozostaje w tygodniu 9.
