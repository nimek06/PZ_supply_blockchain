# Scenariusze linii

**Język:** YAML, walidowany modelem Pydantic (`scenario.py`).

Plan: `ebike-happy-path.yaml`, `ebike-qa-fail.yaml`, docelowo `out-of-order`,
`retry-after-timeout`. Opisz stacje, seed, kolejność kroków, parametry/anomalie oraz
oczekiwane wyniki. Nazwy etapów mapuj do uzgodnionej listy (0..3). Nie dodawaj
executable Python ani `eval` do danych scenariusza.

Scenariusze nie zawierają kluczy. Adres/sekret stacji pochodzą z konfiguracji
(`config.py`; CLI `--station-key`/`--certificate`). Timestamp, `deadline` i podpis
tworzy runner (brak nonce); zapisany stary podpis szybko wygasa. Test negatywny ma
jawnie określać spodziewany błąd i brak przejścia stanu; `ebike-qa-fail.yaml`
(etap 1, `qaPassed=false` zgodne z profilem) oczekuje `outcome=REJECTED`
(`StageRejected`, `202`), nie `422`. Scenariusz retry powtarza tę samą treść,
nie dwa losowe raporty.

Dodaj scenariusz kontroli z podpisem stacji i osobnym zatwierdzeniem operatora
zmiany (`StageApproval`) oraz negatywne warianty bez drugiego klucza i z tym samym adresem.
Osobne przypadki: odwołany certyfikat stacji, stacja wyrejestrowana/poza `stageMask`.
Podpisu operatora nie generuj kluczem stacji ukrytym pod inną nazwą.

Uruchomienie: `python -m supply_chain_simulator --scenario scenarios/ebike-happy-path.yaml
--backend-url ... --rpc-url ... --verifying-contract ... --station-key ... --certificate ...`.

## Tryby i scenariusze (tydzień 4)

- `ebike-happy-path.yaml`, `ebike-qa-fail.yaml` — **accept-only**: każdy krok kończy
  się na `202` (`status=ACCEPTED`), bez `outcome` i `nextStage`. Działają bez workera.
- `ebike-vertical.yaml` — **pion**: etap 0 partii utworzonej przez operatora i
  czekanie, aż publiczna projekcja pokaże `nextStage=1`. Wymaga workera/relayera
  i indexera; bez nich runner zgłosi brak potwierdzenia w limicie czasu.
- `ebike-repeat-completed-stage.yaml` — **krok negatywny**: po potwierdzeniu etapu 0
  ponowne zgłoszenie tego samego etapu ma dać `409 STAGE_ALREADY_COMPLETED`.

Numer partii nadaje backend, więc dla pionu podaj go przez `--batch-number`
(albo użyj `scripts/run-vertical.sh`, które tworzy partię i uruchamia scenariusz).

Pola oczekiwań kroku: `httpStatus` (domyślnie `202`), `outcome` (wynik polecenia,
wymaga tokenu), `nextStage` (potwierdzenie etapu w projekcji) i `errorCode`
(oczekiwany kod odrzucenia dla kroku negatywnego). Krok ze `httpStatus != 202` jest
krokiem negatywnym: nie czeka na potwierdzenie i nie przesuwa partii.

## Samodzielne kroki etapów (tydzień 5)

- `ebike-stage-0.yaml`, `ebike-stage-1.yaml` — **jeden etap na uruchomienie** dla partii
  utworzonej wcześniej (np. numer z GUI). Nie tworzą partii; numer podaje `--batch-number`.
  Po przyjęciu zgłoszenia runner czeka na potwierdzenie (`nextStage=1` dla etapu 0,
  `nextStage=2` dla etapu 1). Wymagają włączonego workera/relayera i indexera.
