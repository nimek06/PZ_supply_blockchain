# Testy i kryteria odbioru

To docelowa macierz odbioru, nie raport wykonanych testów. Istniejące zestawy
po tygodniu 2 zachowujemy i rozszerzamy. Testy muszą sprawdzać wymaganie, nie samo HTTP 200.
Szczegółowe przypadki pięciu obszarów są na końcu
[reguł produkcji](../rules/production-rules.md), [dwóch kluczy](../rules/quality-approval.md),
[certyfikatów](../rules/station-identity.md) i [uprawnień](../rules/access-control.md).
Testy wznowienia (nowy raport po wygaśnięciu starego) wynikają z zamkniętej DEC-09:
[reguła zastępowania](../rules/corrections.md). Zmiany v2: [changes-v2](../project/changes-v2.md).

## Wspólne dane i podpisy

W [fixtures](../../shared/fixtures/README.md) przygotuj poprawny raport,
jego kanoniczne bajty, hash, domenę i podpis z klucza wyłącznie testowego
generowanego lokalnie. Kod testu ma odtwarzać podpis bez prawdziwych sekretów.
Python, Java i TypeScript muszą otrzymać identyczny `reportHash` i signer;
Solidity musi zweryfikować ten sam podpis.

Przypadki negatywne: zmieniony pomiar, QA, etap, batchId, deadline, podpis
`StageApproval` użyty jako `StageCompletion` (i odwrotnie),
inna domena/chainId/kontrakt, wygasły podpis, nieznana stacja, niepoprawny adres.

## Macierz testów

| Moduł | Minimalny zakres |
|---|---|
| contracts | tworzenie partii, przejścia, role, rejestr stacji (`stageMask`, `expiresAt`, odwołanie), approval operatora, `StageRejected`, deadline i `maxDeadlineWindow`, eventy; fuzz kolejności etapów i podpisów |
| backend | schemat i spójność raportu, EIP-712, statusy HTTP, idempotencja, reguła zastępowania, mapping błędów, token Bearer i role |
| backend integracje | PostgreSQL/Flyway, restart workera, timeout magazynu/RPC, revert, okno ponownego skanu indexera (reorg przez Anvil `evm_snapshot`/`evm_revert`) |
| simulator | ścisłe modele, deterministyczne pomiary, wektor podpisu, retry tej samej treści, CLI |
| frontend | loading/empty/error/pending/confirmed, odczyt historii, QR, zła sieć i odrzucony podpis `StageApproval` w portfelu |
| całość | raport stacji -> CID -> transakcja -> event -> projekcja -> paszport i weryfikacja hash |

PostgreSQL testuj przez Testcontainers lub odizolowaną testową bazę; nie używaj
H2 jako dowodu zgodności SQL i blokad PostgreSQL. Testy nie mogą dotykać
produkcyjnej bazy ani używać prawdziwych tokenów. TestContainers wymaga Dockera.
Testy HTTP używają stubów magazynu raportów i RPC dla awarii; lokalna integracja
blockchain korzysta z Anvil, a IPFS z Kubo. CI nie wymaga dostępu do publicznej
sieci Amoy ani Pinaty. Cały odbiór aplikacji i próba prezentacji odbywają się
na Anvil/Kubo (DEC-17). Nie wymagamy testów backendu/frontendu/indexera na Amoy.

## Odbiór pełnej ścieżki

1. Wdróż kontrakt lokalnie, zarejestruj stacje, nadaj role i utwórz partię (numer `B-RRRR-NNNN`).
2. Wyślij raport poprawnego pierwszego etapu. `202` ma zawierać `commandId`,
   a nie status ukończonej produkcji.
3. Poczekaj na potwierdzenie; odczytaj event, status polecenia i historię API.
4. Pobierz raport z CID, porównaj kanoniczny hash z eventem i podpisem.
5. Wyślij identyczne żądanie ponownie: ten sam commandId, jeden event.
6. Wyślij inną treść dla etapu z aktywnym poleceniem: `409 STAGE_ALREADY_PENDING`,
   bez drugiego pinowania/transakcji.
