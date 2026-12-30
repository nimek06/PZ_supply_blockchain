# Pakiet symulatora

**Język:** Python 3.11+, kod z adnotacjami typów.

Moduły pakietu (stan 2026-12-07 - gotowe: `__init__`, `__main__`, `cli`, `models`,
`canonical`, `signing`, `vector`, `certificate`, `profiles`, `telemetry`, `scenario`,
`config`, `chain`, `client`, `runner`, `approval`):
| Plik | Zakres |
|---|---|
| `__init__.py` | pakiet, bez efektów ubocznych |
| `__main__.py`, `cli.py` | argumenty, wybór trybu, exit codes |
| `config.py` | walidacja adresów, sieci, backend URL i sekretów |
| `identity.py` | klucz i certyfikat stacji, klucz operatora QA, identyfikator poświadczenia |
| `models.py` | ścisłe modele Pydantic raportu v1, struktur EIP-712 i certyfikatu |
| `canonical.py` | kanonizacja JCS (RFC 8785) i Keccak-256; `reportHash` |
| `signing.py` | typed data EIP-712 `StageCompletion` (bez nonce), `StageApproval`, `StationCertificate` i eth-account |
| `certificate.py` | payload certyfikatu, hash JCS, domena wystawcy, weryfikacja i `stageMask` |
| `vector.py` | deterministyczna budowa `shared/fixtures/signature-vector.json` i `station-certificate.json` |
| `profiles.py` | profile pomiarów 0..3 jako dane ze schematu (klucze, zakresy, `$ref`) |
| `telemetry.py` | deterministyczne pomiary etapów 0..3; reguły `qaPassed`, tryb `force_qa_fail` |
| `scenario.py` | modele scenariusza YAML (akcje `submit`/`resume`, krok `approve`, oczekiwania) i loader |
| `chain.py` | odczyt stanu z kontraktu przez `eth_call` (`getBatch`, `getStation`, DEC-10) |
| `client.py` | HTTP: zgłoszenie etapu, status polecenia, login SIWE, tworzenie partii, publiczna projekcja partii, approval QA |
| `runner.py` | kolejność kroków, tryby: accept-only, oczekiwanie na `nextStage`/`completed`, kroki negatywne, `approve` i `resume` |
| `approval.py` | operator QA: login SIWE i podpis `StageApproval` + `POST .../approval` (dwa klucze) |

Najpierw model i test podpisu, potem HTTP, na końcu pętla/scenariusze.
Nie łącz całej aplikacji w jeden skrypt. Użyj API EIP-712 eth-account zgodnego
z przypiętą wersją; `encode_defunct` nie jest poprawnym zamiennikiem.

Wektor regeneruje `python -m supply_chain_simulator --export-signature-vector [PATH]`;
plik jest deterministyczny i nie zawiera kluczy prywatnych. Zmiana jego treści
wymaga nowej wersji i zgody osób 1, 2 i 3.

Certyfikat stacji (DEC-13): `--export-certificate-fixture [PATH]` odtwarza wspólny fixture,
`--station-key-out PATH` generuje klucz stacji (plik 0600 poza repozytorium albo
w `infrastructure/local/secrets/`), a `--issue-certificate` wystawia poświadczenie kluczem
wystawcy ze zmiennej `--issuer-key-env`; wartości klucza nigdy nie wypisujemy.

Runner po `202` czeka na status (`CONFIRMED`, `outcome`) przed nowym krokiem; `REJECTED` nie przesuwa partii.
Timeout wymaga ponowienia identycznego żądania, nie losowania nowego raportu.
Wstrzykuj zegar/seed/klienta do testów; zakończenie pętli zamyka klienta HTTP.
Logi podają stację, commandId i status, nigdy klucz prywatny.

Klient HTTP (`client.py`): `submit_stage` wysyła `report`, `stationCertificateId`,
`reportHash`, `deadline` i `signature`; `get_command` czyta status polecenia.
Zgłoszenie buduje `build_stage_submission`, który porównuje każdą podpisaną wartość
z raportem i certyfikatem (`StageCompletion` innego typu niż `StageApproval`,
adres podpisującego, etap w `allowedStageIds`) - treść, która nie jest tym, co
podpisano, nie wychodzi na sieć. Retry powtarza identyczne bajty i dotyczy tylko
`429`, `5xx` oraz timeoutów (z poszanowaniem `Retry-After`); `4xx` nie są ponawiane.
Modele żądań są ścisłe (`extra="forbid"`), a modele odpowiedzi przyjmują dodatkowe
pola, bo odpowiedź należy do backendu. Nazwy pól odpowiedzi są zgodne z
`shared/schemas/openapi.yaml` (`commandId`, `type`, `status`, `statusUrl`,
`outcome`, `retryAllowedAfter`, a powód błędu to `failureCode` - nie `errorCode`).

Klient obsługuje też login SIWE (`create_challenge` + `create_session`; podpis
EIP-191 przez `signing.sign_siwe_message` - to jedyne miejsce z `encode_defunct`),
tworzenie partii przez operatora (`create_batch` z `Idempotency-Key`) oraz publiczny
odczyt projekcji partii (`get_batch_projection`, bez tokenu). Runner po `202` potrafi
poczekać na `nextStage` z publicznej projekcji (tryb pionu) albo obsłużyć krok
negatywny (`httpStatus != 202` z oczekiwanym `errorCode`). Numer partii nadaje
backend, dlatego CLI ma `--batch-number`.

Kanoniczne uruchomienie lokalne opisuje `backend/scripts/running-local-e2e.md`
(`backend/scripts/local-e2e/run-e2e.sh`): stawia stos, kontrakty, backend i stację,
a na końcu woła ten scenariusz. Bez workera/relayera kroki kończą się na `202`.