- Pole `startStage` (0..3, domyślnie `0`) mówi, od którego etapu zaczynają się kroki dodatnie.
  `0` opisuje pełny przebieg od nowej partii (dotychczasowa walidacja, kolejne od 0).
  Wartość `> 0` opisuje pojedynczy, samodzielny krok: np. `startStage: 1` + krok `stageId: 1`
  to zgłoszenie etapu 1 partii z potwierdzonym etapem 0. Dla `startStage > 0` runner
  **przed** zgłoszeniem sprawdza publiczną projekcję i wymaga `nextStage == stageId`
  (inaczej kończy `RunnerError` z komunikatem „stan partii nie pozwala na etap…” - bez
  wysyłania zgłoszenia, które backend i tak odrzuci).

Prosta komenda do pokazu (numer partii z GUI):

```bash
STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
  simulator/scripts/run-stage.sh --stage 0 --batch-number B-2026-0100
STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
  simulator/scripts/run-stage.sh --stage 1 --batch-number B-2026-0100
```

`--dry-run` sprawdza konfigurację i plan bez sieci. `--dry-run` i tryb accept-only nie są
dowodem E2E - dowodem jest `nextStage` z publicznej projekcji po potwierdzonym etapie.

## Dwa klucze i wznowienie (tydzień 6)

Nowe pola kroku:

- `action: submit | resume` (domyślnie `submit`). `resume` ponawia zgłoszenie tego
  samego etapu po `FAILED`/`REJECTED` (nowy raport i podpis); nie przesuwa licznika
  sekwencji, bo rozstrzyga je backend (reguła zastępowania). Stary podpis pozostaje
  w audycie - nic nie edytujemy.
- `approve` (lista podejść operatora QA), wykonywana po przyjęciu zgłoszenia etapu:
  `operator: primary | secondary` i `expect: { httpStatus (domyślnie 200), errorCode }`.
  Klucze operatora QA podaje CLI: `--qa-key` (primary), `--qa-key-alt` (secondary).
- `expect.completed: true` dla ostatniego etapu - runner czeka, aż projekcja pokaże
  `completed=true` (`nextStage` jest wtedy `null`).

| Scenariusz | Znaczenie |
|---|---|
| `ebike-two-keys.yaml` | pełna partia `0..3`; etap 2 (kontrola) z `approve` → `nextStage=3` → etap 3 → `completed` |
| `ebike-resume-after-rejected.yaml` | etap 0 `qaPassed=false` (REJECTED), potem `action: resume` → `nextStage=1` |
| `ebike-approval-same-address.yaml` | `--qa-key` = klucz stacji → approval `403` |
| `ebike-approval-no-role.yaml` | klucz bez roli QA → approval `403` |
| `ebike-approval-two-operators.yaml` | `primary` `200`, potem `secondary` `409 APPROVAL_CONFLICT` |
| `ebike-approval-expired.yaml` | approval po deadline → `410 CANDIDATE_EXPIRED` |

Scenariusze `approve` wymagają backendu z `POST /qa/candidates/{id}/approval` (W6-04)
oraz workera/relayera i indexera. Przypadki współbieżne (dwóch operatorów, wygaśnięcie)
mają deterministyczne pokrycie w testach backendu/kontraktu; scenariusze YAML są do
przebiegu na żywo. Uruchomienie: `scripts/run-two-keys.sh` (albo ręcznie z
`--batch-number` i `--qa-key`). Plan bez sieci: `--dry-run` (wypisuje krok `approve`
i `completed`).

## Odporność i konkurencja (tydzień 7)

Scenariusze awarii i konkurencji bazowego systemu `0..3` (bez zmian formatu kroku).
Klucze/certyfikaty i adresy podaje CLI; pliki nie zawierają sekretów.

| Scenariusz | Znaczenie |
|---|---|
| `ebike-certificate-invalid.yaml` | krok negatywny: certyfikat odrzucony przez backend (`403 CERTIFICATE_INVALID`). Uruchom z `--certificate shared/fixtures/station-certificate-expired.json` (wygasły) albo `-untrusted-issuer.json` (wystawca spoza allowlisty). Lokalny preflight nie sprawdza okna ważności ani allowlisty - odrzucenie pochodzi z API. |
| `ebike-certificate-revoked.yaml` | krok negatywny: ważny certyfikat, ale stacja odwołana on-chain (`revokeStation`) -> `403`. Bez konkretnego `errorCode` (rozróżnienie kodów należy do backendu). |
| `ebike-idempotent-retry.yaml` | retry tego samego zgłoszenia: uruchom z `--repeat-submit 10` (patrz niżej). |

