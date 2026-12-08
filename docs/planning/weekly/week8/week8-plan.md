# Plan tygodnia 8 — logistyka wieloprzystankowa (`DELIVERY`) i wielopoziomowa genealogia komponentów (e-bike → bateria → części/śrubki)

**Data planu:** 2026-12-08. **Status:** plan do wykonania, nie raport wyników.
Podstawa: [plan projektu](../../plan.md), [podział zadań](../../team-split.md),
[plan tygodnia 7](../week7/week7-plan.md),
[DEC-18](../../../decisions/decisions.md),
[scenariusz e-bike](../../../project/product-scenario.md),
[schemat e-bike od śrubki do sklepu + EU DPP](../../../project/ebike-dpp-scenario.md),
[protokół](../../../architecture/protocol.md) i
[wariant 1 / DEC-17](../../../decisions/local-blockchain-scope.md).

**Nowy zakres rozszerzający MVP (DEC-18, 2026-12-08).** Po domknięciu odporności
i lokalnego odbioru MVP w tygodniu 7 wykorzystujemy jeden z dwóch wygospodarowanych
tygodni zapasu na dwa kluczowe rozszerzenia biznesowe:
1. **Etap 4 (`DELIVERY`) i transport międzyfabryczny (`IN_TRANSIT`)** — śledzenie
   kolejnych checkpointów logistycznych zarówno **pomiędzy etapami produkcji w
   różnych fabrykach** (np. część/bateria po etapie 0 w Fabryce A w Chinach jedzie
   na etap 1 do Fabryki B w Polsce), jak i na etapie dostawy końcowej
   (`Fabryka → Port w UE → Magazyn w Polsce → Sklep`) aż do finalnego `DELIVERED`
   zamykającego partię.
2. **Wielopoziomowa genealogia dowolnej liczby komponentów on-chain (`componentBatchIds` + `linkBatchComponents`)** —
   tworzenie i śledzenie dowolnego rodzaju części (od baterii, silnika czy ramy aż po
   drobne elementy jak **śrubki** — elastyczny kod `productType`, bez sztywnego enuma)
   oraz powiązanie **dowolnej liczby** partii komponentów z produktem nadrzędnym
   (także wielopoziomowo, np. `e-bike → bateria → śrubki/ogniwa` oraz
   `e-bike → rama, silnik, śrubki`, wiele-do-wielu), aby w publicznym paszporcie GUI
   dało się rekurencyjnie wyklikać przebieg każdej części.

Kolejne tygodnie przesuwają się odpowiednio: próba lokalnego demo i dodatkowe demo
kontraktu Amoy (`T029`) wracają na **tydzień 9**, bufor poprawek to **tydzień 10**,
demonstracja i dokumentacja końcowa (`T030`) to **tydzień 11**, a **tydzień 12**
pozostaje rezerwą terminową.

## Plany osobiste

- [Adam — kontrakt (etap 4 + przyrostowe linkowanie komponentów), ABI, indexer i paginowane API](plans/adam-plan.md)
- [Mikołaj — OpenAPI, profil `DELIVERY`, API tworzenia/dopinania części i worker](plans/mikolaj-plan.md)
- [Kuba — oś czasu dostawy i rekurencyjna nawigacja po dowolnej liczbie części w paszporcie GUI](plans/kuba-plan.md)
- [Robert — symulacja wieloczęściowa (śrubki + bateria + rama → e-bike), trasa Chiny → Port UE → Polska → Sklep i odbiór](plans/robert-plan.md)

Plany osobiste rozwijają ten sam podział W8-01..W8-12. Przy zmianie zakresu
aktualizujemy plan wspólny i plan właściwej osoby.

## 1. Cel i granice

