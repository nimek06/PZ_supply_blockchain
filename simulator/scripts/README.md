# Skrypty symulatora

**Język:** shell (bash).

**Kanoniczne uruchomienie lokalne** opisuje `backend/scripts/running-local-e2e.md`
(`backend/scripts/local-e2e/run-e2e.sh`, tydzień 3): jednym poleceniem stawia
PostgreSQL/Anvil/Kubo, wdraża kontrakty, uruchamia backend, wystawia i rejestruje
stację (certyfikat wstawia do bazy) i woła scenariusz symulatora. Skrypty w tym
katalogu są lżejszą alternatywą, gdy stos stoi już ręcznie.

`run-local-e2e.sh` — przebieg symulator → backend → Anvil, uruchamiany ręcznie. Dwa tryby:

- `--dry-run` — preflight (Docker, JDK 21, Foundry, venv, pliki klucza/certyfikatu)
  i wypisanie planu scenariusza **bez sieci**; bezpieczne do sprawdzenia środowiska.
- bez `--dry-run` — po sprawdzeniu health backendu i `chainId` Anvila uruchamia
  scenariusz (`202` na każdy krok; `outcome` wymaga włączonego workera/relayera).

Zmienne: `BACKEND_URL`, `RPC_URL`, `CHAIN_ID`, `VERIFYING_CONTRACT`, `STATION_KEY`,
`CERTIFICATE`, `SCENARIO`. Klucz i certyfikat stacji muszą leżeć poza repozytorium
(albo w `infrastructure/local/secrets/`); skrypt nie wypisuje klucza.

Stos (Compose, deploy kontraktu, rejestracja stacji, backend) stawiamy ręcznie —
skrypt wypisuje kolejność. To celowe: nie uruchamiamy cudzych usług w tle.

## Pion partia → etap 0 (tydzień 4)

- `create-batch.sh` — **operator** tworzy partię: SIWE (`POST /auth/challenges` →
  `cast wallet sign` → `POST /auth/sessions`) i `POST /batches` z `Idempotency-Key`.
  Na stdout wypisuje numer partii `B-RRRR-NNNN`, szczegóły na stderr. Klucz domyślny
  to publiczny klucz deweloperski Anvil #3 (rola `OPERATOR_ROLE`); nadpisz przez
  `OPERATOR_PRIVATE_KEY` lub `OPERATOR_KEY_ENV`. Symulator pozostaje stacją i nie
  tworzy partii (`docs/rules/access-control.md`: „Osoba 4: login skryptowy i testy”).
- `run-vertical.sh` — pion jedną komendą: `create-batch.sh`, a potem scenariusz
  `ebike-vertical.yaml` z `--batch-number` i czekaniem na `nextStage=1`. Wymaga
  backendu z **włączonym workerem/relayerem** (`RELAYER_WORKER_ENABLED=true`,
  `RELAYER_PRIVATE_KEY=<klucz Anvil #3>`) i indexerem; bez workera użyj
  `run-local-e2e.sh` (accept-only).

Zmienne: `BACKEND_URL`, `RPC_URL`, `CHAIN_ID`, `VERIFYING_CONTRACT`, `STATION_KEY`,
`CERTIFICATE`, `SCENARIO`, a dla `create-batch.sh`: `OPERATOR_PRIVATE_KEY` /
`OPERATOR_KEY_ENV` i opcjonalnie `IDEMPOTENCY_KEY`. Klucze zostają poza repozytorium;
skrypty nie wypisują kluczy.

## Pokaz jedną komendą (tydzień 5)

- `demo-local.sh` — **bez parametrów** robi cały pokaz w konsoli: stos (Postgres/Anvil/Kubo),
  kontrakt i role, backend z workerem/relayerem i indexerem, stacja (świeży certyfikat),
  utworzenie partii (operator), zgłoszenie etapu 0 i etapu 1, a na końcu stan partii i
  historia z API. Sam ustawia klucz/certyfikat stacji, `verifyingContract` i adresy.
  ```bash
  simulator/scripts/demo-local.sh            # pełny pokaz (etapy 0 i 1)
  simulator/scripts/demo-local.sh --stage 0  # tylko etap 0
  ```
  Startuje od zera — resetuje lokalny Anvil i bazy E2E. Wymaga `.env` w
  `infrastructure/local/` (raz: `cp .env.example .env`), Dockera, JDK 21 i venv symulatora.

## Krok pojedynczego etapu (tydzień 5)

- `run-stage.sh` — zgłasza **jeden** etap (0 albo 1) dla partii utworzonej wcześniej
  (numer z GUI) i **nie tworzy partii**: `--stage 0|1 --batch-number B-RRRR-NNNN`.
  Wybiera scenariusz `scenarios/ebike-stage-<etap>.yaml` (dla etapu 1 runner przed
  zgłoszeniem sprawdza `nextStage=1`, a po potwierdzeniu czeka na `nextStage=2`).
  `--dry-run` sprawdza konfigurację i plan bez sieci. Wymaga backendu z włączonym
  workerem/relayerem i indexerem; bez workera użyj `--dry-run` albo `run-local-e2e.sh`.
  To komenda do użycia w trakcie pokazu, gdy partia powstała w GUI.