Nowe pole trybu uruchomienia (nie scenariusza): `--repeat-submit N` (domyślnie `1`).
Dla każdego **dodatniego** kroku runner wysyła ten sam podpisany raport `N` razy
**identycznymi bajtami** i wymaga jednego `commandId` (idempotencja po digescie; brak
nonce - DEC-09). Inny `commandId` to błąd (`RunnerError`). To pokaz „10 ponowień = 1
efekt”; krok negatywny nie jest ponawiany. `--dry-run` wypisuje liczbę ponowień.

Uruchomienie na żywo (wymaga workera/relayera i indexera):

```bash
# 10x retry = 1 efekt (partia utworzona przez operatora)
STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
  simulator/scripts/run-stage.sh --stage 0 --batch-number B-2026-0100   # bez retry
# albo przez runner z --repeat-submit 10 (skrypt run-concurrency.sh robi to samo)
```

Skrypty `scripts/run-concurrency.sh` (dwie stacje równolegle + 10x retry) i
`scripts/run-resilience.sh` (awaria Kubo/RPC + restart backendu) opisuje
`scripts/README.md`. Podmianę raportu pokazuje `scripts/demo-tamper.sh`.

## Pełny łańcuch dostaw (tydzień 8, DEC-18)

`ebike-full-genealogy-delivery.yaml` to **scenariusz łańcucha** (osobny model
`SupplyChainScenario` w `scenario.py`, nie pojedyncza partia): drzewo 6 partii od
śrubki do sklepu. Uruchamia go `--supply-chain-scenario` (nie `--scenario`).

Format (nowe pola, poza starym `Scenario`):

- `batches:` lista partii w kolejności topologicznej (komponent przed produktem),
  każda z `key` (symboliczna referencja, np. `SCREWS`), `productType`, `dppMetadata`,
  `components` (komponenty początkowe), `link` (dopięte przyrostowo) i `steps`.
- Krok `SupplyChainStep` to etap produkcji (`stageId` 0..3, opcjonalne `approve` na
  etapie 2) albo checkpoint transportu (`checkpoint:` z `profileDeliveryV1`):
  `stageId: 4` + `delivered: false` to przystanek `IN_TRANSIT`, `delivered: true`
  kończy partię; `stageId` 0..3 + `delivered: false` to transfer międzyfabryczny.
- `recall:` (opcjonalnie) ogłasza akcję serwisową po krokach partii.

Numery partii nadaje backend (`B-2026-0001..0006`); scenariusz wiąże je z `key`
po odpowiedzi `POST /batches`. Skrypt: `scripts/demo-full-supply-chain.sh`.
Scenariusz zakłada certyfikat stacji z etapami **0..4** (stageMask 31).

```bash
# podgląd planu bez sieci
python -m supply_chain_simulator --supply-chain-scenario \
  scenarios/ebike-full-genealogy-delivery.yaml --dry-run \
  --station-key ... --certificate ... --verifying-contract 0x... --qa-key ...
```

## Wynik W4-11 (2026-11-24)


Sprawdzone na realnym stosie (Anvil 31337, Kubo, PostgreSQL) przez `run-vertical.sh`
oraz `cast`:

| Sprawdzenie | Wynik |
|---|---|
| login SIWE operatora + `POST /batches` | `202`, polecenie utworzone (`58e5fa00…`) |
| indexer: `BatchCreated` → projekcja | `GET /batch-numbers/B-2026-0100` → `nextStage: 0`, `stale: false` |
| `completeStage` etapu 0 (podpis stacji + CID z Kubo) | `getBatch` → `nextStage = 1`; projekcja → `nextStage: 1` |
| CID/hash | bajty z Kubo (279 B) → Keccak == `reportHash` == `stage_projections.report_hash` |
| tryb czekania runnera | `etap 0: qaPassed=True status=ACCEPTED outcome=None nextStage=1` |