**Cel:** w publicznym paszporcie (bez portfela) odbiorca otwiera partię e-bike'a,
widzi jej pełną produkcję `0..3` (w tym kontrolę jakości z dwoma kluczami),
ewentualne transfery międzyfabryczne oraz **kolejne przystanki trasy dostawy**
(`Fabryka w Chinach → Port w UE → Polska → Sklep`, z czasem bloku i weryfikacją
hashu raportu z IPFS dla każdego checkpointu). Na tym samym ekranie widzi listę
wszystkich powiązanych części (dowolna liczba — np. bateria, rama, śrubki), klika
np. w **partię baterii**, przechodzi do jej paszportu, a stamtąd może zejść jeszcze
głębiej (np. do **partii śrubek/ogniw**) i dla każdej części obejrzeć jej pełną
historię produkcji i transportu.

### Scenariusz odbioru — obowiązkowy

1. **Partia drobnej części (np. śrubki `SCREWS`) i inne podzespoły (np. rama `FRAME`):**
   operator/symulator tworzy partię `SCREWS` (`B-2026-0001`) oraz partię `FRAME`
   (`B-2026-0002`), przeprowadza ich produkcję i dostawę do zakładów odbiorczych.
   Ta sama partia śrubek może zostać powiązana z wieloma partiami nadrzędnymi
   (relacja wiele-do-wielu).
2. **Partia baterii (`BATTERY`) złożona z komponentów + transfer międzyfabryczny:**
   operator tworzy partię baterii (`B-2026-0003`) powiązaną ze śrubkami
   (`componentBatchIds = [batchId(SCREWS)]`), symulator wykonuje etap 0 w Fabryce A,
   rejestruje checkpoint(y) transportu międzyfabrycznego `IN_TRANSIT`
   (np. `Fabryka A — Chiny → Fabryka B — Polska`), przeprowadza etapy `1..3`
   (z dwoma kluczami QA) oraz dostawę do zakładu montażu e-bike'ów (`DELIVERED`,
   partia baterii `completed=true`).
3. **Partia e-bike'a (`EBIKE`) powiązana z dowolną liczbą części:** operator tworzy
   partię e-bike'a (`B-2026-0004`) z początkowymi komponentami (`BATTERY`, `FRAME`),
   a następnie — zanim partia zostanie zamknięta — dopina kolejne części przez
   `linkBatchComponents` (np. partię `SCREWS`, pokazując brak twardego limitu na
   liczbę części mimo limitu gas w pojedynczej transakcji). Kontrakt weryfikuje, że
   każda partia komponentu istnieje i zapisuje powiązania on-chain (`BatchComponentLinked`).
4. **Produkcja i wieloprzystankowa dostawa e-bike'a:** symulator przechodzi etapy
   `0..3` (z dwoma kluczami QA na etapie 2), a następnie zgłasza serię podpisanych
   checkpointów etapu 4 (`DELIVERY`):
   - `Fabryka (Chiny)` — `IN_TRANSIT` (nie zamyka partii, `nextStage=4`);
   - `Port w UE (np. Rotterdam/Hamburg)` — `IN_TRANSIT`;
   - `Magazyn (Polska)` — `IN_TRANSIT`;
   - `Sklep docelowy (Polska)` — `DELIVERED` (`StageCompleted`, `completed=true`, `nextStage=null`).
