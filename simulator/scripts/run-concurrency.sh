#!/usr/bin/env bash
# Odporność na konkurencję (tydzień 7, W7-10):
#   1) 10x retry tego samego zgłoszenia identycznymi bajtami -> jedno commandId,
#   2) dwie partie dla dwóch równoległych stacji (jeden relayer) -> brak kolizji
#      nonce i brak duplikatów (różne txHash etapu 0 w obu partiach).
#
# Stos (Compose), kontrakty, backend i stacja powstają osobno (patrz
# backend/scripts/running-local-e2e.md). Ten skrypt tylko wykonuje przebieg.
# Wymaga backendu z WŁĄCZONYM workerem/relayerem i indexerem.
#
# Użycie:
#   STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... ./run-concurrency.sh
#   ... ./run-concurrency.sh --dry-run      # plan bez sieci
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"

BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
RPC_URL="${RPC_URL:-http://127.0.0.1:8545}"
CHAIN_ID="${CHAIN_ID:-31337}"
VERIFYING_CONTRACT="${VERIFYING_CONTRACT:-}"
STATION_KEY="${STATION_KEY:-}"
CERTIFICATE="${CERTIFICATE:-}"
RETRY_COUNT="${RETRY_COUNT:-10}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"

DRY_RUN=0
if [ "${1:-}" = "--dry-run" ]; then DRY_RUN=1; fi

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }

simulator() { ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator "$@" ); }

# Po utworzeniu partii trzeba poczekać, aż indexer pokaże projekcję (nextStage=0).
# Bez tego zgłoszenie etapu trafia do backendu, zanim partia istnieje w projekcji,
# i worker kończy polecenie FAILED z `BATCH_NOT_FOUND` (nie jest to błąd podpisu).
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

STATION_KEY="$(realpath "$STATION_KEY")"
CERTIFICATE="$(realpath "$CERTIFICATE")"

run_args=(
  --backend-url "$BACKEND_URL" --rpc-url "$RPC_URL" --chain-id "$CHAIN_ID"
  --verifying-contract "$VERIFYING_CONTRACT" --station-key "$STATION_KEY"
  --certificate "$CERTIFICATE" --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL"
)

if [ "$DRY_RUN" = "1" ]; then
  simulator --scenario scenarios/ebike-idempotent-retry.yaml --dry-run \
    --repeat-submit "$RETRY_COUNT" --batch-number B-2026-0001 \
    --station-key "$STATION_KEY" --certificate "$CERTIFICATE" \
    --verifying-contract "$VERIFYING_CONTRACT"
  simulator --scenario scenarios/ebike-stage-0.yaml --dry-run \
    --batch-number B-2026-0001 \
    --station-key "$STATION_KEY" --certificate "$CERTIFICATE" \
    --verifying-contract "$VERIFYING_CONTRACT"
  echo "dry-run: OK (plan retry i dwóch stacji bez sieci)"
  exit 0
fi

echo "== health backendu =="
curl -fsS "$BACKEND_URL/actuator/health" >/dev/null || fail "backend nie odpowiada na $BACKEND_URL/actuator/health"

step "1/2 ${RETRY_COUNT}x retry identycznego zgłoszenia (jedno commandId)"
BN_RETRY="$(BACKEND_URL="$BACKEND_URL" "$SIMULATOR_DIR/scripts/create-batch.sh")"
echo "partia retry: $BN_RETRY"
wait_for_batch "$BN_RETRY"
simulator --scenario scenarios/ebike-idempotent-retry.yaml --batch-number "$BN_RETRY" \
  --repeat-submit "$RETRY_COUNT" "${run_args[@]}"
retry_id="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BN_RETRY" | jq -r .batchId)"
retry_hist="$(curl -sS "$BACKEND_URL/api/v1/batches/$retry_id/history" | jq -r '.items | length')"
[ "$retry_hist" = "1" ] || fail "${RETRY_COUNT}x retry utworzyło $retry_hist wpisów historii (oczekiwano 1)"
echo "OK: ${RETRY_COUNT}x retry -> 1 wpis historii (etap 0)"

step "2/2 dwie partie, dwie stacje równolegle (jeden relayer)"
BN_A="$(BACKEND_URL="$BACKEND_URL" "$SIMULATOR_DIR/scripts/create-batch.sh")"
BN_B="$(BACKEND_URL="$BACKEND_URL" "$SIMULATOR_DIR/scripts/create-batch.sh")"
echo "partie: $BN_A, $BN_B"
wait_for_batch "$BN_A"
wait_for_batch "$BN_B"

log_a="$(mktemp)"; log_b="$(mktemp)"
simulator --scenario scenarios/ebike-stage-0.yaml --batch-number "$BN_A" "${run_args[@]}" >"$log_a" 2>&1 &
pid_a=$!
simulator --scenario scenarios/ebike-stage-0.yaml --batch-number "$BN_B" "${run_args[@]}" >"$log_b" 2>&1 &
pid_b=$!
status_a=0; wait "$pid_a" || status_a=$?
status_b=0; wait "$pid_b" || status_b=$?
cat "$log_a"; cat "$log_b"
[ "$status_a" = "0" ] || fail "stacja A nie potwierdziła etapu 0 (patrz log powyżej)"
[ "$status_b" = "0" ] || fail "stacja B nie potwierdziła etapu 0 (patrz log powyżej)"

id_a="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BN_A" | jq -r .batchId)"
id_b="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BN_B" | jq -r .batchId)"
tx_a="$(curl -sS "$BACKEND_URL/api/v1/batches/$id_a/history" | jq -r '.items[0].txHash')"
tx_b="$(curl -sS "$BACKEND_URL/api/v1/batches/$id_b/history" | jq -r '.items[0].txHash')"
echo "txHash A: $tx_a"
echo "txHash B: $tx_b"
[ -n "$tx_a" ] && [ "$tx_a" != "null" ] || fail "brak txHash dla partii A"
[ -n "$tx_b" ] && [ "$tx_b" != "null" ] || fail "brak txHash dla partii B"
[ "$tx_a" != "$tx_b" ] || fail "obie partie mają ten sam txHash (duplikat/kolizja nonce)"

echo
echo "GOTOWE: ${RETRY_COUNT}x retry = 1 efekt, dwie równoległe stacje bez kolizji nonce."
