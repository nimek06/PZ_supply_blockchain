#!/usr/bin/env bash
# Samodzielny krok jednego etapu dla partii utworzonej wcześniej (np. w GUI operatora).
# NIE tworzy partii - numer podajesz z GUI przez `--batch-number` albo z gotowego batchId
# wcześniejszego przebiegu. Wybiera scenariusz `scenarios/ebike-stage-<ETAP>.yaml`, więc
# krok etapu 1 sprawdza, że partia naprawdę oczekuje etapu 1 (nextStage=1).
#
# Stos (Compose), kontrakty i backend stawiamy osobno (patrz
# backend/scripts/running-local-e2e.md); ten skrypt tylko zgłasza jeden etap.
# Wymaga backendu z WŁĄCZONYM workerem/relayerem i indexerem, żeby doczekać
# potwierdzenia (nextStage). Bez workera użyj `--dry-run` albo `run-local-e2e.sh`.
#
# Użycie:
#   STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
#     ./run-stage.sh --stage 1 --batch-number B-2026-0100
#   ... ./run-stage.sh --stage 0 --batch-number B-2026-0100 --dry-run
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"

BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
RPC_URL="${RPC_URL:-http://127.0.0.1:8545}"
CHAIN_ID="${CHAIN_ID:-31337}"
VERIFYING_CONTRACT="${VERIFYING_CONTRACT:-}"
STATION_KEY="${STATION_KEY:-}"
CERTIFICATE="${CERTIFICATE:-}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"

STAGE=""
BATCH_NUMBER=""
DRY_RUN=0

fail() { echo "error: $*" >&2; exit 1; }

usage() {
  cat <<'HELP'
Zgłasza jeden etap (0 lub 1) dla istniejącej partii - bez tworzenia nowej partii.

Użycie:
  STATION_KEY=... CERTIFICATE=... VERIFYING_CONTRACT=0x... \
    ./run-stage.sh --stage <0|1> --batch-number B-RRRR-NNNN [--dry-run]

Opcje:
  --stage <0|1>            etap do zgłoszenia (wymagane)
  --batch-number B-RRRR    numer partii z GUI (wymagane)
  --dry-run                tylko sprawdzenie konfiguracji i planu, bez sieci
  -h, --help               ta pomoc

Zmienne: BACKEND_URL, RPC_URL, CHAIN_ID, VERIFYING_CONTRACT, STATION_KEY,
CERTIFICATE, WAIT_ATTEMPTS, WAIT_INTERVAL. Klucz i certyfikat zostają poza repo;
skrypt nie wypisuje klucza.
HELP
}

while [ $# -gt 0 ]; do
  case "$1" in
    --stage) STAGE="${2:-}"; shift 2 ;;
    --batch-number) BATCH_NUMBER="${2:-}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) fail "nieznana opcja: $1 (użyj --help)" ;;
  esac
done

simulator() {
  ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator "$@" )
}

case "$STAGE" in
  0 | 1 | 2 | 3) ;;
  "") usage >&2; fail "podaj --stage (0..3)" ;;
  *) fail "etap musi być liczbą 0..3, jest: $STAGE" ;;
esac
[ -n "$BATCH_NUMBER" ] || { usage >&2; fail "podaj --batch-number (numer partii z GUI)"; }
[ -n "$VERIFYING_CONTRACT" ] || fail "ustaw VERIFYING_CONTRACT (adres z shared/deployments/)"
[ -n "$STATION_KEY" ] || fail "ustaw STATION_KEY (plik klucza stacji 0600)"
[ -n "$CERTIFICATE" ] || fail "ustaw CERTIFICATE (plik certyfikatu stacji)"
[ -f "$STATION_KEY" ] || fail "brak pliku klucza: $STATION_KEY"
[ -f "$CERTIFICATE" ] || fail "brak pliku certyfikatu: $CERTIFICATE"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] || fail "brak venv symulatora ($SIMULATOR_DIR/.venv)"

SCENARIO="scenarios/ebike-stage-$STAGE.yaml"
[ -f "$SIMULATOR_DIR/$SCENARIO" ] || fail "brak scenariusza dla etapu $STAGE: $SCENARIO"

# Symulator uruchamiamy z katalogu modułu, więc ścieżki muszą być absolutne.
STATION_KEY="$(realpath "$STATION_KEY")"
CERTIFICATE="$(realpath "$CERTIFICATE")"

if [ "$DRY_RUN" = "1" ]; then
  simulator --scenario "$SCENARIO" --dry-run --batch-number "$BATCH_NUMBER" \
    --station-key "$STATION_KEY" --certificate "$CERTIFICATE" \
    --verifying-contract "$VERIFYING_CONTRACT"
  echo "dry-run: OK (plan etapu $STAGE bez sieci)"
  exit 0
fi

echo "== health backendu =="
curl -fsS "$BACKEND_URL/actuator/health" >/dev/null || fail "backend nie odpowiada na $BACKEND_URL/actuator/health"
echo "== chainId Anvila =="
cast chain-id --rpc-url "$RPC_URL" | grep -qx "$CHAIN_ID" || fail "chainId RPC != $CHAIN_ID"

echo "== etap $STAGE partii $BATCH_NUMBER (stacja) ==" >&2
simulator --scenario "$SCENARIO" --batch-number "$BATCH_NUMBER" \
  --backend-url "$BACKEND_URL" --rpc-url "$RPC_URL" --chain-id "$CHAIN_ID" \
  --verifying-contract "$VERIFYING_CONTRACT" \
  --station-key "$STATION_KEY" --certificate "$CERTIFICATE" \
  --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL"

echo "== stan partii (ręcznie) =="
echo "curl -sS $BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER | jq ."
