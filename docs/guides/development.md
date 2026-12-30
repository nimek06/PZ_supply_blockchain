# Jak rozpocząć i rozwijać projekt

## Wymagania

Pełna lista z instalacją: [REQUIREMENTS.md](../../REQUIREMENTS.md), sprawdzenie: `infrastructure/local/check-requirements.sh`.

- Git; JDK 21 z `javac` (sam JRE nie wystarczy); Foundry (`forge`, `cast`, `anvil`) - zainstaluj przez `foundryup`.
- Wspierana wersja Node.js zgodna z wybraną wersją Vite, npm (sprawdź, czy Twoja
  wersja Node jest wspierana przez Vite).
- Python 3.11+ w venv (suita testów symulatora, w tym `eth-account`, przechodzi na 3.12, 3.13 i 3.14);
  Docker z Compose do PostgreSQL, Anvil i Kubo.
- Do aplikacji nie potrzeba konta Pinaty, publicznego RPC ani kupowania tokenów.
  Anvil dostarcza konta z fikcyjnym saldem; klucze deweloperskie tylko lokalnie.
- Wyłącznie do dodatkowego skryptu dema Amoy w tygodniu 9: RPC, osobne konta
  testowe i testowy POL z faucetu. Szczegóły: [wariant 1](../decisions/local-blockchain-scope.md).

**Stan po tygodniu 3:** istnieją backend (z indexerem), kontrakty, symulator, adapter
Kubo i frontend ([podsumowanie](../planning/weekly/week3/week3-summary.md)). Lokalny
przebieg E2E stawiamy harnessem (sekcja „Lokalny przebieg E2E”); instrukcje
inicjalizacji poniżej dotyczą już tylko brakujących elementów.
Nie uruchamiaj generatora na całym repozytorium ani opcji nadpisującej README.
Generatory, które wymagają pustego folderu, uruchamiaj w tymczasowym katalogu;
przenieś wyłącznie potrzebne pliki po sprawdzeniu konfliktów i zachowaj instrukcje.

## Inicjalizacja modułów

### Kontrakty

W `contracts/` dodaj `foundry.toml`, przypnij kompilator, **jawny `evm_version`**
(dla dodatkowego dema sprawdź zgodność z Amoy) i zależności OpenZeppelin/forge-std.
Foundry ma używać istniejących `src`, `test`, `script`.
Sposób instalacji bibliotek musi być odtwarzalny; zapisz dokładne wersje/revizje.
Nie kopiuj kodu OpenZeppelin ręcznie. ABI i bytecode eksportuj przez
`forge inspect <Kontrakt> abi` oraz `bytecode` do `shared/abi/`.

### Backend

Wygeneruj projekt Spring Initializr: Java 21, Maven, aktualna wspierana wersja
Spring Boot (sprawdź cykl wsparcia i zgodność z Web3j/Jackson), pakiet
`pl.pz.supplyblockchain`. Dodaj Spring Web,
Validation, Data JPA, PostgreSQL, Flyway i Actuator. Dobierz zgodne moduły Flyway
dla PostgreSQL, jeśli wymaga ich wybrana wersja. Dodaj Web3j osobno i używaj go
tylko do kodowania wywołań i podpisu transakcji (bez `.send()` i
`DefaultGasProvider`; własny dostawca opłat EIP-1559).
EIP-712 i JCS weryfikuj ręcznie na wspólnym wektorze.
Przenieś `pom.xml`, Maven Wrapper oraz klasę startową do istniejącej struktury.
Nie włączaj WebFlux równolegle tylko po to, by wykonać wywołanie HTTP: wystarczy
Spring `RestClient` w wariancie MVC.

### Frontend

Wygeneruj szablon Vite `react-ts` z npm. Zachowaj `app/`, `features/`,
`components/` i `lib/`. Dodaj TanStack Query, Axios, router, Wagmi v2, Viem
i kompatybilny RainbowKit (wymaga WalletConnect/Reown `projectId`); Tailwind CSS
i shadcn/ui konfiguruj według wersji wybranych pakietów. QR: biblioteka
skanera wybrana w spike'u (T032; `html5-qrcode` jest słabo utrzymywana, kandydaci:
`qr-scanner`, `@yudiel/react-qr-scanner`) i `qrcode.react`. Kamera wymaga HTTPS:
skonfiguruj lokalny certyfikat deweloperski lub tunel.
Zapisz `package-lock.json`, ustaw TypeScript `strict`, skrypty lint/test/build.
PWA jest poza MVP.

