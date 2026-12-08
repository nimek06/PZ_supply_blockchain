# Plan tygodnia 7 — odporność na restart, awarie i pełny odbiór lokalny

**Data planu:** 2026-12-08. **Status:** plan do wykonania, nie raport wyników.
Podstawa: [plan projektu](../../plan.md), [podział zadań](../../team-split.md),
[plan tygodnia 6](../week6/week6-plan.md),
[macierz testów](../../../guides/testing.md),
[reguły dwóch kluczy](../../../rules/quality-approval.md),
[poprawki i wznowienie](../../../rules/corrections.md),
[uprawnienia](../../../rules/access-control.md),
[protokół](../../../architecture/protocol.md) i
[wariant 1 / DEC-17](../../../decisions/local-blockchain-scope.md).

**Połączenie tygodni 7 i 8 (pierwotnych 8 i 9).** Ten plan łączy zakres
odporności na restart i awarie (dotychczasowy tydzień 7) z pełnym odbiorem
lokalnym i macierzą integracyjną (dotychczasowy tydzień 8). Kolejne tygodnie są
przesunięte o jeden wcześniej: próba lokalnego demo i dodatkowe demo samego
kontraktu Amoy (`T029`) to tydzień 8, bufor poprawek to tydzień 9, demonstracja
i dokumentacja końcowa (`T030`) to tydzień 10; tygodnie 11–12 stanowią rezerwę
terminową bez nowego zakresu. Podwójny zakres mieści się w jednym tygodniu
dzięki cięciom z sekcji 8.

## Plany osobiste

- [Adam — macierz reorgów, testy kontraktu i domknięcie CI](plans/adam-plan.md)
- [Mikołaj — odporność workera na restart/awarie, konkurencja, migracje i auth](plans/mikolaj-plan.md)
- [Kuba — prezentacja awarii w UI, testy E2E/paszportu i dostępność](plans/kuba-plan.md)
- [Robert — scenariusze awarii/konkurencji i pełna macierz integracyjna](plans/robert-plan.md)

Plany osobiste rozwijają ten sam podział W7-01..W7-12. Przy zmianie zakresu
aktualizujemy plan wspólny i plan właściwej osoby.

## 1. Cel i granice

**Cel:** zamknąć pełny lokalny odbiór MVP (`REQ-001..014`) na Anvil/Kubo/PostgreSQL
i udowodnić odporność systemu na realne awarie: restart procesu w dowolnym punkcie
przepływu, niedostępne Kubo lub RPC, równoległe zgłoszenia dwóch stacji, reorg
łańcucha (w tym etapu 2 z dwoma kluczami), naruszenia uprawnień/auth oraz błędne
lub zmodyfikowane raporty. Żadna awaria ani brak dowodu nie może być prezentowana
jako potwierdzenie.

### Scenariusz odbioru — obowiązkowy

1. **Restart workera między krokami:** zatrzymać backend (a) po pinowaniu CID,
   (b) po zapisie `StageApproval`, (c) po zapisie podpisanej transakcji przed/po
   `eth_sendRawTransaction`. Po restarcie polecenie kończy się dokładnie raz,
   z tym samym `txHash`/CID, bez duplikacji operacji i bez ręcznej edycji DB.
2. **Awarie usług zależnych:** przy zatrzymanym Kubo lub niedostępnym RPC backend
   zwraca jawny błąd (`503 DEPENDENCY_UNAVAILABLE` / retry z backoffem / `FAILED`),
   a UI pokazuje stan błędu lub `stale=true` zamiast pozornego sukcesu. Po powrocie
   usługi polecenie przechodzi dalej albo pozwala na bezpieczne wznowienie.
3. **Konkurencja:** dwie stacje zgłaszają etapy równolegle (osobne partie lub
   kolejne polecenia) — jeden writer/nonce relayera, brak kolizji nonce,
   jednoznaczne wyniki w bazie i on-chain.
4. **Reorg (Anvil `evm_snapshot`/`evm_revert`):** płytki i głęboki reorg cofa
   niekanoniczne zdarzenia i projekcje (w tym etap 2 z `qaOperator` oraz
   `StageRejected`), stary kursor zwraca `400 CURSOR_STALE`, a UI odświeża
   historię od początku bez pozostawiania cofniętego wpisu.
5. **Auth i uprawnienia:** wygasły token, token po `DELETE /auth/sessions/current`,
   idle timeout, powtórzony challenge SIWE, cudzy `commandId`, brak roli
   `OPERATOR_ROLE`/`QA_INSPECTOR_ROLE` oraz odebranie roli QA przed wykonaniem
   dają spójne `401`/`403` bez ujawniania podpisów i danych prywatnych.
