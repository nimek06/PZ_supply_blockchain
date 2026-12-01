# Instrukcja pokazu — tydzień 5 (lokalnie)

**Status:** szkic. Komendy i skrypty przygotowane i sprawdzone na poziomie `--dry-run`
oraz testów modułu; **pełny przebieg w przeglądarce (W5-11) jeszcze nieodbyty**, bo w
`main` brakuje widoku tworzenia partii i historii z GUI (Kuba, W5-07..W5-09). Nie
zaliczaj nieprzeprowadzonych kroków jako sprawdzonych.

Cel: operator tworzy partię w GUI, a stacja zgłasza **dwa kolejne etapy tej samej
partii** przez `simulator/scripts/run-stage.sh`; publiczny widok pokazuje historię.
Zakres: [wariant 1 / DEC-17](../../../decisions/local-blockchain-scope.md), plan:
[tydzień 5](../week5-plan.md), [plan Roberta](../week5/plans/robert-plan.md).

## Wymagania

- Linux, macOS lub Windows przez **WSL2** (powłoka Bash); na Windows integracja Docker
  Desktop z dystrybucją WSL.
- Docker + `docker compose` (użytkownik w grupie `docker`, bez `sudo`), JDK 21,
  Python 3.11+ z `venv`, `jq`, `curl`, `shasum`, Foundry (`forge`/`cast`) lub obraz Foundry.
- Node 22.12+ i `npm` dla frontendu. Portfel z przeglądarką (MetaMask).

## Konta i portfel

Tylko publiczne konta deweloperskie Anvila, **wyłącznie lokalnie** (chainId 31337);
nigdy na Amoy.

| Konto | Adres | Rola |
|---|---|---|
| Anvil #0 | `0xf39F…2266` | admin, wystawca certyfikatów |
| Anvil #1 | `0x7099…79C8` | stacja ST-001 (podpisuje raporty) |
| Anvil #2 | `0x3C44…93BC` | operator zmiany QA |
| **Anvil #3** | `0x90F7…b906` | **relayer i operator produkcji — tworzy partie** |

W MetaMask: dodaj sieć (RPC `http://127.0.0.1:8545` albo `http://localhost:5173/rpc`,
chain ID `31337`, waluta `ETH`) i **zaimportuj konto Anvil #3** (operator tworzy partie).
Portfel tylko podpisuje (SIWE); transakcje wysyła relayer w backendzie.

## 1. Uruchomienie usług i backendu

**Najprościej (jedna komenda, bez parametrów):**

```bash
# raz: cp infrastructure/local/.env.example infrastructure/local/.env
simulator/scripts/demo-local.sh
```

`demo-local.sh` wykonuje kroki 1-6 tej instrukcji (bez GUI): stos, kontrakt, backend,
stacja, utworzenie partii, etap 0 i etap 1, stan i historia. Poniżej wariant ręczny,
gdy chcesz sterować każdym krokiem osobno.

```bash
# raz: przygotuj .env (hasło i ewentualnie port Postgresa)
cp infrastructure/local/.env.example infrastructure/local/.env

# wspólny katalog na klucz/certyfikat/logi dla wszystkich kroków (ręczne uruchomienie)
export E2E_WORKDIR="$PWD/backend/scripts/tmp/demo-$(date +%s)"

./backend/scripts/local-e2e/setup-stack.sh        # Postgres, Anvil, Kubo (resetuje Anvil)
./backend/scripts/local-e2e/deploy-contracts.sh   # kontrakt, role, stacja ST-001
./backend/scripts/local-e2e/start-backend.sh      # backend z workerem/relayerem + indexerem
./backend/scripts/local-e2e/prepare-station.sh    # klucz i certyfikat z bieżącym issuedAt
```

`start-backend.sh` domyślnie ustawia `RELAYER_WORKER_ENABLED=true` i włącza indexer, więc
pion przez workera działa. **Nie uruchamiaj w trakcie pokazu `run-e2e.sh`** — resetuje
Anvil i odtwarza bazy E2E.

## 2. Frontend

```bash
cd frontend
npm ci
npm run dev     # http://localhost:5173
```

## 3. Utworzenie partii w GUI