Zmienne: `BACKEND_URL`, `RPC_URL`, `CHAIN_ID`, `VERIFYING_CONTRACT`, `STATION_KEY`,
`CERTIFICATE`, `WAIT_ATTEMPTS`, `WAIT_INTERVAL`. Klucz i certyfikat stacji zostają poza
repozytorium; skrypt nie wypisuje klucza. Certyfikat musi mieć aktualne `issuedAt`
(statyczne fixture'y z `issuedAt=1800000000` są „z przyszłości” i backend je odrzuca).

## Dwa klucze i wznowienie (tydzień 6)

- `demo-two-keys.sh` — **cały pokaz dwóch kluczy jedną komendą, bez flag**: stos
  (Postgres/Anvil/Kubo), kontrakt i role, backend z workerem i indexerem, stacja ST-001,
  klucz operatora QA (Anvil #2, rola `QA_INSPECTOR_ROLE`), partia (operator) i pełna
  partia `0..3` z approval etapu 2. Wszystkie parametry ustawia sam; wystarczy
  `simulator/scripts/demo-two-keys.sh`. Wymaga Dockera, JDK 21, venv symulatora i raz
  `cp infrastructure/local/.env.example infrastructure/local/.env`. Wymaga backendu z
  `POST /qa/candidates/{id}/approval` (W6-04); bez niego kończy się na etapie kontroli
  z jasnym komunikatem (do tego czasu działa `demo-local.sh`, etapy 0-1).
- `run-two-keys.sh` — pełna partia `0..3` z bramką kontroli: `create-batch.sh`, a
  potem scenariusz `scenarios/ebike-two-keys.yaml` z `--batch-number` i `--qa-key`
  (etap 2 zatwierdza operator QA osobnym kluczem). Wymaga backendu z endpointem
  `POST /qa/candidates/{id}/approval` (W6-04), **włączonym workerem/relayerem** i
  indexerem. `--qa-key-alt` włącza drugiego operatora (konflikt).
  ```bash
  STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... QA_KEY=<plik> \
    simulator/scripts/run-two-keys.sh
  ```
  `--dry-run` sprawdza plan (krok `approve`, `completed`) bez sieci.
- `run-approve.sh` — komenda operatora QA na istniejącym kandydacie:
  `--command-id <uuid>` loguje operatora (SIWE), czyta kandydata i wysyła approval
  (`POST .../approval`). Operator nie płaci gazu. Wymaga `QA_KEY` (plik klucza QA),
  `BACKEND_URL` i `VERIFYING_CONTRACT`.

Zmienne: `BACKEND_URL`, `RPC_URL`, `CHAIN_ID`, `VERIFYING_CONTRACT`, `STATION_KEY`,
`CERTIFICATE`, `QA_KEY` (+ `QA_KEY_ALT` dla `run-two-keys.sh`). Klucz QA zostaje poza
repozytorium (0600); skrypty nie wypisują kluczy, tylko adres operatora. Klucz QA musi
należeć do konta z rolą `QA_INSPECTOR_ROLE` i o adresie różnym od stacji.

## Odporność, konkurencja i Live Tamper (tydzień 7)

Stos (Compose), kontrakty, backend (worker+indexer) i stacja powstają osobno
(`backend/scripts/running-local-e2e.md`); te skrypty tylko wykonują przebieg na
działającym stosie.

- `run-concurrency.sh` — odporność na konkurencję: (1) `RETRY_COUNT`× (domyślnie 10)
  retry tego samego zgłoszenia identycznymi bajtami -> jedno `commandId` i jeden wpis
  historii (`--repeat-submit`); (2) dwie partie, dwie stacje równolegle przez jeden
  relayer -> brak kolizji nonce (różne `txHash` etapu 0). `--dry-run` bez sieci.
  **Potwierdzone na żywo 2026-12-14** (Anvil/Kubo/PostgreSQL).
  ```bash
  STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... simulator/scripts/run-concurrency.sh
  ```
- `run-resilience.sh` — odporność na awarie: wstrzymany RPC (Anvil) -> jawny `stale=true`
  albo `503`; wstrzymane Kubo -> etap się nie potwierdza; restart backendu -> historia
  partii niezmieniona. **Potwierdzone na żywo 2026-12-14** (z jawnym ostrzeżeniem: przy
  wstrzymanym RPC backend zwraca `200` bez `stale=true` — luka do naprawy, W7-04/W7-05).
  Awarię symulujemy przez `docker compose pause/unpause` (zachowuje stan łańcucha;
  `stop/start` resetuje Anvil i kasuje projekcje). Wymaga backendu uruchomionego przez
  `backend/scripts/local-e2e/start-backend.sh` (skrypt go restartuje).
  ```bash
  STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... simulator/scripts/run-resilience.sh
  ```

Oba skrypty po utworzeniu partii czekają na publiczną projekcję (`nextStage=0`) przed
zgłoszeniem etapu — bez tego worker kończy polecenie `FAILED BATCH_NOT_FOUND`.
- `demo-tamper.sh` — **Live Tamper Demo**: podmienia jedną wartość w raporcie etapu i
  pokazuje w przeglądarce alarm `HASH MISMATCH`. CID jest adresowany treścią, więc
  skrypt uruchamia lokalną bramkę (proxy do bramki Kubo), która dla jednego CID zwraca
  podmieniony raport; paszport pobiera raport przez `/ipfs/<cid>`, więc widzi raport
  niezgodny z hashem z łańcucha. Skrypt sam liczy oba hashe (JCS + Keccak) i wypisuje
  instrukcję wskazania frontendu na bramkę.
  ```bash
  simulator/scripts/demo-tamper.sh --batch-number B-2026-0001 [--stage 0] [--dry-run]
  ```
  Po starcie ustaw raz w `frontend/.env` `IPFS_GATEWAY_URL=http://127.0.0.1:8099`
  (albo `VITE_IPFS_GATEWAY_URL=http://127.0.0.1:8099/ipfs`), zrestartuj dev-serwer i
  otwórz `/passport/<numer>`. Zatrzymanie: Ctrl-C. Port i adresy nadpiszesz przez
  `TAMPER_PORT`, `KUBO_GATEWAY_URL`, `KUBO_API_URL`, `BACKEND_URL`, `FRONTEND_URL`.

Zmienne wspólne: `BACKEND_URL`, `RPC_URL`, `CHAIN_ID`, `VERIFYING_CONTRACT`,
`STATION_KEY`, `CERTIFICATE`, `WAIT_ATTEMPTS`, `WAIT_INTERVAL`; `run-concurrency.sh`
dodatkowo `RETRY_COUNT`; `demo-tamper.sh` `KUBO_API_URL`, `KUBO_GATEWAY_URL`,
`TAMPER_PORT`, `FRONTEND_URL`. Klucz i certyfikat stacji zostają poza repozytorium;
skrypty nie wypisują kluczy.

## Pełny łańcuch i Instant Recall (tydzień 8, W8-10/W8-11)

- `demo-full-supply-chain.sh` — **cały łańcuch od śrubki do sklepu jedną komendą,
  bez flag**: stos (Postgres/Anvil/Kubo), kontrakt i role, backend z workerem i
  indexerem, stacja ST-001 z certyfikatem wszystkich etapów (0..4, stageMask 31),
  klucz operatora (Anvil #3) i QA (Anvil #2), a potem drzewo 6 partii
  (`SCREWS`/`CELLS`/`FRAME`/`MOTOR` → `BATTERY` z LMT i transferem `CN → PL` →
  `EBIKE` z ESPR, dopiętymi śrubkami i 4 przystankami dostawy). Na końcu pokazuje
  genealogię (`/components`, `/used-in`). Wystarczy
  `simulator/scripts/demo-full-supply-chain.sh`. Wymaga Dockera, JDK 21, venv
  symulatora i raz `cp infrastructure/local/.env.example infrastructure/local/.env`.
  ```bash
  simulator/scripts/demo-full-supply-chain.sh
  ```
- `demo-recall-and-tamper.sh` — **Instant Recall + Live Tamper**: ogłasza akcję
  serwisową (`RECALLED`) na ogniwach `B-2026-0002`, weryfikuje propagację
  `Ogniwa → Bateria → E-Bike` przez `/impact` i `/recall-status`, a na końcu
  wypisuje instrukcję pokazu Live Tamper (`HASH MISMATCH`). Zakłada, że stos i
  drzewo partii już istnieją (np. po `demo-full-supply-chain.sh`).
  ```bash
  simulator/scripts/demo-recall-and-tamper.sh [--dry-run]
  CELLS_NUMBER=B-2026-0002 EBIKE_NUMBER=B-2026-0006 simulator/scripts/demo-recall-and-tamper.sh
  ```
  Recall w całości robi CLI (`--recall-batch`): przypina dokument powodu w Kubo
  (`KUBO_API_URL`), liczy `reasonHash = keccak256(JCS(dokument))`, loguje operatora
  (SIWE) i wysyła `POST .../recall`, czekając na potwierdzenie.

Zmienne: `BACKEND_URL`, `KUBO_API_URL`, `CELLS_NUMBER`, `EBIKE_NUMBER`,
`BATTERY_NUMBER`, `RECALL_REASON`, `WAIT_ATTEMPTS`, `WAIT_INTERVAL`; klucze
operatora (`OPERATOR_PRIVATE_KEY`) i stacji/QA ustawiają się same (publiczne klucze
Anvila, wyłącznie lokalnie). `demo-tamper.sh` obsługuje teraz także raporty dostawy
(podmienia pole liczbowe `lat`/`lng`, tekstowe albo bool).


