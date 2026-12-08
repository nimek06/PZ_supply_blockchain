# Plan tygodnia 8 — EU DPP, mapa trasy, genealogia od śrubki do e-bike'a i Instant Recall

**Data planu:** 2026-12-08. **Status:** plan do wykonania, nie raport wyników.
Podstawa: [plan projektu](../../plan.md), [podział zadań](../../team-split.md),
[plan tygodnia 7](../week7/week7-plan.md),
[DEC-18](../../../decisions/decisions.md),
[schemat e-bike od śrubki do sklepu + EU DPP](../../../project/ebike-dpp-scenario.md),
[protokół](../../../architecture/protocol.md) i
[wariant 1 / DEC-17](../../../decisions/local-blockchain-scope.md).

**Równy podział z tygodniem 7.** Ponieważ kontrakt `SupplyChain.sol` + ABI (`W7-02`),
OpenAPI + `profileDeliveryV1` (`W7-06`), `schema.gen.ts` (`W7-09`), widok/skrypt
**Live Tamper Demo** (`W7-08`/`W7-10`) oraz modele Python (`W7-11`) są gotowe po
tygodniu 7, w tygodniu 8 **wszyscy czterej członkowie zespołu startują równolegle
od poniedziałku** bez czekania na blokery. Wdrażamy kompletny pion biznesowy i
prezentacyjny:
1. **Logistyka wieloprzystankowa (`DELIVERY` + `IN_TRANSIT`) i interaktywna mapa trasy**
   (`Chiny → Port Rotterdam (UE) → Poznań → Sklep Warszawa` + transfery międzyfabryczne),
2. **Wielopoziomowa genealogia dowolnej liczby części** (`SCREWS`, `CELLS`, `FRAME`,
   `MOTOR` → `BATTERY` → `EBIKE`, bez twardego limitu części, paginacja i breadcrumbs),
3. **Cyfrowy Paszport Produktu (EU DPP)** — ESPR (UE) 2024/1781 + Battery Passport LMT
   (UE) 2023/1542 dla baterii (JCS w IPFS, weryfikacja hashu w przeglądarce),
4. **Instant Recall (akcja serwisowa)** — oznaczenie wadliwej partii komponentu (np. ogniw)
   jako `RECALLED` z automatyczną propagacją w górę drzewa (`Ogniwa → Bateria → E-Bike`)
   i czerwonym banerem ostrzegawczym w paszporcie klienta.

Kolejne tygodnie: próba generalna demo + dodatkowe demo kontraktu Amoy (`T029`) w
**tygodniu 9**, bufor poprawek w **tygodniu 10**, demonstracja i dokumentacja
końcowa (`T030`) w **tygodniu 11**, a **tydzień 12** pozostaje rezerwą terminową.

## Plany osobiste

- [Adam — migracja `V10`, indexer `DEC-18`, paginowane API genealogii i Instant Recall SQL](plans/adam-plan.md)
- [Mikołaj — `CreateBatch` (EU DPP + komponenty), `linkBatchComponents`, checkpointy i Instant Recall w workerze](plans/mikolaj-plan.md)
- [Kuba — karty EU DPP/LMT, interaktywna mapa trasy, rekurencyjna genealogia i baner Instant Recall](plans/kuba-plan.md)
- [Robert — pełna symulacja od śrubki do sklepu, demo Instant Recall + Live Tamper i odbiór E2E](plans/robert-plan.md)

Plany osobiste rozwijają ten sam podział W8-01..W8-12. Przy zmianie zakresu
aktualizujemy plan wspólny i plan właściwej osoby.

## 1. Cel i granice

**Cel:** doprowadzić system do pełnej wersji prezentacyjnej opisanej w
[ebike-dpp-scenario.md](../../../project/ebike-dpp-scenario.md): w publicznym
paszporcie (bez portfela) odbiorca widzi **EU Digital Product Passport**, **mapę
trasy dostawy** ze zweryfikowanymi przystankami IPFS, może **rekurencyjnie kliknąć
w każdą część** (`E-Bike → Bateria (EU Battery Passport LMT + transfer międzyfabryczny) → Śrubki`),
a w momencie ogłoszenia **akcji serwisowej (`RECALLED`)** na wadliwych ogniwach
natychmiast widzi czerwony alert w paszporcie swojego roweru (oraz potrafi w 30 s
udowodnić wykrycie fałszerstwa przez **Live Tamper Demo**).

### Scenariusz odbioru — obowiązkowy