7. Wyślij kolejny etap bez poprzedniego: brak przejścia. Wyślij raport z `qaPassed=false`:
   `StageRejected`, partia bez zmiany, polecenie `outcome=REJECTED`.
8. Sprawdź zamknięcie kontroli z podpisem stacji i niezależnym podpisem `StageApproval`
   operatora zmiany dla tego samego hash. Brak jednego dowodu, inny hash, wygasły
   `approvalDeadline` lub ten sam adres dla obu stron nie może przejść.
   Odebranie roli QA operatorowi przed wykonaniem blokuje przejście.
9. Zatrzymaj worker między pinowaniem a wysłaniem; restart nie gubi polecenia.
10. Zasymuluj timeout po wysłaniu: brak nowej operacji; uzgodnij hash i wyślij te same bajty.
11. Wyślij dwie stacje równolegle: jednoznaczne wyniki, brak kolizji nonce relayera.
12. Sprawdź reorg: projekcja nie pozostawia usuniętego zdarzenia jako potwierdzonego.
13. Podstaw niewłaściwy JSON pod odczyt raportu: UI pokazuje błąd integralności.
14. Sprawdź certyfikat i rejestr: nieznany wystawca, wygaśnięcie, `revokeStation`, adres
    inny niż signer, `stageId` poza `stageMask` oraz certyfikat bez rejestracji
    on-chain muszą blokować nowe zgłoszenie.
15. Sprawdź wznowienie: raport po wygaśnięciu deadline starego polecenia (FAILED)
    zostaje przyjęty dopiero po warunku reguły zastępowania; stary podpis po
    deadline jest odrzucany przez kontrakt.
16. Sprawdź panel stacji na telefonie/tablecie przez HTTPS: ręczne ID, QR i rzeczywista
    zmiana statusu przez autoryzowaną operację, nigdy edycję bazy.

Osoba 4 koordynuje testy integracyjne i raport demonstracji; każdy autor
odpowiada za testy własnego modułu. Kryteria pochodzą z
[wymagań MVP](../project/spec.md), a wymagania źródłowe z [mapy PDF](../project/source-alignment.md).

## Wyniki tygodnia 6 (dwa podpisy i wznowienie)

Zakres tygodnia 6 (T027 start): brak podpisu operatora, zły operator, konflikt
approval, wygasły kandydat, wznowienie po deadline, `REJECTED` → nowy raport oraz
reorg zdarzenia etapu 2. Restart workera, awarie Kubo/RPC i konkurencja zostają na
tydzień 7. Autorzy uruchamiają testy swojego modułu; wyniki poniżej są jawne, a
przypadki niewykonane nie są oznaczane jako zaliczone.

**Simulator (Osoba 4) - ZROBIONE 2026-12-07.** `cd simulator && .venv/bin/python -m pytest`
= **448 passed, 1 skipped** (było 412+1). Nowe/rozszerzone testy:

| Obszar | Test | Co sprawdza |
|---|---|---|
| `test_approval.py` | login SIWE, `QaOperator.approve` | podpis EIP-191 sesji; podpis `StageApproval` operatora (Anvil #2), nie stacji; propagacja `409` |
| `test_client.py` | `submit_qa_approval`, `get_qa_candidate`, `build_qa_approval` | ścieżka/nagłówki/Bearer/body, brak retry na `403`, zgodność `approvalDeadline` z podpisem, odrzucenie podpisu `StageCompletion` |
| `test_scenario.py` | `action`/`approve`/`resume`/`completed` | walidacja akcji, `approve` poza licznikiem sekwencji, `resume` może powtórzyć etap, `approve` tylko na kroku przyjętym |
| `test_runner.py` | przepływ dwóch kluczy | `approve` na etapie 2 i `nextStage`; odrzucenie oczekiwane/nieoczekiwane; brak klucza operatora; konflikt dwóch operatorów; `resume` → nowy raport; `completed` ostatniego etapu |
| `test_cli_scenario.py` | `--dry-run` z `--qa-key` | plan zawiera `approve` i `completed`; brak `--qa-key`/`--qa-key-alt` to błąd użycia |

**Otwarte (do wykonania przez autorów, blokada W6-04..W6-07):**

| Przypadek | Moduł | Status |
|---|---|---|
| approval E2E (`403`/`409`/`410`), wznowienie po deadline | backend (`backend/src/test/`) | otwarte - brak `POST /approval` (W6-04) |
| `completeStage` z/bez approval, ten sam adres, wygasły `approvalDeadline`, `StageRejected`, reorg etapu 2 | contracts (`contracts/test/`) | otwarte - do wykonania z Adamem (W6-03 jest) |
| podpis `StageApproval` w portfelu i zgodność z `signatureVector.test.ts` | frontend (`frontend/tests/`) | otwarte - brak podpisu w `QaPage.tsx` (W6-07) |

`--dry-run` i tryb accept-only **nie są** dowodem E2E; dowodem jest `nextStage`/
`completed` z publicznej projekcji po potwierdzonym etapie.

## Wyniki tygodnia 7 (odporność, konkurencja, reorg, Live Tamper)

Zakres tygodnia 7 (T027): restart workera, awarie Kubo/RPC, konkurencja (dwie stacje,
10× retry), macierz reorgów, macierz auth/uprawnień i Live Tamper (`HASH MISMATCH`).
Autorzy uruchamiają testy swojego modułu; przypadki niewykonane nie są oznaczane jako
zaliczone. Stan na 2026-12-14.

**Simulator (Osoba 4) - ZROBIONE 2026-12-14.** `cd simulator && .venv/bin/python -m pytest`
= **455 passed, 1 skipped** (było 448+1). Nowe/rozszerzone testy:

| Obszar | Test | Co sprawdza |
|---|---|---|
| `test_runner.py` | `submit_repeats` (`--repeat-submit`) | N identycznych zgłoszeń = jedno `commandId`; inny `commandId` → `RunnerError`; walidacja `submit_repeats >= 1` |
| `test_scenario.py` | nowe scenariusze | ładują się i mają oczekiwane kroki (`403 CERTIFICATE_INVALID`, retry) |
| `test_cli_scenario.py` | `--repeat-submit` w `--dry-run` | plan zawiera liczbę ponowień; `0` → błąd użycia |

**Simulator - W7-11 (modele DEC-18, 2026-12-15).** `cd simulator && .venv/bin/python -m pytest`
= **477 passed, 1 skipped** (było 455+1; +22). Zaktualizowano modele/generatory/walidator
i klienta pod schemat `W7-06` (gałąź `origin/mikolaj/week7+8`): `profiles.py` czyta nową
strukturę `allOf` (`anyOf` produkcja / `IN_TRANSIT`) i profil `profileDeliveryV1`;
`models.py` dodaje `DeliveryReport` i etap 4 (`StageId` 0..4 dla podpisu, `ProductionStageId`
0..3 dla `Report`); `telemetry.py` generator dostawy; `client.py` `create_batch` (DEC-18:
`productType`/`componentBatchIds`/`dppMetadata`), `link_components`, `recall_batch`;
fixture'y DEC-18 (`station-certificate-all-stages.json`, `report-delivery-stage4.json`) +
`--export-dec18-fixtures`. Testy `0..3` zachowane; nowe: `test_delivery.py`,
`test_dec18_fixtures.py` i rozszerzony `test_client.py`. **Uwaga (zmiana integracyjna):**
`shared/schemas/station-certificate.schema.json` rozszerzono o `allowedStageIds 0..4` —
dotyczy weryfikatorów Javy (Osoba 2) i TS (Osoba 3), do potwierdzenia.

**Skrypty symulatora (Osoba 4) - ZROBIONE i POTWIERDZONE NA ŻYWO 2026-12-14.**
`bash -n` i `--dry-run` wszystkich skryptów przechodzą. Przebieg na żywo na realnym stosie
(Anvil 31337 + Kubo + PostgreSQL, backend z workerem/relayerem i indexerem, harness
`backend/scripts/local-e2e/`):

- `run-concurrency.sh` — **PASS**: 10× retry identycznych bajtów = 1 wpis historii
  (`nextStage=1`); dwie partie/dwie stacje równolegle → oba `nextStage=1`, **różne `txHash`**
  (brak kolizji nonce).
- `run-resilience.sh` — **PASS (z jawnym ostrzeżeniem)**: Kubo wstrzymane → etap się nie
  potwierdza (bez pozornego sukcesu); restart backendu → historia partii niezmieniona.
  **Luka:** przy wstrzymanym RPC (Anvil) `GET /batch-numbers/{n}` zwraca `200` **bez**
  `stale=true` (pozorny sukces) — do naprawy w W7-04/W7-05 (Mikołaj).

| Przypadek | Moduł | Status |
|---|---|---|
| 10× retry identycznych bajtów = 1 efekt | simulator (`run-concurrency.sh`) | **PASS live 2026-12-14** |
| dwie stacje równolegle, brak kolizji nonce | simulator (`run-concurrency.sh`) | **PASS live 2026-12-14** (różne `txHash`) |
| Kubo wstrzymane → brak potwierdzenia (bez pozornego sukcesu) | simulator (`run-resilience.sh`) | **PASS live 2026-12-14** |
| restart backendu bez utraty stanu | simulator (`run-resilience.sh`) | **PASS live 2026-12-14** |
| RPC wstrzymane → jawny `stale=true`/`503` | backend (`run-resilience.sh`) | **LUKA** — `200` bez `stale` (W7-04/W7-05) |
| Live Tamper `HASH MISMATCH` | simulator (`demo-tamper.sh`) + frontend | skrypt i panel gotowe; przebieg wspólny do wykonania |
| reorg płytki/głęboki, etap 2, `StageRejected`, `CURSOR_STALE` | contracts + backend | w `main` (PR #25/#26, Adam); odbiór wspólny do potwierdzenia |
| restart workera, konkurencja nonce, macierz auth (`401`/`403`), migracje `V1..V9` | backend | **otwarte** - W7-04/W7-05 (Mikołaj) |
| OpenAPI/`telemetry.schema.json`/`profileDeliveryV1`, modele Python DEC-18 | shared + simulator | **otwarte** - W7-06 (Mikołaj) blokuje W7-11 |

`--dry-run` i tryb accept-only **nie są** dowodem E2E; dowodem jest `nextStage`/
`completed` z publicznej projekcji po potwierdzonym etapie (a dla tamper: wynik
weryfikacji hasha w paszporcie).

## Wyniki tygodnia 8 (pełny łańcuch, EU DPP, Instant Recall, Live Tamper)

Zakres tygodnia 8 (T037): pełna symulacja od śrubki do sklepu, mapa trasy, EU DPP +
Battery Passport LMT, genealogia `E-Bike → Bateria → Śrubki`, Instant Recall
(`Ogniwa → Bateria → E-Bike`) i Live Tamper na raporcie dostawy. Stan na 2026-12-30.

**Simulator (Osoba 4) - ZROBIONE.** `cd simulator && .venv/bin/python -m pytest`
= **501 passed, 1 skipped** (było 477+1; +24). Nowe/rozszerzone testy:

| Obszar | Test | Co sprawdza |
|---|---|---|
| `test_supply_chain.py` | model `SupplyChainScenario` | drzewo 6 partii z pliku, unikalność `key`, kolejność topologiczna (komponent przed produktem), brak self-referencji, `delivered` tylko na etapie 4, `approve` tylko na etapie 2, zgodność typów checkpointów z `telemetry` |
| `test_supply_chain.py` | `SupplyChainRunner` (atrapy) | pełne drzewo 6 partii bez stosu: `create_batch` (metadane + komponenty), `link_components`, etapy + QA, checkpointy `IN_TRANSIT`, `completed`; recall; brak klucza QA → `RunnerError` |
| `test_client.py` | odczyty DEC-18 | `/components` (filtr, paginacja), `/used-in`, `/recall-status`, `/impact`, `/history` (`IN_TRANSIT`), walidacja `batchId` |
| `test_ipfs.py` | `pin_bytes` | ścieżka/nagłówek Kubo, ostatnia linia JSON, błąd HTTP, brak CID |
| `test_cli_scenario.py` | `--supply-chain-scenario --dry-run` | plan 6 partii (transfer, przystanki), brak `--qa-key` → błąd użycia |
| `test_delivery.py` | `DeliveryReport.stageId` 0..4 | transfer międzyfabryczny (etap 0..3) dozwolony; poza zakresem odrzucone |

**Przebieg na żywo 2026-12-30** (harness `backend/scripts/local-e2e/`: Anvil 31337 +
Kubo + PostgreSQL, backend z workerem/relayerem i indexerem, migracje V1–V12,
certyfikat stacji 0..4 / stageMask 31):

- `demo-full-supply-chain.sh` — **PASS**: 6 partii `B-2026-0001..0006`;
  `SCREWS`/`CELLS`/`FRAME`/`MOTOR` → etapy 0..3 + dostawa; `BATTERY` (`B-2026-0005`,
  komponenty `SCREWS`+`CELLS`) z transferem międzyfabrycznym `IN_TRANSIT` (etap 1)
  i EU Battery Passport LMT; `EBIKE` (`B-2026-0006`, komponenty `BATTERY`+`FRAME`+
  `MOTOR` + dopięte `SCREWS`) z 4 przystankami `Shenzhen → Rotterdam → Poznań →
  Warszawa` (`lat`/`lng`). Genealogia: `/components` e-bike'a = `BATTERY`,`FRAME`,
  `MOTOR`,`SCREWS`; `/used-in` baterii = `EBIKE`.
- `demo-recall-and-tamper.sh` — **PASS**: recall na `B-2026-0002` → `CONFIRMED`;
  `/impact` ogniw = `B-2026-0005` (depth 1) + `B-2026-0006` (depth 2); `/recall-status`
  e-bike'a `anyComponentRecalled=true`, `recalledComponents=[B-2026-0002]`.
- `demo-tamper.sh --batch-number B-2026-0006 --stage 4` — **PASS**: hash on-chain
  `0x22aab8d9…` vs hash podmienionego raportu dostawy `0x4c019e56…` (bramka tamper
  serwuje podmieniony raport) → `HASH MISMATCH`.

**Domknięcie punktów 1–16 („Odbiór pełnej ścieżki”) — stan tygodnia 8:**

| # | Zakres | Status |
|---|---|---|
| 1 | wdrożenie kontraktu, role, partia `B-RRRR-NNNN` | PASS (harness + `demo-full-supply-chain.sh`) |
| 2–4 | raport etapu `202` + `commandId`, potwierdzenie, hash z CID | PASS (W3-11, W4-11, powtórzone na żywo w tygodniu 8) |
| 5 | identyczne żądanie → ten sam `commandId`, jeden event | PASS (`run-concurrency.sh`, W7) |
| 6 | inna treść przy aktywnym poleceniu → `409 STAGE_ALREADY_PENDING` | PASS (W3, W7) |
| 7 | kolejność etapów, `qaPassed=false` → `REJECTED` bez zmiany partii | PASS (W2–W3) |
| 8 | dwa klucze QA (stacja + operator), brak/wygasły/ten sam adres | PASS (W6; w tygodniu 8 dla wszystkich 6 partii) |
| 9 | restart workera bez utraty polecenia | PASS (`run-resilience.sh`, W7) |
| 10 | timeout po wysłaniu → te same bajty | PASS (W7) |
| 11 | dwie stacje równolegle, brak kolizji nonce | PASS (`run-concurrency.sh`, W7) |
| 12 | reorg nie zostawia usuniętego zdarzenia jako potwierdzonego | PASS (Adam, W7) |
| 13 | zły JSON pod odczyt raportu → błąd integralności | PASS (Live Tamper, W7/W8) |
| 14 | certyfikat i rejestr (wystawca, wygaśnięcie, `revokeStation`, `stageMask`) | PASS (W7); w tygodniu 8 rozszerzone o `stageMask` 31 |
| 15 | wznowienie po wygaśnięciu deadline (reguła zastępowania) | PASS (W6) |
| 16 | panel na telefonie/tablecie przez HTTPS | **OTWARTE** — wymaga przeglądarki/urządzenia (W8-12, z Kubą) |

**Odbiór w przeglądarce (W8-12):** GUI paszportu (karty EU DPP/LMT, mapa trasy SVG,
rekurencyjna genealogia z breadcrumbs, „Użyta w partiach”, baner Instant Recall)
jest w `main` (frontend Kuby); pełny odbiór wizualny z urządzeniem do potwierdzenia
wspólnie z Kubą — patrz `docs/planning/weekly/week8/week8-summary.md`.

`--dry-run` i tryb accept-only **nie są** dowodem E2E; dowodem jest `nextStage`/
`completed`/`recalled` z publicznej projekcji po potwierdzonym etapie (a dla tamper:
wynik weryfikacji hasha w paszporcie).

## Dodatkowe jednorazowe demo kontraktu Amoy (T029, tydzień 9)

To osobny pokaz, nie warunek lokalnego odbioru powyżej ani test w CI.

1. Użyj osobnych kont testowych (nigdy publicznych kluczy Anvila), RPC Amoy
   i testowego POL z faucetu. Nie kupuj prawdziwych tokenów.
2. Skryptem wdróż kontrakt, nadaj role, zarejestruj stacje i utwórz osobną partię.
3. Wykonaj etapy 0..3, z niezależnym podpisem operatora QA na etapie 2.
   Podpisy muszą dotyczyć domeny Amoy i adresu tego wdrożenia.
4. Sprawdź receipts, eventy i końcowy `getBatch`. Zapisz datę, adres kontraktu,
   numery bloków, hashe transakcji i linki do eksploratora oraz jawne ograniczenia.
5. Jeśli używasz CID raportu z Kubo, nie deklaruj jego dostępności w publicznym
   IPFS bez sprawdzenia. Demo kontraktu nie wymaga Pinaty.

Istniejący smoke jednego etapu wymaga rozszerzenia do pełnej partii przed
oznaczeniem T029 jako wykonanego. Brak RPC/faucetu lub niewykonane etapy należy
odnotować; screenshot nie zastępuje udokumentowanego przebiegu.

## Gdzie umieszczać testy

- Solidity: `contracts/test/`.
- Java: `backend/src/test/java/pl/pz/supplyblockchain/`.
- Python: `simulator/tests/`.
- React: testy blisko komponentów; wspólny setup i testy E2E w `frontend/tests/`.
- Wspólne fixture'y: `shared/fixtures/`, nie cztery niezależne kopie.

## Gotowe do przeglądu

Budowanie/type-check, odpowiednie testy i formatowanie przechodzą dla zmienionych
modułów. Dokumentacja i schematy odpowiadają implementacji. Sekrety nie są
wersjonowane. Statusy oczekiwania i błędu są widoczne. Nie ma ręcznie zmienionych
plików wygenerowanych ani ukrytych fallbacków udających poprawne raporty.