Żądanie przekazuje stationCertificateId poza raportem. Certyfikat i para
kluczy są przypisane konkretnej stacji. Nie używaj jednego konta jako stacji
i operatora zmiany zamykającego kontrolę. Podpis `StageApproval` powstaje osobno.

Bramka kontroli (etap 2, tydzień 6): `approval.py` loguje operatora QA przez SIWE
(`login_operator`) i podpisuje `StageApproval` osobnym kluczem (`QaOperator`).
`client.py` dokłada `get_qa_candidate` i `submit_qa_approval`; `build_qa_approval`
pilnuje, że podpisany `deadline` równa się `approvalDeadline`. W CLI klucz operatora
podaje `--qa-key` (drugi operator: `--qa-key-alt`), a komenda `--approve-candidate
<commandId>` zatwierdza konkretnego kandydata. Scenariusz opisuje to krokiem
`approve` (lista podejść, `primary`/`secondary`) oraz `action: resume` dla ponowienia
po `FAILED`/`REJECTED`. Klucz QA nigdy nie jest kluczem stacji i nigdy nie trafia do
repozytorium; w testach to publiczne klucze deweloperskie Anvil #1 (stacja) i #2 (QA).

Odporność i konkurencja (tydzień 7, W7-10): `runner.py` ma `submit_repeats` (CLI
`--repeat-submit N`) - dla każdego dodatniego kroku wysyła ten sam podpisany raport `N`
razy identycznymi bajtami i wymaga jednego `commandId` (idempotencja po digescie, brak
nonce); inny `commandId` to `RunnerError`, a krok negatywny nie jest ponawiany. Nowe
scenariusze: `ebike-certificate-invalid.yaml` i `ebike-certificate-revoked.yaml` (kroki
negatywne certyfikatu, `403`) oraz `ebike-idempotent-retry.yaml` (retry). Skrypty
`scripts/run-concurrency.sh` (dwie stacje równolegle + 10x retry),
`scripts/run-resilience.sh` (awaria Kubo/RPC, restart backendu) i
`scripts/demo-tamper.sh` (Live Tamper Demo: lokalna bramka podmienia raport dla jednego
CID, paszport pokazuje `HASH MISMATCH`) opisuje `scripts/README.md`.

DEC-18 (tydzień 7, W7-11): modele/generatory/walidator pod schemat z `W7-06`.
`models.py` ma `DELIVERY_STAGE = 4`, `StageId` (0..4, do scenariuszy i podpisu) oraz
`ProductionStageId` (0..3, dla `Report`); raport dostawy to osobny `DeliveryReport`
(pomiary mieszane: tekst/bool/liczby). `profiles.py` czyta nową strukturę `allOf`
(`anyOf` produkcja albo checkpoint `IN_TRANSIT`) i wystawia `load_profiles()` (tylko
`0..3`, profile całkowite) oraz `load_delivery_profile()`/`validate_delivery_measurements`
(`profileDeliveryV1`: `checkpointType`, teksty, `sealIntact`/`delivered`, opcjonalne
`lat`/`lng`). `telemetry.py` dodaje `generate_delivery_report` (etap 4 i checkpointy
`IN_TRANSIT`). `client.py`: `create_batch` przyjmuje `productType`/`componentBatchIds`/
`dppMetadata`, a nowe `link_components` i `recall_batch` obsługują DEC-18 (`202` +
`Idempotency-Key`). `vector.py` + CLI `--export-dec18-fixtures` generują fixture'y
`station-certificate-all-stages.json` (stageMask 31) i `report-delivery-stage4.json`.

Pełny łańcuch dostaw (tydzień 8, W8-10/W8-11): nowe moduły i tryby CLI.

- `scenario.py` — dodatkowo model **`SupplyChainScenario`** (drzewo partii) z loaderem
  `load_supply_chain_scenario`: partie (`key`, `productType`, `components`, `link`,
  `dppMetadata`, `steps`, `recall`) w kolejności topologicznej; krok to etap produkcji
  albo checkpoint transportu (`CheckpointSpec`). Stary `Scenario`/`Runner` bez zmian.
- `supply_chain.py` — **`SupplyChainRunner`**: tworzy partie (operator), dopina
  komponenty, zgłasza etapy (z bramką QA) i checkpointy (`IN_TRANSIT`/`DELIVERY`),
  opcjonalnie ogłasza recall; wiąże symboliczny `key` partii z numerem i `batchId`
  po `POST /batches`. Ponawia approval przy przejściowym `409 NOT_WAITING_FOR_QA`.
- `ipfs.py` — `pin_bytes`: przypina dokument powodu w Kubo (`POST /api/v0/add`),
  zwraca CID (używane przez tryb recall).
- `client.py` — odczyty DEC-18: `get_batch_components`, `get_batch_used_in`,
  `get_recall_status`, `get_batch_impact`, `get_batch_history`; `StageSubmission`
  przyjmuje też `DeliveryReport`.
- `models.py` — `DeliveryReport.stageId` 0..4 (transfer międzyfabryczny to etap
  0..3 z `delivered=false`; dostawa to etap 4). `telemetry.generate_delivery_report`
  ma parametr `stage_id`.
- CLI: `--supply-chain-scenario PATH` (drzewo partii, `--operator-key`, `--qa-key`,
  `--dry-run` wypisuje plan) oraz `--recall-batch B-RRRR-NNNN`
  (`--recall-reason`, `--kubo-url`) ogłaszające akcję serwisową i pokazujące
  propagację przez `/impact`.

Skrypty `scripts/demo-full-supply-chain.sh` i `scripts/demo-recall-and-tamper.sh`
opisuje `scripts/README.md`.