1. **Pełne drzewo od śrubki do e-bike'a (`demo-full-supply-chain.sh`):**
   - Poziom 0: `SCREWS` (`B-2026-0001`), `CELLS` (`B-2026-0002`), `FRAME` (`B-2026-0003`), `MOTOR` (`B-2026-0004`).
   - Poziom 1: `BATTERY` (`B-2026-0005`, z `SCREWS` + `CELLS`, metadanymi EU Battery Passport LMT oraz transferem międzyfabrycznym `IN_TRANSIT` `CN → PL`).
   - Poziom 2: `EBIKE` (`B-2026-0006`, z `BATTERY` + `FRAME` + `MOTOR` + przyrostowo dopiętymi `SCREWS`, metadanymi ESPR, produkcją `0..3` z dwoma kluczami QA oraz 4 przystankami dostawy `Shenzhen → Rotterdam → Poznań → Warszawa` z `lat`/`lng`).
2. **Paszport GUI + Mapa + EU DPP:** bez portfela paszport e-bike'a wyświetla karty
   ESPR, zweryfikowany hash IPFS, interaktywną mapę 4 przystanków dostawy, a po
   kliknięciu baterii — kartę **EU Battery Passport LMT (2023/1542)** i linię transferu
   międzyfabrycznego. Breadcrumbs prowadzą `E-Bike › Bateria › Śrubki`, a na śrubkach
   sekcja „Użyta w partiach” pokazuje zarówno baterię, jak i e-bike'a.
3. **Instant Recall (akcja serwisowa):** operator/QA uruchamia `POST /batches/{id}/recall`
   na ogniwach `B-2026-0002`; endpoint `/impact` natychmiast zwraca `B-2026-0005`
   (Bateria) i `B-2026-0006` (E-Bike), a w paszporcie e-bike'a pojawia się czerwony
   baner ostrzegawczy z linkiem do wadliwych ogniw.
4. **Live Tamper Demo + Reorg:** podmiana 1 pola w raporcie lub `dppMetadata` daje
   `HASH MISMATCH` w przeglądarce; reorg na Anvilu poprawnie cofa checkpoint, powiązanie
   komponentu lub zdarzenie `BatchRecalled`.

## 2. Wejście i uzgodnienia

- Wejście z [tygodnia 7](../week7/week7-plan.md): zamrożony kontrakt `SupplyChain.sol`
  + `shared/abi/SupplyChain.abi.json` (`W7-02`), `shared/schemas/openapi.yaml` +
  `profileDeliveryV1` (`W7-06`), `frontend/src/lib/api/schema.gen.ts` (`W7-09`),
  widok i skrypt Live Tamper (`W7-08`/`W7-10`) oraz modele Python (`W7-11`).
- **Uzgodnienie poniedziałkowe (Adam + Mikołaj):** finalny DDL migracji `V10`
  (`batch_components`, `batch_recalls`, kolumny `product_type`, `dpp_metadata_hash`,
  `dpp_ipfs_cid`, rozszerzenie `stage_projections` o `stage_id 0..4` i `IN_TRANSIT`).
  Nie modyfikować `V1`–`V9`.

## 3. Kroki i zadania

Ścieżki względem repozytorium. W8-xx to przyrosty zadań T034–T037.

### P8.1 — Adam: migracja `V10`, indexer `DEC-18`, paginowane API i Instant Recall SQL

**Wymagania:** REQ-001, REQ-002, REQ-008, REQ-010, REQ-012.
**Przegląd:** Mikołaj dla Javy/SQL, Robert dla scenariuszy i reorgu.

- [ ] W8-01 [Plan:8.2] T034/T024: dodać migrację `V10` (uzgodnioną z Mikołajem) oraz rozszerzyć `ChainEventIndexer`, `JdbcChainEventStore` i `JdbcBatchHistoryRepository`: indeksowanie `TransitCheckpointRecorded`, `BatchComponentLinked`, `BatchRecalled`, `productType` i `dppMetadataHash`/`dppIpfsCid`; zapis w `batch_components` (DAG), `batch_recalls` i `stage_projections` (`0..4`, `IN_TRANSIT | COMPLETED | REJECTED`); atomowy `rewind` cofający checkpointy, powiązania i recalle.
- [ ] W8-02 [Plan:8.2] T034/T024: rozszerzyć publiczne `GET /api/v1/batches/{batchId}`, `/batch-numbers/{batchNumber}` i `/history` o `productType`, `dppMetadataHash`/`dppIpfsCid`, liczniki (`componentCount`, `usedInCount`), flagę `recalled` oraz wpisy `IN_TRANSIT`/`DELIVERY`; dodać **paginowane** `GET /api/v1/batches/{batchId}/components` i `/used-in` (z filtrem `productType`).
- [ ] W8-03 [Plan:8.2] T034: zaimplementować **Instant Recall / Impact Analysis API** (`GET /api/v1/batches/{batchId}/recall-status` i `GET /api/v1/batches/{batchId}/impact`): rekurencyjne zapytanie SQL (`WITH RECURSIVE` po `batch_components`) wyznaczające propagację akcji serwisowej w górę drzewa (np. `Ogniwa → Bateria → E-Bike`) wraz z ostatnim przystankiem dostawy; testy jednostkowe i `*IT` (reorg, paginacja, prywatność).