5. **Rekurencyjna nawigacja w paszporcie GUI (bez portfela):** odbiorca otwiera
   paszport e-bike'a (`B-2026-0004`), widzi oś czasu produkcji i wszystkie 4 przystanki
   dostawy z lokalizacją, czasem bloku i statusem weryfikacji IPFS. W sekcji
   „Powiązane komponenty” (paginowanej i z filtrowaniem) klika baterię (`B-2026-0003`),
   ogląda jej pełną historię (w tym transfer międzyfabryczny), a następnie klika w
   jej komponent — śrubki (`B-2026-0001`), widząc ścieżkę powrotną (breadcrumbs:
   `E-Bike › Bateria › Śrubki`) oraz sekcję „Użyta w partiach” (wskazującą zarówno
   baterię, jak i e-bike'a).
6. **Przypadki negatywne:** próba powiązania nieistniejącego `componentBatchId`,
   powiązania partii z samą sobą, duplikatu `(parent, component)`, dopięcia
   komponentu po zamknięciu partii (`completed=true`) lub utworzenia cyklu w grafie
   DAG (np. `A → B → A`) jest odrzucana; finalne `DELIVERED` przed ukończeniem
   etapu 3 (`PACKAGING`) albo dowolny checkpoint transportu po `completed=true`
   rewertuje; reorg cofa tylko cofnięty checkpoint lub powiązanie.

**Zasady niezmienne (DEC-01..DEC-18):**
- Minimalny zapis on-chain: nazwy miast, przewoźnik i szczegóły transportu żyją
  w podpisanym raporcie JCS w IPFS; na łańcuchu zapisujemy wyłącznie `reportHash`,
  `ipfsCid`, `productType` i `componentBatchIds`.
- Dwa klucze na etapie 2 (`QUALITY_CONTROL`) i rejestr stacji (z `stageMask`
  obejmującym bit 4 dla etapu `DELIVERY`) pozostają egzekwowane on-chain.
- Wszystkie zmiany ABI (`shared/abi/SupplyChain.abi.json`), schematów
  (`shared/schemas/openapi.yaml`, `telemetry.schema.json`) i wspólnego wektora
  muszą być zsynchronizowane z Javą, TypeScriptem (`schema.gen.ts`) i Pythonem.

## 2. Wejście i uzgodnienia

- Wejście: zamknięty odbiór lokalny z [tygodnia 7](../week7/week7-plan.md).
- **Uzgodnienie poniedziałkowe (Adam + Mikołaj + Kuba + Robert):**
  1. Kontrakt `SupplyChain.sol`: `STAGE_COUNT = 5` (stageId `0..4`), `ALL_STAGES = 31`
     (`0x1f`), uniwersalne zdarzenie `TransitCheckpointRecorded` (dozwolone dla
     każdej nieukończonej partii — zarówno między fabrykami przy `nextStage < 4`,
     jak i na etapie 4 przed `DELIVERED`), elastyczny kod `productType`
     (`^[A-Z0-9_-]{2,32}$`, np. `EBIKE`, `BATTERY`, `FRAME`, `MOTOR`, `SCREWS`)
     w `BatchCreated` oraz **przyrostowe/paczkowane linkowanie** `linkBatchComponents(bytes32 batchId, bytes32[] calldata componentBatchIds)`
     (`RELAYER_ROLE`, dopóki `!batch.completed`, z limitem gas na jedną transakcję
     np. ≤ 50 pozycji i **bez twardego limitu łącznej liczby komponentów partii**)
     obok opcjonalnych początkowych `componentBatchIds` w `createBatch`. Zachować
     `createBatch(string)` dla kompatybilności lub jawnie ogłosić aktualizację ABI
     w `shared/abi/`.
  2. Podpis EIP-712 dla checkpointu dostawy: korzysta z `StageCompletion` dla
     `stageId = 4` (lub osobnego typu — uzgodnić w poniedziałek, aby nie rozbić
     istniejącego wektora dla etapów `0..3`!). Preferowane: `completeStage` dla
     `stageId = 4` z osobną funkcją `recordDeliveryCheckpoint(...)` weryfikującą
     ten sam podpis `StageCompletion` z `stageId = 4` albo dedykowany typ
     `DeliveryCheckpoint(batchId, reportHash, delivered, deadline)` (uzgodnić i
     dopisać do `shared/schemas/eip712.json` oraz `signature-vector.json`).
  3. Migracja `V10`: nowa tabela `batch_components`, kolumna `product_type` w
     `batch_projections` i `commands`, dopuszczenie `stage_id BETWEEN 0 AND 4` oraz
     `outcome IN ('COMPLETED', 'REJECTED', 'IN_TRANSIT')` w `stage_projections`.
     Nie przepisywać `V1`–`V9`.
  4. Profil `profileDeliveryV1` w `shared/schemas/telemetry.schema.json` (np.
     `location`, `country`, `checkpointType`, `carrier`, `delivered` — bez
     łamania profili `0..3`).

## 3. Kroki i zadania

Ścieżki względem repozytorium. W8-xx to przyrosty zadań T034–T037.

### P8.1 — Adam: kontrakt (`DELIVERY` + komponenty), ABI, indexer i publiczne API

**Wymagania:** REQ-001, REQ-002, REQ-004, REQ-005, REQ-008, REQ-010, REQ-012, REQ-013.
**Przegląd:** Mikołaj dla kontraktu/Javy/SQL, Robert dla scenariuszy i deployu.

- [ ] W8-01 [Plan:8.2] T034: rozszerzyć `contracts/src/SupplyChain.sol`, `contracts/test/SupplyChain.t.sol` i `contracts/script/deploy-local.sh`: `STAGE_COUNT = 5` (`stageId = 4` dla `DELIVERY`), rejestracja stacji z `stageMask = 31` (etapy `0..4`), uniwersalne checkpointy transportu (`IN_TRANSIT` → `TransitCheckpointRecorded`, dozwolone zarówno między etapami produkcji w różnych fabrykach, jak i na etapie 4 bez zamknięcia partii; finalne `DELIVERED` na etapie 4 → `StageCompleted`, `completed = true`), elastyczny `productType` oraz powiązanie on-chain **dowolnej liczby komponentów** (`componentBatchIds` w `createBatch` + przyrostowe `linkBatchComponents(batchId, componentBatchIds)` dla `!completed`, limit paczki na 1 tx np. ≤ 50 dla bezpieczeństwa gazu, bez limitu łącznego; zdarzenie `BatchComponentLinked`, walidacja istnienia/braku duplikatów/braku pętli na siebie). Wyeksportować nowe `shared/abi/SupplyChain.abi.json` i dodać testy Foundry (w tym fuzz/invariant i wiele paczek komponentów).
- [ ] W8-02 [Plan:8.2] T034/T024: dodać migrację `V10` (uzgodnioną z Mikołajem) oraz zaktualizować `ChainEventIndexer`, `JdbcChainEventStore` i `JdbcBatchHistoryRepository`: indeksowanie `TransitCheckpointRecorded`, `BatchComponentLinked` i `productType`; zapis w `batch_components` (graf DAG wiele-do-wielu) i `stage_projections` (`stage_id` `0..4`, `outcome = IN_TRANSIT | COMPLETED | REJECTED`); atomowy `rewind` cofający także checkpointy transportu i powiązania komponentów.
- [ ] W8-03 [Plan:8.2] T034/T024: rozszerzyć publiczne `GET /api/v1/batches/{batchId}`, `GET /api/v1/batch-numbers/{batchNumber}` i `GET /api/v1/batches/{batchId}/history` o `productType`, liczniki (`componentCount`, `usedInCount`) oraz wpisy `IN_TRANSIT`/`DELIVERY`, a także dodać **paginowane** endpointy `GET /api/v1/batches/{batchId}/components` i `GET /api/v1/batches/{batchId}/used-in` (z opcjonalnym filtrem `productType`, tak aby partia z dziesiątkami/setkami części nie rozpychała odpowiedzi). Testy jednostkowe i `*IT` (kolejność przystanków, paginacja dużej liczby części, reorg, prywatność).

### P8.2 — Mikołaj: schematy, API tworzenia/dopinania części, profil `DELIVERY` i worker

**Wymagania:** REQ-002, REQ-003, REQ-004, REQ-006, REQ-007, REQ-009, REQ-012.
**Przegląd:** Adam dla wywołań kontraktu i migracji, Kuba dla OpenAPI, Robert dla schematów.

- [ ] W8-04 [P] [Plan:8.2] T035: zaktualizować `shared/schemas/openapi.yaml` (i `telemetry.schema.json` / `eip712.json` z Robertem): `CreateBatchRequest` z opcjonalnym `productType` (dowolny zwalidowany kod `^[A-Z0-9_-]{2,32}$`, domyślnie `EBIKE`, np. `BATTERY`, `FRAME`, `MOTOR`, `SCREWS`) i `componentBatchIds`, nowy endpoint `POST /api/v1/batches/{batchId}/components` (`OPERATOR_ROLE`, idempotentny), paginowane `GET /batches/{batchId}/components` i `/used-in`, `BatchResponse` z `productType` i licznikami, `StageId` `0..4`, `StageCode` z `DELIVERY`, `HistoryEntry.outcome` z `IN_TRANSIT`, oraz profil `DELIVERY` w `ebike-v1.json` i `ProfileValidator`.
- [ ] W8-05 [Plan:8.2] T035: rozszerzyć `CreateBatchService`, `CreateBatchCallEncoder` i `RelayerWorker` o `productType` i `componentBatchIds` oraz dodać `LinkComponentsService` / `LinkComponentsCallEncoder` dla `POST /api/v1/batches/{batchId}/components` (walidacja istnienia komponentów, odrzucenie po `completed=true`, **ochrona przed cyklami w DAG** `A → B → A`, automatyczne paczkowanie do limitu tx, zachowanie idempotencji po `Idempotency-Key` i `request_hash`).
- [ ] W8-06 [Plan:8.2] T035: rozszerzyć `SubmitStageService`, enkodery wywołań i `RelayerWorker` o wielokrotne checkpointy transportu (`IN_TRANSIT`) — zarówno międzyfabryczne (między etapami `0..3` bez blokowania kolejnego etapu produkcji), jak i na etapie 4 (`DELIVERY`) przed finalnym `DELIVERED`, odrzucenie po zamknięciu partii (`409`), pinowanie raportu lokalizacji w Kubo i wysyłkę właściwej transakcji on-chain. Testy jednostkowe i `*IT`.

### P8.3 — Kuba: oś czasu dostawy i rekurencyjna genealogia dowolnej liczby części w GUI

**Wymagania:** REQ-003, REQ-007, REQ-008, REQ-009, REQ-010, REQ-012.
**Przegląd:** Robert dla UX, Mikołaj dla OpenAPI, Adam dla odczytu historii.

- [ ] W8-07 [P] [Plan:8.2] T036: zregenerować `frontend/src/lib/api/schema.gen.ts` z zaktualizowanego `openapi.yaml` i zaktualizować formularz tworzenia partii (`CreateBatchPanel.tsx`): pole `productType` z podpowiedziami (`EBIKE`, `BATTERY`, `FRAME`, `MOTOR`, `SCREWS`) i możliwością wpisania dowolnego kodu części, dynamiczna lista numerów/ID partii komponentów (dodawanie/usuwanie dowolnej liczby pozycji) oraz akcja dopinania kolejnych części do otwartej partii.
- [ ] W8-08 [Plan:8.2] T036: rozbudować `PassportPage.tsx`, `BatchTimeline.tsx` i `StageTimelineItem.tsx` o checkpointy transportu (`IN_TRANSIT`, w tym transfery międzyfabryczne) i etap 4 (`DELIVERY`): wyświetlanie całej trasy przystanek po przystanku (np. `Fabryka — Chiny → Port UE → Polska → Sklep`) z pobranego i zweryfikowanego kryptograficznie raportu IPFS (lokalizacja, kraj, typ checkpointu, przewoźnik, status `IN_TRANSIT` vs `DELIVERED`, czas bloku i wynik weryfikacji hashu).
- [ ] W8-09 [Plan:8.2] T036: dodać w `PassportPage.tsx` paginowaną i filtrowalną (po `productType` / numerze) sekcję **„Powiązane komponenty”** z **rekurencyjnym przejściem** na dowolną głębokość (np. `E-Bike → Bateria → Śrubki` oraz `E-Bike → Śrubki`), ścieżką nawigacji (**breadcrumbs**) i sekcją **„Użyta w partiach”** (wiele-do-wielu), działające bez portfela, z obsługą ładowania, błędów, `stale` i testami komponentów + `lint`/`test`/`build`.

### P8.4 — Robert: symulacja wieloczęściowa (śrubki + bateria + rama → e-bike), trasa dostawy i odbiór E2E

**Wymagania:** REQ-002..008, REQ-010, REQ-011, REQ-014.
**Przegląd:** Adam i Mikołaj dla chain/API, Kuba dla UI i instrukcji.

- [ ] W8-10 [P] [Plan:8.2] T037: zaktualizować modele, generatory i walidator w `simulator/`: obsługa dowolnego `productType`, `componentBatchIds` przy `create_batch` oraz przyrostowego `link_components`, profil etapu 4 (`DELIVERY`) z sekwencją przystanków (`IN_TRANSIT` × N → `DELIVERED`) i transportem międzyfabrycznym oraz aktualizacja wspólnych fixture'ów/wektora (`shared/fixtures/`), zachowując wszystkie dotychczasowe testy `0..3`.
- [ ] W8-11 [Plan:8.2] T037: dodać scenariusz i skrypt wieloczęściowy (np. `simulator/scenarios/ebike-full-genealogy-delivery.yaml` i `simulator/scripts/demo-full-supply-chain.sh`): tworzy i produkuje partię śrubek (`SCREWS`) i ramy (`FRAME`), partię baterii (`BATTERY` powiązaną ze śrubkami, z transferem międzyfabrycznym i dostawą), a następnie partię e-bike'a (`EBIKE`) powiązaną z baterią, ramą i (dopinane przyrostowo) śrubkami, przechodzącą `0..3` (z dwoma kluczami QA) i całą trasę `Chiny → Port UE → Polska → Sklep`.
- [ ] W8-12 [Plan:8.2] T037/T030: przeprowadzić pełny odbiór w przeglądarce na Anvil/Kubo/PostgreSQL: zweryfikować w paszporcie e-bike'a wszystkie przystanki trasy z weryfikacją hashu IPFS, przejść rekurencyjnie `E-Bike → Bateria → Śrubki` oraz `E-Bike → Rama`, sprawdzić „Użyta w partiach” na śrubkach; zaktualizować runbook oraz zapisać wyniki i otwarte punkty w `docs/planning/weekly/week8/week8-summary.md`.

## 4. Podział na dni

| Dzień | Adam | Mikołaj | Kuba | Robert |
|---|---|---|---|---|
| Poniedziałek | W8-01: uzgodnienie kontraktu, etap 4 + komponenty | W8-04: OpenAPI, `telemetry.schema.json`, profil `DELIVERY` | W8-07: uzgodnienie DTO i makieta trasy/komponentów | W8-10: modele `DELIVERY` i komponentów w symulatorze |
| Wtorek | W8-01: testy Foundry, eksport ABI, `deploy-local.sh` | W8-05: `CreateBatch` z `productType` i `componentBatchIds` | W8-07/W8-08: `schema.gen.ts` i oś czasu trasy dostawy | W8-10: generator przystanków Chiny → UE → PL → Sklep |
| Środa | W8-02: migracja `V10`, indexer i `rewind` | W8-06: `SubmitStage` i worker dla checkpointów `DELIVERY` | W8-08/W8-09: odczyt lokalizacji z IPFS i linki e-bike ↔ bateria | W8-11: scenariusz dwupartiowy bateria + e-bike |
| Czwartek | W8-03: API `components`/`usedInBatches` i testy `*IT` | W8-06: testy wielokrotnych checkpointów i blokady po `DELIVERED` | W8-09: testy komponentów, `lint`/`test`/`build` | W8-11: skrypt `demo-full-supply-chain.sh` |
| Piątek | przegląd kontraktu/API i odbiór reorgu | przegląd workera i stabilizacja | integracja GUI z realnym API | W8-12: odbiór w przeglądarce i `week8-summary.md` |

## 5. Zależności i granice plików

| Zadanie | Bezpośrednie zależności |
|---|---|
| W8-01 | W7-02 (zamknięte testy kontraktu); publikuje nowe ABI dla całego zespołu |
| W8-02 | W8-01; migracja `V10` uzgodniona z Mikołajem |
| W8-03 | W8-02, W8-04 |
| W8-04 | uzgodnienie z W8-01 (kontrakt) i W8-10 (schemat raportu) |
| W8-05 | W8-01 (ABI), W8-02 (`V10`), W8-04 |
| W8-06 | W8-01 (ABI), W8-04, W8-05 |
| W8-07 | W8-04 (OpenAPI) |
| W8-08 | W8-03, W8-07 |
| W8-09 | W8-03, W8-08 |
| W8-10 | W8-04 (schemat i OpenAPI) |
| W8-11 | W8-01..W8-06, W8-10 |
| W8-12 | W8-08, W8-09, W8-11 |

Adam prowadzi kontrakt `SupplyChain.sol`, ABI, migrację `V10`, indexer i publiczne API;
Mikołaj OpenAPI, `CreateBatch`, `SubmitStage`, walidator profilu `DELIVERY` i worker;
Kuba GUI tworzenia i paszportu (trasa + linki komponentów); Robert schematy symulatora,
scenariusz dwupartiowy i odbiór w przeglądarce.

## 6. Kryteria odbioru

1. Kontrakt `SupplyChain.sol` egzekwuje `STAGE_COUNT = 5` (`0..4`), wielokrotne
   checkpointy `IN_TRANSIT` (międzyfabryczne i na etapie 4) przed zamknięciem
   `DELIVERED`, blokadę kolejnych checkpointów po `DELIVERED`, elastyczny
   `productType` oraz on-chain `componentBatchIds` + przyrostowe `linkBatchComponents`
   bez twardego limitu liczby części; `forge fmt --check` i `forge test -vv`
   przechodzą w 100%.
2. Scenariusz wieloczęściowy przechodzi pełny cykl: `SCREWS` i `FRAME` → `BATTERY`
   (z transferem międzyfabrycznym) → `EBIKE` (powiązany z wieloma częściami, w tym
   dopinany przyrostowo, produkcja `0..3` z dwoma kluczami QA oraz trasa dostawy
   `Chiny → Port UE → Polska → Sklep`).
3. Publiczne API zwraca `productType`, liczniki komponentów, paginowane listy
   `/components` i `/used-in` (z filtrem `productType`) oraz wszystkie checkpointy
   `IN_TRANSIT` i `COMPLETED` w kolejności `(blockNumber, txIndex, logIndex)` z
   `blockTimestamp`, bez danych prywatnych; `rewind` po reorgu poprawnie cofa
   cofnięty checkpoint lub powiązanie.
4. W paszporcie GUI (bez portfela) widać całą trasę dostawy z lokalizacją
   zweryfikowaną kryptograficznie z IPFS (hash zgodny) oraz paginowaną listę
   komponentów umożliwiającą rekurencyjne przejście `E-Bike → Bateria → Śrubki`
   (z breadcrumbs i linkiem powrotnym w „Użyta w partiach”).
5. Wszystkie 4 joby CI (`contracts`, `backend`, `frontend`, `simulator`) są zielone,
   a wyniki odbioru zapisano w `docs/planning/weekly/week8/week8-summary.md`.

## 7. Requirement Mapping

| REQ ID | Zadania | Dowód lub dalszy odbiór |
|---|---|---|
| REQ-001 | W8-01 | zaktualizowany kontrakt, `stageMask=31`, powtarzalny lokalny deploy |
| REQ-002 | W8-01, W8-05, W8-07 | utworzenie partii z `productType` i `componentBatchIds` |
| REQ-003 | W8-04, W8-08, W8-10 | profil `DELIVERY`, JCS/hash i weryfikacja raportu lokalizacji w paszporcie |
| REQ-004 | W8-01, W8-06, W8-10 | podpisane checkpointy trasy, deadline i brak powtórzeń po `DELIVERED` |
| REQ-005 | W8-01, W8-06 | etap 4 dostępny dopiero po etapie 3; dwa klucze na etapie 2 bez zmian |
| REQ-006 | W8-05, W8-06 | trwałe polecenia i pojedynczy writer relayera dla checkpointów dostawy |
| REQ-007 | W8-06, W8-08 | raporty przystanków w Kubo i jawna weryfikacja CID/hash w paszporcie |
| REQ-008 | W8-02, W8-03, W8-08 | kanoniczna kolejność przystanków, `blockTimestamp`, `components` i reorg |
| REQ-009 | W8-07 | wybór typu produktu i powiązanie komponentu w panelu operatora |
| REQ-010 | W8-03, W8-08, W8-09 | publiczny paszport trasy dostawy i klikalna genealogia e-bike ↔ bateria |
| REQ-011 | W8-10, W8-11 | scenariusz dwupartiowy bateria + e-bike z wieloma przystankami |
| REQ-012 | W8-02, W8-06, W8-09 | reorg checkpointu, błędy brakującego komponentu i awarie IPFS |
| REQ-013 | W8-01, W8-06 | rejestr stacji z maską etapu 4 (`stageMask`) egzekwowany on-chain |
| REQ-014 | W8-11, W8-12 | pełny przebieg dwóch kluczy QA zachowany dla baterii i e-bike'a |

## 8. Ryzyka, cięcia zakresu i przekazanie do tygodnia 9

Ścieżka krytyczna: kontrakt + ABI (W8-01) → OpenAPI + `V10` (W8-04/W8-02) →
worker (W8-05/W8-06) → paszport GUI z trasą i linkiem do baterii (W8-08/W8-09) →
symulator dwupartiowy i odbiór (W8-11/W8-12).

Zakres minimalny tygodnia 8: etap 4 `DELIVERY` z wieloma przystankami
(`Chiny → Port UE → Polska → Sklep`), transport międzyfabryczny `IN_TRANSIT`,
on-chain wielopoziomowe powiązania dowolnej liczby części (`componentBatchIds` +
`linkBatchComponents`, np. `E-Bike → Bateria → Śrubki`), klikalne przejście w
paszporcie GUI oraz scenariusz symulatora. Jeśli czasu zabraknie, tniemy w tej
kolejności (z jawną adnotacją w `week8-summary.md`):

1. sekcja odwrotna `/used-in` („Użyta w partiach”) i breadcrumbs w GUI — zostawić paginowane przejście główne w dół drzewa (`E-Bike → Bateria → Śrubki`);
2. formularz wyboru/dopinania komponentów w GUI operatora (W8-07) — tworzenie i dopinanie części tymczasowo przez API/skrypt symulatora, pełny paszport w GUI bez zmian;
3. osobne stacje logistyczne z dedykowanym `stageMask = 16` — użyć stacji testowej ST-001 z `stageMask = 31` na pokazie, a rozdzielenie stacji logistycznej zostawić w testach kontraktu.

Do tygodnia 9 przekazujemy kompletny system (produkcja `0..3` + transport
międzyfabryczny i wieloprzystankowa dostawa `DELIVERY` + wielopoziomowa genealogia
dowolnej liczby części) gotowy do próby generalnej demo oraz dodatkowego
jednorazowego demo kontraktu na Polygon Amoy (`T029`).
Tydzień 10 to bufor poprawek, tydzień 11 finalna demonstracja i dokumentacja
(`T030`), a tydzień 12 pozostaje rezerwą terminową.
