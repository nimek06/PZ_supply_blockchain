#!/usr/bin/env bash
# Pokaz lokalny w konsoli JEDNĄ komendą (bez GUI):
#   stos -> kontrakt+role -> backend(worker+indexer) -> stacja (świeży certyfikat)
#   -> partia (operator) -> etap 0 -> etap 1 -> stan i historia API.
#
# Ustawia za Ciebie wszystkie parametry (klucz, certyfikat, verifyingContract,
# adresy URL). Wystarczy uruchomić bez argumentów:
#
#   simulator/scripts/demo-local.sh
#
# Opcjonalnie:
#   --stage 0|1|both   które etapy zgłosić (domyślnie both)
#   --batch-number BN  użyj istniejącej partii zamiast tworzyć nową (dla --stage 1)
#
# Wymaga: Docker+Compose, JDK 21, Python 3 z venv symulatora, jq, curl, cast,
# oraz `cp infrastructure/local/.env.example infrastructure/local/.env` raz.
# UWAGA: setup-stack resetuje Anvil i bazy E2E (świadomy start od zera).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
E2E_DIR="$REPO_ROOT/backend/scripts/local-e2e"
SIMULATOR_DIR="$REPO_ROOT/simulator"
export PATH="${HOME}/.foundry/bin:${PATH}"

BATCH_NUMBER=""
STAGE="both"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }

usage() {
  cat <<'HELP'
Pokaz lokalny w konsoli (bez GUI). Uruchom bez argumentów:

  simulator/scripts/demo-local.sh

Opcje:
  --stage <0|1|both>   które etapy zgłosić (domyślnie both)
  --batch-number B-RRRR-NNNN   użyj istniejącej partii (nie twórz nowej)
  -h, --help           ta pomoc

Skrypt sam ustawia klucz/certyfikat stacji, verifyingContract i adresy backendu.
Startuje od zera i resetuje lokalny Anvil oraz bazy E2E.
HELP
}

while [ $# -gt 0 ]; do
  case "$1" in
    --stage) STAGE="${2:-}"; shift 2 ;;
    --batch-number) BATCH_NUMBER="${2:-}"; shift 2 ;;
    -h | --help) usage; exit 0 ;;
    *) fail "nieznana opcja: $1 (użyj --help)" ;;
  esac
done

case "$STAGE" in
  both | 0 | 1) ;;
  *) fail "--stage musi być 0, 1 albo both; jest: $STAGE" ;;
esac

[ -f "$REPO_ROOT/infrastructure/local/.env" ] ||
  fail "brak infrastructure/local/.env - skopiuj: cp infrastructure/local/.env.example infrastructure/local/.env"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] ||
  fail "brak venv symulatora ($SIMULATOR_DIR/.venv) - utwórz: uv venv --python 3.12 simulator/.venv && uv pip install -e \"simulator[dev]\""
command -v jq >/dev/null || fail "brak jq"
command -v cast >/dev/null || fail "brak cast (Foundry)"

# Zatrzymuje ewentualny backend z poprzednich uruchomień (port 8080 musi być wolny).
for pidfile in "$REPO_ROOT"/backend/scripts/tmp/*/backend.pid; do
  [ -f "$pidfile" ] || continue
  kill "$(cat "$pidfile")" 2>/dev/null || true
  rm -f "$pidfile"
done

export E2E_WORKDIR="${E2E_WORKDIR:-$REPO_ROOT/backend/scripts/tmp/demo-$(date +%s)}"
mkdir -p "$E2E_WORKDIR"
export BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
# UWAGA: nie eksportujemy RPC_URL/CHAIN_ID - deploy-local.sh --docker uruchamia forge
# wewnątrz kontenera i domyślnie używa http://anvil:8545; eksport RPC_URL=127.0.0.1
# zepsułby deploy (w kontenerze 127.0.0.1 to sam kontener).
echo "E2E_WORKDIR=$E2E_WORKDIR"

step "1/6 stos: Postgres, Anvil, Kubo (reset Anvila i baz E2E)"
"$E2E_DIR/setup-stack.sh"

step "2/6 kontrakt SupplyChain, role i stacja ST-001"
"$E2E_DIR/deploy-contracts.sh"

step "3/6 backend z workerem/relayerem i indexerem"
"$E2E_DIR/start-backend.sh"

step "4/6 stacja: klucz i certyfikat z bieżącym issuedAt"
"$E2E_DIR/prepare-station.sh"

export STATION_KEY="$E2E_WORKDIR/station.key"
export CERTIFICATE="$E2E_WORKDIR/station-certificate.json"
export VERIFYING_CONTRACT="$(jq -r .address "$REPO_ROOT/shared/deployments/local.json")"
echo "VERIFYING_CONTRACT=$VERIFYING_CONTRACT"

if [ -n "$BATCH_NUMBER" ]; then
  step "5/6 partia: używam istniejącej $BATCH_NUMBER"
else
  step "5/6 tworzę partię jako operator (SIWE + Idempotency-Key)"
  BATCH_NUMBER="$("$SIMULATOR_DIR/scripts/create-batch.sh")"
fi
echo "PARTIA: $BATCH_NUMBER"

echo "czekam na projekcję partii (nextStage=0)..."
for _ in $(seq 1 60); do
  ns="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq -r '.nextStage // "nil"' 2>/dev/null || echo nil)"
  [ "$ns" = "0" ] && { echo "  projekcja gotowa (nextStage=0)"; break; }
  sleep 1
done

run_stage() {
  local stage="$1"
  echo
  echo "== zgłoszenie etapu $stage dla partii $BATCH_NUMBER =="
  WAIT_ATTEMPTS="$WAIT_ATTEMPTS" WAIT_INTERVAL="$WAIT_INTERVAL" \
    "$SIMULATOR_DIR/scripts/run-stage.sh" --stage "$stage" --batch-number "$BATCH_NUMBER"
}

case "$STAGE" in
  both | 0) run_stage 0 ;;
esac
case "$STAGE" in
  both | 1) run_stage 1 ;;
esac

step "6/6 stan partii i historia"
curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq .
batch_id="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq -r .batchId)"
curl -sS "$BACKEND_URL/api/v1/batches/$batch_id/history" | jq .

echo
echo "GOTOWE. Partia $BATCH_NUMBER. Zatrzymanie:"
echo "  kill \"\$(cat $E2E_WORKDIR/backend.pid)\" && cd infrastructure/local && docker compose down"