### Symulator

Dodaj `pyproject.toml` z metadanymi, `requires-python = ">=3.11"`, układem `src`
oraz entry pointem CLI. Zależności: eth-account, Pydantic v2, httpx; generowanie
może początkowo używać standardowego `random`. Testy: pytest jako zależność dev.
Dodaj `__init__.py`, `__main__.py` i moduły opisane w README pakietu.
Wybierz i udokumentuj jeden sposób przypinania/odtwarzania zależności.

### Wspólne uruchomienie

Dodaj Compose dla PostgreSQL, lokalnego Anvil i Kubo w `infrastructure/local/`.
API, frontend i symulator początkowo uruchamiaj w osobnych terminalach.
Dodaj `.env.example` z pustymi wartościami sekretów i opisem zmiennych.
Kubo/Anvil to docelowe środowisko aplikacji także na pokazie, nie fallback.
W testach awarii stosuj kontrolowane stuby. Nie dodawaj adaptera Pinata ani
automatycznego przełączania na publiczne RPC.

Lokalny portfel pozostaje potrzebny do SIWE i podpisów QA, nie do opłacania
transakcji użytkownika. Dodaj sieć Anvil (31337) i używaj kont tylko testowych.
Na telefonie `localhost` oznacza telefon: URL aplikacji, gateway i RPC muszą być
osiągalne w LAN, a kamera wymaga HTTPS. Nie wystawiaj publicznie RPC Anvila ani
API administracyjnego Kubo.

## Lokalny przebieg E2E

Kanoniczne uruchomienie pionu lokalnego (PostgreSQL, Anvil, Kubo, kontrakty, backend,
stacja, symulator) opisuje
[backend/scripts/running-local-e2e.md](../../backend/scripts/running-local-e2e.md):

```bash
cp infrastructure/local/.env.example infrastructure/local/.env   # raz; ustaw POSTGRES_PASSWORD
./backend/scripts/local-e2e/run-e2e.sh
```

Wymagania: Docker + `docker compose` (użytkownik w grupie `docker`, bez `sudo`),
JDK 21, Python 3, `jq`, `curl`, `shasum`. Runner resetuje łańcuch Anvil i odtwarza bazy
`supplychain_e2e` oraz `supplychain_e2e_test`. Po zakończeniu kontenery zostają
uruchomione — `cd infrastructure/local && docker compose down` je zatrzyma (wolumeny
zostaną); `docker compose down -v` jest nieodwracalnym resetem danych.

Po tygodniu 3 harness nie włącza workera/relayera, więc kroki kończą się na trwałym
`202` (`ACCEPTED`) bez `outcome`; potwierdzony pion on-chain (worker, indexer,
projekcje) to tydzień 4. Wyniki i jawnie otwarte punkty: [week3-summary](../planning/weekly/week3/week3-summary.md).

### Pion partia → etap 0 (tydzień 4)

Worker/relayer i indexer włączamy razem z backendem:

```bash
RELAYER_WORKER_ENABLED=true RELAYER_PRIVATE_KEY=<klucz Anvil #3> \
CHAIN_INDEXER_ENABLED=true \
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Pion wykonuje `simulator/scripts/run-vertical.sh`: operator tworzy partię przez SIWE
(`create-batch.sh`), stacja zgłasza etap 0 i czeka na `nextStage=1` z publicznej
projekcji. Wyniki, dowody i lista braków:
[week4-summary](../planning/weekly/week4/week4-summary.md) oraz `simulator/scenarios/README.md`.

**Aktualizacja (tydzień 5):** poprzednie blokady są rozwiązane w `main`.
`Eip1559TransactionSigner` podpisuje transakcję typu `0x02` (PR #17, W5-04), a lokalny
deploy nadaje `OPERATOR_ROLE` i harness domyślnie włącza worker/relayer oraz indexer
(PR #18, W5-01..W5-03). Zachowanie z tygodnia 4 (transakcja typu `0x04` i `403
ROLE_MISSING`) opisuje [week4-summary](../planning/weekly/week4/week4-summary.md).

### Osobne kroki etapów 0 i 1 (pokaz, tydzień 5)

Gdy partia powstała już w GUI operatora, stację uruchamiamy **na jej numerze** -
bez tworzenia kolejnej partii:

```bash
STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
  simulator/scripts/run-stage.sh --stage 0 --batch-number B-2026-0100
STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
  simulator/scripts/run-stage.sh --stage 1 --batch-number B-2026-0100
```

`run-stage.sh` wybiera scenariusz `ebike-stage-<etap>.yaml` (`startStage` w YAML).
Dla etapu 1 runner **przed** zgłoszeniem sprawdza publiczną projekcję i wymaga
`nextStage=1`, a po potwierdzeniu czeka na `nextStage=2` (`--wait-attempts`/`--wait-interval`).
`--dry-run` sprawdza plan bez sieci. Certyfikat stacji musi mieć aktualne `issuedAt`
(statyczne fixture'y są „z przyszłości”). Pełny pokaz w przeglądarce wymaga jeszcze
widoku historii i tworzenia partii z GUI (Kuba, W5-07..W5-09).

### Dwa klucze i wznowienie (tydzień 6)

Zamknięcie kontroli (etap 2) wymaga **dwóch niezależnych podpisów**: stacji
(`StageCompletion`) i operatora zmiany (`StageApproval`). Symulator jest stacją, a na
potrzeby odbioru gra też operatora QA osobnym kluczem. Najprościej — **cały pokaz
jednym poleceniem, bez flag** (sam stawia stos, kontrakt, backend, stację i klucz QA):

```bash
simulator/scripts/demo-two-keys.sh
```

Gdy stos już stoi, te same kroki uruchomisz pojedynczo (klucz QA i adresy podajesz sam):

```bash
STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... QA_KEY=<plik> \
  simulator/scripts/run-two-keys.sh              # pełna partia 0..3 z approve
BACKEND_URL=... VERIFYING_CONTRACT=0x... QA_KEY=<plik> \
  simulator/scripts/run-approve.sh --command-id <uuid>   # approve konkretnego kandydata
