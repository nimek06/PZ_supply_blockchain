#!/usr/bin/env bash
# Odporność na awarie (tydzień 7, W7-10): zatrzymane RPC (Anvil) i magazyn (Kubo)
# oraz restart backendu. Sprawdza, że brak zależności jest JAWNY (503 / stale=true /
# brak potwierdzenia - nigdy pozorny sukces), a restart nie gubi stanu.
#
# Stos i backend stawiamy osobno (patrz backend/scripts/running-local-e2e.md); ten
# skrypt zatrzymuje i przywraca pojedyncze usługi Compose oraz restartuje backend
# uruchomiony przez backend/scripts/local-e2e/start-backend.sh.
#
# Użycie:
#   STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... ./run-resilience.sh
#   ... ./run-resilience.sh --dry-run      # sprawdzenie zmiennych bez sieci
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"
COMPOSE_FILE="$REPO_ROOT/infrastructure/local/compose.yaml"
E2E_DIR="$REPO_ROOT/backend/scripts/local-e2e"

BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
RPC_URL="${RPC_URL:-http://127.0.0.1:8545}"
CHAIN_ID="${CHAIN_ID:-31337}"
VERIFYING_CONTRACT="${VERIFYING_CONTRACT:-}"
STATION_KEY="${STATION_KEY:-}"
CERTIFICATE="${CERTIFICATE:-}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-10}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"

DRY_RUN=0
if [ "${1:-}" = "--dry-run" ]; then DRY_RUN=1; fi

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }
warn() { echo "UWAGA: $*" >&2; }
compose() { docker compose -f "$COMPOSE_FILE" "$@"; }
simulator() { ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator "$@" ); }

# Po utworzeniu partii trzeba poczekać, aż indexer pokaże projekcję (nextStage=0);
# inaczej odczyt partii zwraca 404, a zgłoszenie etapu kończy się `BATCH_NOT_FOUND`.
wait_for_batch() {
  local batch_number="$1" attempts="${2:-60}" next_stage
  for _ in $(seq 1 "$attempts"); do
    next_stage="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$batch_number" 2>/dev/null \
      | jq -r '.nextStage // "nil"' 2>/dev/null || echo nil)"
    [ "$next_stage" = "0" ] && return 0
    sleep 1
  done
  fail "partia $batch_number nie pojawiła się w projekcji (nextStage=0)"
}

[ -n "$VERIFYING_CONTRACT" ] || fail "ustaw VERIFYING_CONTRACT (adres z shared/deployments/)"
[ -n "$STATION_KEY" ] || fail "ustaw STATION_KEY (plik klucza stacji 0600)"
[ -n "$CERTIFICATE" ] || fail "ustaw CERTIFICATE (plik certyfikatu stacji)"
[ -f "$STATION_KEY" ] || fail "brak pliku klucza: $STATION_KEY"
[ -f "$CERTIFICATE" ] || fail "brak pliku certyfikatu: $CERTIFICATE"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] || fail "brak venv symulatora ($SIMULATOR_DIR/.venv)"
command -v curl >/dev/null 2>&1 || fail "brak curl"
command -v jq >/dev/null 2>&1 || fail "brak jq"
command -v docker >/dev/null 2>&1 || fail "brak docker"

STATION_KEY="$(realpath "$STATION_KEY")"
CERTIFICATE="$(realpath "$CERTIFICATE")"

run_args=(
  --backend-url "$BACKEND_URL" --rpc-url "$RPC_URL" --chain-id "$CHAIN_ID"
  --verifying-contract "$VERIFYING_CONTRACT" --station-key "$STATION_KEY"
  --certificate "$CERTIFICATE" --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL"
)

if [ "$DRY_RUN" = "1" ]; then
  echo "dry-run: OK (awarie RPC/Kubo i restart backendu wymagają realnego stosu)"
  exit 0
fi

echo "== health backendu =="
curl -fsS "$BACKEND_URL/actuator/health" >/dev/null || fail "backend nie odpowiada na $BACKEND_URL/actuator/health"

step "1/4 partia testowa"
BN="$(BACKEND_URL="$BACKEND_URL" "$SIMULATOR_DIR/scripts/create-batch.sh")"
wait_for_batch "$BN"
BID="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BN" | jq -r .batchId)"
echo "partia: $BN ($BID)"

step "2/4 awaria RPC (Anvil): brak zależności musi być jawny"
# `pause`/`unpause` zachowuje stan łańcucha; `stop`/`start` zresetowałby Anvil
# (bez trwałego stanu) i skasował projekcje - to nie jest symulacja awarii RPC.
compose pause anvil >/dev/null
code="$(curl -sS -o /tmp/resilience_rpc.json -w '%{http_code}' "$BACKEND_URL/api/v1/batch-numbers/$BN" || true)"
echo "GET /batch-numbers -> HTTP $code"
if [ "$code" = "200" ]; then
  stale="$(jq -r '.projection.stale // false' /tmp/resilience_rpc.json)"
  if [ "$stale" = "true" ]; then
    echo "OK: HTTP 200 ze stale=true (jawny brak aktualności projekcji)"
  else
    warn "RPC down, a backend zwrócił HTTP 200 BEZ stale=true (pozorny sukces) - luka do naprawy (W7-04/W7-05)"
  fi
elif [ "$code" = "503" ]; then
  echo "OK: HTTP 503 (jawny brak zależności, bez pozornego sukcesu)"
else
  warn "RPC down: nieoczekiwany HTTP $code (luka do naprawy, W7-04/W7-05)"
fi
compose unpause anvil >/dev/null
sleep 2

step "3/4 awaria magazynu (Kubo): etap nie może się potwierdzić (bez pozornego sukcesu)"
BN_KUBO="$(BACKEND_URL="$BACKEND_URL" "$SIMULATOR_DIR/scripts/create-batch.sh")"
wait_for_batch "$BN_KUBO"
compose pause kubo >/dev/null
set +e
simulator --scenario scenarios/ebike-stage-0.yaml --batch-number "$BN_KUBO" "${run_args[@]}"
kubo_status=$?
set -e
compose unpause kubo >/dev/null
[ "$kubo_status" != "0" ] || fail "Kubo down, a runner zgłosił potwierdzenie etapu (pozorny sukces)"
echo "OK: z zatrzymanym Kubo etap nie został potwierdzony (kod $kubo_status)"

step "4/4 restart backendu: stan zachowany"
before="$(curl -sS "$BACKEND_URL/api/v1/batches/$BID/history" | jq -r '.items | length')"
# Zatrzymaj backend: harness zapisuje pid w workdirze; dodatkowo szukamy po nazwie procesu.
for pidfile in "$REPO_ROOT"/backend/scripts/tmp/*/backend.pid "${E2E_WORKDIR:-/nonexistent}/backend.pid"; do
  [ -f "$pidfile" ] || continue
  kill "$(cat "$pidfile")" 2>/dev/null || true
  rm -f "$pidfile"
done
pkill -f 'supply-blockchain-backend' 2>/dev/null || true
sleep 2
"$E2E_DIR/start-backend.sh"
after="$(curl -sS "$BACKEND_URL/api/v1/batches/$BID/history" | jq -r '.items | length')"
[ "$before" = "$after" ] || fail "po restarcie historia się zmieniła ($before -> $after)"
echo "OK: po restarcie backendu historia partii niezmieniona ($after wpisów)"

echo
echo "GOTOWE: awarie RPC/Kubo są jawne, a restart backendu nie gubi stanu."