6. **Pełna macierz z [testing.md](../../../guides/testing.md) (punkty 1–16):**
   przeprowadzona na realnym stosie lokalnym z przeglądarką, zweryfikowanym CI
   i wynikami zapisanymi w dokumentacji.

Pracujemy wyłącznie na Anvil/Kubo/PostgreSQL. Bez Amoy (`T029` w tygodniu 8),
Pinaty, fee-bump, PWA i nowego runnera. Jeśli któreś zadanie tygodnia 6
(np. `POST approval`, weryfikacja integralności w paszporcie lub odbiór w
przeglądarce) pozostaje otwarte, jego właściciel domyka je przed zaliczeniem
zależnego punktu macierzy.

## 2. Wejście i uzgodnienia

- Wejście z [planu tygodnia 6](../week6/week6-plan.md): pełna partia `0..3` z
  dwoma podpisami na etapie 2, `blockTimestamp` w historii (migracja `V9`),
  weryfikacja integralności raportu w paszporcie i reguła zastępowania (`T026`).
- Jeśli [podsumowanie tygodnia 6](../week6/week6-summary.md) nie zostało jeszcze
  utworzone lub zawiera otwarte punkty (np. brak odbioru GUI lub testu QR na
  telefonie), Robert i autorzy domykają je w pierwszej kolejności i odnotowują
  stan faktyczny.
- Wszystkie testy PostgreSQL w backendzie działają na realnym PostgreSQL 16
  (`TEST_DB_URL`), nigdy na H2. Testy reorgu i wygasania korzystają z lokalnego
  Anvila (`evm_snapshot`/`evm_revert`/`evm_setNextBlockTimestamp`).
- CI w `.github/workflows/ci.yml` nie wymaga dostępu do publicznego Amoy ani
  Pinaty; zmiany w `shared/schemas/openapi.yaml` nadal wymagają synchronizacji
  `frontend/src/lib/api/schema.gen.ts` w tym samym PR.
- Nie zmieniamy istniejących migracji `V1`–`V9`. Ewentualną kolejną migrację
  Adam i Mikołaj uzgadniają przed utworzeniem.

Jeśli wejście nie jest gotowe, właściciel domyka je przed odbiorem zadania
zależnego. Nieprzeprowadzone testy i przeglądy pozostają jawnie otwarte.

## 3. Kroki i zadania

Ścieżki względem repozytorium. W7-xx to przyrosty zadań Txxx.

### P7.1 — Adam: macierz reorgów, testy kontraktu i CI

**Wymagania:** REQ-001, REQ-004, REQ-005, REQ-008, REQ-012, REQ-013, REQ-014.
**Przegląd:** Mikołaj dla Javy/SQL, Robert dla scenariuszy i CI.

- [ ] W7-01 [P] [Plan:7.1] T019/T027: rozbudować macierz testów reorgu i poprawek reguł indexera (`ChainEventIndexerAnvilIT`, `ChainEventStoreIT`, `ChainEventIndexerTest`): płytki reorg pojedynczego etapu, reorg etapu 2 z dwoma podpisami (`qaOperator`), reorg zdarzenia `StageRejected`, głęboki reorg poza okno kotwic (ponowny skan od `deploymentBlock`) oraz wygaszanie kursora (`400 CURSOR_STALE`) i ponowne włączenie alternatywnej gałęzi.
- [ ] W7-02 [P] [Plan:3.1/7.1] T012/T027: domknąć testy odbioru kontraktu w `contracts/test/` (`SupplyChain.t.sol`, `SupplyChain.invariant.t.sol`, `SupplyChain.gas.t.sol`): fuzz/invariant dla kolejności etapów, ról (`OPERATOR_ROLE`, `QA_INSPECTOR_ROLE`, `RELAYER_ROLE`), rejestracji/odwołania/wygaśnięcia stacji oraz granic `deadline` i `maxDeadlineWindow`; potwierdzić `forge fmt --check`, `forge build` i `forge test -vv`.
- [ ] W7-03 [Plan:8.1] T028: domknąć i zweryfikować workflow CI w `.github/workflows/ci.yml` (zgodnie z `infrastructure/ci/README.md`): spójność wszystkich czterech jobów (`contracts`, `backend`, `frontend`, `simulator`), brak zależności od publicznego Amoy/Pinaty oraz dodanie (lub jawne udokumentowanie) integracyjnej bramki PostgreSQL/Anvil dla testów `*IT`.