### P8.2 — Mikołaj: worker i usługi backendu dla EU DPP, komponentów, dostawy i Instant Recall

**Wymagania:** REQ-002, REQ-003, REQ-004, REQ-006, REQ-007, REQ-009, REQ-012.
**Przegląd:** Adam dla wywołań kontraktu i `V10`, Kuba dla API, Robert dla scenariuszy.

- [ ] W8-04 [Plan:8.2] T035: rozszerzyć `CreateBatchService`, `CreateBatchCallEncoder` i `RelayerWorker` o `productType`, pinowanie opcjonalnego `dppMetadata` (JCS) w Kubo i `componentBatchIds`, oraz dodać `LinkComponentsService` / `LinkComponentsCallEncoder` dla `POST /api/v1/batches/{batchId}/components` (walidacja istnienia, blokada po `completed=true`, ochrona przed cyklami DAG, paczkowanie ≤ 50/tx, idempotencja).
- [ ] W8-05 [Plan:8.2] T035: rozszerzyć `SubmitStageService`, enkodery i `RelayerWorker` o wielokrotne checkpointy transportu (`IN_TRANSIT` międzyfabryczne w trakcie `0..3` oraz na etapie 4 przed finalnym `DELIVERED`), odrzucenie po zamknięciu partii (`409`), pinowanie raportów `profileDeliveryV1` w Kubo i wysyłkę właściwej transakcji on-chain.
- [ ] W8-06 [Plan:8.2] T035: zaimplementować **Instant Recall w backendzie** (`RecallBatchService`, `RecallBatchCallEncoder` dla `POST /api/v1/batches/{batchId}/recall` — role `OPERATOR_ROLE`/`QA_INSPECTOR_ROLE`, pinowanie raportu powodu w Kubo, idempotentna wysyłka przez `RelayerWorker`) oraz testy jednostkowe i `*IT` (w tym `FlywayMigrationIT` dla `V1..V10`).

### P8.3 — Kuba: karty EU DPP/LMT, mapa trasy, rekurencyjna genealogia i baner Instant Recall

**Wymagania:** REQ-003, REQ-007, REQ-008, REQ-009, REQ-010, REQ-012.
**Przegląd:** Robert dla UX, Mikołaj dla OpenAPI, Adam dla odczytu historii/recallu.

- [ ] W8-07 [Plan:8.2] T036: rozbudować panel operatora (`CreateBatchPanel.tsx` + akcje na partii): dowolny `productType` z podpowiedziami (`EBIKE`, `BATTERY`, `FRAME`, `MOTOR`, `CELLS`, `SCREWS`), dynamiczna lista części i dopinanie do otwartej partii, opcjonalny JSON/szablon `dppMetadata` oraz dialog **akcji serwisowej (`Recall`)** z podglądem listy dotkniętych partii (`/impact`).
- [ ] W8-08 [Plan:8.2] T036: rozbudować `PassportPage.tsx` i `BatchTimeline.tsx` o **karty EU DPP (ESPR 2024/1781) i EU Battery Passport LMT (2023/1542)** z kryptograficzną weryfikacją hashu `dppMetadata` z IPFS oraz **interaktywną mapę trasy dostawy** (np. lekka mapa Leaflet/SVG rysująca przystanki `Chiny → Port UE → Polska → Sklep` i transfery międzyfabryczne na podstawie `lat`/`lng` ze zweryfikowanych raportów IPFS).
- [ ] W8-09 [Plan:8.2] T036: dodać w `PassportPage.tsx` paginowaną i filtrowalną sekcję **„Powiązane komponenty”** z rekurencyjnym przejściem (`E-Bike → Bateria → Śrubki`) i **breadcrumbs**, sekcję **„Użyta w partiach”** (`/used-in`) oraz wyraźny czerwony **baner Instant Recall** (gdy partia lub dowolny jej komponent podrzędny jest `RECALLED`); testy komponentów + zielone `lint`/`test`/`build`.