**Blokada automatycznego pionu (W4-04):** sender relayera podpisuje transakcję typu
`0x04` (EIP-7702) zamiast `0x02` (EIP-1559) i z pomieszanymi polami, więc Anvil ją
odrzuca, a polecenia kończą `FAILED SEND_REJECTED`; żadna transakcja nie trafia do
łańcucha. Poprawka: użyć przeciążenia EIP-1559 bez `authorizationList`. Szczegóły:
[week4-summary](../../docs/planning/weekly/week4/week4-summary.md).

## Wynik W3-11 (2026-11-23)

Kanoniczne uruchomienie: `backend/scripts/local-e2e/run-e2e.sh` (stos Compose, kontrakt,
backend, stacja, scenariusz). Przebieg zakończony sukcesem (5/5), `202` na oba kroki:

```text
scenariusz ebike-happy-path: partia 0x79709e7401c7c94e8c6439dd2cd3729509c3c33d6b80b2df940e9c435df582f1 (2 kroki)
  etap 0: qaPassed=True status=ACCEPTED outcome=None nextStage=0
  etap 1: qaPassed=True status=ACCEPTED outcome=None nextStage=0
```

`outcome=None` i `nextStage=0` są oczekiwane: harness nie włącza workera/relayera
(`start-backend.sh` nie ustawia `RELAYER_WORKER_ENABLED`), więc nie powstaje
`StageCompleted`/`StageRejected`, a indexer nie ma czego potwierdzić. To nie jest
"udawane" potwierdzenie - polecenia trwale leżą jako `ACCEPTED` w bazie.

Zgłoszenia przez lokalne API (backend z E2E, certyfikaty fixture'ów wstawione do
`station_certificates`, okno deadline powiększone dla stałych `deadline` z fixture'ów):

| Sprawdzenie | Wynik | HTTP / kod |
|---|---|---|
| poprawne zgłoszenie (świeży certyfikat stacji) ×10 | ten sam `commandId`, jedno polecenie | `202`, `8ed4d701…` |
| zgłoszenie po restarcie backendu (te same bajty) | ten sam `commandId` | `202`, `a122f9b0…` |
| `report-profile-violation-stage0..3.json` | naruszenie profilu | `422 PROFILE_VIOLATION` |
| `report-valid-stage0.json` ze zmutowanym podpisem | zły podpis | `403 INVALID_SIGNATURE` |
| `report-valid-stage0.json` z nieznanym `stationCertificateId` | brak certyfikatu | `403 CERTIFICATE_INVALID` |
| `station-certificate-expired.json` | certyfikat wygasły | `403 CERTIFICATE_INVALID` |
| `station-certificate-untrusted-issuer.json` | wystawca spoza allowlisty | `403 CERTIFICATE_INVALID` |
| `report-valid-stage0.json` bez zmian | `issuedAt` w przyszłości | `403 CERTIFICATE_INVALID` |

Ustalenie: statyczne fixture'y mają `issuedAt = 1800000000`, czyli **przyszłość**
względem zegara rzeczywistego, a weryfikator odrzuca `now < issuedAt`
(`NOT_YET_VALID`). Dlatego harness wystawia certyfikat z bieżącym `issuedAt`
(`prepare-station.sh --issued-at` domyślnie teraz) i tylko taki certyfikat przechodzi
pozytywną ścieżkę. Fixture'y nadają się do testów negatywnych i do walidacji schematu,
ale nie do "na żywo" pozytywnego przyjęcia bez re-generacji czasu.

Idempotencja i trwałość są też pokryte testem backendu
`backend/src/test/java/pl/pz/supplyblockchain/api/StageSubmissionIT.java`
(10 identycznych POST-ów → jedno `commandId`, także po wyczyszczeniu kontekstu
persystencji). Odczyt `GET /api/v1/commands/{id}` wymaga tokenu Bearer (SIWE), więc
scenariusz pozostaje accept-only, a prywatny status polecenia czyta frontend.