### P7.2 — Mikołaj: odporność workera na restart/awarie, konkurencja, migracje i auth

**Wymagania:** REQ-002, REQ-004, REQ-005, REQ-006, REQ-007, REQ-012, REQ-013, REQ-014.
**Przegląd:** Adam dla transakcji/persistence, Kuba dla API, Robert dla scenariuszy.

- [ ] W7-04 [P] [Plan:4.1/7.1] T017/T018/T027: dodać testy i poprawki odporności `RelayerWorker` i `RelayerTransactionSender` na restart i awarie: restart po zapisie CID (`PINNING`→`READY_TO_SUBMIT`), po zapisie `StageApproval`, po zapisie podpisanej transakcji przed `eth_sendRawTransaction` oraz po timeoucie RPC (uzgodnienie istniejącego `txHash` i ponowna wysyłka tych samych bajtów, bez nowej operacji); niedostępne Kubo i RPC (backoff, limit retry, jawny `FAILED`).
- [ ] W7-05 [Plan:7.1] T014/T018/T027: dodać testy konkurencji i migracji na realnym PostgreSQL: dwa równoległe zgłoszenia stacji (jeden writer/nonce relayera, brak kolizji nonce, `FOR UPDATE SKIP LOCKED`), wyścig idempotencji i reguły zastępowania oraz czysta weryfikacja pełnego łańcucha migracji Flyway `V1..V9+` na pustej bazie i przy ponownym starcie (`FlywayMigrationIT`).
- [ ] W7-06 [Plan:2.1/7.1] T011/T027: domknąć macierz testów auth i uprawnień (`AuthServiceTest`, `RoleServiceTest`, testy kontrolerów i `*IT`): wygasły token, token po `DELETE /auth/sessions/current`, idle timeout 30 min, replay challenge SIWE, cudzy `commandId`, brak `OPERATOR_ROLE`/`QA_INSPECTOR_ROLE`, odebranie roli QA przed wykonaniem etapu 2 oraz spójne `Problem Details` bez wycieku szczegółów wewnętrznych.

### P7.3 — Kuba: prezentacja awarii w UI, testy E2E/paszportu i dostępność

**Wymagania:** REQ-008, REQ-009, REQ-010, REQ-012, REQ-014.
**Przegląd:** Robert dla UX/E2E, Mikołaj dla kontraktu błędów API.

- [ ] W7-07 [P] [Plan:5.1/7.1] T022/T023/T027: dopracować i przetestować prezentację awarii i stanów przejściowych w `frontend/src/features/`: `503 DEPENDENCY_UNAVAILABLE`, błąd sieci, `stale=true`, `FAILED` z `retryAllowedAfter`, `409 STAGE_ALREADY_PENDING`, `410 CANDIDATE_EXPIRED`, `400 CURSOR_STALE` (przycisk ponownego wczytania od początku), `401` (wylogowanie/wygaśnięcie sesji) oraz zmianę konta lub sieci w portfelu — nigdy pozorny sukces.
- [ ] W7-08 [Plan:6.1/7.1] T025/T027: domknąć testy UI i E2E paszportu oraz panelu operatora/QA (`frontend/tests/` i testy komponentów): pełna ścieżka partii `0..3` z dwoma kluczami, odrzucenie etapu, trzy jawne stany weryfikacji raportu (zgodny, niezgodny po podstawieniu złego JSON, brak możliwości weryfikacji przy awarii Kubo) oraz weryfikacja QR/HTTPS na telefonie (lub jawna udokumentowana blokada).
- [ ] W7-09 [Plan:5.1/6.1] T022/T023/T025: przegląd dostępności (accessibility: nawigacja klawiaturą, widoczny focus, etykiety i komunikaty walidacji, `role="status"`/`aria-live` dla pollingu i błędów, kontrast) i responsywności (mobile/tablet) na widokach wyszukiwania, operatora, QA i paszportu; `npm run lint`, `npm run test -- --run`, `npm run build`.

### P7.4 — Robert: scenariusze awarii/konkurencji i pełny odbiór lokalny

**Wymagania:** REQ-001..014.
**Przegląd:** Adam i Mikołaj dla chain/backend, Kuba dla UI i instrukcji.