1. Otwórz `http://localhost:5173`, zaloguj się SIWE (MetaMask) kontem Anvil #3.
2. Utwórz partię; poczekaj na `CONFIRMED` i zanotuj numer `B-RRRR-NNNN` z GUI.
   `202` to tylko przyjęcie polecenia, nie ukończenie.
3. Otwórz publiczny widok tej partii — historia etapów jest jeszcze pusta.

## 4. Zgłoszenie etapów 0 i 1 (symulator stacji)

Osobne kroki na numerze z GUI (partia **nie** jest tworzona ponownie):

```bash
export STATION_KEY="$E2E_WORKDIR/station.key"
export CERTIFICATE="$E2E_WORKDIR/station-certificate.json"   # run-stage.sh czyta CERTIFICATE
export VERIFYING_CONTRACT="$(jq -r .address shared/deployments/local.json)"

BATCH=B-2026-0100   # podstaw numer z GUI
simulator/scripts/run-stage.sh --stage 0 --batch-number "$BATCH"   # oczekiwane nextStage=1
simulator/scripts/run-stage.sh --stage 1 --batch-number "$BATCH"   # oczekiwane nextStage=2
```

Po każdym kroku odśwież widok w GUI i pokaż nowy wpis historii. `run-stage.sh` przed
zgłoszeniem etapu 1 sprawdza publiczną projekcję (`nextStage=1`); zły stan kończy się
komunikatem „stan partii nie pozwala na etap…”, bez wysyłania zgłoszenia.

## 5. Sprawdzenie historii i integralności

```bash
curl -sS "http://127.0.0.1:8080/api/v1/batch-numbers/$BATCH" | jq .
batch_id=$(curl -sS "http://127.0.0.1:8080/api/v1/batch-numbers/$BATCH" | jq -r .batchId)
curl -sS "http://127.0.0.1:8080/api/v1/batches/$batch_id/history" | jq .
```

Sprawdź: dwa wpisy `COMPLETED` etapów 0 i 1 w kolejności, CID, `reportHash`, hash
transakcji i numer bloku; `nextStage=2`. Otwórz publiczny widok ponownie po numerze i po
`reload` przeglądarki (bez portfela) — historia nie może zniknąć.

## 6. Bezpieczne zatrzymanie

```bash
kill "$(cat "$E2E_WORKDIR/backend.pid")"          # zatrzymuje backend z workera
cd infrastructure/local && docker compose down    # kontenery stop; dane zostają
```

- `docker compose down` **zachowuje** wolumeny i dane.
- `docker compose down -v` to **nieodwracalny reset** Anvila i bazy — osobna, świadoma
  operacja, nie część pokazu.
- Ponowne `run-e2e.sh` (albo `setup-stack.sh`) resetuje Anvil i bazy E2E.

## Znane ograniczenia (stan 2026-11-30)

- **GUI (W5-07..W5-09) jeszcze nie ma w `main`** — kroki 3 i 5 są przygotowane, ale
  niezweryfikowane w przeglądarce. To blokuje odbiór W5-11.
- `run-e2e.sh` nadal woła `run-simulator.sh` ze stałym numerem partii
  (`ebike-happy-path`) bez utworzenia partii; przy włączonym workerze takie zgłoszenie
  skończy się `FAILED`. Dlatego pokaz używa kroków ręcznych (sekcja 1) + `run-stage.sh`.
- Certyfikat stacji musi mieć aktualne `issuedAt`; statyczne fixture'y są „z przyszłości”
  i backend je odrzuca (`prepare-station.sh` wystawia certyfikat z bieżącym czasem).
- `run-stage.sh` korzysta z `simulator/.venv`; w innym środowisku utwórz je
  (`uv venv --python 3.12 simulator/.venv` + `uv pip install -e "simulator[dev]"`).

## Sprawdzone platformy

| Platforma | Stan |
|---|---|
| Linux (środowisko Roberta) | **sprawdzone 2026-11-30**: pion przez workera (partia → etap 0 → etap 1 → historia API, `nextStage=2`, CID→hash zgodne); **przebieg GUI nieodbyty** |
| macOS | wymagania jak w `backend/scripts/running-local-e2e.md`; niesprawdzone |
| Windows (WSL2) | wymagania jak wyżej; niesprawdzone |