### P8.4 — Robert: pełna symulacja od śrubki do sklepu, demo Recall/Tamper i odbiór E2E

**Wymagania:** REQ-001..014.
**Przegląd:** Adam i Mikołaj dla chain/API, Kuba dla UI i instrukcji.

- [ ] W8-10 [Plan:8.2] T037: utworzyć scenariusz i skrypt **`demo-full-supply-chain.sh`** (`simulator/scenarios/ebike-full-genealogy-delivery.yaml`) realizujący [ebike-dpp-scenario.md](../../../project/ebike-dpp-scenario.md): `SCREWS`, `CELLS`, `FRAME`, `MOTOR` → `BATTERY` (EU Battery Passport LMT + transfer międzyfabryczny `CN → PL`) → `EBIKE` (ESPR + przyrostowo dopięte `SCREWS` + dwa klucze QA + 4 przystanki `Shenzhen → Rotterdam → Poznań → Warszawa` z `lat`/`lng`).
- [ ] W8-11 [Plan:8.2] T037: dodać scenariusz prezentacyjny **`demo-recall-and-tamper.sh`**: uruchamia akcję serwisową (`RECALLED`) na partii ogniw `B-2026-0002`, weryfikuje propagację `Ogniwa → Bateria → E-Bike` w `/impact` i paszporcie, oraz łączy z pokazem Live Tamper (`HASH MISMATCH`) na raporcie/EU DPP.
- [ ] W8-12 [Plan:8.2] T037/T030: przeprowadzić pełny odbiór E2E w przeglądarce na Anvil/Kubo/PostgreSQL (mapa trasy, EU DPP + LMT, rekurencyjne klikanie `E-Bike → Bateria → Śrubki`, baner Instant Recall, Live Tamper, domknięcie punktów 1–16 w `docs/guides/testing.md`), zaktualizować runbook oraz zapisać `docs/planning/weekly/week8/week8-summary.md`.

## 4. Podział na dni

| Dzień | Adam | Mikołaj | Kuba | Robert |
|---|---|---|---|---|
| Poniedziałek | W8-01: migracja `V10` (z Mikołajem) i indexer `DEC-18` | W8-04: `CreateBatch` (EU DPP + komponenty) i `POST /components` | W8-07: formularz dowolnych części i dialog `Recall` | W8-10: scenariusz YAML od śrubki do e-bike'a |
| Wtorek | W8-01: `rewind` po reorgu dla checkpointów/komponentów/recallu | W8-05: `SubmitStage` i worker dla `IN_TRANSIT`/`DELIVERED` | W8-08: karty EU DPP (ESPR) i Battery Passport LMT | W8-10: skrypt `demo-full-supply-chain.sh` na realnym stosie |
| Środa | W8-02: paginowane API `/components`, `/used-in`, EU DPP | W8-06: `POST /recall` w backendzie i workerze | W8-08: interaktywna mapa trasy dostawy (`lat`/`lng`) | W8-11: skrypt `demo-recall-and-tamper.sh` |
| Czwartek | W8-03: Instant Recall SQL (`WITH RECURSIVE`) i testy `*IT` | W8-06: testy `*IT` + `FlywayMigrationIT` `V1..V10` | W8-09: rekurencyjna genealogia, breadcrumbs, baner Recall + testy | W8-11/W8-12: `pytest` i wstępny odbiór w przeglądarce |
| Piątek | przegląd workera i odbiór reorgu/recallu | stabilizacja i przegląd API | integracja GUI i `lint`/`test`/`build` | W8-12: pełny odbiór E2E, `testing.md` i `week8-summary.md` |

## 5. Zależności i granice plików

| Zadanie | Bezpośrednie zależności |
|---|---|
| W8-01 | W7-02 (ABI), uzgodnienie DDL `V10` z Mikołajem |
| W8-02, W8-03 | W8-01, W7-06 (OpenAPI) |
| W8-04..W8-06 | W7-02 (ABI), W7-06 (OpenAPI), W8-01 (`V10`) |
| W8-07..W8-09 | W7-09 (`schema.gen.ts`); integracja na realnych danych z W8-02/W8-03/W8-06 |
| W8-10, W8-11 | W7-11 (modele Python), W8-01..W8-06 |
| W8-12 | W8-07..W8-11 |

## 6. Kryteria odbioru

1. Skrypt `demo-full-supply-chain.sh` tworzy i przeprowadza pełne 3-poziomowe drzewo
   `SCREWS`/`CELLS`/`FRAME`/`MOTOR` → `BATTERY` (transfer międzyfabryczny + LMT)
   → `EBIKE` (dopinane śrubki + dwa klucze QA + 4 przystanki `Chiny → Rotterdam → Poznań → Warszawa`).