- [ ] W7-10 [P] [Plan:7.1] T020/T027: dodać scenariusze i testy awarii oraz konkurencji w `simulator/`: dwie stacje równolegle (dwa klucze/certyfikaty), 10 ponowień identycznego żądania (jedno `commandId`, jeden event), odrzucenie wygasłego/odwołanego certyfikatu oraz obsługa niedostępnego Kubo/RPC i restartu backendu między krokami.
- [ ] W7-11 [Plan:7.1] T027: wykonać pełną macierz odbioru lokalnego (punkty 1–16 z `docs/guides/testing.md`) na realnym Anvil/Kubo/PostgreSQL i w przeglądarce: od utworzenia partii przez dwa klucze, wznowienie, restart workera (z Mikołajem), reorg (z Adamem), awarię Kubo i podstawienie złego raportu w paszporcie (z Kubą) aż po weryfikację `REQ-001..014`, bez ręcznej edycji DB.
- [ ] W7-12 [Plan:8.1] T030: zapisać faktyczne wyniki całej macierzy odbioru w `docs/guides/testing.md`, zaktualizować procedury uruchomienia/resetu i ograniczenia w `docs/guides/development.md` oraz utworzyć `docs/planning/weekly/week7/week7-summary.md` z jawną listą ewentualnych luk do zamknięcia przed próbą demo w tygodniu 8.

## 4. Podział na dni

| Dzień | Adam | Mikołaj | Kuba | Robert |
|---|---|---|---|---|
| Poniedziałek | W7-01: reorg etapu 2 i `StageRejected` | W7-04: restart po CID/approval/signed tx | W7-07: stany `503`/`stale`/`CURSOR_STALE` | W7-10: scenariusze konkurencji i 10x retry |
| Wtorek | W7-01: głęboki reorg i poprawki reguł | W7-04: awarie Kubo/RPC i timeout send | W7-07: `401`/zmiana konta, `FAILED`/`409`/`410` | W7-10: certyfikaty (revoke/expired) i awarie |
| Środa | W7-02: fuzz/invariant ról, stacji i deadline | W7-05: konkurencja nonce i migracje Flyway | W7-08: testy E2E paszportu i integralności | W7-11: macierz lokalna — restarty i konkurencja |
| Czwartek | W7-03: domknięcie i weryfikacja CI | W7-06: pełna macierz auth i uprawnień | W7-09: accessibility, mobile i QR/HTTPS | W7-11: macierz lokalna — reorg i paszport w UI |
| Piątek | przegląd CI/reorgu i odbiór P7.1 | przegląd restartów/auth i stabilizacja | poprawki UX/a11y po odbiorze | W7-12: zapis wyników w `testing.md` i `week7-summary.md` |

## 5. Zależności i granice plików

| Zadanie | Bezpośrednie zależności |
|---|---|
| W7-01 | W6-01..W6-03; reorg etapu 2 po gotowym W6-04/W6-05 |
| W7-02 | kontrakt T012 i W6-03 |
| W7-03 | istniejące `.github/workflows/ci.yml` oraz testy modułów |
| W7-04 | W6-04, W6-05 |
| W7-05 | W6-01 (migracja `V9`), W6-06 |
| W7-06 | W6-04, istniejący moduł auth T011 |
| W7-07 | W6-06, W6-07, W6-09 |
| W7-08 | W6-07, W6-08, W6-09 |
| W7-09 | W7-07, W7-08 |
| W7-10 | W6-10 |
| W7-11 | W7-01, W7-04..W7-10 |
| W7-12 | W7-03, W7-11; niewykonane punkty wpisać jawnie jako otwarte |

Adam prowadzi kontrakt, indexer, reorg i CI; Mikołaj worker, konkurencję,
migracje i auth; Kuba prezentację awarii, E2E UI i dostępność; Robert scenariusze
systemowe, macierz odbioru i raporty. Nie tworzymy równoległych implementacji
tych samych adapterów. Zmiany w `shared/` wymagają uzgodnienia z zespołem i
aktualizacji wygenerowanych typów w tym samym PR.

## 6. Kryteria odbioru

1. Restart backendu po pinowaniu CID, po zapisie approval i po zapisie signed tx
   nie gubi polecenia ani nie wysyła drugiej operacji; awaria Kubo lub RPC jest
   widoczna jawnie w API i UI i nigdy nie daje pozornego sukcesu.
2. Dwie równoległe stacje kończą się jednoznacznie bez kolizji nonce relayera;
   10 ponowień identycznego żądania zwraca to samo `commandId` i daje jeden event.
3. Płytki i głęboki reorg na Anvilu (`evm_snapshot`/`evm_revert`) usuwa cofnięte
   zdarzenia (w tym etap 2 i `StageRejected`), zwraca `400 CURSOR_STALE` dla
   nieaktualnego kursora, a UI poprawnie przeładowuje historię.