```

`run-two-keys.sh` tworzy partię (`create-batch.sh`) i uruchamia scenariusz
`ebike-two-keys.yaml`: etapy 0 i 1 (stacja), etap 2 (`approve` kluczem QA) i etap 3
(`completed`). Wymaga backendu z `POST /qa/candidates/{id}/approval` (W6-04),
workera/relayera i indexera. `--qa-key-alt` włącza drugiego operatora (konflikt).

Klucz operatora QA (`--qa-key`/`--qa-key-alt`) jest **osobny od klucza stacji**
(inny adres - wymóg kontraktu) i trzymany poza repozytorium (0600). Wznowienie:
`action: resume` w scenariuszu (`ebike-resume-after-rejected.yaml`) zgłasza nowy
raport tego samego etapu po `FAILED`/`REJECTED` według reguły zastępowania; stary
podpis zostaje w audycie. `--dry-run` wypisuje plan (krok `approve`, `completed`)
bez sieci. Odbiór w przeglądarce z portfelem QA i pełny ranking paszportu to
`docs/planning/weekly/week6/week6-plan.md` (W6-12).

### Pełny łańcuch dostaw i Instant Recall (tydzień 8)

Pełna prezentacja od śrubki do sklepu (DEC-18) to jedna komenda - stawia stos,
kontrakt, backend (worker+indexer), stację z certyfikatem etapów 0..4 (stageMask 31),
klucze operatora i QA, a potem drzewo 6 partii i genealogię:

```bash
simulator/scripts/demo-full-supply-chain.sh          # SCREWS/CELLS/FRAME/MOTOR -> BATTERY -> EBIKE
```

Instant Recall (akcja serwisowa na ogniwach) + instrukcja Live Tamper, na już
działającym stosie i drzewie partii:

```bash
simulator/scripts/demo-recall-and-tamper.sh          # recall B-2026-0002 -> /impact Bateria+E-Bike
```

Plan bez sieci: `python -m supply_chain_simulator --supply-chain-scenario
scenarios/ebike-full-genealogy-delivery.yaml --dry-run --station-key ... --certificate ...
--verifying-contract 0x... --qa-key ...` (oraz `demo-recall-and-tamper.sh --dry-run`).
Recall pojedynczej partii bez skryptu: `--recall-batch B-2026-0002 --operator-key ...
--backend-url ... --kubo-url ...`. Szczegóły i wyniki: `docs/guides/testing.md`
(sekcja tygodnia 8) oraz `docs/planning/weekly/week8/week8-summary.md`.

## Komendy po inicjalizacji

Uruchamiaj każdą grupę z katalogu jej modułu. Skrypty npm i entry point Python
trzeba najpierw zdefiniować zgodnie z powyższymi instrukcjami.

| Moduł | Sprawdzenie | Uruchomienie lokalne |
|---|---|---|
| contracts | `forge fmt --check`, `forge build`, `forge test` | `anvil` |
| backend | `./mvnw verify` | `./mvnw spring-boot:run -Dspring-boot.run.profiles=local` |
| frontend | `npm ci`, `npm run lint`, `npm run test -- --run`, `npm run build` | `npm run dev` |
| simulator | utwórz venv, `python -m pip install -e ".[dev]"`, `python -m pytest` | `python -m supply_chain_simulator --help` |

W Pythonie aktywuj venv zanim instalujesz zależności. Nie instaluj zależności
projektu globalnie. `npm ci` wymaga istniejącego i zgodnego lockfile.

## Kolejność pracy zespołu

Przed pisaniem reguł przeczytajcie [zmiany v2](../project/changes-v2.md) i pięć rozwinięć:
[produkcja](../rules/production-rules.md), [poprawki](../rules/corrections.md),
[dwa klucze](../rules/quality-approval.md), [certyfikaty](../rules/station-identity.md)
i [uprawnienia/logowanie](../rules/access-control.md).
Ogólna marszruta jest wybrana, a scenariuszem referencyjnym jest e-bike
([scenariusz](../project/product-scenario.md)); progi pomiarowe są demonstracyjne (DEC-02, profile v1).
Recovery jest wybrane (DEC-09).
Podział zadań: [team-split](../planning/team-split.md); pierwszy tydzień: [week1-plan](../planning/weekly/week1/week1-plan.md).

1. Przeczytajcie [mapę zgodności z PDF](../project/source-alignment.md) i
   [plan 12 tygodni](../planning/plan.md). Potwierdźcie zmiany v2 i decyzje.
2. Osoba 4 generuje wektory (`StageCompletion`, `StageApproval`, certyfikat);
   osoby 1, 2 i 3 weryfikują je w Solidity, Javie i TS.
3. Osoba 1 rozwija kontrakt, testuje, wdraża lokalnie i eksportuje ABI/adres.
4. Osoba 2 zaczyna od walidacji i trwałego `202`, potem dodaje IPFS i worker.
5. Osoba 4 zaczyna od jednego podpisanego zgłoszenia, potem buduje scenariusze.
6. Osoba 3 tworzy widoki na wspólnych fixture'ach; nie wymyśla innego formatu API.
7. Zespół uruchamia jeden pełny przepływ, restart workera, błędny podpis i QA fail.
8. Lokalny odbiór pionowy w tygodniu 5, próba pełnej prezentacji w tygodniu 9.
   Osoba 1 wykonuje osobne dodatkowe demo kontraktu Amoy skryptem (T029),
   bez wdrażania backendu/frontendu/indexera i bez Pinaty. Wyniki albo przeszkody
   zapisuje jawnie; nie blokuje to lokalnego MVP.

Backend i kontrakty mają osiągnąć podstawową integrację w tygodniach 4-5.
Osoba 4 koordynuje również testy systemowe i dokumentację, nie tylko symulator.
Nie wdrażamy fizycznej hali ani produkcyjnego PKI; to programowy prototyp.

## Zasady pisania kodu

- Małe klasy/moduły z nazwą od odpowiedzialności; bez pustych abstrakcji na zapas.
- Java: `PascalCase` klas, `camelCase` metod; DTO jako records, constructor injection.
- Python: `snake_case`, adnotacje typów własnego kodu, rozdziel modele, podpis i HTTP.
- TypeScript: `PascalCase` komponentów, `use...` hooków, brak `any` zamiast modelu.
- Solidity: jawna widoczność, custom errors, zdarzenia, sprawdzenie ról i podpisu.
- Logi zawierają correlation/command/transaction ID, nie klucze i całe sekrety.
- Błędy mają jawne statusy; brak usługi nie zwraca pustej historii jako sukcesu.
- Komentarze wyjaśniają trudne decyzje, nie powtarzają instrukcji z kodu.

## Zmiany integracyjne i przegląd

W jednym PR aktualizuj źródła, bezpośrednią dokumentację i testy. Zmiana ABI
wymaga eksportu oraz ponownego generowania klienta Java. Zmiana DTO wymaga
OpenAPI, klienta TS, modeli Python i fixture'ów. Nie edytuj wygenerowanych
wrapperów ręcznie. Przed połączeniem zmian sprawdź kryteria z [testing](testing.md).
