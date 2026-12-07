#!/usr/bin/env bash
# Pełna partia 0..3 z dwoma kluczami: operator tworzy partię, stacja zgłasza
# etapy 0..3, a etap kontroli (2) zatwierdza operator zmiany kluczem QA.
# Stos (Compose), kontrakty i backend stawiamy osobno (patrz
# backend/scripts/running-local-e2e.md); ten skrypt tylko wykonuje przebieg.
#
# Wymaga backendu z WŁĄCZONYM workerem/relayerem i indexerem oraz endpointem
# `POST /qa/candidates/{id}/approval` (W6-04):
#   RELAYER_WORKER_ENABLED=true RELAYER_PRIVATE_KEY=<klucz Anvil #3> CHAIN_INDEXER_ENABLED=true
#
# Użycie:
#   STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... QA_KEY=<plik> ./run-two-keys.sh
#   ... ./run-two-keys.sh --dry-run      # tylko plan, bez sieci
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"

BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
RPC_URL="${RPC_URL:-http://127.0.0.1:8545}"
CHAIN_ID="${CHAIN_ID:-31337}"
VERIFYING_CONTRACT="${VERIFYING_CONTRACT:-}"
STATION_KEY="${STATION_KEY:-}"
CERTIFICATE="${CERTIFICATE:-}"
QA_KEY="${QA_KEY:-}"
QA_KEY_ALT="${QA_KEY_ALT:-}"
SCENARIO="${SCENARIO:-scenarios/ebike-two-keys.yaml}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"

DRY_RUN=0
if [ "${1:-}" = "--dry-run" ]; then
  DRY_RUN=1
fi

fail() { echo "error: $*" >&2; exit 1; }

simulator() {
  ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator "$@" )
}

[ -n "$VERIFYING_CONTRACT" ] || fail "ustaw VERIFYING_CONTRACT (adres z shared/deployments/)"
[ -n "$STATION_KEY" ] || fail "ustaw STATION_KEY (plik klucza stacji 0600)"
[ -n "$CERTIFICATE" ] || fail "ustaw CERTIFICATE (plik certyfikatu stacji)"
[ -n "$QA_KEY" ] || fail "ustaw QA_KEY (plik klucza operatora QA 0600)"
[ -f "$STATION_KEY" ] || fail "brak pliku klucza stacji: $STATION_KEY"
[ -f "$CERTIFICATE" ] || fail "brak pliku certyfikatu: $CERTIFICATE"
[ -f "$QA_KEY" ] || fail "brak pliku klucza QA: $QA_KEY"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] || fail "brak venv symulatora ($SIMULATOR_DIR/.venv)"

STATION_KEY="$(realpath "$STATION_KEY")"
CERTIFICATE="$(realpath "$CERTIFICATE")"
QA_KEY="$(realpath "$QA_KEY")"
QA_KEY_ALT_ARG=()
if [ -n "$QA_KEY_ALT" ]; then
  QA_KEY_ALT_ARG=(--qa-key-alt "$(realpath "$QA_KEY_ALT")")
fi

if [ "$DRY_RUN" = "1" ]; then
  simulator --scenario "$SCENARIO" --dry-run \
    --station-key "$STATION_KEY" --certificate "$CERTIFICATE" \
    --verifying-contract "$VERIFYING_CONTRACT" --qa-key "$QA_KEY" \
    "${QA_KEY_ALT_ARG[@]}"
  echo "dry-run: OK (plan pełnej partii 0..3 z approve bez sieci)"
  exit 0
fi

echo "== health backendu =="
curl -fsS "$BACKEND_URL/actuator/health" >/dev/null || fail "backend nie odpowiada na $BACKEND_URL/actuator/health"
echo "== chainId Anvila =="
cast chain-id --rpc-url "$RPC_URL" | grep -qx "$CHAIN_ID" || fail "chainId RPC != $CHAIN_ID"

echo "== partia (operator) =="
batch_number=$(BACKEND_URL="$BACKEND_URL" "$SIMULATOR_DIR/scripts/create-batch.sh")
echo "partia: $batch_number" >&2

echo "== pełna partia 0..3 z approve (stacja + operator QA) =="
simulator --scenario "$SCENARIO" --batch-number "$batch_number" \
  --backend-url "$BACKEND_URL" --rpc-url "$RPC_URL" --chain-id "$CHAIN_ID" \
  --verifying-contract "$VERIFYING_CONTRACT" \
  --station-key "$STATION_KEY" --certificate "$CERTIFICATE" --qa-key "$QA_KEY" \
  "${QA_KEY_ALT_ARG[@]}" \
  --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL"

echo "== historia i stan partii (ręcznie) =="
echo "curl -sS $BACKEND_URL/api/v1/batch-numbers/$batch_number | jq ."
echo "# historia: GET /api/v1/batches/{batchId}/history (batchId = keccak256(numeru))"