4. Wszystkie testy kontraktu (`forge test` + fuzz/invariant), migracje Flyway
   `V1..V9+` na czystym PostgreSQL oraz macierz auth/uprawnień (`401`/`403`)
   przechodzą bez błędów.
5. Paszport w przeglądarce jawnie odróżnia raport zgodny, niezgodny (podstawiony
   błędny JSON) i brak możliwości weryfikacji; kluczowe widoki są dostępne z
   klawiatury i responsywne.
6. Wszystkie joby CI (`.github/workflows/ci.yml`) są zielone bez publicznego
   Amoy i Pinaty; rzeczywiste wyniki punktów 1–16 z `docs/guides/testing.md`
   zapisano w `docs/guides/testing.md` oraz `docs/planning/weekly/week7/week7-summary.md`.

## 7. Requirement Mapping

| REQ ID | Zadania | Dowód lub dalszy odbiór |
|---|---|---|
| REQ-001 | W7-02, W7-03, W7-11 | role, powtarzalny lokalny deploy i zielone CI |
| REQ-002 | W7-05, W7-11 | idempotentne utworzenie partii pod obciążeniem i po restarcie |
| REQ-003 | W7-08, W7-11 | spójność JCS/hash i wykrywanie podstawionego JSON w paszporcie |
| REQ-004 | W7-02, W7-06, W7-10, W7-11 | fuzz deadline/podpisów, brak replay, weryfikacja na realnym stosie |
| REQ-005 | W7-01, W7-02, W7-04, W7-11 | kolejność etapów, reorg etapu 2 i brak przejścia bez approval |
| REQ-006 | W7-04, W7-05, W7-10, W7-11 | trwałe próby, jeden writer/nonce, brak kolizji i duplikatów po restarcie |
| REQ-007 | W7-04, W7-08, W7-11 | odporność na awarię Kubo i jawny wynik weryfikacji CID/hash |
| REQ-008 | W7-01, W7-07, W7-11 | macierz reorgów, `CURSOR_STALE`, `stale` i brak fałszywych potwierdzeń |
| REQ-009 | W7-06, W7-07, W7-09, W7-11 | auth/role, czytelne błędy, a11y i responsywność panelu operatora/QA |
| REQ-010 | W7-08, W7-09, W7-11 | pełny paszport bez portfela, QR/mobile i dostępność |
| REQ-011 | W7-10, W7-11 | scenariusze awarii, konkurencji i 10x retry w symulatorze |
| REQ-012 | W7-01, W7-04..W7-07, W7-11, W7-12 | restart, awarie, auth/logout/idle, reorg i udokumentowane procedury |
| REQ-013 | W7-02, W7-10, W7-11 | wygaśnięcie i odwołanie stacji blokują nowe zgłoszenia |
| REQ-014 | W7-01, W7-02, W7-06, W7-11 | odebranie roli QA i reorg etapu 2 nie pozwalają obejść dwóch kluczy |

## 8. Ryzyka, cięcia zakresu i przekazanie do tygodnia 8

Ścieżka krytyczna odbioru lokalnego: restart workera i konkurencja (W7-04/W7-05)
+ macierz reorgów (W7-01) → stany awarii w UI (W7-07) → pełna macierz lokalna
(W7-11) → zielone CI i raport (W7-03/W7-12).

Zakres minimalny tygodnia 7: dowód restartu workera bez podwójnej wysyłki,
test konkurencji bez kolizji nonce, reorg etapu 2, macierz auth/uprawnień,
wykrywanie złego raportu w paszporcie i zielone CI. Jeśli czasu zabraknie,
tniemy w tej kolejności (zawsze jawnie wpisując lukę do `week7-summary.md`):

1. część poprawek kosmetycznych accessibility/mobile (W7-09) — przechodzi do bufora w tygodniu 9;
2. automatyczne uruchamianie pełnych `*IT` z Docker/Anvil bezpośrednio w GitHub Actions (W7-03) — zostawić jako udokumentowaną bramkę lokalną i przenieść ewentualne dopięcie do tygodnia 9;
3. test QR/HTTPS na fizycznym telefonie (W7-08) — odnotować jako niesprawdzony lub zablokowany sieciowo;
4. głębsze warianty scenariusza równoległych awarii (W7-10) — przenieść do regresji w tygodniu 9.

Do tygodnia 8 przekazujemy odebrany lokalnie system gotowy do próby prezentacji
oraz wejście do dodatkowego jednorazowego demo kontraktu na Polygon Amoy (`T029`).
Tydzień 9 stanowi bufor poprawek, tydzień 10 finalną demonstrację i dokumentację
(`T030`), a tygodnie 11–12 rezerwę terminową.