2. W paszporcie GUI (bez portfela) widać karty **EU DPP (ESPR)**, zweryfikowany hash
   IPFS, **interaktywną mapę trasy**, a po kliknięciu baterii — **EU Battery Passport LMT**
   i przejście do śrubek z breadcrumbs i „Użyta w partiach”.
3. Skrypt `demo-recall-and-tamper.sh` ogłasza akcję serwisową na ogniwach `B-2026-0002`,
   `/impact` natychmiast wskazuje baterię i e-bike'a, paszport e-bike'a pokazuje czerwony
   baner **Instant Recall**, a podmiana raportu uruchamia alarm **Live Tamper (`HASH MISMATCH`)**.
4. Reorg na Anvilu atomowo cofa checkpointy, powiązania i `BatchRecalled`; wszystkie
   4 joby CI są zielone, a pełna macierz 1–16 i wyniki są zapisane w `docs/guides/testing.md`
   i `docs/planning/weekly/week8/week8-summary.md`.

## 7. Requirement Mapping

| REQ ID | Zadania | Dowód lub dalszy odbiór |
|---|---|---|
| REQ-001 | W8-01, W8-12 | indeksowanie i odbiór rozszerzonego kontraktu `DEC-18` |
| REQ-002 | W8-04, W8-07, W8-10 | tworzenie dowolnych części, EU DPP i przyrostowe dopinanie |
| REQ-003 | W8-04, W8-08, W8-11 | weryfikacja JCS/hash raportów trasy i `dppMetadata` + Live Tamper |
| REQ-004 | W8-05, W8-10 | podpisane checkpointy trasy i brak powtórzeń po `DELIVERED` |
| REQ-005 | W8-05, W8-10 | etap 4 po etapie 3; dwa klucze QA dla wszystkich partii |
| REQ-006 | W8-04..W8-06 | trwałe polecenia relayera dla komponentów, dostawy i recallu |
| REQ-007 | W8-04..W8-06, W8-08 | pinowanie raportów trasy, `dppMetadata` i powodu recallu w Kubo |
| REQ-008 | W8-01..W8-03, W8-08 | kolejność przystanków, paginowane `/components`, `WITH RECURSIVE` i reorg |
| REQ-009 | W8-07 | formularz dowolnych części i dialog akcji serwisowej (`Recall`) |
| REQ-010 | W8-02, W8-03, W8-08, W8-09 | publiczny paszport EU DPP, mapa trasy, rekurencyjna genealogia i baner Recall |
| REQ-011 | W8-10, W8-11 | pełna symulacja od śrubki do sklepu + demo Recall & Tamper |
| REQ-012 | W8-01, W8-06, W8-09, W8-12 | reorg, brak cykli DAG, awarie IPFS i pełny raport odbioru |
| REQ-013 | W8-05, W8-10 | `stageMask = 31` egzekwowane dla stacji produkcyjnych i logistycznych |
| REQ-014 | W8-10, W8-12 | dwa klucze QA zweryfikowane w całym drzewie produktu |

## 8. Ryzyka, cięcia zakresu i przekazanie do tygodnia 9

Zakres minimalny tygodnia 8: wieloprzystankowa dostawa + mapa trasy, genealogia
`E-Bike → Bateria → Śrubki`, karty EU DPP/LMT oraz Instant Recall (`Ogniwa → Bateria → E-Bike`).
Jeśli czasu zabraknie, tniemy w tej kolejności (z jawną adnotacją w `week8-summary.md`):
1. formularz `dppMetadata` i dialog `Recall` w GUI operatora (`W8-07`) — tymczasowo wywoływane skryptem symulatora, pełny paszport + mapa + baner Recall w GUI bez zmian;
2. mapa Leaflet z kafelkami zewnętrznymi (`W8-08`) — zastąpić lekką mapą SVG offline (brak zależności od internetu na prezentacji!);
3. sekcja odwrotna `/used-in` i breadcrumbs (`W8-09`) — zostawić przejście w dół drzewa i baner Recall.

Do tygodnia 9 przekazujemy kompletny system prezentacyjny gotowy do próby generalnej
oraz dodatkowego jednorazowego demo kontraktu na Polygon Amoy (`T029`). Tydzień 10
to bufor poprawek, tydzień 11 finalna demonstracja i dokumentacja (`T030`), a tydzień 12
pozostaje rezerwą terminową.
